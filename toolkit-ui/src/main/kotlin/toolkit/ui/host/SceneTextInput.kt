@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.substring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.awt.Rectangle
import java.awt.event.InputMethodEvent
import java.awt.font.TextHitInfo
import java.awt.im.InputMethodRequests
import java.text.AttributedCharacterIterator
import java.text.AttributedString
import java.text.CharacterIterator
import kotlin.math.max
import kotlin.math.min

/**
 * The system's input methods composing text for the text field taking it, on a window's one [canvas], as Compose's
 * own windows do: while a field holds a request, the input method composes into it, shows its candidates under the
 * field's caret, and asks it for its text; with none, input methods are off.
 */
internal class SceneTextInput(private val canvas: java.awt.Canvas) {
    private var session: Session? = null

    /** The requests the canvas answers its input method with: the session's, while there is one. */
    val requests: InputMethodRequests? get() = session

    /** Holds [request] for its field until the interface ends it by cancelling this. */
    suspend fun start(request: PlatformTextInputMethodRequest): Nothing = coroutineScope {
        val started = Session(request)
        session = started
        enable(true)
        follow(started)
        try {
            awaitCancellation()
        } finally {
            if (session === started) session = null
            enable(false)
        }
    }

    /** Ends what the input method composes where the field's own selection moves off it, or the field commits it. */
    private fun CoroutineScope.follow(session: Session) {
        val request = session.request
        launch {
            snapshotFlow { request.state.selection }.collect { selection ->
                val composition = request.state.composition ?: return@collect
                if (!selection.collapsed || selection.end != composition.end) request.editText { finishComposingText() }
            }
        }
        launch {
            snapshotFlow { request.state.composition }.collect { composition ->
                if (session.composing.isNotEmpty() && composition == null) {
                    // The event ending the input method's composition repeats what the field already committed.
                    session.ignoreNext = true
                    canvas.inputContext?.endComposition()
                }
            }
        }
    }

    /** Input methods compose for the canvas only while a field takes text; the focus is taken again for them to see it. */
    private fun enable(on: Boolean) {
        canvas.enableInputMethods(on)
        canvas.inputContext?.endComposition()
    }

    fun textChanged(event: InputMethodEvent) {
        if (event.isConsumed) return
        val held = session ?: return
        held.textChanged(event)
        event.consume()
    }

    private inner class Session(val request: PlatformTextInputMethodRequest) : InputMethodRequests {
        private val state get() = request.state
        private val selection get() = state.selection
        private val composition get() = state.composition

        /** What the input method last said it was composing. */
        var composing = ""
            private set
        var ignoreNext = false

        override fun getTextLocation(offset: TextHitInfo?): Rectangle? {
            val at = request.focusedRectInRoot() ?: return null
            val scale = canvas.graphicsConfiguration.defaultTransform.scaleX
            val origin = canvas.locationOnScreen
            val x = at.topCenter.x
            return Rectangle(origin.x + (x / scale).toInt(), origin.y + (at.top / scale).toInt(), 0, (at.height / scale).toInt())
        }

        override fun getLocationOffset(x: Int, y: Int): TextHitInfo? = if (composition != null) TextHitInfo.leading(0) else null

        override fun getInsertPositionOffset(): Int {
            val start = composition?.start ?: 0
            val end = composition?.end ?: 0
            val caret = selection.start
            return when {
                caret < start -> caret
                caret < end -> start
                else -> caret - (end - start)
            }
        }

        override fun getCommittedText(beginIndex: Int, endIndex: Int, attributes: Array<out AttributedCharacterIterator.Attribute>?): AttributedCharacterIterator {
            val range = TextRange(beginIndex.coerceAtMost(state.length), endIndex.coerceAtMost(state.length))
            val composed = composition ?: return AttributedString(state.substring(range)).iterator
            val around = TextRange(min(range.min, composed.min).coerceAtMost(state.length), max(range.max, composed.max).coerceAtMost(state.length))
            return AttributedString(state.substring(around)).iterator
        }

        override fun getCommittedTextLength(): Int = state.length - (composition?.length ?: 0)
        override fun cancelLatestCommittedText(attributes: Array<out AttributedCharacterIterator.Attribute>?): AttributedCharacterIterator? = null
        override fun getSelectedText(attributes: Array<out AttributedCharacterIterator.Attribute>?): AttributedCharacterIterator =
            AttributedString(state.substring(selection)).iterator

        fun textChanged(event: InputMethodEvent) {
            val all = event.text.string()
            val committed = all.substring(0, event.committedCharacterCount.coerceAtMost(all.length))
            val composingNow = all.substring(committed.length)
            composing = composingNow
            if (ignoreNext) {
                ignoreNext = false
                return
            }
            // Turned on for a field, it says that it composes nothing. Put in the text, that would delete what is selected there.
            if (all.isEmpty() && composition == null) return
            request.editText {
                commitText(committed, 1)
                if (composingNow.isNotEmpty()) setComposingText(composingNow, 1)
            }
        }
    }

    private companion object {
        fun AttributedCharacterIterator?.string(): String = buildString {
            val text = this@string ?: return@buildString
            var c = text.first()
            while (c != CharacterIterator.DONE) {
                append(c)
                c = text.next()
            }
        }
    }
}
