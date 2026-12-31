package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.app.SHOW_IN_FILE_MANAGER
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.MenuItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Every entry the program's menu offers does something, on a platform that has a file manager and ends its programs (the
 * desktop) and on one that has neither (a page): what a platform cannot do is not offered there.
 */
class HostMenuTest {
    private class Platform(override val hasFileManager: Boolean, override val quits: Boolean, override val files: MemoryFiles = MemoryFiles()) : HostPlatform {
        val revealed = ArrayList<FilePath>()
        override val opening = Dispatchers.Unconfined
        override suspend fun filesOf(directory: FilePath, going: () -> Boolean) = files.files.keys.filter { it.startsWith(directory) }
        override fun reveal(file: FilePath, failed: (String) -> Unit) {
            check(hasFileManager) { "there is no file manager to show $file in" }
            revealed += file
        }
        override fun documentsDirectory(): FilePath = FilePath.of("/documents")
    }

    /** A program with two notes opened from files, the one in front edited, undone once, and what its menu did. */
    private class Program(val platform: Platform) {
        val asked = ArrayList<String>()
        var searches = 0
        var ended = 0
        private val dialogs = object : HostDialogs {
            override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null.also { asked += "open" }
            override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null.also { asked += "save" }
            override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null.also { asked += "directory" }
        }
        val program = EditorProgram("notes", "Notes", directories = true) {}
        val state: HostDocuments

        init {
            for (name in listOf("first", "second")) platform.files.files[FilePath.of("/notes/$name.note")] = "note: $name".encodeToByteArray()
            state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), onQuit = { ended++ }, platform = platform)
            state.openDirectory(FilePath.of("/notes"))
            for (name in listOf("first", "second")) state.open(FilePath.of("/notes/$name.note"))
            val note = state.front as NoteModule.Note
            note.add("one")
            note.add("two")
            note.undo.undo()
        }

        fun menu(): List<MenuItem> = hostMenu(state, program) { searches++ }

        /** All a menu's entry can change, to tell whether it did something. */
        fun seen(): List<Any?> = listOf(
            asked.toList(), searches, ended, platform.revealed.toList(), state.documents.map { it.title to it.dirty }, state.front?.title, (state.front as? NoteModule.Note)?.text,
            state.asking?.documents?.map { it.title }, state.preferencesOpen, state.shortcutsOpen, state.documentContext,
        )
    }

    /** An entry that is grey says why, wherever it stands. */
    @Test
    fun everyGreyEntrySaysWhy() {
        fun silent(items: List<MenuItem>): List<String?> = items.filter { !it.enabled && it.label != null && !it.header && it.tip.isNullOrBlank() }.map { it.label } + items.flatMap { it.children?.let(::silent).orEmpty() }
        val some = Program(Platform(true, true))
        assertEquals(emptyList(), silent(some.menu()))
        some.state.preferencesOpen = true
        assertEquals(emptyList(), silent(some.menu()), "with Preferences in front")
        val none = Program(Platform(true, true))
        none.state.documents.toList().forEach { (it as NoteModule.Note).undo.undo(); none.state.close(it) }
        assertEquals(emptyList(), silent(none.menu()), "with ${none.state.documents.size} documents")
    }

    /** The files opened lately are among the directory's: quick search lists each once. */
    @Test
    fun quickSearchFindsAFileOfTheDirectoryOpenedLatelyOnce() {
        val program = Program(Platform(true, true))
        assertTrue(program.state.directoryFiles.any { it in program.state.recent })
        val found = hostSearchables(program.state, program.program) {}.map { it.title }
        assertEquals(listOf("first.note", "second.note"), found.filter { it.endsWith(".note") }.sorted())
    }

    /** What the frame shows each by its kind: the host says which file it is, and nothing of how it looks. */
    @Test
    fun quickSearchKnowsTheFileOfEachItFinds() {
        val program = Program(Platform(true, true))
        val found = hostSearchables(program.state, program.program) {}
        assertEquals(listOf("/notes/first.note", "/notes/second.note"), found.mapNotNull { it.file?.toString() }.sorted())
    }

    @Test
    fun aCommandTheProgramIsWithoutHasNoKeys() {
        val frame = com.isycat.editormodule.Command.FRAME
        fun keymap(program: EditorProgram) = EditorSession(program, emptyList(), CoroutineScope(Dispatchers.Unconfined), NoDialogs, SessionHome.NOTHING, {}, Platform(true, true)).settings.keymap
        val all = keymap(EditorProgram("notes", "Notes") {})
        assertEquals(frame, all.command(frame.defaults.single()))
        val without = keymap(EditorProgram("notes", "Notes", without = setOf(frame)) {})
        assertEquals(null, without.command(frame.defaults.single()))
        assertEquals(all.commands - frame, without.commands)
        // Also where the program made its settings first, with every command.
        val made = HostSettings(null, com.isycat.editormodule.Command.STANDARD, EditorProgram.SCOPES)
        val program = EditorProgram("notes", "Notes", without = setOf(frame)) {}
        assertEquals(without.commands, EditorSession(program, emptyList(), CoroutineScope(Dispatchers.Unconfined), NoDialogs, SessionHome.NOTHING, {}, Platform(true, true), shared = made).settings.keymap.commands)
        assertEquals(null, made.keymap.command(frame.defaults.single()))
    }

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    /** The entries that act, each by its place: its submenus' first. */
    private fun leaves(items: List<MenuItem>): List<MenuItem> =
        items.filter { it.label != null && !it.header && it.enabled }.flatMap { item -> item.children?.let(::leaves) ?: listOf(item) }

    private fun everyEntryActs(hasFileManager: Boolean, quits: Boolean): List<String> {
        val make = { Program(Platform(hasFileManager, quits)) }
        val labels = leaves(make().menu()).map { it.label!! }
        for (index in labels.indices) {
            val program = make()
            val before = program.seen()
            leaves(program.menu())[index].action()
            // The file in front, opened again from those opened lately, is in front already.
            if (labels[index] == "second.note") continue
            assertNotEquals(before, program.seen(), "${labels[index]} does something")
            assertEquals(null, program.state.problem, "${labels[index]} does not fail")
        }
        return labels
    }

    @Test
    fun onTheDesktopEveryEntryDoesWhatItSays() {
        val labels = everyEntryActs(hasFileManager = true, quits = true)
        assertTrue(SHOW_IN_FILE_MANAGER.loc in labels && "Quit".loc in labels, "$labels")
    }

    @Test
    fun aPageOffersNeitherQuitNorAFileManagerItHasNot() {
        val labels = everyEntryActs(hasFileManager = false, quits = false)
        assertTrue(SHOW_IN_FILE_MANAGER.loc !in labels && "Quit".loc !in labels, "$labels")
        val program = Program(Platform(hasFileManager = false, quits = false))
        assertTrue(program.menu().last().label != null, "no line under the last entry")
    }

    /** The host's rows in the program's own order, with menus of its own, and what it leaves out still found by quick search. */
    @Test
    fun aProgramOrdersTheMenuAndQuickSearchFindsWhatItLeavesOut() {
        val made = Program(Platform(hasFileManager = true, quits = true))
        var opened = ""
        val program = EditorProgram(
            "notes", "Notes", about = ProgramAbout("Keeps notes", "1.0"), menu = { listOf(MenuItem("Tidy")) },
            menuOrder = { _, host ->
                listOf(
                    MenuItem.SEPARATOR, host.new.shownAs(icon = toolkit.ui.Icons.File), host.open, MenuItem("Open recent".loc, children = listOf(MenuItem("Meadow") { opened = "Meadow" })), MenuItem.SEPARATOR,
                    MenuItem.SEPARATOR, MenuItem("Help", children = listOfNotNull(host.shortcuts, host.about)),
                ) + host.program + listOf(MenuItem.SEPARATOR, host.preferences, MenuItem.SEPARATOR)
            },
        ) {}
        val menu = hostMenu(made.state, program) {}
        assertEquals(listOf("New…", "Open…", "Open recent", null, "Help", "Tidy", null, "Preferences"), menu.map { it.label })
        assertEquals(listOf("Keyboard shortcuts", "About Notes"), menu.single { it.label == "Help" }.children!!.map { it.label })
        assertEquals(toolkit.ui.Icons.File, menu.first().icon)
        menu[2].children!!.single().action()
        assertEquals("Meadow", opened)

        val found = hostSearchables(made.state, program) {}
        val names = found.map { it.title }
        assertEquals(names.filter { !it.endsWith(".note") }.distinct(), names.filter { !it.endsWith(".note") }, "each is found once")
        assertTrue(names.containsAll(listOf("Save", "Save as", "Undo", "Close", "Quit", "Tidy")), "$names")
        val shortcuts = found.single { it.title == "Keyboard shortcuts" }
        assertEquals("Notes › Help", shortcuts.detail)
        assertEquals(made.state.settings.keymap.label(com.isycat.editormodule.Command.SHORTCUTS), shortcuts.shortcut, "its key, in a menu inside the menu too")
    }

    /** The feedback's row is in every program's menu that takes any, once, in whatever order the program has. */
    @Test
    fun feedbackIsInEveryMenuOnce() {
        val made = Program(Platform(hasFileManager = true, quits = true))
        fun rows(items: List<MenuItem>): List<MenuItem> = items.flatMap { item -> item.children?.let(::rows) ?: listOf(item) }
        fun labels(program: EditorProgram) = rows(hostMenu(made.state, program) {}).mapNotNull { it.label }
        assertTrue(FEEDBACK.loc !in labels(made.program), "it takes none")
        var opened = 0
        made.state.feedback = { opened++ }
        val row = rows(made.menu()).single { it.label == FEEDBACK.loc }
        row.action()
        assertEquals(1, opened)
        assertEquals(made.state.settings.keymap.text(toolkit.ui.feedbackKey), row.shortcut)
        assertEquals(1, hostSearchables(made.state, made.program) {}.count { it.title == "Report bug / feedback".loc })

        // One of its own by that name stands alone.
        val own = EditorProgram("notes", "Notes", menu = { listOf(MenuItem("Help", children = listOf(MenuItem("Report bug / feedback")))) }) {}
        assertEquals(listOf("Report bug / feedback"), labels(own).filter { it.startsWith("Report") })

        // An order that leaves it out has it by About, else by the shortcuts, else over Quit.
        fun ordered(about: Boolean, order: (HostMenu) -> List<MenuItem>) = EditorProgram("notes", "Notes", about = if (about) ProgramAbout("Keeps notes", "1.0") else null, menuOrder = { _, host -> order(host) }) {}
        fun help(program: EditorProgram) = hostMenu(made.state, program) {}.single { it.label == "Help" }.children!!.map { it.label }
        assertEquals(listOf("Keyboard shortcuts", FEEDBACK, "About Notes"), help(ordered(true) { listOf(it.open, MenuItem("Help", children = listOfNotNull(it.shortcuts, it.about)), it.quit!!) }))
        assertEquals(listOf("Keyboard shortcuts", FEEDBACK), help(ordered(false) { listOf(it.open, MenuItem("Help", children = listOf(it.shortcuts))) }))
        assertEquals(listOf("Open…", FEEDBACK, "Quit"), hostMenu(made.state, ordered(false) { listOf(it.open, it.quit!!) }) {}.map { it.label })
        assertEquals(listOf(FEEDBACK, "Open…"), hostMenu(made.state, ordered(false) { listOf(it.feedback!!, it.open) }) {}.map { it.label })
    }

    /** Quit has Cmd+Q on macOS, elsewhere the key a program binds it to, and none on a page, which does not end. */
    @Test
    fun quitHasTheKeyOfTheSystemOrTheProgram() {
        val quit = com.isycat.editormodule.Command.QUIT
        val q = toolkit.appshell.keys.KeyChord(toolkit.appshell.keys.KeyCodes.Q, control = true)
        assertEquals(listOf(q), toolkit.appshell.keys.Keymap(com.isycat.editormodule.Command.STANDARD, mac = true).chords(quit))
        assertEquals(emptyList(), toolkit.appshell.keys.Keymap(com.isycat.editormodule.Command.STANDARD, mac = false).chords(quit))
        fun session(quits: Boolean) = EditorSession(
            EditorProgram("notes", "Notes", standardKeys = mapOf(quit.id to listOf(q))) {}, emptyList(), CoroutineScope(Dispatchers.Unconfined), NoDialogs, SessionHome.NOTHING, {}, Platform(true, quits),
        )
        val state = session(quits = true).documents
        assertEquals(state.settings.keymap.text(q), hostMenu(state, EditorProgram("notes", "Notes") {}) {}.last().shortcut)
        assertTrue(quit !in session(quits = false).settings.keymap.commands)
    }

    /** Quit from the menu, with work unsaved, asks first; Save then ends the program with the work in its file. */
    @Test
    fun quitFromTheMenuAsksAboutUnsavedWork() {
        val program = Program(Platform(hasFileManager = true, quits = true))
        program.menu().single { it.label == "Quit".loc }.action()
        assertEquals(listOf("second.note"), program.state.asking?.documents?.map { it.title })
        assertEquals(0, program.ended)
        program.state.saveAsked()
        assertEquals(1, program.ended)
        assertEquals("note: second one", program.platform.files.files.getValue(FilePath.of("/notes/second.note")).decodeToString())
    }
}
