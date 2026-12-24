package toolkit.ui

import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Popover
import com.isycat.compose.ditto.pressable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import toolkit.bugs.FeedbackType
import toolkit.bugs.Vibe
import toolkit.text.loc

/** What the card asks for under each type, and before one is chosen. */
internal fun asking(type: FeedbackType?): String = when (type) {
    FeedbackType.BUG -> "What went wrong, and what did you expect?"
    FeedbackType.FEATURE -> "What would you like to be able to do?"
    FeedbackType.QUESTION -> "What would you like to know?"
    FeedbackType.GENERAL, null -> "What would you like to tell us?"
}

/** How the person feels about it, which they may leave out: the five faces, the confused one a little apart, and an emoji of their own. */
@Composable
internal fun VibeChoices(draft: BugDraft) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
    for (face in Vibe.FACES) VibeChoice(draft, face)
    Spacer(Modifier.width(10.dp))
    VibeChoice(draft, Vibe.CONFUSED)
    if (Emoji.font != null) CustomVibe(draft)
}

/** One vibe, as its emoji, or as its name where the system has no font of emoji; a second press takes it back. */
@Composable
private fun VibeChoice(draft: BugDraft, vibe: Vibe) {
    val chosen = draft.vibe == vibe
    Tip(vibe.label.loc) {
        Choice(chosen, Modifier.semantics { contentDescription = vibe.label.loc }, onClick = { draft.vibe = if (chosen) null else vibe }) { tint ->
            if (Emoji.font != null) EmojiText(vibe.emoji) else Label(vibe.label.loc, style = Theme.type.small, color = tint)
        }
    }
}

/** The person's own emoji: chosen from a list that opens under it, it shows here in the plus's place. */
@Composable
private fun CustomVibe(draft: BugDraft) {
    var open by remember { mutableStateOf(false) }
    val own = draft.vibe?.takeIf { it != Vibe.CONFUSED && it !in Vibe.FACES }
    Tip(if (open) null else "Another emoji".loc) {
        Choice(own != null, Modifier.semantics { contentDescription = "Another emoji".loc }, onClick = { if (own != null) draft.vibe = null else open = true }) { tint ->
            if (own != null) EmojiText(own.emoji) else Icon(Icons.Plus, tint = tint, size = 14.dp)
            Icon(Icons.ChevronDown, tint = tint, size = 12.dp)
        }
        val keys = { event: KeyEvent ->
            // Closes the list alone, not the card under it.
            (event.key == Key.Escape).also { if (it && event.type == KeyEventType.KeyDown) open = false }
        }
        if (open) EditorPopup(onDismissRequest = { open = false }, below = true, focusable = true, onPreviewKeyEvent = keys) {
            Popover {
                Column {
                for (row in Emoji.OFFERED.chunked(EMOJI_IN_A_ROW)) Row {
                    for (emoji in row) Choice(false, Modifier.semantics { contentDescription = emoji }, onClick = {
                        draft.vibe = Vibe.custom(emoji)
                        open = false
                    }) { EmojiText(emoji) }
                }
                }
            }
        }
    }
}

/** One of several to choose from, by a press or, with the keyboard on it, by Space. */
@Composable
private fun Choice(chosen: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable (tint: Color) -> Unit) {
    val colors = Ditto.colors
    Row(
        modifier.height(CHOICE).widthIn(min = CHOICE)
            .pressable(if (chosen) CircleShape else RoundedCornerShape(8.dp), role = Role.RadioButton, ground = if (chosen) colors.secondaryContainer else Color.Transparent, onClick = onClick)
            .semantics { selected = chosen }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) { content(if (chosen) colors.onSecondaryContainer else colors.onSurfaceVariant) }
}

/** [emoji] in the system's own colours; its choice says what it is. */
@Composable
private fun EmojiText(emoji: String) {
    BasicText(emoji, Modifier.clearAndSetSemantics { }, style = TextStyle(fontSize = 17.sp, fontFamily = Emoji.font), maxLines = 1, softWrap = false)
}

private val CHOICE = 32.dp
private const val EMOJI_IN_A_ROW = 10

/** Emoji as the system draws them. */
internal object Emoji {
    /**
     * The system's font of coloured emoji, null where it has none (a Linux without one). It is named to the text rather
     * than left to be found: a font of plain letters may hold some of the faces too, in one colour.
     */
    val font: FontFamily? by lazy { typeface?.let { FontFamily(Typeface(it)) } }

    /** [font] as Skia has it. */
    internal val typeface: org.jetbrains.skia.Typeface? by lazy {
        listOf("Segoe UI Emoji", "Apple Color Emoji", "Noto Color Emoji", "Twemoji", "Twitter Color Emoji", "JoyPixels").firstNotNullOfOrNull { name ->
            FontMgr.default.matchFamilyStyle(name, FontStyle.NORMAL)?.takeIf { it.familyName == name && it.getUTF32Glyph(FACE) != 0.toShort() }
        }
    }

    /** The slightly smiling face, which every such font has. */
    private const val FACE = 0x1F642

    /** Those offered as a person's own, all of them old enough for every system's font. */
    val OFFERED: List<String> = (
        "😀 😂 🤣 😊 😍 🥰 😘 😎 🤩 🥳 " +
            "😉 😇 🙃 😋 🤗 🤓 😏 😴 😮 😬 " +
            "😢 😭 😤 😡 🤬 😱 😨 😳 🥺 😩 " +
            "🙄 😑 😶 🤨 😵 🤯 🥴 🤢 🤕 🤡 " +
            "👍 👎 👏 🙌 🙏 👌 💪 🤝 🤷 🤦 " +
            "❤️ 💔 🔥 ✨ 🎉 🚀 ⭐ 💡 💯 ✅ " +
            "❌ ❓ ❗ ⚠️ 🐛 🐌 🐢 💀 💩 👻 " +
            "🤖 👀 🧠 🎨 🎮 🛠️ ⏳ ☕ 🍕 🌈"
        ).split(' ')
}
