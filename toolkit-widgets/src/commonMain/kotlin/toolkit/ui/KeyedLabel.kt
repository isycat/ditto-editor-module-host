package toolkit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Keycaps

/**
 * A sentence with keys in it, "Ctrl+K pressed: waiting for the second key": each of [keys] that [text] has is drawn as its
 * keycaps, as keys are everywhere, and the words round it as a [Label]. It breaks between words, and is read out whole.
 */
@Composable
fun KeyedLabel(text: String, keys: List<String>, modifier: Modifier = Modifier, style: TextStyle = Theme.type.body, color: Color = Theme.colors.text) {
    val parts = remember(text, keys) { keyedParts(text, keys) }
    FlowRow(
        modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        Arrangement.spacedBy(4.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically,
    ) {
        for (part in parts) when {
            part.keys == null -> Label(part.text, style = style, color = color)
            else -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                Keycaps(keyCaps(part.keys))
                if (part.text.isNotEmpty()) Label(part.text, style = style, color = color)
            }
        }
    }
}

/** A word of a [KeyedLabel], or [keys] in it and the marks that stand right behind them, such as a comma, as [text]. */
internal data class KeyedPart(val text: String, val keys: String? = null)

/** [text] in its words, and those of [keys] it has, in the order they stand; a key is only found as a word of its own. */
internal fun keyedParts(text: String, keys: List<String>): List<KeyedPart> = buildList {
    fun words(of: String) = of.split(' ').filter { it.isNotEmpty() }.forEach { add(KeyedPart(it)) }
    fun isWord(at: Int, key: String) = !(at > 0 && text[at - 1].isAscii()) && !(at + key.length < text.length && text[at + key.length].isAscii())
    var from = 0
    while (from < text.length) {
        val (at, key) = keys.filter { it.isNotEmpty() }.flatMap { key ->
            generateSequence(text.indexOf(key, from)) { text.indexOf(key, it + 1) }.takeWhile { it >= 0 }.filter { isWord(it, key) }.take(1).map { it to key }.toList()
        }.minWithOrNull(compareBy({ it.first }, { -it.second.length })) ?: break
        words(text.substring(from, at))
        var end = at + key.length
        while (end < text.length && text[end] != ' ' && !text[end].isLetterOrDigit()) end++
        add(KeyedPart(text.substring(at + key.length, end), key))
        from = end
    }
    words(text.substring(from))
}

/** A letter or digit of a script that puts spaces between its words, so that a key beside one is part of a longer word. */
private fun Char.isAscii() = this < '\u0250' && isLetterOrDigit()
