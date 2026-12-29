package com.isycat.editormodule.frame

import com.isycat.editormodule.Carried
import com.isycat.editormodule.LetGo
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath

/** What a desktop hands over by its [paths], the directories among them told from the files on the disk; or [text] where there are none. */
internal class PathsCarried(paths: List<FilePath>, text: String?) {
    val letGo: LetGo
    val carried: Carried

    init {
        val (directories, files) = paths.partition { runCatching { Disk.kind(it) }.getOrNull() == FileKind.DIRECTORY }
        letGo = LetGo(files, directories, text?.takeIf { paths.isEmpty() })
        carried = Carried(files, directories, text = letGo.text != null)
    }
}
