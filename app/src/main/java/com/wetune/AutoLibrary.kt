package com.wetune

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaSession
import com.wetune.sources.Card
import com.wetune.sources.Local
import com.wetune.sources.Subsonic
import com.wetune.sources.Track
import com.wetune.youtube.Section
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Full browsable Android Auto catalogue and voice-search resolver backed by
 * WeTune's own [Library], [Sync], [Local], [PlayStats], [Settings], and
 * [YouTube] sources.
 *
 * Exposes four top-level car tabs (Home, Library, Albums, Playlists), expands
 * any tapped track into its surrounding album/playlist/section queue so
 * steering-wheel Next and Previous work naturally, handles offline-first +
 * YouTube Music voice search, and restores the saved queue on car reconnect.
 */
@OptIn(UnstableApi::class)
object AutoLibrary {
    const val ROOT_ID = "auto:root"
    const val TAB_HOME = "auto:tab:home"
    const val TAB_LIBRARY = "auto:tab:library"
    const val TAB_ALBUMS = "auto:tab:albums"
    const val TAB_PLAYLISTS = "auto:tab:playlists"

    private const val FOLDER_RECENT = "auto:folder:recent"
    private const val FOLDER_LIKED = "auto:folder:liked"
    private const val FOLDER_DOWNLOADS = "auto:folder:downloads"
    private const val FOLDER_LOCAL = "auto:folder:local"
    private const val FOLDER_ARTISTS = "auto:folder:artists"
    private const val FOLDER_YT_HOME = "auto:folder:yt_home"

    private const val PREFIX_CARD = "auto:card:"
    private const val PREFIX_YT_SHELF = "auto:yt_shelf:"
    private const val PREFIX_LOCAL_ALBUM = "auto:local_album:"
    private const val PREFIX_LOCAL_PLAYLIST = "auto:local_playlist:"
    private const val PREFIX_LOCAL_ARTIST = "auto:local_artist:"
    private const val PREFIX_TRACK = "auto:track:"

    private const val CTX_RECENT = "recent"
    private const val CTX_LIKED = "liked"
    private const val CTX_DOWNLOADS = "downloads"
    private const val CTX_LOCAL = "local"
    private const val CTX_LIBRARY = "library"
    private const val CTX_SEARCH = "search"
    private const val CTX_CARD_PREFIX = "card/"
    private const val CTX_YT_SHELF_PREFIX = "ytshelf/"
    private const val CTX_LOCAL_ALBUM_PREFIX = "lalbum/"
    private const val CTX_LOCAL_PLAYLIST_PREFIX = "lplaylist/"
    private const val CTX_LOCAL_ARTIST_PREFIX = "lartist/"

    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_IPC_PAGE_SIZE = 150
    private const val SEARCH_SUPPORTED_EXTRA = "android.media.browse.SEARCH_SUPPORTED"

    private data class Timed<T>(val value: T, val at: Long = System.currentTimeMillis()) {
        fun fresh(): Boolean = System.currentTimeMillis() - at < CACHE_TTL_MS
    }

    private val cardCache = ConcurrentHashMap<String, Card>()
    private val pageCache = ConcurrentHashMap<String, Timed<YouTube.Page>>()
    private val searchCache = ConcurrentHashMap<String, Timed<List<Track>>>()
    private val trackCache = ConcurrentHashMap<String, Track>()
    @Volatile
    private var homeCache: Timed<List<Section>>? = null

    fun rootItem(): Pair<MediaItem, LibraryParams> {
        val extras = Bundle().apply {
            putBoolean(SEARCH_SUPPORTED_EXTRA, true)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            )
            putBoolean(MediaConstants.EXTRAS_KEY_IS_EXPLICIT, false)
        }
        val item = MediaItem.Builder()
            .setMediaId(ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("WeTune")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(extras)
                    .build()
            )
            .build()
        val params = LibraryParams.Builder()
            .setOffline(false)
            .setSuggested(false)
            .setExtras(extras)
            .build()
        return item to params
    }

    /** Blocking (call on IO). Returns one page of children for [parentId]. */
    fun getChildren(parentId: String, page: Int, pageSize: Int): List<MediaItem> {
        val all: List<MediaItem> = when {
            parentId == ROOT_ID -> buildRootTabs()
            parentId == TAB_HOME -> buildHomeTab()
            parentId == TAB_LIBRARY -> buildLibraryTab()
            parentId == TAB_ALBUMS -> buildAlbumsTab()
            parentId == TAB_PLAYLISTS -> buildPlaylistsTab()
            parentId == FOLDER_RECENT -> recentTracks().map { trackItem(it, CTX_RECENT) }
            parentId == FOLDER_LIKED -> likedTracks().map { trackItem(it, CTX_LIKED) }
            parentId == FOLDER_DOWNLOADS -> Library.downloads.map { trackItem(it, CTX_DOWNLOADS) }
            parentId == FOLDER_LOCAL -> safeLocalTracks().map { trackItem(it, CTX_LOCAL) }
            parentId == FOLDER_ARTISTS -> buildArtistsFolder()
            parentId == FOLDER_YT_HOME -> buildYouTubeHomeShelves()
            parentId.startsWith(PREFIX_YT_SHELF) -> {
                val idx = parentId.removePrefix(PREFIX_YT_SHELF).toIntOrNull() ?: -1
                buildYouTubeShelfItems(idx)
            }
            parentId.startsWith(PREFIX_CARD) -> {
                val browseId = decodeSegment(parentId.removePrefix(PREFIX_CARD))
                buildCardItems(browseId)
            }
            parentId.startsWith(PREFIX_LOCAL_ALBUM) -> {
                val name = decodeSegment(parentId.removePrefix(PREFIX_LOCAL_ALBUM))
                val ctx = "$CTX_LOCAL_ALBUM_PREFIX${encodeSegment(name)}"
                localAlbumTracks(name).map { trackItem(it, ctx) }
            }
            parentId.startsWith(PREFIX_LOCAL_PLAYLIST) -> {
                val name = decodeSegment(parentId.removePrefix(PREFIX_LOCAL_PLAYLIST))
                val ctx = "$CTX_LOCAL_PLAYLIST_PREFIX${encodeSegment(name)}"
                localPlaylistTracks(name).map { trackItem(it, ctx) }
            }
            parentId.startsWith(PREFIX_LOCAL_ARTIST) -> {
                val name = decodeSegment(parentId.removePrefix(PREFIX_LOCAL_ARTIST))
                val ctx = "$CTX_LOCAL_ARTIST_PREFIX${encodeSegment(name)}"
                localArtistTracks(name).map { trackItem(it, ctx) }
            }
            else -> emptyList()
        }
        return paginate(all, page, pageSize)
    }

    /** Blocking (call on IO). Resolves one item by [mediaId] for Android Auto. */
    fun getItem(mediaId: String): MediaItem? {
        if (mediaId == ROOT_ID) return rootItem().first
        val parsed = parseTrackMediaId(mediaId)
        if (parsed != null) {
            val track = findTrackById(parsed.second) ?: return null
            return trackItem(track, parsed.first)
        }
        if (mediaId.startsWith(PREFIX_CARD)) {
            val browseId = decodeSegment(mediaId.removePrefix(PREFIX_CARD))
            val card = cardCache[browseId]
                ?: (Sync.albums + Sync.playlists + Sync.artists).firstOrNull { it.browseId == browseId }
            if (card != null) return cardItem(card)
        }
        return null
    }

    /** Blocking (call on IO). Searches offline library first, then live YouTube Music & Subsonic. */
    fun search(query: String): List<Track> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        val key = clean.lowercase()
        searchCache[key]?.takeIf { it.fresh() }?.let { return it.value }

        val offlinePool = (Library.downloads + likedTracks() + safeLocalTracks()).distinctBy { it.id }
        val offlineMatches = offlinePool.filter { matchesQuery(it, clean) }
        val ytMatches = runCatching { YouTube.search(clean) }.getOrDefault(emptyList())
        val subsonicMatches = if (Settings.subsonicUrl.isNotBlank()) {
            runCatching { Subsonic.search(clean) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val combined = (offlineMatches + ytMatches + subsonicMatches).distinctBy { it.id }.take(40)
        combined.forEach { trackCache[it.id] = it }
        searchCache[key] = Timed(combined)
        return combined
    }

    fun getSearchResult(query: String, page: Int, pageSize: Int): List<MediaItem> {
        val matches = search(query).map { trackItem(it, CTX_SEARCH) }
        return paginate(matches, page, pageSize)
    }

    /** True when [items] came from Android Auto browse/voice rather than WeTune's phone UI. */
    fun isAutoRequest(items: List<MediaItem>): Boolean {
        if (items.isEmpty()) return false
        val first = items.first()
        if (!first.requestMetadata.searchQuery.isNullOrBlank()) return true
        return items.size == 1 && first.mediaId.startsWith("auto:")
    }

    /**
     * Blocking (call on IO). Turns an Android Auto tap or voice query into a
     * playable [MediaSession.MediaItemsWithStartPosition] using WeTune's own
     * [Track.toMediaItem] URIs.
     */
    fun resolveAutoPlayback(items: List<MediaItem>): MediaSession.MediaItemsWithStartPosition {
        if (items.isEmpty()) {
            return MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
        }
        val first = items.first()

        // Voice query ("Play <song> on WeTune")
        val voice = first.requestMetadata.searchQuery?.trim().orEmpty()
        if (voice.isNotEmpty()) {
            val found = search(voice)
            if (found.isEmpty()) {
                return MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
            }
            return MediaSession.MediaItemsWithStartPosition(
                found.map { it.toMediaItem() },
                0,
                0L,
            )
        }

        val mediaId = first.mediaId
        val parsed = parseTrackMediaId(mediaId)
        if (parsed != null) {
            val (ctx, trackId) = parsed
            val tapped = first.track() ?: findTrackById(trackId)
            val contextList = tracksForContext(ctx)
            if (contextList.isNotEmpty()) {
                val idx = contextList.indexOfFirst { it.id == trackId }
                if (idx >= 0) {
                    val (slice, localStart) = windowAround(contextList, idx)
                    return MediaSession.MediaItemsWithStartPosition(
                        slice.map { it.toMediaItem() },
                        localStart,
                        0L,
                    )
                }
            }
            if (tapped != null) {
                return MediaSession.MediaItemsWithStartPosition(listOf(tapped.toMediaItem()), 0, 0L)
            }
        }

        // Direct play of a browsable folder/album/playlist id
        val containerTracks = tracksForContainerId(mediaId)
        if (containerTracks.isNotEmpty()) {
            val (slice, start) = windowAround(containerTracks, 0)
            return MediaSession.MediaItemsWithStartPosition(slice.map { it.toMediaItem() }, start, 0L)
        }

        val fallback = items.mapNotNull { it.track()?.toMediaItem() }
        return if (fallback.isNotEmpty()) {
            MediaSession.MediaItemsWithStartPosition(fallback, 0, 0L)
        } else {
            MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
        }
    }

    /** Blocking (call on IO). Restores WeTune's saved queue for Android Auto playback resumption. */
    fun loadResumption(queueFile: File): MediaSession.MediaItemsWithStartPosition {
        runCatching {
            if (queueFile.exists()) {
                val o = JSONObject(queueFile.readText())
                val tracks = o.optJSONArray("items").objects().mapNotNull {
                    runCatching { Track.fromJson(it) }.getOrNull()
                }
                if (tracks.isNotEmpty()) {
                    val idx = o.optInt("index").coerceIn(0, tracks.size - 1)
                    val pos = o.optLong("pos").coerceAtLeast(0L)
                    val (slice, localStart) = windowAround(tracks, idx)
                    return MediaSession.MediaItemsWithStartPosition(
                        slice.map { it.toMediaItem() },
                        localStart,
                        pos,
                    )
                }
            }
        }

        val fallback = recentTracks().ifEmpty { likedTracks() }.ifEmpty { Library.downloads }.ifEmpty { safeLocalTracks() }
        if (fallback.isEmpty()) {
            return MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
        }
        val (slice, start) = windowAround(fallback, 0)
        return MediaSession.MediaItemsWithStartPosition(slice.map { it.toMediaItem() }, start, 0L)
    }

    fun invalidateDynamicCaches() {
        homeCache = null
    }

    // ---- browse tree builders --------------------------------------------------------------------------------

    private fun buildRootTabs(): List<MediaItem> = listOf(
        browsableItem(TAB_HOME, "Home", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, gridChildren = false),
        browsableItem(TAB_LIBRARY, "Library", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, gridChildren = false),
        browsableItem(TAB_ALBUMS, "Albums", null, MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, gridChildren = true),
        browsableItem(TAB_PLAYLISTS, "Playlists", null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, gridChildren = true),
    )

    private fun buildHomeTab(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val recent = recentTracks()
        val liked = likedTracks()
        val downloads = Library.downloads

        if (recent.isNotEmpty()) {
            items += browsableItem(
                FOLDER_RECENT,
                "Recently played",
                songCount(recent.size),
                MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                artworkUri = recent.first().art?.let(Uri::parse),
            )
        }
        if (liked.isNotEmpty()) {
            items += browsableItem(
                FOLDER_LIKED,
                "Liked songs",
                songCount(liked.size),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = liked.first().art?.let(Uri::parse),
            )
        }
        if (downloads.isNotEmpty()) {
            items += browsableItem(
                FOLDER_DOWNLOADS,
                "Downloads",
                songCount(downloads.size),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = downloads.first().art?.let(Uri::parse),
            )
        }
        items += browsableItem(
            FOLDER_YT_HOME,
            "For you",
            "YouTube Music picks",
            MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        )

        val quick = recent.ifEmpty { liked }.ifEmpty { downloads }.ifEmpty { safeLocalTracks() }.take(15)
        val ctx = when {
            recent.isNotEmpty() -> CTX_RECENT
            liked.isNotEmpty() -> CTX_LIKED
            downloads.isNotEmpty() -> CTX_DOWNLOADS
            else -> CTX_LOCAL
        }
        quick.forEach { items += trackItem(it, ctx) }
        return items
    }

    private fun buildLibraryTab(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val liked = likedTracks()
        val downloads = Library.downloads
        val local = safeLocalTracks()

        if (liked.isNotEmpty()) {
            items += browsableItem(
                FOLDER_LIKED,
                "Liked songs",
                songCount(liked.size),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = liked.first().art?.let(Uri::parse),
            )
        }
        if (downloads.isNotEmpty()) {
            items += browsableItem(
                FOLDER_DOWNLOADS,
                "Downloads",
                songCount(downloads.size),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = downloads.first().art?.let(Uri::parse),
            )
        }
        if (local.isNotEmpty()) {
            items += browsableItem(
                FOLDER_LOCAL,
                "On this device",
                songCount(local.size),
                MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                artworkUri = local.first().art?.let(Uri::parse),
            )
        }
        if (Sync.artists.isNotEmpty() || groupArtists(downloads + local).isNotEmpty()) {
            items += browsableItem(
                FOLDER_ARTISTS,
                "Artists",
                null,
                MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
            )
        }

        val combined = libraryTracks().take(60)
        combined.forEach { items += trackItem(it, CTX_LIBRARY) }
        return items
    }

    private fun buildAlbumsTab(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        Sync.albums.forEach { card ->
            cardCache[card.browseId] = card
            items += cardItem(card, MediaMetadata.MEDIA_TYPE_ALBUM)
        }
        val localAlbums = groupAlbums(Library.downloads + safeLocalTracks())
        localAlbums.forEach { album ->
            items += browsableItem(
                "$PREFIX_LOCAL_ALBUM${encodeSegment(album.name)}",
                album.name,
                album.subtitle,
                MediaMetadata.MEDIA_TYPE_ALBUM,
                artworkUri = album.art?.let(Uri::parse),
            )
        }
        return items
    }

    private fun buildPlaylistsTab(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val liked = likedTracks()
        if (liked.isNotEmpty()) {
            items += browsableItem(
                FOLDER_LIKED,
                "Liked songs",
                songCount(liked.size),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = liked.first().art?.let(Uri::parse),
            )
        }
        Sync.playlists.forEach { card ->
            cardCache[card.browseId] = card
            items += cardItem(card, MediaMetadata.MEDIA_TYPE_PLAYLIST)
        }
        Library.playlists.forEach { pl ->
            items += browsableItem(
                "$PREFIX_LOCAL_PLAYLIST${encodeSegment(pl.name)}",
                pl.name,
                songCount(pl.tracks.size),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = pl.tracks.firstOrNull()?.art?.let(Uri::parse),
            )
        }
        return items
    }

    private fun buildArtistsFolder(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        Sync.artists.forEach { card ->
            cardCache[card.browseId] = card
            items += cardItem(card, MediaMetadata.MEDIA_TYPE_ARTIST)
        }
        groupArtists(Library.downloads + safeLocalTracks()).forEach { group ->
            items += browsableItem(
                "$PREFIX_LOCAL_ARTIST${encodeSegment(group.name)}",
                group.name,
                songCount(group.tracks.size),
                MediaMetadata.MEDIA_TYPE_ARTIST,
                artworkUri = group.art?.let(Uri::parse),
            )
        }
        return items
    }

    private fun loadYouTubeHomeShelves(): List<Section> {
        homeCache?.takeIf { it.fresh() }?.let { return it.value }
        val loaded = runCatching { YouTube.home().sections }
            .getOrDefault(emptyList())
            .filter { it.title.isNotBlank() && (it.tracks.isNotEmpty() || it.cards.isNotEmpty()) }
        if (loaded.isNotEmpty()) homeCache = Timed(loaded)
        return loaded
    }

    private fun buildYouTubeHomeShelves(): List<MediaItem> {
        val shelves = loadYouTubeHomeShelves()
        return shelves.mapIndexed { idx, section ->
            val count = section.tracks.size + section.cards.size
            val art = section.tracks.firstOrNull()?.art ?: section.cards.firstOrNull()?.art
            browsableItem(
                "$PREFIX_YT_SHELF$idx",
                section.title,
                if (count > 0) "$count items" else null,
                MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                artworkUri = art?.let(Uri::parse),
                gridChildren = section.tracks.isEmpty(),
            )
        }
    }

    private fun buildYouTubeShelfItems(idx: Int): List<MediaItem> {
        val section = loadYouTubeHomeShelves().getOrNull(idx) ?: return emptyList()
        val items = mutableListOf<MediaItem>()
        val ctx = "$CTX_YT_SHELF_PREFIX$idx"
        section.cards.forEach { card ->
            cardCache[card.browseId] = card
            items += cardItem(card)
        }
        section.tracks.forEach { track ->
            items += trackItem(track, ctx)
        }
        return items
    }

    private fun loadCardPage(browseId: String): YouTube.Page? {
        pageCache[browseId]?.takeIf { it.fresh() }?.let { return it.value }
        val card = cardCache[browseId]
            ?: (Sync.albums + Sync.playlists + Sync.artists).firstOrNull { it.browseId == browseId }
            ?: Card(browseId, "", "", null)
        val page = runCatching { YouTube.page(card, maxPages = 5) }.getOrNull() ?: return null
        val overlaid = if (browseId.startsWith("VL") || browseId.startsWith("PL")) {
            page.copy(tracks = Sync.overlay(browseId, page.tracks))
        } else {
            page
        }
        pageCache[browseId] = Timed(overlaid)
        return overlaid
    }

    private fun buildCardItems(browseId: String): List<MediaItem> {
        val page = loadCardPage(browseId) ?: return emptyList()
        val items = mutableListOf<MediaItem>()
        val ctx = "$CTX_CARD_PREFIX${encodeSegment(browseId)}"
        page.tracks.forEach { track ->
            items += trackItem(track, ctx)
        }
        page.sections.flatMap { it.cards }.distinctBy { it.browseId }.take(20).forEach { card ->
            cardCache[card.browseId] = card
            items += cardItem(card)
        }
        return items
    }

    // ---- data helpers ----------------------------------------------------------------------------------------

    private fun likedTracks(): List<Track> = (Sync.liked + Library.liked).distinctBy { it.id }

    private fun recentTracks(): List<Track> {
        val fromRecents = Settings.recents().filterIsInstance<Track>()
        val fromStats = PlayStats.topPicks(emptyList(), emptyList())
        return (fromRecents + fromStats).distinctBy { it.id }
    }

    private fun libraryTracks(): List<Track> =
        (likedTracks() + Library.downloads + safeLocalTracks()).distinctBy { it.id }

    private fun safeLocalTracks(): List<Track> = runCatching { Local.all() }.getOrDefault(emptyList())

    private fun localAlbumTracks(name: String): List<Track> =
        groupAlbums(Library.downloads + safeLocalTracks()).firstOrNull { it.name == name }?.tracks.orEmpty()

    private fun localPlaylistTracks(name: String): List<Track> =
        Library.playlists.firstOrNull { it.name == name }?.tracks.orEmpty()

    private fun localArtistTracks(name: String): List<Track> =
        groupArtists(Library.downloads + safeLocalTracks()).firstOrNull { it.name == name }?.tracks.orEmpty()

    private fun tracksForContext(ctx: String): List<Track> = when {
        ctx == CTX_RECENT -> recentTracks()
        ctx == CTX_LIKED -> likedTracks()
        ctx == CTX_DOWNLOADS -> Library.downloads
        ctx == CTX_LOCAL -> safeLocalTracks()
        ctx == CTX_LIBRARY -> libraryTracks()
        ctx == CTX_SEARCH -> searchCache.values.maxByOrNull { it.at }?.value.orEmpty()
        ctx.startsWith(CTX_CARD_PREFIX) -> {
            val browseId = decodeSegment(ctx.removePrefix(CTX_CARD_PREFIX))
            loadCardPage(browseId)?.tracks.orEmpty()
        }
        ctx.startsWith(CTX_YT_SHELF_PREFIX) -> {
            val idx = ctx.removePrefix(CTX_YT_SHELF_PREFIX).toIntOrNull() ?: -1
            loadYouTubeHomeShelves().getOrNull(idx)?.tracks.orEmpty()
        }
        ctx.startsWith(CTX_LOCAL_ALBUM_PREFIX) ->
            localAlbumTracks(decodeSegment(ctx.removePrefix(CTX_LOCAL_ALBUM_PREFIX)))
        ctx.startsWith(CTX_LOCAL_PLAYLIST_PREFIX) ->
            localPlaylistTracks(decodeSegment(ctx.removePrefix(CTX_LOCAL_PLAYLIST_PREFIX)))
        ctx.startsWith(CTX_LOCAL_ARTIST_PREFIX) ->
            localArtistTracks(decodeSegment(ctx.removePrefix(CTX_LOCAL_ARTIST_PREFIX)))
        else -> emptyList()
    }

    private fun tracksForContainerId(mediaId: String): List<Track> = when {
        mediaId == FOLDER_RECENT -> recentTracks()
        mediaId == FOLDER_LIKED -> likedTracks()
        mediaId == FOLDER_DOWNLOADS -> Library.downloads
        mediaId == FOLDER_LOCAL -> safeLocalTracks()
        mediaId.startsWith(PREFIX_CARD) -> loadCardPage(decodeSegment(mediaId.removePrefix(PREFIX_CARD)))?.tracks.orEmpty()
        mediaId.startsWith(PREFIX_YT_SHELF) -> {
            val idx = mediaId.removePrefix(PREFIX_YT_SHELF).toIntOrNull() ?: -1
            loadYouTubeHomeShelves().getOrNull(idx)?.tracks.orEmpty()
        }
        mediaId.startsWith(PREFIX_LOCAL_ALBUM) -> localAlbumTracks(decodeSegment(mediaId.removePrefix(PREFIX_LOCAL_ALBUM)))
        mediaId.startsWith(PREFIX_LOCAL_PLAYLIST) -> localPlaylistTracks(decodeSegment(mediaId.removePrefix(PREFIX_LOCAL_PLAYLIST)))
        mediaId.startsWith(PREFIX_LOCAL_ARTIST) -> localArtistTracks(decodeSegment(mediaId.removePrefix(PREFIX_LOCAL_ARTIST)))
        else -> emptyList()
    }

    private fun findTrackById(trackId: String): Track? {
        trackCache[trackId]?.let { return it }
        val pool = (likedTracks() + Library.downloads + recentTracks() + safeLocalTracks() +
            Library.playlists.flatMap { it.tracks })
        return pool.firstOrNull { it.id == trackId }
    }

    // ---- MediaItem builders ----------------------------------------------------------------------------------

    private fun browsableItem(
        id: String,
        title: String,
        subtitle: String?,
        mediaType: Int,
        artworkUri: Uri? = null,
        gridChildren: Boolean = false,
    ): MediaItem {
        val extras = Bundle().apply {
            if (gridChildren) {
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                )
            }
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .setExtras(extras)
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(meta).build()
    }

    private fun cardItem(card: Card, explicitMediaType: Int? = null): MediaItem {
        val mediaType = explicitMediaType ?: when {
            card.browseId.startsWith("MPRE") -> MediaMetadata.MEDIA_TYPE_ALBUM
            card.browseId.startsWith("UC") -> MediaMetadata.MEDIA_TYPE_ARTIST
            else -> MediaMetadata.MEDIA_TYPE_PLAYLIST
        }
        return browsableItem(
            id = "$PREFIX_CARD${encodeSegment(card.browseId)}",
            title = card.title.ifBlank { "Untitled" },
            subtitle = card.subtitle.ifBlank { null },
            mediaType = mediaType,
            artworkUri = card.art?.let(Uri::parse),
        )
    }

    private fun trackItem(track: Track, contextKey: String): MediaItem {
        trackCache[track.id] = track
        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist.ifBlank { "Unknown artist" })
            .setAlbumTitle(track.album.ifBlank { null })
            .setArtworkUri(track.art?.let(Uri::parse))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(bundleOf("track" to track.toJson().toString()))
            .build()
        return MediaItem.Builder()
            .setMediaId(encodeTrackMediaId(contextKey, track.id))
            .setMediaMetadata(meta)
            .build()
    }

    private fun songCount(n: Int): String = "$n ${if (n == 1) "song" else "songs"}"

    // ---- pure helpers (unit tested) --------------------------------------------------------------------------

    internal data class TrackGroup(val name: String, val subtitle: String, val art: String?, val tracks: List<Track>)

    internal fun encodeSegment(value: String): String = URLEncoder.encode(value, "UTF-8")

    internal fun decodeSegment(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    internal fun encodeTrackMediaId(contextKey: String, trackId: String): String =
        "$PREFIX_TRACK${encodeSegment(contextKey)}:${encodeSegment(trackId)}"

    internal fun parseTrackMediaId(mediaId: String): Pair<String, String>? {
        if (!mediaId.startsWith(PREFIX_TRACK)) return null
        val rest = mediaId.removePrefix(PREFIX_TRACK)
        val sep = rest.indexOf(':')
        if (sep <= 0 || sep + 1 >= rest.length) return null
        return decodeSegment(rest.substring(0, sep)) to decodeSegment(rest.substring(sep + 1))
    }

    internal fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (items.isEmpty()) return emptyList()
        val safeSize = if (pageSize <= 0 || pageSize > MAX_IPC_PAGE_SIZE) MAX_IPC_PAGE_SIZE else pageSize
        val safePage = page.coerceAtLeast(0)
        val from = safePage * safeSize
        if (from >= items.size) return emptyList()
        return items.subList(from, (from + safeSize).coerceAtMost(items.size))
    }

    internal fun <T> windowAround(items: List<T>, index: Int, before: Int = 15, after: Int = 45): Pair<List<T>, Int> {
        if (items.isEmpty()) return emptyList<T>() to 0
        val safeIndex = index.coerceIn(0, items.size - 1)
        val start = (safeIndex - before).coerceAtLeast(0)
        val end = (safeIndex + after + 1).coerceAtMost(items.size)
        return items.subList(start, end) to (safeIndex - start)
    }

    internal fun groupAlbums(tracks: List<Track>): List<TrackGroup> {
        return tracks
            .distinctBy { it.id }
            .filter { it.album.isNotBlank() }
            .groupBy { it.album.trim() }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { (album, list) ->
                val leadArtist = list.firstOrNull { it.artist.isNotBlank() }?.artist.orEmpty()
                val sub = if (leadArtist.isNotBlank()) "$leadArtist · ${songCount(list.size)}" else songCount(list.size)
                TrackGroup(album, sub, list.firstOrNull { !it.art.isNullOrBlank() }?.art, list)
            }
    }

    internal fun groupArtists(tracks: List<Track>): List<TrackGroup> {
        return tracks
            .distinctBy { it.id }
            .filter { it.artist.isNotBlank() }
            .groupBy { it.artist.substringBefore(",").trim() }
            .entries
            .filter { it.key.isNotBlank() }
            .sortedBy { it.key.lowercase() }
            .map { (artist, list) ->
                TrackGroup(artist, songCount(list.size), list.firstOrNull { !it.art.isNullOrBlank() }?.art, list)
            }
    }

    internal fun matchesQuery(track: Track, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return false
        return track.title.lowercase().contains(q) ||
            track.artist.lowercase().contains(q) ||
            track.album.lowercase().contains(q)
    }
}
