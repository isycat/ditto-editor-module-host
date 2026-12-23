package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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

/**
 * What kind of feedback [draft] is, one of which the person chooses, and beside it their vibe, which they may leave out:
 * the five faces, the confused one a little apart, and an emoji of their own. [types] is the first type's keyboard focus.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedbackChoices(draft: BugDraft, types: FocusRequester) {
    val colors = Theme.colors
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.height(CHOICE), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val missing = draft.typeAsked > 0 && draft.type == null
            Label(if (missing) "Choose a type first".loc else "Type".loc, color = if (missing) colors.warning else colors.textSecondary)
            Spacer(Modifier.width(4.dp))
            for ((i, type) in FeedbackType.entries.withIndex()) {
                val modifier = if (i == 0) Modifier.focusRequester(types) else Modifier
                Choice(draft.type == type, modifier, wanted = missing, onClick = { draft.type = type }) { tint ->
                    Label(type.label.loc, Modifier.padding(horizontal = 6.dp), style = Theme.type.label, color = tint)
                }
            }
        }
        Row(Modifier.height(CHOICE), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Label("Vibe".loc, color = colors.textSecondary)
            Spacer(Modifier.width(4.dp))
            for (face in Vibe.FACES) VibeChoice(draft, face)
            Spacer(Modifier.width(10.dp))
            VibeChoice(draft, Vibe.CONFUSED)
            if (Emoji.font != null) CustomVibe(draft)
        }
    }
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
            val colors = Theme.colors
            Column(
                Modifier.popupShadow(8.dp).clip(RoundedCornerShape(Metrics.radius)).background(colors.panelRaised)
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(Metrics.radius)).padding(6.dp),
            ) {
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

/** One of several to choose from, outlined while the keyboard is on it, where Space chooses it; [wanted] marks one of those a choice is waited for. */
@Composable
private fun Choice(chosen: Boolean, modifier: Modifier, wanted: Boolean = false, onClick: () -> Unit, content: @Composable (tint: Color) -> Unit) {
    val hover = rememberHover()
    val colors = Theme.colors
    val focused by hover.source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(Metrics.radius)
    Row(
        modifier.height(CHOICE).widthIn(min = CHOICE).clip(shape)
            .background(if (chosen) colors.selection else if (hover.hovered) colors.hover else Color.Transparent)
            .border(1.dp, if (focused) colors.focus else if (chosen) colors.accent else if (wanted) colors.warning else Color.Transparent, shape)
            .hoverable(hover.source).clickable(hover.source, indication = null, onClick = onClick).pointerHoverIcon(PointerIcon.Hand)
            .semantics {
                role = Role.RadioButton
                selected = chosen
            }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) { content(if (chosen) colors.accent else if (hover.hovered) colors.text else colors.textSecondary) }
}

/** [emoji] in the system's own colours; its choice says what it is. */
@Composable
private fun EmojiText(emoji: String) {
    BasicText(emoji, Modifier.clearAndSetSemantics { }, style = TextStyle(fontSize = 16.sp, fontFamily = Emoji.font), maxLines = 1, softWrap = false)
}

private val CHOICE = 28.dp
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
