package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val HOLD = 2
private const val CANCELLED = 3

class BridgeServerTest {
    private val ids = java.util.concurrent.atomic.AtomicLong(2_000_000)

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
        var id = 0L
        val counting = CountingCodec.client(ServiceCalls { method, request -> BridgeMessages.result(BridgeServer.call(handle, method, ++id, request)) })
        assertEquals(listOf("a", "b", "java 21"), counting.words("a b"))
        val failure = assertFailsWith<ServiceFailure> { counting.fail("no count") }
        assertEquals("no count", failure.message)
        assertTrue("JvmCounting.fail" in failure.detail, failure.detail)
    }

    @Test
    fun aCallIsCancelledWhileItRunsOrBeforeItStarts() {
        val opening = BridgeMessages.Opening(CountingCodec::class.qualifiedName!!, CountingCodec.id, CountingCodec.version, COUNTING_IMPLEMENTATION, emptyList())
        val handle = BridgeMessages.handle(BridgeMessages.result(BridgeServer.open(BridgeMessages.opening(opening))))
        val hold = MessageWriter().toBytes()
        val before = cancelledSoFar(handle)
        // Cancelled as it runs, on another thread: the call ends, its reply a failure.
        val running = java.util.concurrent.CompletableFuture.supplyAsync { BridgeServer.call(handle, HOLD, 1_000_001, hold) }
        assertEquals(before + 1, waitForHoldThenCancel(handle, 1_000_001, before))
        assertFailsWith<ServiceFailure> { BridgeMessages.result(running.get()) }
        // Cancelled before it starts: it ends as it starts.
        BridgeServer.cancel(1_000_002)
        assertFailsWith<ServiceFailure> { BridgeMessages.result(BridgeServer.call(handle, HOLD, 1_000_002, hold)) }
        assertEquals(before + 2, cancelledSoFar(handle, before + 2))
    }

    /** Cancels call [id], started or not yet, and waits for the holds cancelled to pass [before]: their number. */
    private fun waitForHoldThenCancel(handle: Int, id: Long, before: Int): Int {
        val counted = java.util.concurrent.CompletableFuture.supplyAsync { cancelledSoFar(handle, before + 1) }
        BridgeServer.cancel(id)
        return counted.get()
    }

    private fun cancelledSoFar(handle: Int, atLeast: Int = 0): Int =
        MessageReader(BridgeMessages.result(BridgeServer.call(handle, CANCELLED, ids.incrementAndGet(), MessageWriter().apply { int(atLeast) }.toBytes()))).int()

    @Test
    fun aPartOfAnotherVersionSaysSo() {
        val opening = BridgeMessages.Opening(CountingCodec::class.qualifiedName!!, CountingCodec.id, 2, COUNTING_IMPLEMENTATION, emptyList())
        val failure = assertFailsWith<ServiceFailure> { BridgeMessages.result(BridgeServer.open(BridgeMessages.opening(opening))) }
        assertEquals("${CountingCodec.id} 2 was asked for, and its part is ${CountingCodec.id} 1", failure.message)
    }
}
