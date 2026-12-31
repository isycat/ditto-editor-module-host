package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.call

/** A service for the tests: words counted in a text, a failure on asking, and a call that runs until cancelled. */
interface Counting {
    suspend fun words(text: String): List<String>

    suspend fun fail(message: String): Int

    /** Runs until cancelled; never returns. */
    suspend fun hold(): Int

    /** Returns once at least [count] [hold]s have been cancelled where they ran: their number. */
    suspend fun cancelled(count: Int): Int

    /** Returns once at least [count] [hold]s have started where they run: their number. */
    suspend fun held(count: Int): Int

    /**
     * Opens a window of its runtime's own toolkit (AWT in the JVM) off the screen, waits until it shows, and closes it:
     * "shown", or "headless" where the runtime has no display.
     */
    suspend fun window(): String

    /** The class path its runtime says it has. */
    suspend fun classPath(): List<String>

    /** Whether the thread its call runs on has a class loader of its own to load by, as every thread Java starts has. */
    suspend fun loads(): Boolean

    /** Has a thread of its runtime draw with OpenGL from now on, without end: "drawing" once it does, or why it can't. */
    suspend fun draw(): String

    /** Has its runtime start [command] as the person's own, which outlives the program. */
    suspend fun startApart(command: List<String>): Boolean
}

object CountingCodec : ServiceCodec<Counting> {
    override val id = "com.isycat.editormodule.bridge.Counting"
    override val version = 1

    private const val WORDS = 0
    private const val FAIL = 1
    private const val HOLD = 2
    private const val CANCELLED = 3
    private const val HELD = 4
    private const val WINDOW = 5
    private const val CLASS_PATH = 6
    private const val LOADS = 7
    private const val DRAW = 8
    private const val START_APART = 9

    override fun client(calls: ServiceCalls): Counting = object : Counting {
        override suspend fun words(text: String) = calls.call(WORDS, { string(text) }) { list { string() } }

        override suspend fun fail(message: String) = calls.call(FAIL, { string(message) }) { int() }

        override suspend fun hold() = calls.call(HOLD, {}) { int() }

        override suspend fun cancelled(count: Int) = calls.call(CANCELLED, { int(count) }) { int() }

        override suspend fun held(count: Int) = calls.call(HELD, { int(count) }) { int() }

        override suspend fun window() = calls.call(WINDOW, {}) { string() }

        override suspend fun classPath() = calls.call(CLASS_PATH, {}) { list { string() } }

        override suspend fun loads() = calls.call(LOADS, {}) { boolean() }

        override suspend fun draw() = calls.call(DRAW, {}) { string() }

        override suspend fun startApart(command: List<String>) = calls.call(START_APART, { list(command) { string(it) } }) { boolean() }
    }

    override suspend fun dispatch(service: Counting, method: Int, request: MessageReader, reply: MessageWriter) = when (method) {
        WORDS -> reply.list(service.words(request.string())) { string(it) }
        FAIL -> reply.int(service.fail(request.string()))
        HOLD -> reply.int(service.hold())
        CANCELLED -> reply.int(service.cancelled(request.int()))
        HELD -> reply.int(service.held(request.int()))
        WINDOW -> reply.string(service.window())
        CLASS_PATH -> reply.list(service.classPath()) { string(it) }
        LOADS -> reply.boolean(service.loads())
        DRAW -> reply.string(service.draw())
        START_APART -> reply.boolean(service.startApart(request.list { string() }))
        else -> error("Counting has no call $method")
    }
}

/** The implementation the JVM part makes, by its name. */
const val COUNTING_IMPLEMENTATION = "com.isycat.editormodule.bridge.JvmCounting"
