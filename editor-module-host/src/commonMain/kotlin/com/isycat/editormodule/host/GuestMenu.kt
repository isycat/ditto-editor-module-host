package com.isycat.editormodule.host

import toolkit.ui.MenuItem

/** The menu of [program], a guest in another's window, where each row that is the window's own ([HostMenu]) is told by its name ([own]). */
class GuestMenu(state: HostDocuments, program: EditorProgram) {
    private val rows = HostMenu(state, program, onSearch = {})
    val items: List<MenuItem> = (program.menuOrder?.invoke(state, rows) ?: rows.standard())

    /** The name of the window's own row [item] is, however the program shows it; null for one of the program's. */
    fun own(item: MenuItem): String? = ROWS.entries.firstOrNull { (_, of) ->
        // A menu in the menu has no deed to be known by.
        of(rows)?.let { row -> if (row.children != null) item.children === row.children else item.children == null && item.action === row.action } == true
    }?.key

    companion object {
        private val ROWS: Map<String, (HostMenu) -> MenuItem?> = mapOf(
            "new" to { it.new }, "open" to { it.open }, "recent" to { it.recent }, "save" to { it.save }, "save as" to { it.saveAs }, "close" to { it.close },
            "undo" to { it.undo }, "redo" to { it.redo }, "search" to { it.quickSearch }, "preferences" to { it.preferences }, "shortcuts" to { it.shortcuts },
            "about" to { it.about }, "quit" to { it.quit }, "feedback" to { it.feedback }, "file manager" to { it.showInFileManager },
        )

        /** The row of the window's menu [name] names; null where it has none. */
        fun row(name: String, of: HostMenu): MenuItem? = ROWS[name]?.invoke(of)
    }
}
