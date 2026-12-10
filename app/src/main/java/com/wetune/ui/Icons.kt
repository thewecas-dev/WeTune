package com.wetune.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One piece of an icon: [d] is filled, stroked (2, round caps and joins; only the Spotify mark is thinner) or both (solid). */
class Part(val d: String, val fill: Boolean, val stroke: Boolean, val width: Float = 2f)

/** One icon on a 24×24 grid, drawn in black and tinted when shown. */
class Ic(vararg val parts: Part) {
    val vector: ImageVector by lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            parts.forEach {
                addPath(
                    addPathNodes(it.d), fill = if (it.fill) SolidColor(Color.Black) else null,
                    stroke = if (it.stroke) SolidColor(Color.Black) else null, strokeLineWidth = it.width,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
    }
}

private fun line(d: String) = Part(d, fill = false, stroke = true)
private fun fill(d: String) = Part(d, fill = true, stroke = false)
/** Fill plus the 2-unit round stroke, so solid corners match the line icons (transport, small play marks). */
private fun solid(d: String) = Part(d, fill = true, stroke = true)

private const val CANVAS_FRAME = "M8.5 3h7a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"

/**
 * The WeTune set: one 24 grid, stroke 2, round caps and joins, inner corner radius 2. Outline by default; solid only for
 * transport, dots and the liked heart. "On" is the chip or pill behind a glyph, never a different glyph (Heart and
 * Repeat one excepted). One meaning per glyph; nothing drawn below 16 dp.
 */
object Icons {
    // nav
    val Home = Ic(line("M4 10 12 3.5 20 10v8a2 2 0 0 1-2 2h-3v-5.5H9V20H6a2 2 0 0 1-2-2z")) // Home tab
    val Library = Ic(line("M6 10h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM6.5 6.5h11M9 3.5h6")) // Library tab; a saved collection
    val Search = Ic(line("M10.5 4a6.5 6.5 0 1 1 0 13 6.5 6.5 0 0 1 0-13zM15.5 15.5 20 20")) // Search tab; search field; empty search
    val You = Ic(line("M12 4a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM4.5 20c.6-3.6 3.7-6 7.5-6s6.9 2.4 7.5 6")) // You tab; your account
    val Back = Ic(line("M15 5l-7 7 7 7")) // Go back one page
    val Chevron = Ic(line("M9 5l7 7-7 7")) // Opens a page (row trailing mark)
    val OpenUp = Ic(line("M5 15l7-7 7 7")) // Open Now Playing
    val Down = Ic(line("M5 9l7 7 7-7")) // Close a player page to Home
    val Tools = Ic(line("M4 7h9M17 7h3M4 17h3M11 17h9M15 5a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM9 15a2 2 0 1 1 0 4 2 2 0 0 1 0-4z")) // A page's tools (the lid on Lyrics, Queue, Audio)
    val Close = Ic(line("M6 6l12 12M18 6 6 18")) // Dismiss, clear a field, remove a recent search
    val More = Ic(fill("M5 10.25a1.75 1.75 0 1 1 0 3.5 1.75 1.75 0 0 1 0-3.5zM12 10.25a1.75 1.75 0 1 1 0 3.5 1.75 1.75 0 0 1 0-3.5zM19 10.25a1.75 1.75 0 1 1 0 3.5 1.75 1.75 0 0 1 0-3.5z")) // More actions for this item

    // playback
    val Play = Ic(solid("M8 5.7v12.6a1 1 0 0 0 1.53.85l10.1-6.3a1 1 0 0 0 0-1.7L9.53 4.85A1 1 0 0 0 8 5.7z")) // Play (static and morph start; one geometry)
    val Pause = Ic(solid("M7 5h2.5v14H7zM14.5 5H17v14h-2.5z")) // Pause (morph end; static for the notification)
    val Prev = Ic(solid("M20 6.5v11L12.5 12zM11.5 6.5v11L4 12z")) // Previous song
    val Next = Ic(solid("M4 6.5v11l7.5-5.5zM12.5 6.5v11L20 12z")) // Next song
    val Shuffle = Ic(line("M3.5 7H6c2 0 3 .9 4 2.5l4 5c1 1.6 2 2.5 4 2.5h2.5M3.5 17H6c1.3 0 2.1-.4 2.8-1.1M15.2 8.1C15.9 7.4 16.7 7 18 7h2.5M18 4.5 20.5 7 18 9.5M18 14.5l2.5 2.5-2.5 2.5")) // Shuffle mode
    val Repeat = Ic(line("M4 11.5V10a3 3 0 0 1 3-3h13M17 4l3 3-3 3M20 12.5V14a3 3 0 0 1-3 3H4M7 20l-3-3 3-3")) // Repeat the queue
    val RepeatOne = Ic(line("M4 11.5V10a3 3 0 0 1 3-3h13M17 4l3 3-3 3M20 12.5V14a3 3 0 0 1-3 3H4M7 20l-3-3 3-3M11 10.6l1.5-1v4.8")) // Repeat this song
    val Automix = Ic(line("M3 17c4.5 0 4.5-10 9-10s4.5 10 9 10M3 7c4.5 0 4.5 10 9 10s4.5-10 9-10")) // Crossfade into the next song
    val Heart = Ic(line("M12 20s-8-4.6-8-10.2A4.3 4.3 0 0 1 12 7a4.3 4.3 0 0 1 8 2.8C20 15.4 12 20 12 20z")) // Like (outline = not liked)
    val HeartOn = Ic(solid("M12 20s-8-4.6-8-10.2A4.3 4.3 0 0 1 12 7a4.3 4.3 0 0 1 8 2.8C20 15.4 12 20 12 20z")) // Liked: the fill is the state
    val Lyrics = Ic(line("M6 4.5h12a2 2 0 0 1 2 2V15a2 2 0 0 1-2 2h-5l-4.5 3.5V17H6a2 2 0 0 1-2-2V6.5a2 2 0 0 1 2-2zM9.6 10.6c0 1.1-.5 1.9-1.4 2.4M15.1 10.6c0 1.1-.5 1.9-1.4 2.4"), fill("M9.2 8.600000000000001a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zM14.7 8.600000000000001a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z")) // Lyrics panel
    val Queue = Ic(line("M9.5 6H20M9.5 12H20M9.5 18H20"), fill("M5 4.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM5 10.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM5 16.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8z")) // Queue panel only
    val Audio = Ic(line("M4 10v4M8 7v10M12 4v16M16 8v8M20 10.5v3")) // Audio panel: volume, output, quality
    val Playing = Ic(line("M6 19v-6M10 19V7M14 19v-9M18 19v-4")) // This row is playing
    val VolLow = Ic(line("M4.5 9.5H7l4.2-3.6a.5.5 0 0 1 .8.38v11.44a.5.5 0 0 1-.8.38L7 14.5H4.5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z")) // Volume, quiet end
    val VolHigh = Ic(line("M4.5 9.5H7l4.2-3.6a.5.5 0 0 1 .8.38v11.44a.5.5 0 0 1-.8.38L7 14.5H4.5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1zM15.5 9a4.2 4.2 0 0 1 0 6M18.3 6.5a8 8 0 0 1 0 11")) // Volume, loud end
    val Phone = Ic(line("M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM11 18h2")) // This phone: speaker output, saved on device
    val Headphones = Ic(line("M4 17v-5a8 8 0 0 1 16 0v5M4 14.5h2.5a1 1 0 0 1 1 1V20a1 1 0 0 1-1 1H6a2 2 0 0 1-2-2zM20 14.5h-2.5a1 1 0 0 0-1 1V20a1 1 0 0 0 1 1h.5a2 2 0 0 0 2-2z")) // Headphone output
    val Radio = Ic(line("M8.5 15.5a5 5 0 0 1 0-7M15.5 8.5a5 5 0 0 1 0 7M5.6 18.4a9 9 0 0 1 0-12.8M18.4 5.6a9 9 0 0 1 0 12.8"), fill("M12 10a2 2 0 1 1 0 4 2 2 0 0 1 0-4z")) // Start radio from this

    // library
    val Album = Ic(line("M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5z")) // Go to album
    val Artist = Ic(line("M12 3a3.5 3.5 0 0 1 3.5 3.5V11a3.5 3.5 0 0 1-7 0V6.5A3.5 3.5 0 0 1 12 3zM6 11a6 6 0 0 0 12 0M12 17v4")) // Go to artist
    val SaveToLibrary = Ic(line("M6 10h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM6.5 6.5h11M9 3.5h6M12 12.5v5M9.5 15h5")) // Save to library; Follow
    val InLibrary = Ic(line("M6 10h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM6.5 6.5h11M9 3.5h6M9.5 15l1.8 1.8 3.5-3.6")) // In your library; Following (tap to remove)
    val Download = Ic(line("M12 4v10M7.5 9.5 12 14l4.5-4.5M5 19.5h14")) // Download for offline
    val Downloaded = Ic(line("M7.5 10.5l3 3 6-6.5M5 19.5h14")) // On this phone
    val RemoveDownload = Ic(line("M9 6.5l6 6M15 6.5l-6 6M5 19.5h14")) // Remove download
    val PlayNext = Ic(line("M12 6h8M4 12h16M4 18h16"), solid("M4.5 3.5v5l4-2.5z")) // Play next: lands at the top of the queue
    val AddToQueue = Ic(line("M4 6h16M4 12h16M12 18h8"), solid("M4.5 15.5v5l4-2.5z")) // Add to queue: lands at the end
    val AddToPlaylist = Ic(line("M4 6h12M4 12h12M4 18h7M18 15v6M15 18h6")) // Add to a playlist
    val RemoveFromList = Ic(line("M4 6h12M4 12h12M4 18h7M15 18h6")) // Remove from this playlist / from the queue
    val Grip = Ic(fill("M9 4.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM15 4.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM9 10.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM15 10.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM9 16.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM15 16.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8z")) // Drag to reorder
    val MoveUp = Ic(line("M12 19V5M6 11l6-6 6 6")) // Move up one place
    val MoveDown = Ic(line("M12 5v14M6 13l6 6 6-6")) // Move down one place

    // actions
    val Plus = Ic(line("M12 5v14M5 12h14")) // Create something new (playlist, add-on)
    val Check = Ic(line("M5 12.5l4.5 4.5L19 7.5")) // Chosen in a list: only selection, never an action
    val Share = Ic(line("M12 3v12M8 7l4-4 4 4M7 10H6a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-7a2 2 0 0 0-2-2h-1")) // Share a link
    val Info = Ic(line("M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 11v5.5"), fill("M12 6.55a1.25 1.25 0 1 1 0 2.5 1.25 1.25 0 0 1 0-2.5z")) // Facts about this; About page
    val Trash = Ic(line("M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V5a1.5 1.5 0 0 1 1.5-1.5h3A1.5 1.5 0 0 1 15 5v2")) // Delete for good: something you made
    val Reset = Ic(line("M4 12a8 8 0 1 0 2.3-5.6M4 4v4.5h4.5")) // Back to the default (also lyrics timing)
    val SyncNow = Ic(line("M20 12a8 8 0 0 1-13.7 5.6M4 12a8 8 0 0 1 13.7-5.6M17.7 3v3.6h-3.6M6.3 21v-3.6h3.6")) // Sync now
    val Synced = Ic(line("M7 18.5h10a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.1 9.6 4.5 4.5 0 0 0 7 18.5zM9.5 13.5l2 2 3.5-4")) // In sync with YouTube Music; last synced
    val SyncPending = Ic(line("M7 18.5h10a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.1 9.6 4.5 4.5 0 0 0 7 18.5zM12 16.5v-5M9.8 13.7 12 11.5l2.2 2.2")) // Changes waiting to sync
    val Offline = Ic(line("M7 18.5h10a4.5 4.5 0 0 0 1.9-.42M20.9 14.6a4.5 4.5 0 0 0-3.3-5.06A6 6 0 0 0 9.4 5.2M6.6 8.2a6 6 0 0 0-.5 1.4A4.5 4.5 0 0 0 7 18.5M3 3l18 18")) // No connection: only that
    val Alert = Ic(line("M10.3 4.6 2.9 17.5A2 2 0 0 0 4.6 20.5h14.8a2 2 0 0 0 1.7-3L13.7 4.6a2 2 0 0 0-3.4 0zM12 9.5v4.5"), fill("M12 15.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z")) // Couldn't load; sign-in expired
    val SignOut = Ic(line("M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3M10 16.5 14.5 12 10 7.5M14.5 12H4")) // Sign out

    // settings
    val Settings = Ic(line("M10.13 5.46L10.59 3.11L13.41 3.11L13.87 5.46A6.8 6.8 0 0 1 15.30 6.05L17.29 4.72L19.28 6.71L17.95 8.70A6.8 6.8 0 0 1 18.54 10.13L20.89 10.59L20.89 13.41L18.54 13.87A6.8 6.8 0 0 1 17.95 15.30L19.28 17.29L17.29 19.28L15.30 17.95A6.8 6.8 0 0 1 13.87 18.54L13.41 20.89L10.59 20.89L10.13 18.54A6.8 6.8 0 0 1 8.70 17.95L6.71 19.28L4.72 17.29L6.05 15.30A6.8 6.8 0 0 1 5.46 13.87L3.11 13.41L3.11 10.59L5.46 10.13A6.8 6.8 0 0 1 6.05 8.70L4.72 6.71L6.71 4.72L8.70 6.05A6.8 6.8 0 0 1 10.13 5.46zM12 9a3 3 0 1 1 0 6 3 3 0 0 1 0-6z")) // Settings for this surface (Lyrics settings)
    val Appearance = Ic(line("M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18z"), fill("M12 3a9 9 0 0 1 0 18z")) // Appearance page
    val Customize = Ic(line("M4 7h8M16 7h4M4 17h4M12 17h8M14 5a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM10 15a2 2 0 1 1 0 4 2 2 0 0 1 0-4z")) // Customize page
    val SongMenu = Ic(line("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z"), fill("M8 10.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zM12 10.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zM16 10.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z")) // Song menu page
    val Playback = Ic(line("M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18z"), solid("M10.5 9.2v5.6l4.3-2.8z")) // Playback page
    val Sources = Ic(line("M9 3v4M15 3v4M6.5 7h11v3.5a5.5 5.5 0 0 1-11 0zM12 16v5")) // Sources and add-ons page
    val Storage = Ic(line("M12 3c4.4 0 8 1.3 8 3s-3.6 3-8 3-8-1.3-8-3 3.6-3 8-3zM4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")) // Storage & backup page

    // standby
    val Standby = Ic(line("M5 6.5h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2zM12 8.75a3.25 3.25 0 1 1 0 6.5 3.25 3.25 0 0 1 0-6.5zM12 10.4V12l1.2.8")) // Standby mode: the phone on its side showing a clock (landscape frame, beside Cover's square and Canvas's portrait)
    val Cover = Ic(line("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM4.5 17.5l4.5-4.5 4 4 2.5-2.5 4 4"), fill("M15 7.4a1.6 1.6 0 1 1 0 3.2 1.6 1.6 0 0 1 0-3.2z")) // Show the still cover
    val Canvas = Ic(line(CANVAS_FRAME), fill("M10.5 9.4v5.2l4.2-2.6z")) // Show the looping video
    val Timing = Ic(line("M12 6.5a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM12 13.5V10M10 3h4M18 6.5l1.3-1.3")) // Lyrics timing offset
    val Romanize = Ic(line("M3.5 18 7.5 7l4 11M5 14.5h5M14 12.5h6.5M18 10l2.5 2.5-2.5 2.5")) // Show lyrics in Latin letters

    // the Canvas frame with the service's own mark in place of the play glyph (Now Playing's cover switch)
    val CanvasApple = Ic(
        line(CANVAS_FRAME),
        fill("M12 11.24c.42-.35.91-.49 1.33-.42.7.07 1.26.56 1.33 1.4.07.91-.28 1.89-.84 2.52-.35.35-.7.42-1.05.28-.49-.21-1.05-.21-1.54 0-.35.14-.7.07-1.05-.28-.56-.63-.91-1.61-.84-2.52.07-.84.63-1.33 1.33-1.4.42-.07.91.07 1.33.42z"),
        fill("M12.14 10.61c-.07-.7.42-1.33 1.12-1.4.07.7-.42 1.33-1.12 1.4z"),
    )
    val CanvasSpotify = Ic(line(CANVAS_FRAME), Part("M9.2 10.3c1.9-.7 3.8-.6 5.6.3M9.6 12.3c1.6-.5 3.2-.4 4.7.3M10 14.3c1.3-.4 2.6-.3 3.8.3", fill = false, stroke = true, width = 1.4f)) // the service mark, kept as drawn
}

/** Tinted icon. Decorative unless the caller's button carries the label. */
@Composable
fun Icon(ic: Ic, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val filter = remember(tint) { ColorFilter.tint(tint) }
    Image(rememberVectorPainter(ic.vector), contentDescription = null, modifier = modifier.size(size), colorFilter = filter)
}
