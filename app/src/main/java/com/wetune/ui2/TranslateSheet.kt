package com.wetune.ui2

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import com.wetune.Gemini
import com.wetune.GeminiKey
import com.wetune.Lyrics
import com.wetune.Settings
import com.wetune.Translate
import com.wetune.ui2.kit.*

/** Translate's setup: the user's Gemini key and what is sent where. [lines]: the lyrics on the screen, translated as soon as it's on. */
@Composable
internal fun SheetScope.TranslateSheet(lines: List<Lyrics.Line> = emptyList()) {
    val c = T2.c
    val toasts = LocalToasts.current
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var key by remember { mutableStateOf("") } // not saveable: Android would write it to disk
    val had = GeminiKey.saved
    Column(Modifier.imePadding().verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(horizontal = SheetDims.INSET)) {
            SheetHeading("Translate lyrics to English", Icons2.Translate)
            Spacer(Modifier.height(Space2.s))
            BasicText("WeTune asks Google’s Gemini with your own free key. Each song is translated once and then kept on this phone.", style = Type2.secondary.copy(color = subInk()))
            val refused = when (Translate.last.takeIf { had }) {
                Gemini.Problem.Key -> "Google didn’t accept the key you saved. A new key can take a minute to work."
                Gemini.Problem.Access -> "Google won’t let the key you saved translate. Google AI Studio shows why, or paste another."
                else -> null
            }
            if (refused != null) BasicText(refused, Modifier.padding(top = Space2.s), style = Type2.secondary.copy(color = c.text))
            Spacer(Modifier.height(Space2.gutter))
            Box(contentAlignment = Alignment.CenterEnd) {
                Field2(key, { key = it.trim() }, if (had) "Paste another key" else "Paste your Gemini key", password = true)
                if (key.isEmpty()) TextButton2("Paste", Modifier.padding(end = Space2.s)) { key = clip.getText()?.text?.trim().orEmpty() }
            }
            if (key.isNotEmpty() && !GeminiKey.valid(key)) BasicText("That doesn’t look like a Gemini key.", Modifier.padding(start = Space2.gutter, top = Space2.xs), style = Type2.secondary.copy(color = c.text2))
            Row(Modifier.fillMaxWidth().padding(top = Space2.m), horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
                PillButton(null, "Get a free key", Modifier.weight(1f)) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Gemini.KEY_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { toasts.show("No browser to open Google’s page") }
                }
                PrimaryPill(if (had && key.isNotEmpty()) "Save key" else "Turn on", Modifier.weight(1f), enabled = if (key.isEmpty()) had else GeminiKey.valid(key)) {
                    if (key.isNotEmpty() && !GeminiKey.save(key)) toasts.show("This phone couldn’t store the key")
                    else {
                        Translate.keyChanged()
                        Settings.lyricsTranslate = true
                        Translate.start(lines, tapped = true)
                        close()
                    }
                }
            }
        }
        SheetGroup {
            Column(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
                BasicText("What leaves this phone", style = Type2.row.copy(color = c.text))
                BasicText(
                    "The words of the song and your key go to Google, nothing else from WeTune. On a free key, Google may keep the words, and people may read them, to improve its products.",
                    style = Type2.secondary.copy(color = subInk()),
                )
            }
        }
        if (had) SheetGroup(destructive = true) {
            MenuRow2(Icons2.Trash, "Remove key", "Turns Translate off. Songs already translated stay.", destructive = true) {
                GeminiKey.remove(); Settings.lyricsTranslate = false; Translate.keyChanged()
                toasts.show("Gemini key removed")
                close()
            }
        }
    }
}

/** The sheet's main button: [PillButton] in Play's fill. */
@Composable
private fun PrimaryPill(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    Box(
        modifier.height(Space2.touch).graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }
            .background(primaryFill(down), Shape2.capsule).tap(source, label, enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BasicText(label, style = PlayLabel.copy(color = T2.c.bg), maxLines = 1) }
}
