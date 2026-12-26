package com.isycat.editormodule.frame

import com.isycat.compose.ditto.DittoFonts
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.ui.useDittoFonts
import toolkit.ui.useSymbolFont

/**
 * The interface's fonts, read before its first frame from beside the program, where its build lays them: Toolkit Symbols as
 * `fonts/toolkit-symbols.ttf` (from toolkit-widgets' jar) and the ditto design's as `ditto-fonts/` (from compose-lib-ditto's).
 * The system's own fonts are drawn for what is not there.
 */
internal fun readFonts() {
    val beside = programDirectory() ?: return
    fun read(path: FilePath): ByteArray = runBlocking { systemHost.files.read(path) }
    runCatching { useSymbolFont(read(beside.resolve("fonts/toolkit-symbols.ttf"))) }
    runCatching { useDittoFonts { read(beside.resolve("ditto-fonts/$it")) } }
}
