package com.isycat.editormodule.frame

import com.isycat.compose.ditto.FileKind
import com.isycat.editormodule.extension.SaveType
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.SaveChoice
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.FrontFileDialogs

/**
 * Where a desktop program on the host asks which file to open, where to save and which directory to work in: the drawn
 * file dialog, in the window in use ([FrontFileDialogs], which says when the system's own is asked instead). [runEditor]
 * takes it by itself; a program that makes its [com.isycat.editormodule.host.EditorSession] gives it to that.
 */
object WindowDialogs : HostDialogs {
    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
        FrontFileDialogs.openFile(title, directory, patterns, description)

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        FrontFileDialogs.saveFile(title, suggested, patterns, description)

    override suspend fun saveAs(title: String, suggested: FilePath, types: List<SaveType>, type: SaveType): SaveChoice? {
        val kinds = types.map { FileKind(it.name.loc, it.extensions.map { ending -> ".$ending" }, it.about.loc, it.intoEmpty) }
        val chosen = FrontFileDialogs.saveAs(title, suggested, kinds, kinds[types.indexOf(type)]) ?: return null
        return SaveChoice(chosen.file, types[kinds.indexOf(chosen.kind)])
    }

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = FrontFileDialogs.chooseDirectory(title, directory)
}
