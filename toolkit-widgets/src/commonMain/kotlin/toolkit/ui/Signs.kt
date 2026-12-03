package toolkit.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

/** The signs Toolkit Symbols carries, as tools/symbol-font.py cuts it: each drawn from it wherever the interface writes it. */
internal const val SIGNS = "←↑→↓↵⇥⇧⇪⌘⌥⌃⌫⌦⏎−▸▾▴◂▲▼◀▶●○✓✕"

/**
 * [text] with its signs drawn from Toolkit Symbols ([symbolFamily]) ahead of the text's own font, so a sign looks the
 * same whatever font the text is in and whatever fonts the system has; null where it writes none, to be drawn as it is.
 */
internal fun signed(text: String): AnnotatedString? {
    if (symbolFamily == null || text.none { it in SIGNS }) return null
    return buildAnnotatedString { append(text); markSigns(text) }
}

/** The signs in [text], appended at [from], drawn from Toolkit Symbols ([signed]). */
internal fun AnnotatedString.Builder.markSigns(text: String, from: Int = 0) {
    val family = symbolFamily ?: return
    var at = 0
    while (at < text.length) {
        if (text[at] !in SIGNS) { at++; continue }
        val start = at
        while (at < text.length && text[at] in SIGNS) at++
        addStyle(SpanStyle(fontFamily = family), from + start, from + at)
    }
}
