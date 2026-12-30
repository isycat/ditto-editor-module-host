package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import com.isycat.compose.ditto.LocalQuestions
import com.isycat.compose.ditto.Questions
import com.isycat.editormodule.extension.LocalDocumentShown

/**
 * The questions over each document of a window, and each panel that stands in a document's place ([Questions]): one that
 * waits in a document out of sight keeps none back in another, and holds back no notice but that document's.
 */
internal class ViewQuestions {
    private val all = HashMap<Any, Questions>()

    fun of(view: Any): Questions = all.getOrPut(view) { Questions() }

    /** Whether a question stands over [view], whose window's notice then waits. */
    fun stands(view: Any?): Boolean = view != null && of(view).stands

    /** Forgets those of all but the [open]. */
    fun keepOnly(open: (Any) -> Boolean) {
        all.keys.retainAll { open(it) || all.getValue(it).stands }
    }
}

/** Those of the window this is in; null outside a window's screen. */
internal val LocalViewQuestions = staticCompositionLocalOf<ViewQuestions?> { null }

/** [content] of [view], a document or a panel in a document's place, over which its own questions stand. */
@Composable
internal fun AsksOver(view: Any, shown: Boolean = LocalDocumentShown.current, content: @Composable () -> Unit) {
    val questions = LocalViewQuestions.current?.of(view) ?: return content()
    SideEffect { questions.inSight = shown }
    CompositionLocalProvider(LocalQuestions provides questions, content = content)
}
