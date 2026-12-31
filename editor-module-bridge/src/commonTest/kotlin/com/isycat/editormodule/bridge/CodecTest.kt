package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A service's calls as messages, on every target: a client and its dispatch meet through bytes alone. */
class CodecTest {
    private val counting = object : Counting {
        override suspend fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }

        override suspend fun fail(message: String): Int = error(message)

        override suspend fun hold(): Int = kotlinx.coroutines.awaitCancellation()

        override suspend fun cancelled(count: Int) = count

        override suspend fun held(count: Int) = count

        override suspend fun window() = "headless"

        override suspend fun classPath() = emptyList<String>()
        override suspend fun loads() = true
        override suspend fun draw() = error("unused")
        override suspend fun startApart(command: List<String>) = false
    }

    private val calls = ServiceCalls { method, request ->
        MessageWriter().also { CountingCodec.dispatch(counting, method, MessageReader(request), it) }.toBytes()
    }

    @Test
    fun aCallGoesThroughItsMessages() = runTest {
        assertEquals(listOf("one", "two", "drei", "四"), CountingCodec.client(calls).words(" one two  drei 四"))
    }

    @Test
    fun messagesKeepEveryKindOfValue() {
        val bytes = MessageWriter().apply {
            int(-7); long(Long.MAX_VALUE); boolean(true); string("é\u0000x"); bytes(byteArrayOf(1, 2, 3)); list(listOf(1, 2)) { int(it) }
        }.toBytes()
        val read = MessageReader(bytes)
        assertEquals(-7, read.int())
        assertEquals(Long.MAX_VALUE, read.long())
        assertEquals(true, read.boolean())
        assertEquals("é\u0000x", read.string())
        assertEquals(listOf<Byte>(1, 2, 3), read.bytes().toList())
        assertEquals(listOf(1, 2), read.list { int() })
        assertTrue(read.atEnd)
    }

    @Test
    fun nativeCallsRoundTripAndReportFailures() = runTest {
        val client = nativeClient(CountingCodec) { nativeReply(CountingCodec, counting, it) }
        assertEquals(listOf("one", "四"), client.words("one 四"))
        val failure = kotlin.test.assertFailsWith<com.isycat.editormodule.services.ServiceFailure> { client.fail("failed") }
        assertEquals("failed", failure.message)
    }

    @Test
    fun nativeCallsCheckTheServiceVersionBeforeDispatch() = runTest {
        val other = object : com.isycat.editormodule.services.ServiceCodec<Counting> by CountingCodec {
            override val version = CountingCodec.version + 1
        }
        val client = nativeClient(other) { nativeReply(CountingCodec, counting, it) }
        val failure = kotlin.test.assertFailsWith<com.isycat.editormodule.services.ServiceFailure> { client.words("one") }
        kotlin.test.assertTrue(failure.message.orEmpty().contains("was asked for"))
    }
}
