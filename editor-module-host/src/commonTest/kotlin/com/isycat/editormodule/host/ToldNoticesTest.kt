package com.isycat.editormodule.host

import com.isycat.compose.ditto.Progress
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.ui.Notice
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

/** What documents tell the person: each its own, shown with it, but for work under way. */
class ToldNoticesTest {
    private suspend fun documents(): HostDocuments {
        val host = MemoryHost()
        val module = LineModule("test.notices", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) { emptyList() }
        val documents = HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host)
        for (name in listOf("one", "two")) {
            val file = FilePath.of("/notes/$name.line")
            host.files.files[file] = "first".encodeToByteArray()
            documents.open(file)
        }
        return documents
    }

    private class Export : Notice {
        var running = true
        override val text = "Export"
        override val progress get() = if (running) Progress(0.5f) else null
    }

    @Test
    fun aDocumentsNoticeShowsWhileItIsInFrontAndIsBackWithIt() = runTest {
        val documents = documents()
        val (one, two) = documents.documents
        val ofOne = Notice("Left out of the first")
        val ofTwo = Notice("Left out of the second")
        documents.show(one)
        documents.tell(ofOne, one)
        assertSame(ofOne, documents.told(null))
        documents.show(two)
        assertNull(documents.told(null), "nothing of the first over the second")
        documents.tell(ofTwo, two)
        assertSame(ofTwo, documents.told(null))
        documents.show(one)
        assertSame(ofOne, documents.told(null), "kept while another told its own")
        val later = Notice("Saved")
        documents.tell(later, one)
        assertSame(later, documents.told(null), "one of each document")
        documents.putAway(later)
        assertNull(documents.told(null))
        documents.show(two)
        assertSame(ofTwo, documents.told(null))
    }

    @Test
    fun itGoesAsItsDocumentCloses() = runTest {
        val documents = documents()
        val (one, two) = documents.documents
        documents.show(two)
        documents.tell(Notice("Left out"), two)
        documents.close(two)
        assertNull(documents.told(null))
        documents.show(one)
        assertNull(documents.told(null))
        val late = Notice("Could not save the second")
        documents.tell(late, two)
        assertSame(late, documents.told(null), "one that closed before it told is still heard")
    }

    @Test
    fun workUnderWayStaysOverTheOtherTabsWithWhatComesOfIt() = runTest {
        val documents = documents()
        val (one, two) = documents.documents
        val export = Export()
        documents.show(one)
        documents.tell(export, one)
        documents.show(two)
        assertSame(export, documents.told(null))
        export.running = false
        assertSame(export, documents.told(null), "what it came to")
        documents.putAway(export)
        assertNull(documents.told(null))
        val closing = Export()
        documents.tell(closing, one)
        documents.close(one)
        assertSame(closing, documents.told(null), "it goes on though its document closed")
    }

    @Test
    fun oneFromNoDocumentShowsWhateverIsInFront() = runTest {
        val documents = documents()
        val (one, two) = documents.documents
        val plain = Notice("An update is there")
        documents.show(one)
        documents.tell(plain)
        documents.show(two)
        assertSame(plain, documents.told(null))
    }

    @Test
    fun besideAnotherEachSideShowsItsOwn() = runTest {
        val documents = documents()
        val (one, two) = documents.documents
        val ofOne: Notice = Notice("Left out of the first")
        documents.split(two)
        documents.show(two)
        documents.tell(ofOne, one as EditorDocument)
        assertSame(ofOne, documents.told(null), "both show")
    }
}
