package com.wetune.ui2.kit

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

/**
 * One piece of a glyph on the 24 grid: [fill]ed, stroked, or both (solid: fill plus the stroke, so corners stay round).
 * [width] is the hand-drawn set's stroke in grid units (2; only the Spotify mark is thinner).
 */
class Glyph(val d: String, val fill: Boolean = false, val stroke: Boolean = true, val width: Float = 2f)

/** One icon. A width-2 stroke draws at the same 1.7 dp at every size (the boards: 2.04 units at 20, 1.7 at 24). */
class Ic2(vararg val parts: Glyph) {
    fun vector(size: Dp): ImageVector = ImageVector.Builder(defaultWidth = size, defaultHeight = size, viewportWidth = 24f, viewportHeight = 24f).apply {
        parts.forEach {
            addPath(
                addPathNodes(it.d), fill = if (it.fill) SolidColor(Color.Black) else null, stroke = if (it.stroke) SolidColor(Color.Black) else null,
                strokeLineWidth = it.width / 2f * STROKE * 24f / size.value, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

    companion object { const val STROKE = 1.7f }
}

private fun line(d: String) = Glyph(d)
private fun fill(d: String) = Glyph(d, fill = true, stroke = false)
private fun solid(d: String) = Glyph(d, fill = true)
private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"
private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

private const val CANVAS_FRAME = "M8.5 3h7a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"
private const val PHONE_FRAME = "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"
private const val LIBRARY_TRAY = "M6 10h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM6.5 6.5h11M9 3.5h6"
private const val CLOUD = "M7 18.5h10a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.1 9.6 4.5 4.5 0 0 0 7 18.5z"
private const val SPEAKER = "M4.5 9.5H7l4.2-3.6a.5.5 0 0 1 .8.38v11.44a.5.5 0 0 1-.8.38L7 14.5H4.5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z"
private const val TRAY = "M4 14v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4"
// Heart variant B on the icon board (soft notch, soft tip); A and C kept there.
private const val HEART = "M12.7 6C13.6 4.8 14.9 4.2 16.4 4.2 19.1 4.2 21 6.3 21 9.1 21 13.3 16.6 16.9 13.1 19.4 12.4 19.9 11.6 19.9 10.9 19.4 7.4 16.9 3 13.3 3 9.1 3 6.3 4.9 4.2 7.6 4.2 9.1 4.2 10.4 4.8 11.3 6Q12 6.96 12.7 6z"
// Repeat variant A on the icon board (chasing loop, r4 corners); B and C kept there.
private const val REPEAT = "M3.5 13.5V10a4 4 0 0 1 4-4H17M14.75 3.75 17 6l-2.25 2.25M20.5 10.5V14a4 4 0 0 1-4 4H7M9.25 20.25 7 18l2.25-2.25"
private const val RING = "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18z"

/**
 * The WeTune set, hand-drawn (the same paths as ui/Icons.kt, plus the glyphs ui2 needs drawn the same way): one 24 grid,
 * live area 3→21 (circles r9), stroke 2 grid units drawn at a constant 1.7 dp, round caps and joins, inner corners r2.
 * Outline by default; solid only for transport, dots and the liked heart. "On" is the chip behind a glyph, never another
 * glyph (Heart and Repeat one excepted). One meaning per glyph, stated beside it.
 */
object Icons2 {
    // nav
    val Home = Ic2(line("M4 10 12 3.5 20 10v8a2 2 0 0 1-2 2h-3v-5.5H9V20H6a2 2 0 0 1-2-2z")) // Home tab
    val Library = Ic2(line(LIBRARY_TRAY)) // Library tab; a saved collection
    val Search = Ic2(line("M10.5 4a6.5 6.5 0 1 1 0 13 6.5 6.5 0 0 1 0-13zM15.5 15.5 20 20")) // Search tab; search field
    val You = Ic2(line("M12 4a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM4.5 20c.6-3.6 3.7-6 7.5-6s6.9 2.4 7.5 6")) // You tab; your account; sign in
    val Back = Ic2(line("M15 5l-7 7 7 7")) // Go back one page
    val Chevron = Ic2(line("M9 5l7 7-7 7")) // Opens a page (row trailing mark)
    val OpenUp = Ic2(line("M5 15l7-7 7 7")) // Open Now Playing
    val Down = Ic2(line("M5 9l7 7 7-7")) // Close a page that came up from below
    val Tools = Ic2(line("M4 7h9M17 7h3M4 17h3M11 17h9M15 5a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM9 15a2 2 0 1 1 0 4 2 2 0 0 1 0-4z")) // A page's tools
    val Close = Ic2(line("M6 6l12 12M18 6 6 18")) // Dismiss, clear a field, remove a recent search
    val More = Ic2(fill("M5 10.25a1.75 1.75 0 1 1 0 3.5 1.75 1.75 0 0 1 0-3.5zM12 10.25a1.75 1.75 0 1 1 0 3.5 1.75 1.75 0 0 1 0-3.5zM19 10.25a1.75 1.75 0 1 1 0 3.5 1.75 1.75 0 0 1 0-3.5z")) // More actions for this item
    val Expand = Ic2(line("M3 9V5a2 2 0 0 1 2-2h4M15 3h4a2 2 0 0 1 2 2v4M21 15v4a2 2 0 0 1-2 2h-4M9 21H5a2 2 0 0 1-2-2v-4")) // Go full screen
    val Collapse = Ic2(line("M3 9h4a2 2 0 0 0 2-2V3M15 3v4a2 2 0 0 0 2 2h4M21 15h-4a2 2 0 0 0-2 2v4M9 21v-4a2 2 0 0 0-2-2H3")) // Leave full screen
    val Grid = Ic2(line(rect(3f, 3f, 7.5f, 7.5f, 2f) + rect(13.5f, 3f, 7.5f, 7.5f, 2f) + rect(3f, 13.5f, 7.5f, 7.5f, 2f) + rect(13.5f, 13.5f, 7.5f, 7.5f, 2f))) // Grid view
    val List = Ic2(line("M4 6h16M4 12h16M4 18h16")) // List view
    val Sort = Ic2(line("M8 5v14M5 16l3 3 3-3M16 19V5M13 8l3-3 3 3")) // Sort order
    val FillIn = Ic2(line("M18.5 18.5 5.5 5.5M5.5 15.5v-10h10")) // Put a suggestion into the search field
    val External = Ic2(line("M11 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5M11 13l9-9M14 4h6v6")) // Opens outside the app

    // playback
    val Play = Ic2(solid("M8 5.7v12.6a1 1 0 0 0 1.53.85l10.1-6.3a1 1 0 0 0 0-1.7L9.53 4.85A1 1 0 0 0 8 5.7z")) // Play
    val Pause = Ic2(solid("M7 5h2.5v14H7zM14.5 5H17v14h-2.5z")) // Pause
    val Prev = Ic2(solid("M20 6.5v11L12.5 12zM11.5 6.5v11L4 12z")) // Previous song
    val Next = Ic2(solid("M4 6.5v11l7.5-5.5zM12.5 6.5v11L20 12z")) // Next song
    val Shuffle = Ic2(line("M3.5 7H6c2 0 3 .9 4 2.5l4 5c1 1.6 2 2.5 4 2.5h2.5M3.5 17H6c1.3 0 2.1-.4 2.8-1.1M15.2 8.1C15.9 7.4 16.7 7 18 7h2.5M18 4.5 20.5 7 18 9.5M18 14.5l2.5 2.5-2.5 2.5")) // Shuffle mode
    val Repeat = Ic2(line(REPEAT)) // Repeat the queue
    val RepeatOne = Ic2(line(REPEAT + "M11 10.6l1.5-1v5")) // Repeat this song
    val Automix = Ic2(line("M3 17c4.5 0 4.5-10 9-10s4.5 10 9 10M3 7c4.5 0 4.5 10 9 10s4.5-10 9-10")) // Crossfade into the next song; keep playing similar songs
    val Heart = Ic2(line(HEART)) // Like a song (outline = not liked)
    val HeartOn = Ic2(solid(HEART)) // Liked: the fill is the state
    val Lyrics = Ic2(line("M6 4.5h12a2 2 0 0 1 2 2V15a2 2 0 0 1-2 2h-5l-4.5 3.5V17H6a2 2 0 0 1-2-2V6.5a2 2 0 0 1 2-2zM9.6 10.6c0 1.1-.5 1.9-1.4 2.4M15.1 10.6c0 1.1-.5 1.9-1.4 2.4"), fill("M9.2 8.6a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zM14.7 8.6a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z")) // Lyrics
    val Queue = Ic2(line("M9.5 6H20M9.5 12H20M9.5 18H20"), fill("M5 4.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM5 10.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM5 16.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8z")) // Queue only
    val Audio = Ic2(line("M4 10v4M8 7v10M12 4v16M16 8v8M20 10.5v3")) // Audio panel: output, levels
    val Equalizer = Ic2(line("M6 4v7M6 16v4M12 4v2.5M12 11.5V20M18 4v9M18 18v2M6 11a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5zM12 6.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5zM18 13a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5z")) // Equalizer
    val Playing = Ic2(line("M6 19v-6M10 19V7M14 19v-9M18 19v-4")) // This row is playing
    val VolLow = Ic2(line(SPEAKER)) // Volume, quiet end
    val Volume = Ic2(line(SPEAKER + "M15.5 9a4.2 4.2 0 0 1 0 6M18.3 6.5a8 8 0 0 1 0 11")) // Volume, loud end; even out loudness
    val SoundOff = Ic2(line(SPEAKER + "M15.5 9.5l5 5M20.5 9.5l-5 5")) // Sound off: the speaker with a cross (a moment muted)
    val Phone = Ic2(line(PHONE_FRAME + "M11 18h2")) // This phone: speaker output
    val Headphones = Ic2(line("M4 17v-5a8 8 0 0 1 16 0v5M4 14.5h2.5a1 1 0 0 1 1 1V20a1 1 0 0 1-1 1H6a2 2 0 0 1-2-2zM20 14.5h-2.5a1 1 0 0 0-1 1V20a1 1 0 0 0 1 1h.5a2 2 0 0 0 2-2z")) // Headphone output
    val Cast = Ic2(line("M3 8V7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-6M3 12a7 7 0 0 1 7 7M3 15.5a3.5 3.5 0 0 1 3.5 3.5"), fill(circle(3.6f, 18.4f, 1.2f))) // Play on another device
    val Radio = Ic2(line("M8.5 15.5a5 5 0 0 1 0-7M15.5 8.5a5 5 0 0 1 0 7M5.6 18.4a9 9 0 0 1 0-12.8M18.4 5.6a9 9 0 0 1 0 12.8"), fill("M12 10a2 2 0 1 1 0 4 2 2 0 0 1 0-4z")) // Start radio from this
    val Quality = Ic2(line(rect(3f, 6f, 18f, 12f, 2f) + "M7 9.5v5M10.5 9.5v5M7 12h3.5" + circle(15.5f, 12f, 2.5f) + "M16.8 13.3l1.6 1.6")) // Audio quality
    val Seek = Ic2(line("M3 12h4M13 12h8" + circle(10f, 12f, 3f))) // Seek bar
    val BestPart = Ic2(line("M3 17h18M14 15v4"), solid("M14 4.5c.4 2.2 1.3 3.1 3.5 3.5-2.2.4-3.1 1.3-3.5 3.5-.4-2.2-1.3-3.1-3.5-3.5 2.2-.4 3.1-1.3 3.5-3.5z")) // The song's best part
    val Sleep = Ic2(line("M20.86 13.56A9 9 0 1 1 10.44 3.14a8 8 0 0 0 10.42 10.42z")) // Sleep timer
    // Search's mood tiles (2026-12-12): one glyph per kind of mood, drawn large and faded at the tile's right
    val Bolt = Ic2(line("M13 3L5 14h6l-1 7 8-11h-6l1-7z")) // energy, workout, rock
    val Sparkle = Ic2(line("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM18.5 15.5l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z")) // party, dance, feel good
    val Leaf = Ic2(line("M5 19C5 11 10 5 19 5c0 9-6 14-14 14zM5 19l7-7")) // chill, relax, folk
    val Note = Ic2(line("M9 18V6l10-2v12M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM19 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z")) // any other mood or genre
    val Rain = Ic2(line("M7 15a4 4 0 0 1-.6-7.96A5.5 5.5 0 0 1 17 6.5a4 4 0 0 1 0 8.5H7zM9 18l-1 3M13 18l-1 3M17 18l-1 3")) // sad, monsoon
    // more moods and genres (2026-12-12): Home's mood card and tiles, Search's grid and See all
    val Sun = Ic2(line(circle(12f, 12f, 4f) + "M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6 7 7M17 17l1.4 1.4M5.6 18.4 7 17M17 7l1.4-1.4")) // feel good, happy, summer
    val Dumbbell = Ic2(line(rect(5f, 7f, 3f, 10f, 1f) + rect(16f, 7f, 3f, 10f, 1f) + "M8 12h8M3.5 10v4M20.5 10v4")) // workout, fitness
    val Target = Ic2(line(RING + circle(12f, 12f, 5f)), fill(circle(12f, 12f, 1.5f))) // focus, study
    val Bus = Ic2(line(rect(5f, 3f, 14f, 15f, 3f) + "M5 11h14M8 18v2.5M16 18v2.5"), fill(circle(8.5f, 14.5f, 1f) + circle(15.5f, 14.5f, 1f))) // commute, travel
    val DiscoBall = Ic2(line("M12 3v3" + circle(12f, 13f, 7f) + "M5 13h14M6.2 9.5h11.6M6.2 16.5h11.6M12 6c-3 2-3 12 0 14M12 6c3 2 3 12 0 14")) // dance
    val Guitar = Ic2(line("M13.5 10.5 19 5M17.5 3.5l3 3M13.5 10.5c-1.6-1.6-4.1-1.1-4.7.7-.3.9-1 1.3-2 1.4-2.1.2-3.6 1.9-3.3 4.1.3 2 2 3.5 4 3.6 2.3.1 3.9-1.4 4-3.3.1-1 .5-1.7 1.4-2 1.8-.6 2.2-3.1.6-4.5z" + circle(8.5f, 15.5f, 1.5f))) // rock, folk, acoustic
    val Boombox = Ic2(line(rect(3f, 8f, 18f, 12f, 2f) + circle(8f, 14f, 2.5f) + circle(16f, 14f, 2.5f) + "M7 8V5h10v3M11 11h2")) // hip-hop, rap
    val Mic = Ic2(line(circle(15f, 9f, 4.5f) + "M11.8 12.2 4.5 19.5M12 6l6 6M9.5 14.5l-1-1")) // R&B, soul; podcasts
    val Cassette = Ic2(line(rect(3f, 6f, 18f, 13f, 2f) + circle(8.5f, 11.5f, 1.8f) + circle(15.5f, 11.5f, 1.8f) + "M10.3 11.5h3.4M7 19l1.5-3h7l1.5 3")) // indie, retro, the 90s
    val Trumpet = Ic2(line("M3 10.5v3M3 12h10M13 12l8-5v10zM6.5 12V8.5M9 12V8.5M11.5 12V8.5M5 12v2.5a2 2 0 0 0 2 2h5")) // jazz, blues
    val Piano = Ic2(line(rect(3f, 5f, 18f, 14f, 2f) + "M7.5 13v6M12 13v6M16.5 13v6"), fill(rect(6.25f, 5f, 2.5f, 8f, 0.6f) + rect(10.75f, 5f, 2.5f, 8f, 0.6f) + rect(15.25f, 5f, 2.5f, 8f, 0.6f))) // classical
    val Diya = Ic2(line("M4 14h16c0 3.5-3.6 6-8 6s-8-2.5-8-6zM12 3c2 2.5 2.5 4.5 2.5 6a2.5 2.5 0 0 1-5 0c0-1.5.5-3.5 2.5-6z")) // devotional
    val Clapper = Ic2(line(rect(3f, 9f, 18f, 11f, 2f) + "M3.5 9 3 6.2a1 1 0 0 1 .8-1.2l14.7-2.6a1 1 0 0 1 1.2.8L20.5 6 3.5 9zM8 4.3l2.4 3.6M13 3.4l2.4 3.6")) // Bollywood, Indian film songs
    val Drum = Ic2(line("M4 8c0-1.7 3.6-3 8-3s8 1.3 8 3-3.6 3-8 3-8-1.3-8-3zM4 8v8c0 1.7 3.6 3 8 3s8-1.3 8-3V8M7 10.6l2 8.2M17 10.6l-2 8.2M12 11v8")) // Tamil, Telugu, Kannada, Punjabi… regional
    val Wave = Ic2(line("M3 12h2l2-5 3 10 3-13 3 13 2-5h3")) // EDM, electronic
    val Hat = Ic2(line("M3 15c2 2.5 16 2.5 18 0M6 15.6c0-5 1-8.6 3-8.6 1 0 2 1 3 1s2-1 3-1c2 0 3 3.6 3 8.6")) // country
    val Flame = Ic2(line("M12 21c-3.9 0-7-2.8-7-6.5 0-3 2-5 3.5-6.5.5 2 1.5 3 2.5 3-.5-3.5 1-6.5 3.5-8 .5 3 4.5 5 4.5 10.5 0 4.1-3.1 7.5-7 7.5z")) // metal, punk
    val Lightstick = Ic2(line(circle(12f, 8f, 5f) + "M12 13v7.5M10 20.5h4"), fill("M12 5.4l.8 1.8 1.8.8-1.8.8-.8 1.8-.8-1.8-1.8-.8 1.8-.8z")) // K-pop, J-pop
    val Maraca = Ic2(line(circle(14.5f, 9.5f, 5f) + "M11 13 4.5 19.5"), fill(circle(13f, 8f, .9f) + circle(16f, 9f, .9f) + circle(14f, 11.5f, .9f))) // Latin, reggaeton
    val Balloon = Ic2(line("M12 3a6 6 0 0 1 6 6c0 4-3.5 7-6 7s-6-3-6-7a6 6 0 0 1 6-6zM11 17.5h2L12 16zM12 17.5c0 1.5-1.5 2-1.5 3.5")) // kids, family
    val Gamepad = Ic2(line("M7.5 7h9a4 4 0 0 1 4 3.6l.5 5.4a2.5 2.5 0 0 1-4.5 1.6L15 16H9l-1.5 1.6A2.5 2.5 0 0 1 3 16l.5-5.4A4 4 0 0 1 7.5 7zM7.5 10v4M5.5 12h4"), fill(circle(15.5f, 11f, 1f) + circle(17.5f, 13f, 1f))) // gaming
    val Chart = Ic2(line("M4 18l5-5 3.5 3.5L20 9M15 9h5v5")) // charts

    // library
    val Album = Ic2(line("M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5z")) // Go to album
    val Versions = Ic2(line(circle(10.5f, 12f, 7.5f) + circle(10.5f, 12f, 2.5f) + "M12 4.65a7.5 7.5 0 1 1 0 14.7")) // Other versions of this song
    val Artist = Ic2(line("M12 3a3.5 3.5 0 0 1 3.5 3.5V11a3.5 3.5 0 0 1-7 0V6.5A3.5 3.5 0 0 1 12 3zM6 11a6 6 0 0 0 12 0M12 17v4")) // Go to artist
    val SaveToLibrary = Ic2(line(LIBRARY_TRAY + "M12 12.5v5M9.5 15h5")) // Save to library; Follow
    val InLibrary = Ic2(line(LIBRARY_TRAY + "M9.5 15l1.8 1.8 3.5-3.6")) // In your library (tap to remove)
    val Download = Ic2(line("M12 4v10M7.5 9.5 12 14l4.5-4.5M5 19.5h14")) // Download for offline
    val Downloaded = Ic2(line("M7.5 10.5l3 3 6-6.5M5 19.5h14")) // On this phone
    val RemoveDownload = Ic2(line("M9 6.5l6 6M15 6.5l-6 6M5 19.5h14")) // Remove download
    val PlayNext = Ic2(line("M12 6h8M4 12h16M4 18h16"), solid("M4.5 3.5v5l4-2.5z")) // Play next: lands at the top of the queue
    val AddToQueue = Ic2(line("M4 6h16M4 12h16M12 18h8"), solid("M4.5 15.5v5l4-2.5z")) // Add to queue: lands at the end
    val AddToPlaylist = Ic2(line("M4 6h12M4 12h12M4 18h7M18 15v6M15 18h6")) // Add to a playlist
    val RemoveFromList = Ic2(line("M4 6h12M4 12h12M4 18h7M15 18h6")) // Remove from this playlist / from the queue
    val Grip = Ic2(fill("M9 4.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM15 4.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM9 10.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM15 10.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM9 16.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM15 16.6a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8z")) // Drag to reorder
    val MoveUp = Ic2(line("M12 19V5M6 11l6-6 6 6")) // Move up one place
    val MoveDown = Ic2(line("M12 5v14M6 13l6 6 6-6")) // Move down one place
    val Edit = Ic2(line("M15.59 5.59a2 2 0 0 1 2.82 2.82L9.41 17.41 5 19l1.59-4.41zM13.59 7.59l2.82 2.82")) // Edit this playlist
    val Star = Ic2(line("M12 3.8 14.23 9.73 20.56 10.02 15.61 13.97 17.29 20.08 12 16.6 6.71 20.08 8.39 13.97 3.44 10.02 9.77 9.73z")) // Star on GitHub

    // actions
    val Plus = Ic2(line("M12 5v14M5 12h14")) // Create something new
    val Check = Ic2(line("M5 12.5l4.5 4.5L19 7.5")) // Chosen in a list: only selection, never an action
    val Share = Ic2(line("M12 3v12M8 7l4-4 4 4M7 10H6a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-7a2 2 0 0 0-2-2h-1")) // Share a link
    val Import = Ic2(line(TRAY + "M12 4v10M8 10l4 4 4-4")) // Restore or load from a file
    val Export = Ic2(line(TRAY + "M12 14V4M8 8l4-4 4 4")) // Back up or save to a file
    val Info = Ic2(line(RING + "M12 11v5.5"), fill("M12 6.55a1.25 1.25 0 1 1 0 2.5 1.25 1.25 0 0 1 0-2.5z")) // Facts about this; About page
    val Trash = Ic2(line("M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V5a1.5 1.5 0 0 1 1.5-1.5h3A1.5 1.5 0 0 1 15 5v2")) // Delete for good: something you made
    val Reset = Ic2(line("M4 12a8 8 0 1 0 2.3-5.6M4 4v4.5h4.5")) // Back to the default; try again
    val History = Ic2(line("M3 12a9 9 0 1 0 2.64-6.36M3.5 3.5V8H8M12 7.5V12l3 2")) // History; continue where you left off
    val Clock = Ic2(line(RING + "M12 7v5h3.5")) // The time (Standby's clock)
    val SyncNow = Ic2(line("M20 12a8 8 0 0 1-13.7 5.6M4 12a8 8 0 0 1 13.7-5.6M17.7 3v3.6h-3.6M6.3 21v-3.6h3.6")) // Sync now; check for updates
    val Synced = Ic2(line(CLOUD + "M9.5 13.5l2 2 3.5-4")) // In sync with YouTube Music
    val SyncPending = Ic2(line(CLOUD + "M12 16.5v-5M9.8 13.7 12 11.5l2.2 2.2")) // Changes waiting to sync
    val Offline = Ic2(line("M7 18.5h10a4.5 4.5 0 0 0 1.9-.42M20.9 14.6a4.5 4.5 0 0 0-3.3-5.06A6 6 0 0 0 9.4 5.2M6.6 8.2a6 6 0 0 0-.5 1.4A4.5 4.5 0 0 0 7 18.5M3 3l18 18")) // No connection: only that
    val Alert = Ic2(line("M10.3 4.6 2.9 17.5A2 2 0 0 0 4.6 20.5h14.8a2 2 0 0 0 1.7-3L13.7 4.6a2 2 0 0 0-3.4 0zM12 9.5v4.5"), fill("M12 15.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z")) // Couldn't load; sign-in expired
    val SignOut = Ic2(line("M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3M10 16.5 14.5 12 10 7.5M14.5 12H4")) // Sign out
    val Gauge = Ic2(line("M5.64 18.36A9 9 0 1 1 18.36 18.36M12 12l3.5-4.5"), fill(circle(12f, 12f, 1.5f))) // Frame times (dev)

    // settings
    val Settings = Ic2(line("M10.13 5.46L10.59 3.11L13.41 3.11L13.87 5.46A6.8 6.8 0 0 1 15.30 6.05L17.29 4.72L19.28 6.71L17.95 8.70A6.8 6.8 0 0 1 18.54 10.13L20.89 10.59L20.89 13.41L18.54 13.87A6.8 6.8 0 0 1 17.95 15.30L19.28 17.29L17.29 19.28L15.30 17.95A6.8 6.8 0 0 1 13.87 18.54L13.41 20.89L10.59 20.89L10.13 18.54A6.8 6.8 0 0 1 8.70 17.95L6.71 19.28L4.72 17.29L6.05 15.30A6.8 6.8 0 0 1 5.46 13.87L3.11 13.41L3.11 10.59L5.46 10.13A6.8 6.8 0 0 1 6.05 8.70L4.72 6.71L6.71 4.72L8.70 6.05A6.8 6.8 0 0 1 10.13 5.46zM12 9a3 3 0 1 1 0 6 3 3 0 0 1 0-6z")) // Settings for this surface
    val Appearance = Ic2(line(RING), fill("M12 3a9 9 0 0 1 0 18z")) // Appearance page
    val Customize = Ic2(line("M4 7h8M16 7h4M4 17h4M12 17h8M14 5a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM10 15a2 2 0 1 1 0 4 2 2 0 0 1 0-4z")) // Customize page
    val SongMenu = Ic2(line("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z"), fill("M8 10.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zM12 10.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4zM16 10.8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4z")) // Song menu page
    val Playback = Ic2(line(RING), solid("M10.5 9.2v5.6l4.3-2.8z")) // Playback page
    val Sources = Ic2(line("M9 3v4M15 3v4M6.5 7h11v3.5a5.5 5.5 0 0 1-11 0zM12 16v5")) // Sources and add-ons
    val Storage = Ic2(line("M12 3c4.4 0 8 1.3 8 3s-3.6 3-8 3-8-1.3-8-3 3.6-3 8-3zM4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")) // Storage & backup page
    val Colour = Ic2(line("M12 21a9 9 0 0 1 0-18c5 0 9 3.6 9 8a4 4 0 0 1-4 4h-1.8c-1.3 0-2.2 1.2-1.8 2.4l.3.9c.4 1.4-.5 2.7-1.7 2.7z"), fill(circle(7.5f, 12f, 1.5f) + circle(9.5f, 7.5f, 1.5f) + circle(14.5f, 7.5f, 1.5f))) // A colour choice
    val ScreenCorner = Ic2(line("M4 20v-8a8 8 0 0 1 8-8h8")) // A quarter of the screen's curve
    val Navbar = Ic2(line(rect(3f, 15f, 18f, 5f, 2.5f)), fill(circle(8f, 17.5f, 1.2f) + circle(12f, 17.5f, 1.2f) + circle(16f, 17.5f, 1.2f))) // The navigation bar
    val StatusBar = Ic2(line(PHONE_FRAME), fill(rect(8.5f, 5.5f, 7f, 1.5f, 0.75f))) // The status bar
    val Rotate = Ic2(line("M7 7h6a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM12.5 3a6.5 6.5 0 0 1 6.5 6.5M17 7.5l2 2 2-2")) // Turn with the phone
    val LowPower = Ic2(line(rect(3f, 7f, 16f, 10f, 2f) + "M21 10.5v3"), fill(rect(5.75f, 9.75f, 2.5f, 4.5f, 0.75f))) // Low power

    // standby and the cover
    val Standby = Ic2(line("M5.5 5h13A2.5 2.5 0 0 1 21 7.5v6a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 13.5v-6A2.5 2.5 0 0 1 5.5 5zM8 19.5h8"), fill("M15.65 10.87A3.3 3.3 0 1 1 11.83 7.05a2.93 2.93 0 0 0 3.82 3.82z")) // Standby mode: the phone on its side, resting, a moon on its screen (board variant A)
    val Cover = Ic2(line("M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM4.5 17.5l4.5-4.5 4 4 2.5-2.5 4 4"), fill("M15 7.4a1.6 1.6 0 1 1 0 3.2 1.6 1.6 0 0 1 0-3.2z")) // A picture: the still cover, choose a photo
    val Canvas = Ic2(line(CANVAS_FRAME), fill("M10.5 9.4v5.2l4.2-2.6z")) // Show the looping video
    val Timing = Ic2(line("M12 6.5a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM12 13.5V10M10 3h4M18 6.5l1.3-1.3")) // Lyrics timing offset
    val Romanize = Ic2(line("M3.5 18 7.5 7l4 11M5 14.5h5M14 12.5h6.5M18 10l2.5 2.5-2.5 2.5")) // Show lyrics in Latin letters
    val Translate = Ic2(line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16zM4 12h16M12 4c2.5 2.3 3.6 5 3.6 8s-1.1 5.7-3.6 8c-2.5-2.3-3.6-5-3.6-8s1.1-5.7 3.6-8z")) // Lyrics in English: a globe
    val CanvasApple = Ic2(
        line(CANVAS_FRAME),
        fill("M12 11.24c.42-.35.91-.49 1.33-.42.7.07 1.26.56 1.33 1.4.07.91-.28 1.89-.84 2.52-.35.35-.7.42-1.05.28-.49-.21-1.05-.21-1.54 0-.35.14-.7.07-1.05-.28-.56-.63-.91-1.61-.84-2.52.07-.84.63-1.33 1.33-1.4.42-.07.91.07 1.33.42z"),
        fill("M12.14 10.61c-.07-.7.42-1.33 1.12-1.4.07.7-.42 1.33-1.12 1.4z"),
    ) // Apple Music's Canvas
    val CanvasSpotify = Ic2(line(CANVAS_FRAME), Glyph("M9.2 10.3c1.9-.7 3.8-.6 5.6.3M9.6 12.3c1.6-.5 3.2-.4 4.7.3M10 14.3c1.3-.4 2.6-.3 3.8.3", width = 1.4f)) // Spotify's Canvas (the mark kept as drawn)
}

/** A tinted icon; decorative (the button around it carries the label). */
@Composable
fun Icon2(ic: Ic2, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val vector = remember(ic, size) { ic.vector(size) }
    val filter = remember(tint) { ColorFilter.tint(tint) }
    Image(rememberVectorPainter(vector), contentDescription = null, modifier = modifier.size(size), colorFilter = filter)
}
