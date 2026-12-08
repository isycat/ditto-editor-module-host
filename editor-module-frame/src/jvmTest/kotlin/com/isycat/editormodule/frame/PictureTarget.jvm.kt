package com.isycat.editormodule.frame

import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.HostPlatform
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.filePath
import kotlin.io.path.Path

internal actual val TARGET = "jvm"

internal actual fun pictureDirectory(): FilePath = Path(System.getenv("FRAME_PICTURES")!!).filePath

internal actual fun testPlatform(): HostPlatform = DesktopHost(Dispatchers.Unconfined)
