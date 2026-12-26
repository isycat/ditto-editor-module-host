package com.isycat.editormodule.frame

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import com.isycat.compose.ditto.DittoFonts
import com.isycat.editormodule.host.systemHost
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, androidx.compose.ui.InternalComposeUiApi::class)
internal fun readFonts() {
    val beside = programDirectory() ?: return
    fun read(path: FilePath): ByteArray = runBlocking { systemHost.files.read(path) }
    var symbols: ByteArray? = null
    runCatching { useSymbolFont(read(beside.resolve("fonts/toolkit-symbols.ttf")).also { symbols = it }) }
    runCatching { useDittoFonts { read(beside.resolve("ditto-fonts/$it")) } }
    val trial = platform.posix.getenv("DITTO_TRIAL")?.toKString() ?: "0"
    if (trial == "0") return
    val fonts = toolkit.ui.interfaceFonts
    androidx.compose.ui.platform.registerSkikoComposeImplementation()
    CoroutineScope(Dispatchers.Default).launch {
        val ahead = createFontFamilyResolver()
        val begun = kotlin.time.TimeSource.Monotonic.markNow()
        ahead.resolve(fonts.sans)
        val one = begun.elapsedNow()
        symbols?.let { ahead.resolve(FontFamily(Font("Toolkit Symbols", it))) }
        if (trial == "2") ahead.resolve(fonts.mono)
        println("fonts ahead: sans $one, all ${begun.elapsedNow()}")
    }
}
