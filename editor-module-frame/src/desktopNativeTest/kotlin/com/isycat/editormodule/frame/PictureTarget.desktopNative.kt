@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.NativeHost
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import toolkit.files.FilePath

internal actual val TARGET = "native"

internal actual fun pictureDirectory(): FilePath = FilePath.of(getenv("FRAME_PICTURES")!!.toKString())

// The fonts a native program reads from beside itself (readFonts), read here from where the build has them.
internal actual fun testPlatform(): HostPlatform = NativeHost(Dispatchers.Unconfined).also { host ->
    val font = FilePath.of(getenv("TOOLKIT_SYMBOLS")!!.toKString())
    toolkit.ui.useSymbolFont(runBlocking { host.files.read(font) })
    val ditto = FilePath.of(getenv("DITTO_FONTS")!!.toKString())
    toolkit.ui.useDittoFonts { file -> runBlocking { host.files.read(ditto.resolve("ditto-fonts/$file")) } }
}
