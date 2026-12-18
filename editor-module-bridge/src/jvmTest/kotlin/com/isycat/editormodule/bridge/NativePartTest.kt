package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NativePartTest {
    @Test fun jvmHostCallsTheNativeLibrary() = runBlocking {
        val part = ServicePart.Native(checkNotNull(System.getProperty("bridge.probe")), "editor_bridge_test")
        val service = ModuleBridge().service(CountingCodec, part)
        assertEquals("native", service.window())
        assertEquals(listOf("一", "two"), service.words("一 two"))
        assertEquals("problem", assertFailsWith<ServiceFailure> { service.fail("problem") }.message)
        assertEquals(5000, service.words("word ".repeat(5000)).size)
    }
}
