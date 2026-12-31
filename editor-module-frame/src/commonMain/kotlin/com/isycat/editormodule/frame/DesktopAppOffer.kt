package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.editormodule.host.EditorProgram
import toolkit.files.Preferences
import toolkit.text.loc
import toolkit.updates.UpdaterConfig

/**
 * The offer, on a program's first visit in a browser, of the same program as a native app for [system], the person's
 * ("Windows"): from the releases it is updated from on a desktop ([EditorProgram.updates]). It stands until it is
 * answered: [yes] and [never] end it for good, [later] puts it off for a week. The answer is kept in [preferences].
 */
internal class DesktopAppOffer(updates: UpdaterConfig, val system: String, private val preferences: Preferences, private val now: () -> Long) {
    /** The page the newest release is downloaded from. */
    val page: String = "${updates.server.site}/${updates.repository}/releases/latest"

    /** Whether the offer stands. */
    var asking: Boolean by mutableStateOf(stands())
        private set

    private fun stands(): Boolean {
        val kept = runCatching { preferences.read(ANSWER) }.getOrNull()?.trim()
        if (kept.isNullOrEmpty()) return true
        // What is no time is an answer for good.
        val until = kept.toLongOrNull() ?: return false
        return now() >= until
    }

    fun yes() = answered("yes")

    fun never() = answered("never")

    fun later() = answered((now() + LATER).toString())

    private fun answered(answer: String) {
        runCatching { preferences.write(ANSWER, answer) }
        asking = false
    }

    private companion object {
        /** "yes", "never", or when to ask again, in ms since 1970. */
        const val ANSWER = "desktop-app.answer"

        /** How long "maybe later" is, ms. */
        const val LATER = 7 * 24 * 60 * 60 * 1000L
    }
}

/** The offer of the program's desktop app, which a page's window shows as its notice; null in a window of that app itself. */
internal val LocalDesktopAppOffer = staticCompositionLocalOf<DesktopAppOffer?> { null }

/** [offer] of [program] (its name) as the notice every other message is, while it stands. */
@Composable
internal fun DesktopAppBar(offer: DesktopAppOffer, program: String) {
    val links = LocalUriHandler.current
    val native = "native".loc
    NoticeBar(
        stressed("We strongly recommend the {native} {program} app for {system}. Get it?".loc("native" to native, "program" to program, "system" to offer.system), native),
        // True of every program on the host: a page runs it on one thread, hands files over as copies and leaves some keys to the browser.
        about = "It uses all your processor cores, saves straight to your files and gets every shortcut.".loc,
        icon = DittoIcons.DesktopWindows,
        actions = listOf(
            NoticeAction("No thx, boomer 💅".loc, ButtonKind.Plain) { offer.never() },
            NoticeAction("maybe later".loc, ButtonKind.Plain) { offer.later() },
            NoticeAction("yes!".loc, ButtonKind.Main) {
                links.openUri(offer.page)
                offer.yes()
            },
        ),
    )
}

/** [text] with [word], where it first stands in it, in bold italics. */
private fun stressed(text: String, word: String): AnnotatedString {
    val at = text.indexOf(word)
    if (at < 0) return AnnotatedString(text)
    return AnnotatedString(text, listOf(AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic), at, at + word.length)))
}
