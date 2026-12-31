package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.TextSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.ui.model.UndoStack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Work kept against a crash, over any platform's files: a run that ended leaves it, the next run takes it once. */
class HostRecoveryTest {
    private val directory = FilePath.of("/recovery")

    @Test
    fun workARunThatEndedLeftIsTakenByOneRunAlone() = runTest {
        val files = MemoryFiles()
        val crashed = HostRecovery(directory, files, Runs.ended("crashed"))
        val copy = FilePath.of("/recovery/crashed/1.note")
        files.write(copy, "note: kept".encodeToByteArray())
        crashed.noted(copy, FilePath.of("/notes/kept.note"), "kept.note", "test.note")

        val next = HostRecovery(directory, files, Runs.ended("next"))
        val left = next.left()
        assertEquals(listOf("kept.note"), left.map { it.title })
        assertEquals(FilePath.of("/notes/kept.note"), left.single().file)
        val taken = next.claim(left)
        assertEquals(FilePath.of("/recovery/next/claimed-crashed/1.note"), taken.single().copy)
        assertEquals("note: kept", files.read(taken.single().copy).decodeToString())
        val another = HostRecovery(directory, files, Runs.ended("another"))
        assertTrue(another.claim(left).isEmpty(), "work one run took is not another's")
        next.release(taken)
        next.close()
        assertTrue(files.files.isEmpty(), "nothing left once it is opened again and the run quits")
    }

    /**
     * The system gives a killed run's process id to the next one, at times at once: its work is offered all the same, and
     * neither written over nor deleted with the new run's own (EDITOR-188). So is that of older hosts, whose runs' names
     * are the id alone. In a browser no run has an id.
     */
    @Test
    fun workOfAKilledRunWithThisProcessesIdIsOffered() = runTest {
        val id = processOfRun(systemRuns.own) ?: return@runTest
        val files = MemoryFiles()
        val earlier = processRunName(id)
        val started = checkNotNull(systemRuns.started)
        for ((run, says) in listOf("$id" to null, earlier to started)) {
            files.write(directory.resolve(run).resolve("1.note"), "of $run".encodeToByteArray())
            if (says != null) files.write(directory.resolve(run).resolve("started"), says.encodeToByteArray())
        }
        val next = HostRecovery(directory, files, systemRuns)
        val document = GuardedDocument(FilePath.of("/notes/new.note"), "new")
        val copy = next.copyOf(document, "note")
        files.write(copy, "new".encodeToByteArray())
        next.noted(copy, document.file, document.title)

        val left = next.left()
        assertEquals(setOf("of $id", "of $earlier"), left.map { files.read(it.copy).decodeToString() }.toSet())
        next.close()
        assertEquals(2, next.left().size, "quitting takes this run's own work alone")
        val taken = next.claim(left)
        assertEquals(setOf("of $id", "of $earlier"), taken.map { files.read(it.copy).decodeToString() }.toSet())
        next.release(taken)
        next.close()
        assertTrue(files.files.isEmpty(), "nothing left once it is opened again and the run quits")
    }

    @Test
    fun workOfARunThatStillRunsIsNotOffered() = runTest {
        val files = MemoryFiles()
        val running = HostRecovery(directory, files, systemRuns)
        val copy = running.own.resolve("1.note")
        files.write(copy, "note: open there".encodeToByteArray())
        running.noted(copy, null, "open there")
        val second = object : Runs by systemRuns {
            override val own = "second"
        }
        assertTrue(HostRecovery(directory, files, second).left().isEmpty())
    }

    /** Started again by a run that is still ending, a program takes that run's work and no other's. */
    @Test
    fun workOfOneRunIsTakenWhileItsProcessStillEnds() = runTest {
        val files = MemoryFiles()
        val all = object : Runs {
            override val own = "next"
            override val started: String? = null
            override suspend fun running(name: String, started: String?) = true
        }
        for (run in listOf("ending", "beside")) files.write(directory.resolve(run).resolve("1.note"), "of $run".encodeToByteArray())
        val next = HostRecovery(directory, files, all)
        assertTrue(next.left().isEmpty())
        val taken = next.claim(next.leftBy("ending"))
        assertEquals(listOf("of ending"), taken.map { files.read(it.copy).decodeToString() })
        assertTrue(next.leftBy("ending").isEmpty(), "taken once")
        assertTrue(next.leftBy("next").isEmpty(), "its own is not left")
        next.release(taken)
        assertEquals(listOf("of beside"), next.leftBy("beside").map { files.read(it.copy).decodeToString() })
    }

    /** The person asked for it: "Open it" may not end in nothing opened and nothing said. */
    @Test
    fun workThatDoesNotMoveOpensFromWhereItLies() = runTest {
        val files = MemoryFiles()
        val copy = FilePath.of("/recovery/crashed/1.note")
        files.write(copy, "note: kept".encodeToByteArray())
        val fixed = object : FileStore by files {
            override suspend fun move(from: FilePath, to: FilePath) = throw FileProblem("$from does not move")
        }
        val next = HostRecovery(directory, fixed, Runs.ended("next"))
        val taken = next.claim(next.left())
        assertEquals(listOf(copy), taken.map { it.copy })
        next.release(taken)
        assertTrue(files.files.isEmpty(), "gone once it is opened again")
    }

    /** A crash as a run's start was written leaves it half written beside the work: it is not work (EDITOR-29). */
    @Test
    fun aHalfWrittenStartIsNotOffered() = runTest {
        val files = MemoryFiles()
        files.write(FilePath.of("/recovery/crashed/1.note"), "note: kept".encodeToByteArray())
        files.write(FilePath.of("/recovery/crashed/started.saving"), "12".encodeToByteArray())
        val next = HostRecovery(directory, files, Runs.ended("next"))
        val left = next.left()
        assertEquals(listOf("1.note"), left.map { it.title })
        next.release(next.claim(left))
        next.close()
        assertTrue(files.files.isEmpty(), "it goes with the work")
    }

    @Test
    fun aNoteThatIsNotTextLeavesTheWorkOfferedByItsCopysName() = runTest {
        val files = MemoryFiles()
        val copy = FilePath.of("/recovery/crashed/3.note")
        files.write(copy, "note: a broken note".encodeToByteArray())
        files.write(FilePath.of("/recovery/crashed/3.note.from"), byteArrayOf(-1, -2, -3, 10, -4))
        assertEquals(listOf("3.note"), HostRecovery(directory, files, Runs.ended("next")).left().map { it.title })
    }

    @Test
    fun canAutoSaveFalseSkipsRecoverySnapshotAndTogglingBackToTrueResumesIt() {
        val host = MemoryHost()
        val log = Log()
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions(), log, NoDialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = host, recovery = recovery,
        )
        val doc = GuardedDocument(FilePath.of("/notes/sculpt.note"), "v1").apply { canAutoSave = false }
        documents.show(doc)

        documents.keepUnsaved()
        assertEquals(0, doc.snapshotsTaken, "snapshot is never even taken when canAutoSave is false")
        assertTrue(host.files.files.isEmpty(), "no recovery files written while canAutoSave is false")
        assertNull(documents.problem)
        assertTrue(log.entries.isEmpty(), "no warning or error logged when canAutoSave is false")

        doc.canAutoSave = true
        documents.keepUnsaved()
        assertEquals(1, doc.snapshotsTaken)
        val copy = host.files.files.keys.single { it.startsWith(recovery.own) && it.name.endsWith(".note") }
        assertEquals("v1", host.files.files.getValue(copy).decodeToString())
        assertTrue(copy.sibling(copy.name + ".from") in host.files.files)

        // Turning canAutoSave back off during a transient edit leaves the prior valid recovery copy untouched.
        doc.text = "mid-stroke"
        doc.canAutoSave = false
        documents.keepUnsaved()
        assertEquals(1, doc.snapshotsTaken)
        assertEquals("v1", host.files.files.getValue(copy).decodeToString())
    }

    /** A program its system ends keeps what is unsaved without asking, and says first what it could not keep (EDITOR-61). */
    @Test
    fun theSystemsEndKeepsUnsavedWorkAndNamesWhatItWouldLose() = runTest {
        val host = MemoryHost()
        val settings = HostSettings(null, Command.STANDARD, EditorProgram.SCOPES)
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
            settings = settings, platform = host, recovery = recovery,
        )
        val kept = GuardedDocument(FilePath.of("/notes/kept.note"), "kept")
        val busy = GuardedDocument(FilePath.of("/notes/busy.note"), "busy").apply { canAutoSave = false }
        documents.show(kept)
        documents.show(busy)

        assertEquals(listOf<EditorDocument>(busy), documents.lostAtSystemEnd())
        assertTrue(documents.keepForSystemEnd())
        assertNull(documents.asking, "nobody is asked")
        assertEquals(listOf("kept.note"), HostRecovery(directory, host.files, Runs.ended("next")).left().map { it.title }, "offered at the next start")

        settings.keepUnsavedWork = false
        assertEquals(listOf<EditorDocument>(kept, busy), documents.lostAtSystemEnd(), "nothing is kept where the person turned that off")
    }

    /** Ended by a failure, the documents' scope with it, unsaved work is still kept, over the copies there are (EDITOR-85). */
    @Test
    fun aFailureKeepsUnsavedWorkOverItsCopies() = runTest {
        val host = MemoryHost()
        val job = kotlinx.coroutines.Job()
        val documents = HostDocuments(
            "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined + job),
            platform = host, recovery = HostRecovery(directory, host.files, Runs.ended("run")),
        )
        val broken = object : GuardedDocument(FilePath.of("/notes/broken.note"), "broken") {
            var fails = false
            override fun crashCopy() = if (fails) error("it is what failed") else super.crashCopy()
        }
        val sound = GuardedDocument(FilePath.of("/notes/sound.note"), "sound")
        documents.show(broken)
        documents.show(sound)
        documents.keepUnsaved()
        broken.fails = true
        sound.text = "sound, edited"
        job.completeExceptionally(IllegalStateException("the interface failed"))

        assertEquals(false, documents.keepAfterFailure(), "one was not kept")
        val left = HostRecovery(directory, host.files, Runs.ended("next")).left()
        assertEquals(
            mapOf("broken.note" to "broken", "sound.note" to "sound, edited"),
            left.associate { it.title to host.files.files.getValue(it.copy).decodeToString() },
        )
        assertEquals(2, left.size, "each offered once")
    }

    @Test
    fun disablingKeepUnsavedWorkSuppressesSnapshotsAndCleansUpActiveSessionFiles() {
        val host = MemoryHost()
        val settings = HostSettings(null, Command.STANDARD, EditorProgram.SCOPES)
        settings.keepUnsavedWork = false
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
            settings = settings, platform = host, recovery = recovery,
        )
        val doc = GuardedDocument(FilePath.of("/notes/draft.note"), "draft-1")
        documents.show(doc)

        documents.keepUnsaved()
        assertEquals(0, doc.snapshotsTaken)
        assertTrue(host.files.files.isEmpty(), "writes nothing when disabled in settings")

        settings.keepUnsavedWork = true
        documents.keepUnsaved()
        assertEquals(1, doc.snapshotsTaken)
        assertTrue(host.files.files.keys.any { it.startsWith(recovery.own) }, "writes recovery files once re-enabled")

        // Turning recovery off mid-session cleans up this run's active recovery files immediately.
        settings.keepUnsavedWork = false
        assertTrue(host.files.files.keys.none { it.startsWith(recovery.own) }, "active session recovery files are cleaned up on disable")

        doc.text = "draft-2"
        documents.keepUnsaved()
        assertEquals(1, doc.snapshotsTaken)
        assertTrue(host.files.files.keys.none { it.startsWith(recovery.own) })

        // Turning recovery back on resumes writing snapshots cleanly.
        settings.keepUnsavedWork = true
        documents.keepUnsaved()
        assertEquals(2, doc.snapshotsTaken)
        val copy = host.files.files.keys.single { it.startsWith(recovery.own) && it.name.endsWith(".note") }
        assertEquals("draft-2", host.files.files.getValue(copy).decodeToString())
    }

    /** A program that opens one project after another ends each one's scope without quitting (EDITOR-47). */
    @Test
    fun documentsWhoseScopeEndedHearNothingAndAreHeldNoMore() {
        val host = MemoryHost()
        val settings = HostSettings(null, Command.STANDARD, EditorProgram.SCOPES)
        val kept = HostRecovery(directory, host.files, Runs.ended("run"))
        val forgotten = ArrayList<EditorDocument>()
        val left = ArrayList<EditorDocument>()
        val recovery = object : DocumentRecovery by kept {
            override fun forget(document: EditorDocument) = kept.forget(document).also { forgotten += document }
            override fun leave(document: EditorDocument) = kept.leave(document).also { left += document }
        }
        fun documents(scope: CoroutineScope) = HostDocuments("Notes", HostExtensions(), Log(), NoDialogs, scope, settings = settings, platform = host, recovery = recovery)
        val ended = CoroutineScope(Dispatchers.Unconfined + Job())
        val first = documents(ended)
        val second = documents(CoroutineScope(Dispatchers.Unconfined + Job()))
        val old = GuardedDocument(FilePath.of("/notes/old.note"), "old")
        val new = GuardedDocument(FilePath.of("/notes/new.note"), "new")
        first.show(old)
        second.show(new)
        first.keepUnsaved()
        second.keepUnsaved()
        fun copies() = host.files.files.entries.filter { it.key.startsWith(kept.own) && it.key.name.endsWith(".note") }.map { it.value.decodeToString() }.toSet()
        assertEquals(setOf("old", "new"), copies())

        ended.cancel()
        assertEquals(listOf<EditorDocument>(old), left, "the recovery holds the ended documents no more")
        assertEquals(setOf("old", "new"), copies(), "their work kept against a crash stays")
        first.keepUnsaved()
        assertEquals(1, old.snapshotsTaken, "ended, they keep nothing more")
        settings.keepUnsavedWork = false
        assertEquals(listOf<EditorDocument>(new), forgotten, "only those still open hear that nothing is kept any more")
    }

    /** Undone back to what its file holds, or saved by the program itself, a document has nothing a crash could lose. */
    @Test
    fun aDocumentCleanAgainWithoutTheHostsSaveLetsItsCopyGo() {
        val host = MemoryHost()
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host, recovery = recovery,
        )
        fun copies() = host.files.files.keys.filter { it.startsWith(recovery.own) && it.name.endsWith(".note") }.map { host.files.files.getValue(it).decodeToString() }
        val document = GuardedDocument(FilePath.of("/notes/undone.note"), "typed")
        documents.show(document)
        documents.keepUnsaved()
        assertEquals(listOf("typed"), copies())
        document.dirty = false
        // Mid-stroke it may not tell yet: nothing of it is touched.
        document.canAutoSave = false
        documents.keepUnsaved()
        assertEquals(listOf("typed"), copies())
        document.canAutoSave = true
        documents.keepUnsaved()
        assertEquals(emptyList(), copies(), "clean, its copy goes")
        assertTrue(host.files.files.keys.none { it.startsWith(recovery.own) && it.name.endsWith(".from") }, "and its note")
        document.dirty = true
        document.text = "typed again"
        documents.keepUnsaved()
        assertEquals(listOf("typed again"), copies())
    }

    /** A document shown on both sides of a window is kept once, by whichever view of it is open, and let go in both as it is saved. */
    @Test
    fun aDocumentShownTwiceIsKeptOnce() {
        val host = MemoryHost()
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions.of(listOf(com.isycat.editormodule.sample.NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host, recovery = recovery,
        )
        fun copies() = host.files.files.keys.filter { it.startsWith(recovery.own) && it.name.endsWith(".note") }.map { host.files.files.getValue(it).decodeToString() }
        val note = com.isycat.editormodule.sample.NoteModule.Note(documents.documentContext, FilePath.of("/notes/long.note"), "note:", untitled = false)
        documents.show(note)
        assertTrue(documents.showTwice(note))
        val other = documents.front as com.isycat.editormodule.sample.NoteModule.Note
        other.add("typed")
        assertEquals("note: typed", note.text)
        documents.keepUnsaved()
        assertEquals(listOf("note: typed"), copies())
        documents.close(note)
        assertNull(documents.asking)
        assertEquals(listOf("note: typed"), copies(), "the one left open keeps it")
        assertTrue(documents.showTwice(other))
        documents.save(documents.front!!)
        assertEquals(false, other.dirty)
        assertEquals(emptyList(), copies(), "saved in one, it is saved in both")
    }

    /** One that calls itself clean as its save begins has its copy until the save has gone well. */
    @Test
    fun aCopyStaysThroughASaveThatFails() {
        val host = MemoryHost()
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host, recovery = recovery,
        )
        val document = FailsToSave(FilePath.of("/notes/failing.note"))
        documents.show(document)
        documents.keepUnsaved()
        fun copies() = host.files.files.keys.count { it.startsWith(recovery.own) && it.name.endsWith(".note") }
        assertEquals(1, copies())
        documents.save(document)
        assertEquals(false, document.dirty, "it is being saved")
        documents.keepUnsaved()
        assertEquals(1, copies(), "not saved yet")
        document.answer.complete(com.isycat.editormodule.extension.SaveOutcome.NotSaved("the disk is full"))
        assertEquals(true, document.dirty)
        documents.keepUnsaved()
        assertEquals(1, copies(), "it did not save")
    }

    /** A copy still being written as its document is saved goes once it is written, not left for the next start to offer. */
    @Test
    fun aCopyWrittenAfterItsDocumentWasSavedGoesToo() = runTest {
        val files = MemoryFiles()
        val recovery = HostRecovery(directory, files, Runs.ended("run"))
        val document = GuardedDocument(FilePath.of("/notes/slow.note"), "typed")
        val copy = recovery.copyOf(document, "note")
        recovery.delete(recovery.forget(document))
        val next = recovery.copyOf(document, "note")
        files.write(next, "newer".encodeToByteArray())
        recovery.noted(next, document.file, document.title)
        files.write(copy, "typed".encodeToByteArray())
        recovery.noted(copy, document.file, document.title)
        assertEquals(listOf(next, next.sibling(next.name + ".from")), files.files.keys.filter { !it.name.startsWith("started") }.sortedBy { it.name })
        assertEquals(listOf("newer"), HostRecovery(directory, files, Runs.ended("next")).left().map { files.read(it.copy).decodeToString() })
    }

    /**
     * Work never saved that the program saves itself, as a project the host keeps nothing of: its copy goes though it was
     * edited again at once, and a later crash offers nothing of it. Without such a save the work is offered.
     */
    @Test
    fun aDocumentTheProgramSavedItselfLetsItsCopyGo() = runTest {
        for (saves in listOf(false, true)) {
            val host = MemoryHost()
            val documents = HostDocuments(
                "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
                platform = host, recovery = HostRecovery(directory, host.files, Runs.ended("run")),
            )
            val document = BecomesAProject()
            documents.show(document)
            documents.keepUnsaved()
            if (saves) {
                document.project = true
                documents.documentContext.saved(document)
            }
            // Edited since: still unsaved, and a project's work is not the host's to keep.
            documents.keepUnsaved()
            val left = HostRecovery(directory, host.files, Runs.ended("next")).left()
            assertEquals(if (saves) emptyList() else listOf("new"), left.map { it.title })
        }
    }

    /** Opened again after a crash and saved by the program itself, a document is unsaved no more. */
    @Test
    fun workOpenedAgainIsSavedOnceTheProgramSavedIt() = runTest {
        val host = MemoryHost()
        host.files.write(FilePath.of("/recovery/crashed/1.note"), "note: typed".encodeToByteArray())
        val next = HostDocuments(
            "Notes", HostExtensions.of(listOf(com.isycat.editormodule.sample.NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = host, recovery = HostRecovery(directory, host.files, Runs.ended("next")),
        )
        next.openLeftUnsaved()
        val note = next.front as com.isycat.editormodule.sample.NoteModule.Note
        assertTrue(next.unsaved(note))
        val file = FilePath.of("/notes/kept.note")
        val snapshot = note.snapshot()
        snapshot.write(host.files, file)
        snapshot.savedAs(file)
        assertTrue(next.unsaved(note), "the host has not heard of it")
        next.documentContext.saved(note)
        assertEquals(false, next.unsaved(note))
        next.quit()
        assertNull(next.asking)
    }

    /** A document that writes its own file alone is kept by its crash copy, and Save still asks the document itself. */
    @Test
    fun aDocumentThatWritesItsOwnFileIsKeptAgainstACrash() {
        val host = MemoryHost()
        val recovery = HostRecovery(directory, host.files, Runs.ended("run"))
        val documents = HostDocuments(
            "Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host, recovery = recovery,
        )
        val document = SavesItself(FilePath.of("/notes/own.note"))
        documents.show(document)
        documents.keepUnsaved()
        val copy = host.files.files.keys.single { it.startsWith(recovery.own) && it.name.endsWith(".note") }
        assertEquals("typed", host.files.files.getValue(copy).decodeToString())
        documents.save(document)
        assertEquals(1, document.saves, "Save is the document's own")
        assertTrue(host.files.files.keys.none { it.startsWith(recovery.own) }, "saved, its copy goes")
    }

    /**
     * Work a crashed run left, opened again: unsaved until Save, so quitting asks about it, and kept as this run's before
     * the crashed run's copy goes, so a second crash loses nothing of it.
     */
    @Test
    fun workOpenedAgainIsAskedAboutAndKeptThroughASecondCrash() = runTest {
        val host = MemoryHost()
        val crashed = HostRecovery(directory, host.files, Runs.ended("crashed"))
        val copy = FilePath.of("/recovery/crashed/1.note")
        host.files.write(copy, "note: typed".encodeToByteArray())
        crashed.noted(copy, FilePath.of("/notes/kept.note"), "kept.note", "test.note")
        fun run(name: String) = HostDocuments(
            "Notes", HostExtensions.of(listOf(com.isycat.editormodule.sample.NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = host, recovery = HostRecovery(directory, host.files, Runs.ended(name)),
        )
        val next = run("next")
        assertEquals(listOf("kept.note"), next.leftTitles)
        next.openLeftUnsaved()
        assertTrue(next.unsaved(next.front!!), "it is in no file yet")
        next.quit()
        assertEquals(listOf("kept.note"), next.asking?.documents?.map { it.title })
        next.cancelAsked()
        // That run crashes too, before it kept its work by the clock.
        val last = run("last")
        assertEquals(listOf("kept.note"), last.leftTitles, "offered once, the first crash's copy gone")
        last.openLeftUnsaved()
        assertEquals("note: typed", (last.front as com.isycat.editormodule.sample.NoteModule.Note).text)
        last.quit()
        last.discardAsked()
        assertTrue(host.files.files.keys.none { it.startsWith(directory) }, "let go as it quits: nothing is left")
    }

    @Test
    fun setAsidePrunesOldestCopiesAndCompanionNotesPastCountBound() = runTest {
        val files = MemoryFiles()
        val recovery = HostRecovery(directory, files, Runs.ended("next"), maxSetAside = 3)
        val keptPaths = ArrayList<FilePath>()
        for (i in 1..5) {
            val copy = FilePath.of("/recovery/crashed-$i/1.note")
            files.write(copy, "broken-$i".encodeToByteArray())
            files.write(copy.sibling("1.note.from"), "/notes/$i.note\nNote $i\ntest.note\n".encodeToByteArray())
            keptPaths += recovery.setAside(DocumentRecovery.Kept(copy, FilePath.of("/notes/$i.note"), "Note $i", "test.note"))
        }

        val aside = directory.resolve("not opened")
        val remaining = files.entries(aside).map { it.path }
        val payloads = remaining.filter { !it.name.endsWith(".from") }
        val notes = remaining.filter { it.name.endsWith(".from") }
        assertEquals(3, payloads.size, "only the 3 newest failed copies remain: $remaining")
        assertEquals(3, notes.size, "every remaining copy keeps its companion .from note: $remaining")
        assertEquals(setOf("broken-3", "broken-4", "broken-5"), payloads.map { files.read(it).decodeToString() }.toSet())
        for (payload in payloads) {
            assertTrue(payload.sibling(payload.name + ".from") in notes, "companion note present for ${payload.name}")
        }
        assertTrue(keptPaths.last() in payloads, "most recently set-aside copy is kept")
    }

    @Test
    fun setAsidePrunesOldestCopiesPastByteBoundWhileKeepingNewestCopy() = runTest {
        val files = MemoryFiles()
        val recovery = HostRecovery(directory, files, Runs.ended("next"), maxSetAside = 10, maxSetAsideBytes = 100L)
        for (i in 1..4) {
            val copy = FilePath.of("/recovery/crashed-$i/$i.note")
            files.write(copy, ByteArray(40) { i.toByte() })
            files.write(copy.sibling("$i.note.from"), ByteArray(10) { i.toByte() })
            recovery.setAside(DocumentRecovery.Kept(copy, null, "Note $i"))
        }

        val aside = directory.resolve("not opened")
        val remaining = files.entries(aside).map { it.path }.sortedBy { it.name }
        assertEquals(listOf("3.note", "3.note.from", "4.note", "4.note.from"), remaining.map { it.name })

        // A single copy larger than the byte bound is still kept (never immediately deleted), while all older copies go.
        val huge = FilePath.of("/recovery/crashed-5/5.note")
        files.write(huge, ByteArray(150) { 5 })
        files.write(huge.sibling("5.note.from"), ByteArray(10) { 5 })
        val moved = recovery.setAside(DocumentRecovery.Kept(huge, null, "Note 5"))
        assertEquals(listOf(moved.name, "${moved.name}.from"), files.entries(aside).map { it.path.name }.sorted())
    }

    @Test
    fun leftPrunesExistingBloatedNotOpenedDirectoryAndOrphanedNotesOnStartup() = runTest {
        val files = MemoryFiles()
        val aside = directory.resolve("not opened")
        for (i in 1..5) {
            files.write(aside.resolve("$i.note"), "old-$i".encodeToByteArray())
            files.write(aside.resolve("$i.note.from"), "/notes/$i.note\nOld $i\ntest.note\n".encodeToByteArray())
        }
        files.write(aside.resolve("orphan.note.from"), "/notes/orphan.note\nOrphan\ntest.note\n".encodeToByteArray())

        val recovery = HostRecovery(directory, files, Runs.ended("next"), maxSetAside = 2)
        assertTrue(recovery.left().isEmpty())
        val remaining = files.entries(aside).map { it.path.name }.sorted()
        assertEquals(listOf("4.note", "4.note.from", "5.note", "5.note.from"), remaining)
    }

    private open class GuardedDocument(
        override val file: FilePath,
        var text: String,
    ) : EditorDocument {
        override val title: String get() = file.name
        override val undo: UndoStack? = null
        override var dirty: Boolean = true
        override var canAutoSave: Boolean = true
        var snapshotsTaken = 0

        override fun snapshot(): DocumentSnapshot {
            snapshotsTaken++
            return TextSnapshot(text) {}
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }
}

/** A document that calls itself clean as its save begins, and unsaved again once told the save failed ([answer]). */
private class FailsToSave(override val file: FilePath) : EditorDocument {
    val answer = kotlinx.coroutines.CompletableDeferred<com.isycat.editormodule.extension.SaveOutcome>()
    override val title get() = file.name
    override var dirty = true
        private set
    override val undo: UndoStack? = null
    override fun crashCopy(): DocumentSnapshot = TextSnapshot("typed") {}
    override suspend fun saveAndWait(): com.isycat.editormodule.extension.SaveOutcome {
        dirty = false
        return answer.await().also { if (it != com.isycat.editormodule.extension.SaveOutcome.Saved) dirty = true }
    }

    @Composable
    override fun Content(modifier: Modifier) {}
}

/** A document never saved, always with work unsaved, until it is a [project], which the host keeps no copy of. */
private class BecomesAProject : EditorDocument {
    var project = false
    override val file: FilePath? = null
    override val title get() = "new"
    override val untitled get() = !project
    override val dirty = true
    override val undo: UndoStack? = null
    override fun crashCopy(): DocumentSnapshot? = if (project) null else TextSnapshot("typed") {}

    @Composable
    override fun Content(modifier: Modifier) {}
}

/** A document that writes its own file alone, as code does, with work unsaved. */
private class SavesItself(override val file: FilePath) : EditorDocument {
    var saves = 0
    override val title get() = file.name
    override val dirty get() = saves == 0
    override val undo: UndoStack? = null
    override fun crashCopy(): DocumentSnapshot = TextSnapshot("typed") {}
    override suspend fun saveAndWait(): com.isycat.editormodule.extension.SaveOutcome {
        saves++
        return com.isycat.editormodule.extension.SaveOutcome.Saved
    }

    @Composable
    override fun Content(modifier: Modifier) {}
}
