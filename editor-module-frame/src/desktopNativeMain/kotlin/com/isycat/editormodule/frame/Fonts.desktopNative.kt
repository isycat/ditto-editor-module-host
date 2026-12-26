package com.isycat.editormodule.frame

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import com.isycat.compose.ditto.DittoFonts
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.ui.interfaceFonts
import toolkit.ui.useDittoFonts
import toolkit.ui.useSymbolFont
import kotlin.experimental.ExperimentalNativeApi

/**
 * The interface's fonts, read before its first frame from beside the program, where its build lays them: Toolkit Symbols as
 * `fonts/toolkit-symbols.ttf` (from toolkit-widgets' jar) and the ditto design's as `ditto-fonts/` (from compose-lib-ditto's).
 * The system's own fonts are drawn for what is not there.
 */
@OptIn(ExperimentalNativeApi::class)
internal fun readFonts() {
    val beside = programDirectory() ?: return
    fun read(path: FilePath): ByteArray = runBlocking { systemHost.files.read(path) }
    val symbols = runCatching { read(beside.resolve("fonts/toolkit-symbols.ttf")).also(::useSymbolFont) }.getOrNull()
    runCatching { useDittoFonts { read(beside.resolve("ditto-fonts/$it")) } }
    if (Platform.osFamily == OsFamily.WINDOWS) openAhead(interfaceFonts.sans, symbols)
}

/**
 * Opens [sans] and the [symbols] on another thread while the window is made. Windows takes 7 to 10 ms for its first fonts,
 * which its window would show later by. Compose keeps a font opened from the same bytes for every thread, and a first frame
 * that is there sooner waits for it, so no text is drawn in another font. What fails here is opened by the frame as before.
 */
@OptIn(InternalComposeUiApi::class)
private fun openAhead(sans: FontFamily, symbols: ByteArray?) {
    // The window does so as it is made, which may be later than the other thread needs it. Twice is no harm.
    registerSkikoComposeImplementation()
    CoroutineScope(Dispatchers.Default).launch {
        runCatching {
            val fonts = createFontFamilyResolver()
            fonts.resolve(sans)
            symbols?.let { fonts.resolve(FontFamily(Font("Toolkit Symbols", it))) }
        }
    }
}
