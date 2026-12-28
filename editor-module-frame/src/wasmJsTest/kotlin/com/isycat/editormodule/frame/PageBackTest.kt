@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import kotlinx.browser.window
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The browser's Back while something on the page has it: heard once, and left behind where the page went back by itself. */
class PageBackTest {
    private suspend fun settled() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { delay(200) }

    @Test
    fun backIsHeardAndLeavesNoStepOfItsOwn() = runTest {
        var heard = 0
        val back = { heard++; Unit }
        window.history.replaceState(null, "", "#before")
        BackEntry.take(back)
        window.history.back()
        settled()
        assertEquals(1, heard)
        BackEntry.letGo(back)
        // Gone back by itself, and taken again before the browser has done so.
        BackEntry.take(back)
        window.history.replaceState(null, "", "#page")
        BackEntry.letGo(back)
        BackEntry.take(back)
        settled()
        assertEquals("#before", window.location.hash)
        assertEquals(1, heard)
        window.history.back()
        settled()
        assertEquals(2, heard)
        assertEquals("#before", window.location.hash)
        BackEntry.letGo(back)
    }
}
