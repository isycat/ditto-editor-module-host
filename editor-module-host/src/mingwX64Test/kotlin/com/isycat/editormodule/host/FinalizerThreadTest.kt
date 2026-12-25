package com.isycat.editormodule.host

import kotlin.test.Test
import kotlin.test.assertEquals

/** A Windows program on the host has Kotlin's finalizer thread before its `main`, with nothing called (EDITOR-95). */
class FinalizerThreadTest {
    @Test
    fun startedBeforeMain() = assertEquals(true, FinalizerThread.started)
}
