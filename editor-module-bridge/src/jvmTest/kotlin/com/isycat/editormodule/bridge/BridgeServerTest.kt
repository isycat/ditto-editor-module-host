package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BridgeServerTest {
    @Test
    fun aJvmHostCallsItsJvmPartDirectly() = runTest {
        val counting = ModuleBridge().service(CountingCodec, ServicePart.Jvm(emptyList(), COUNTING_IMPLEMENTATION))
        assertTrue(counting is JvmCounting)
        assertEquals(listOf("one", "two", "java 21"), counting.words("one  two"))
    }

    @Test
    fun theServerCarriesCallsAndFailuresAsANativeHostSendsThem() = runTest {
        val opening = BridgeMessages.Opening(CountingCodec::class.qualifiedName!!, CountingCodec.id, CountingCodec.version, COUNTING_IMPLEMENTATION, emptyList())
        val handle = BridgeMessages.handle(BridgeMessages.result(BridgeServer.open(BridgeMessages.opening(opening))))
        val counting = CountingCodec.client(ServiceCalls { method, request -> BridgeMessages.result(BridgeServer.call(handle, method, request)) })
        assertEquals(listOf("a", "b", "java 21"), counting.words("a b"))
        val failure = assertFailsWith<ServiceFailure> { counting.fail("no count") }
        assertEquals("no count", failure.message)
        assertTrue("JvmCounting.fail" in failure.detail, failure.detail)
    }

    @Test
    fun aPartOfAnotherVersionSaysSo() {
        val opening = BridgeMessages.Opening(CountingCodec::class.qualifiedName!!, CountingCodec.id, 2, COUNTING_IMPLEMENTATION, emptyList())
        val failure = assertFailsWith<ServiceFailure> { BridgeMessages.result(BridgeServer.open(BridgeMessages.opening(opening))) }
        assertEquals("${CountingCodec.id} 2 was asked for, and its part is ${CountingCodec.id} 1", failure.message)
    }
}
