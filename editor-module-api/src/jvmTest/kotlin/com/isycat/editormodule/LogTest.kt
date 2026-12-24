package com.isycat.editormodule

import androidx.compose.runtime.snapshots.Snapshot
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

class LogTest {
    /** The program's console may be made by whoever first says something, while a window's first frame composes. */
    @Test
    fun aConsoleAnotherThreadMakesDuringACompositionIsReadInIt() {
        val composition = Snapshot.takeMutableSnapshot()
        try {
            lateinit var log: Log
            thread { log = Log() }.join()
            assertEquals(emptyList(), composition.enter { log.entries })
        } finally {
            composition.dispose()
        }
    }
}
