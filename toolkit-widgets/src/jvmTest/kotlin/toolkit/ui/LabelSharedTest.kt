package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * A one-line [Label]'s words are laid out once for every label that shows the same (EDITOR-5): it is the same picture as
 * Compose's own text element, in every room and direction, and says and measures itself as that does.
 */
@OptIn(ExperimentalTestApi::class)
class LabelSharedTest {
    /** The label as Compose's own text element. */
    @Composable
    private fun Written(text: String, modifier: Modifier, style: TextStyle, color: Color) {
        val signed = signed(text)
        if (signed == null) BasicText(text, modifier, style.copy(color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        else BasicText(signed, modifier, style.copy(color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    private val texts = listOf(
        "Name", "A name far too long for the room it is given here", "Sign \u2192 there", "A sign \u2192 and far too much after it to fit",
        "\u05e9\u05dc\u05d5\u05dd", "\u05e9\u05dc\u05d5\u05dd Mixed 12", "Two\nlines of it", " spaces ", "", "fj\u00c5g",
    )

    private fun picture(across: Int, density: Float, direction: LayoutDirection, drawn: Boolean, content: @Composable (@Composable (String, Modifier, TextStyle, Color) -> Unit) -> Unit): IntArray {
        var out = IntArray(0)
        runComposeUiTest {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(density), LocalLayoutDirection provides direction) {
                    EditorTheme {
                        Column(Modifier.testTag("labels").width(across.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
                            content { text, modifier, style, color -> if (drawn) Label(text, modifier, style, color) else Written(text, modifier, style, color) }
                        }
                    }
                }
            }
            waitForIdle()
            val map = onNodeWithTag("labels").captureToImage().toPixelMap()
            out = IntArray(map.width * map.height) { map[it % map.width, it / map.width].hashCode() }
        }
        return out
    }

    private fun assertSame(across: Int, content: @Composable (@Composable (String, Modifier, TextStyle, Color) -> Unit) -> Unit) =
        assertDrawnAsWritten(across) { drawn, density, direction -> picture(across, density, direction, drawn, content) }

    @Test
    fun inEveryRoomItIsTheSamePicture() = assertSame(300) { label ->
        val body = Theme.type.body
        val white = Color.White
        for (text in texts) Row(Modifier.padding(1.dp)) {
            label(text, Modifier, body, white)
            label(text, Modifier.width(60.dp), body, white)
            label(text, Modifier.widthIn(max = 40.dp), body, white)
            label(text, Modifier.weight(1f), body, white)
            // Shorter than its line, which is cut.
            label(text, Modifier.width(30.dp).height(8.dp), body, white)
        }
    }

    @Test
    fun inEveryStyleItIsTheSamePicture() = assertSame(300) { label ->
        val styles = listOf(
            Theme.type.heading, Theme.type.small, Theme.type.mono, Theme.type.body.copy(textAlign = TextAlign.Center), Theme.type.body.copy(textAlign = TextAlign.End),
            Theme.type.body.copy(textAlign = TextAlign.Right), Theme.type.body.copy(textAlign = TextAlign.Left), Theme.type.body.copy(textAlign = TextAlign.Justify),
            Theme.type.body.copy(fontStyle = FontStyle.Italic), Theme.type.body.copy(textDecoration = TextDecoration.Underline),
        )
        for (style in styles) for (text in listOf(texts[0], texts[1], texts[4])) Row {
            label(text, Modifier.width(110.dp), style, Color(0xFFE05555))
            label(text, Modifier.weight(1f), style, Color(0x80FFFFFF))
        }
    }

    /** Where what holds it asks how wide or tall it would be, or lines it up by its baseline. */
    @Test
    fun itMeasuresAsATextElementDoes() = assertSame(300) { label ->
        for (text in texts) {
            Row(Modifier.width(IntrinsicSize.Max).height(IntrinsicSize.Max)) { label(text, Modifier, Theme.type.body, Color.White); Box(Modifier.width(3.dp)) }
            Column(Modifier.width(IntrinsicSize.Min)) { label(text, Modifier, Theme.type.body, Color.White) }
            Row {
                label(text, Modifier.weight(1f).alignByBaseline(), Theme.type.heading, Color.White)
                label("small", Modifier.alignByBaseline(), Theme.type.small, Color.White)
            }
        }
    }

    @Test
    fun itsWordsAreLaidOutOnceAndSaid() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column {
                    Label("Echo", Modifier.testTag("first"))
                    Label("Echo", Modifier.testTag("second").width(90.dp))
                    SelectionContainer {
                        Column {
                            Label("Echo", Modifier.testTag("selectable"))
                            DisableSelection { Label("Echo", Modifier.testTag("not selectable")) }
                        }
                    }
                    Label("Sign \u2192")
                }
            }
        }
        fun laid(tag: String): TextLayoutResult {
            val found = mutableListOf<TextLayoutResult>()
            onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(found)
            return found.single()
        }
        assertEquals("Echo", laid("first").layoutInput.text.text)
        assertSame(laid("first"), laid("second"))
        // Words a person can select are Compose's own, which selecting works on.
        assertNotSame(laid("first"), laid("selectable"))
        assertSame(laid("first"), laid("not selectable"))
        onNodeWithText("Sign \u2192").assertExists()
    }
}
