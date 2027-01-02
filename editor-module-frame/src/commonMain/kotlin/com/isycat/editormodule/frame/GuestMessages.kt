package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.KeyScope
import toolkit.files.FilePath
import toolkit.ui.MenuItem
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

// What a program and its guest tell each other, and how each thing is written (GuestWire).

/** The form of these messages: two programs made with another do not understand each other, and say so. */
internal const val GUEST_MESSAGES = 1

/** What a window asks of its guest. */
internal object ToGuest {
    const val NEW = 1
    const val FRONT = 2
    const val PAGE = 3
    const val CLOSE = 4
    const val DISCARD = 5
    const val PERFORM = 6
    const val UNDO = 7
    const val REDO = 8
    const val JUMP = 9
    const val STEPS = 10
    const val COMMANDS = 11
    const val KEYS = 12
    const val DO = 13
    const val CAN = 14
    const val MENU = 15
    const val FINDS = 16
    const val PAGES = 17
    const val SNAPSHOT = 18
    const val SAVED_AS = 19
    const val FORGET = 20
    const val FOCUS = 21
    const val DROPPED = 22
    const val SETTINGS = 23
    const val VIEW = 24

    // Asked, and answered later.
    const val OPEN = 50
    const val RECOVER = 51
    const val WRITE = 52
    const val BYTES = 53
    const val SAVE = 54
    const val SETTLE = 55
}

/** What a guest asks of its window. */
internal object ToWindow {
    const val STATE = 1
    const val SHOW = 2
    const val CLOSED = 3
    const val CLOSE = 4
    const val SAVED = 5
    const val DOWNLOAD = 6
    const val REPLACE = 7
    const val OPEN = 8
    const val RUN = 9
    const val START = 10
    const val PREFERENCES = 11
    const val PRESSED = 12
    const val SETTINGS = 13
    const val NOTICE_TOP = 14

    // Asked, and answered later.
    const val SAVE = 50
}

/** What a tab shows of a guest's document, and what its window goes by: pushed as it changes. */
internal data class GuestState(
    val title: String,
    val file: String?,
    val untitled: Boolean = false,
    val dirty: Boolean = false,
    val tip: String? = null,
    val icon: ImageVector? = null,
    val savesByItself: Boolean = false,
    val canAutoSave: Boolean = true,
    val holdsKeys: Boolean = false,
    val dropPatterns: List<String> = emptyList(),
    val views: List<String> = emptyList(),
    val undo: GuestUndo? = null,
) {
    fun write(to: MessageWriter, icons: IconsWritten) = with(to) {
        string(title)
        text(file)
        boolean(untitled)
        boolean(dirty)
        text(tip)
        icons.write(icon, this)
        boolean(savesByItself)
        boolean(canAutoSave)
        boolean(holdsKeys)
        strings(dropPatterns)
        strings(views)
        boolean(undo != null)
        undo?.write(this)
    }

    companion object {
        fun of(document: EditorDocument) = GuestState(
            document.title, document.file?.text, document.untitled, document.dirty, document.tip, document.icon, document.savesByItself, document.canAutoSave, document.holdsKeys,
            document.dropPatterns, document.views, document.undo?.let { GuestUndo(it.canUndo, it.canRedo, it.history.size, it.future.size, it.nextUndo?.name, it.nextRedo?.name, it.savedAt, it.undoLabel, it.redoLabel) },
        )

        fun read(from: MessageReader, icons: IconsRead) = with(from) {
            GuestState(
                string(), text(), boolean(), boolean(), text(), icons.read(this), boolean(), boolean(), boolean(), strings(), strings(), if (boolean()) GuestUndo.read(this) else null,
            )
        }
    }
}

/** A guest's undo as its window's buttons and menu show it; the names of the other steps are asked for ([ToGuest.STEPS]). */
internal data class GuestUndo(
    val canUndo: Boolean, val canRedo: Boolean, val done: Int, val undone: Int, val nextUndo: String?, val nextRedo: String?, val savedAt: Int, val undoLabel: String, val redoLabel: String,
) {
    fun write(to: MessageWriter) = with(to) {
        boolean(canUndo)
        boolean(canRedo)
        int(done)
        int(undone)
        text(nextUndo)
        text(nextRedo)
        int(savedAt)
        string(undoLabel)
        string(redoLabel)
    }

    companion object {
        fun read(from: MessageReader) = with(from) { GuestUndo(boolean(), boolean(), int(), int(), text(), text(), int(), string(), string()) }
    }
}

/** What a guest's menus, keys and finds do, each by a number the window gives back: of each list written, the last two are kept, as one may still show. */
internal class GuestDeeds {
    private class Batch(val first: Int, val deeds: List<() -> Any?>)

    private val batches = HashMap<String, ArrayDeque<Batch>>()
    private var next = 0

    /** Writes a [list], whose deeds [body] numbers as it goes. */
    fun write(list: String, body: (number: (() -> Any?) -> Int) -> Unit) {
        val first = next
        val deeds = ArrayList<() -> Any?>()
        body { deed -> (first + deeds.size).also { deeds += deed } }
        next += deeds.size
        val kept = batches.getOrPut(list) { ArrayDeque() }
        kept += Batch(first, deeds)
        if (kept.size > 2) kept.removeFirst()
    }

    fun forget(list: String) {
        batches.remove(list)
    }

    /** Does the deed [number]; null where it is no longer kept. */
    fun run(number: Int): Any? = batches.values.firstNotNullOfOrNull { kept -> kept.firstNotNullOfOrNull { batch -> batch.deeds.getOrNull(number - batch.first) } }?.invoke()
}

/** A menu's [items]; one of the window's own rows ([own]) goes by its name alone, as the window has it itself. */
internal fun MessageWriter.menu(items: List<MenuItem>, icons: IconsWritten, number: (() -> Any?) -> Int, own: (MenuItem) -> String? = { null }): Unit = list(items) { item ->
    text(item.label)
    if (item.label == null) return@list
    icons.write(item.icon, this)
    val window = own(item)
    text(window)
    if (window != null) return@list
    text(item.shortcut)
    boolean(item.enabled)
    int(item.checked?.let { if (it) 1 else 0 } ?: -1)
    text(item.searchAs)
    text(item.tip)
    text(item.detail)
    boolean(item.header)
    boolean(item.deletes)
    val children = item.children
    boolean(children != null)
    if (children != null) menu(children, icons, number, own) else int(number(item.action))
}

/** The entries [menu] wrote: each [does] its deed, and the window's own rows are those [own] gives, where it has them. */
internal fun MessageReader.menu(icons: IconsRead, does: (Int) -> Unit, own: (String) -> MenuItem? = { null }): List<MenuItem> = list {
    val label = text() ?: return@list MenuItem.SEPARATOR
    val icon = icons.read(this)
    text()?.let { return@list own(it)?.shownAs(label, icon) }
    val shortcut = text()
    val enabled = boolean()
    val checked = int().let { if (it < 0) null else it == 1 }
    val searchAs = text()
    val tip = text()
    val detail = text()
    val header = boolean()
    val deletes = boolean()
    val children = if (boolean()) menu(icons, does, own) else null
    val deed = if (children == null) int() else 0
    MenuItem(label, shortcut, icon, enabled, checked, children, searchAs, tip, detail, header, deletes) { does(deed) }
}.filterNotNull()

internal fun MessageWriter.finds(found: List<SearchResult>, icons: IconsWritten, number: (() -> Any?) -> Int) = list(found) {
    string(it.title)
    string(it.detail)
    int(it.kind.ordinal)
    icons.write(it.icon, this)
    text(it.shortcut)
    boolean(it.enabled)
    string(it.verb)
    string(it.what)
    boolean(it.local)
    text(it.file?.text)
    boolean(it.leads)
    int(number(it.run))
}

internal fun MessageReader.finds(icons: IconsRead, does: (Int) -> Unit): List<SearchResult> = list {
    val title = string()
    val detail = string()
    val kind = SearchKind.entries[int()]
    val icon = icons.read(this)
    val shortcut = text()
    val enabled = boolean()
    val verb = string()
    val what = string()
    val local = boolean()
    val file = text()?.let { FilePath.of(it) }
    val leads = boolean()
    val deed = int()
    SearchResult(title, detail, kind, icon, shortcut, enabled, verb, what, local, file, leads) { does(deed) }
}

internal fun MessageWriter.keys(actions: List<KeyAction>, number: (() -> Any?) -> Int) = list(actions) {
    string(it.id)
    string(it.title)
    string(it.explains)
    string(it.context.id)
    string(it.context.title)
    strings(it.defaults.map(KeyChord::toString))
    text(it.formerly)
    strings(it.scopes.map(KeyScope::id))
    boolean(it.fromWindow)
    int(number(it.enabled))
    int(number(it.run))
}

/** The actions [keys] wrote, each asking the guest whether it can act as the window does. A scope only the guest has is left out. */
internal fun MessageReader.keys(scopes: List<KeyScope>, can: (Int) -> Boolean, does: (Int) -> Unit): List<KeyAction> = list {
    val declared = KeyDeclaration(
        string(), string(), string(), KeyContext(string(), string()), strings().mapNotNull(KeyChord::parse), text(), strings().mapNotNull { id -> scopes.firstOrNull { it.id == id } },
    )
    val fromWindow = boolean()
    val enabled = int()
    val deed = int()
    KeyAction(declared, { can(enabled) }, fromWindow) { does(deed) }
}
