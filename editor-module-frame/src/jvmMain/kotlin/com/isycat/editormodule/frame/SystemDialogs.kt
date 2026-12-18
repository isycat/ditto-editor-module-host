package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostDialogs
import toolkit.files.FilePath
import toolkit.ui.SystemFileDialogs

/** The system's own file dialogs ([SystemFileDialogs]), as a desktop program on the host asks where to open and save. */
object SystemDialogs : HostDialogs {
    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
        SystemFileDialogs.openFile(title, directory, patterns, description)

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        SystemFileDialogs.saveFile(title, suggested, patterns, description)

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = SystemFileDialogs.chooseDirectory(title, directory)
}
