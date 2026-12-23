package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.isycat.editormodule.host.HostDocuments

/**
 * The documents whose file in front a bug report names ([toolkit.bugs.BugSource.project]). The source of a program's
 * reports lasts as long as the program, and asks here rather than holding the documents it was first made with: a program
 * opens one project after another, and each leaves memory with its windows.
 */
internal object ReportedDocuments {
    /** Those of each window showing, the last to show last; a list that never changes, as a report may come of any thread. */
    @Volatile
    private var showing: List<HostDocuments> = emptyList()

    val shown: HostDocuments? get() = showing.lastOrNull()

    /** On the interface's thread, as [left]. */
    fun shows(documents: HostDocuments) {
        showing = showing + documents
    }

    fun left(documents: HostDocuments) {
        showing = showing - documents
    }
}

/** Has bug reports name [documents]' file in front while their windows are [visible]. */
@Composable
internal fun ReportsTellOf(documents: HostDocuments, visible: Boolean) = DisposableEffect(documents, visible) {
    if (visible) ReportedDocuments.shows(documents)
    onDispose { if (visible) ReportedDocuments.left(documents) }
}
