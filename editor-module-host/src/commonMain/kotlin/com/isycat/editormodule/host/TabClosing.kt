package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentModel
import com.isycat.editormodule.extension.DocumentSaving
import com.isycat.editormodule.extension.saveToItsFile
import com.isycat.editormodule.extension.SaveOutcome
import toolkit.text.loc

/**
 * Closing one of a program's tabs: one with work unsaved asks first, Save, Don't Save or Cancel, as closing the window
 * does (docs/ux-standards.md W9), in whichever window it shows. What saving and Don't Save mean is the document's own
 * ([DocumentSaving]): this only asks, waits for the save to end, in [scope], and has [close] close the tab once the
 * document says it is saved, or once it has let its work go. A document saves to its own file ([saveToItsFile], its
 * snapshot written through [files]). A save that did not end saved leaves the tab open, said in [log].
 */
class TabClosing(
    private val scope: CoroutineScope,
    private val log: Log,
    private val files: toolkit.files.FileStore = toolkit.files.systemFiles,
    private val close: (DocumentSaving) -> Unit,
) {
    /** The tab asking now, which the save prompt over its window names; null while none is. */
    var asking: DocumentSaving? by mutableStateOf(null)
        private set

    /** The tab saving now, as asked, until its save ends; it closes then if it saved. */
    var saving: DocumentSaving? by mutableStateOf(null)
        private set

    /** Closes [tab] at once where it has nothing unsaved; else asks first. A tab saving now waits for its save. */
    fun request(tab: DocumentSaving) {
        if (tab == saving) return
        if (tab.dirty) asking = tab else close(tab)
    }

    /** Save: the document saves as it says saving goes, and its tab closes once it says it is saved. */
    fun save() {
        val tab = asking ?: return
        asking = null
        saving = tab
        scope.launch {
            val outcome = try {
                (tab as? DocumentModel)?.saveToItsFile(files) ?: tab.saveAndWait()
            } catch (stopped: kotlinx.coroutines.CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                SaveOutcome.NotSaved(failure.message ?: failure::class.simpleName ?: "its save failed".loc)
            } finally {
                saving = null
            }
            when (outcome) {
                SaveOutcome.Saved -> close(tab)
                is SaveOutcome.NotSaved -> log.error("${tab.title} stays open: ${outcome.why}")
            }
        }
    }

    /** Don't Save: the document lets its work go as it says, and its tab closes. */
    fun discard() {
        val tab = asking ?: return
        asking = null
        tab.discard()
        close(tab)
    }

    /** Cancel: it stays open, its work as it was. */
    fun cancel() {
        asking = null
    }
}
