package com.isycat.editormodule.extension

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditorModuleApiTest {
    @Test
    fun aHostRunsModulesOfItsMajorUpToItsMinor() {
        assertTrue(EditorModuleApi.runs("0.7", host = "0.7"))
        assertTrue(EditorModuleApi.runs("0.6", host = "0.7"))
        assertFalse(EditorModuleApi.runs("0.8", host = "0.7"), "a module newer than the host")
        assertFalse(EditorModuleApi.runs("1.0", host = "0.7"), "another major")
        assertFalse(EditorModuleApi.runs("0.7.1", host = "0.7"), "not major.minor")
        assertFalse(EditorModuleApi.runs("", host = "0.7"))
    }
}
