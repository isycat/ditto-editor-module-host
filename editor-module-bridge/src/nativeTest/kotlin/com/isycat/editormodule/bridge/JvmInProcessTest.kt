@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.posix.getenv
import kotlin.native.OsFamily
import kotlin.native.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** A native host's call into a JVM it starts inside itself: this module's JVM classes and its tests' (the build gives them). */
class JvmInProcessTest {
    // Coroutines, which every call needs, come as a program's plugin's jar does: added once the JVM has started.
    private val added = given.filter { "kotlinx-coroutines-core" in it }
    private val classPath = given - added.toSet()

    // The process's one JVM starts with the options of the bridge that first needs it: the same in every test.
    private val bridge = ModuleBridge(options = listOf("-Dcounting.mark=given", "-Xmx256m"), added = added)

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

    /**
     * The JVM started inside a native program opens its own windows (AWT): the native start of a program whose
     * windows are the JVM's (docs/module-bridge.md). Where there is no display (Linux without DISPLAY), it says so.
     */
    @Test
    fun theJvmInsideANativeProgramOpensItsOwnWindows() = runBlocking {
        // macOS: AWT runs on AppKit's main thread, which a native program holds (here, blocked in this test) until it
        // hands it to the JVM; that hand-over is not built yet, and AWT waits for it for good. Windows and Linux only.
        if (Platform.osFamily == OsFamily.MACOSX) return@runBlocking
        val counting = bridge.service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        val hasDisplay = Platform.osFamily != OsFamily.LINUX || getenv("DISPLAY")?.toKString().orEmpty().isNotEmpty()
        val took = measureTime { assertEquals(if (hasDisplay) "shown" else "headless", counting.window()) }
        println("AWT window opened and shown inside the native program in $took")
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

    /** What waits in the JVM for something to happen (a build read again) is a call of its own each time: many at once. */
    @Test
    fun manyLongCallsHoldBackNoOther() = runBlocking {
        val counting = bridge.service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        val started = counting.held(0)
        val holding = List(16) { launch(Dispatchers.Default) { counting.hold() } }
        withTimeout(30.seconds) { counting.held(started + 16) }
        assertEquals(listOf("a", "java 21", "given"), counting.words("a"))
        assertTrue(counting.loads(), "the thread of a call made while others are held has a class loader")
        holding.forEach { it.cancelAndJoin() }
    }

    @Test
    fun jarsAddedOnceTheJvmHasStartedAreAtTheEndOfItsClassPath() = runBlocking {
        assertEquals(1, added.size, "one coroutines jar among $given")
        val counting = bridge.service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        assertEquals(classPath + added, counting.classPath())
    }

    private companion object {
        val given = checkNotNull(getenv("DITTO_BRIDGE_TEST_CLASS_PATH")?.toKString()) { "the build gives the JVM part's class path" }.lines()
    }
}
