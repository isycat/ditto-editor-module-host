@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** A native host's call into a JVM it starts inside itself: this module's JVM classes and its tests' (the build gives them). */
class JvmInProcessTest {
    private val classPath = checkNotNull(getenv("DITTO_BRIDGE_TEST_CLASS_PATH")?.toKString()) { "the build gives the JVM part's class path" }.lines()

    @Test
    fun aNativeHostCallsItsJvmPartInAJvmItStarts() = runBlocking {
        val counting = ModuleBridge().service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        val first = measureTime { assertEquals(listOf("one", "two", "java 21"), counting.words("one two")) }
        val later = measureTime { repeat(1000) { counting.words("a b c") } }
        println("JVM started and first call: $first; each later call: ${later / 1000}")
        val failure = runCatching { counting.fail("no count") }.exceptionOrNull() as ServiceFailure
        assertEquals("no count", failure.message)
        assertTrue("JvmCounting.fail" in failure.detail, failure.detail)
    }
}
