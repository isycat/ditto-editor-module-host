package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.call

/** A service for the tests: words counted in a text, and a failure on asking. */
interface Counting {
    suspend fun words(text: String): List<String>

    suspend fun fail(message: String): Int
}

object CountingCodec : ServiceCodec<Counting> {
    override val id = "com.isycat.editormodule.bridge.Counting"
    override val version = 1

    private const val WORDS = 0
    private const val FAIL = 1

    override fun client(calls: ServiceCalls): Counting = object : Counting {
        override suspend fun words(text: String) = calls.call(WORDS, { string(text) }) { list { string() } }

        override suspend fun fail(message: String) = calls.call(FAIL, { string(message) }) { int() }
    }

    override suspend fun dispatch(service: Counting, method: Int, request: MessageReader, reply: MessageWriter) = when (method) {
        WORDS -> reply.list(service.words(request.string())) { string(it) }
        FAIL -> reply.int(service.fail(request.string()))
        else -> error("Counting has no call $method")
    }
}

/** The implementation the JVM part makes, by its name. */
const val COUNTING_IMPLEMENTATION = "com.isycat.editormodule.bridge.JvmCounting"
