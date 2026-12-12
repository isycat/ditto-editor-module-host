@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** A native host's call into a JVM it starts inside itself: this module's JVM classes and its tests' (the build gives them). */
class JvmInProcessTest {
    private val classPath = checkNotNull(getenv("DITTO_BRIDGE_TEST_CLASS_PATH")?.toKString()) { "the build gives the JVM part's class path" }.lines()

    // The process's one JVM starts with the options of the bridge that first needs it: the same in every test.
    private val bridge = ModuleBridge(options = listOf("-Dcounting.mark=given", "-Xmx256m"))

    @Test
    fun aNativeHostCallsItsJvmPartInAJvmItStarts() = runBlocking {
        val counting = bridge.service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        val first = measureTime { assertEquals(listOf("one", "two", "java 21", "given"), counting.words("one two")) }
        val later = measureTime { repeat(1000) { counting.words("a b c") } }
        println("JVM started and first call: $first; each later call: ${later / 1000}")
        val failure = runCatching { counting.fail("no count") }.exceptionOrNull() as ServiceFailure
        assertEquals("no count", failure.message)
        assertTrue("JvmCounting.fail" in failure.detail, failure.detail)
    }

    @Test
    fun aLongCallHoldsBackNoOtherAndEndsWhenItsCallerIsCancelled() = runBlocking {
        val counting = bridge.service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        val before = counting.cancelled(0)
        val started = counting.held(0)
        val holding = launch(Dispatchers.Default) { counting.hold() }
        counting.held(started + 1)
        // Answered while the hold runs in the JVM.
        assertEquals(listOf("a", "java 21", "given"), counting.words("a"))
        holding.cancelAndJoin()
        // The hold ended in the JVM too.
        assertEquals(before + 1, counting.cancelled(before + 1))
    }
}
