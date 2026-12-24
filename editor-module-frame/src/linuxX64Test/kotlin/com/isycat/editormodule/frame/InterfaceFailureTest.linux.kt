@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.frame.x11keys.test_press

internal actual val SENDS_KEYS = true

internal actual fun pressKey() = check(test_press(NativeDesktop.mainId, "a", 0, 0) != 0) { "the key was not sent" }
