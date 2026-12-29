package com.isycat.editormodule.host

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which runs of a program still run, asked of real processes: another one that runs keeps its work, one that ended does not. */
class RunsTest {
    @Test
    fun anotherProcessRunsUntilItEndsByEitherHostsName() = runBlocking {
        val java = ProcessHandle.current().info().command().get()
        val other = ProcessBuilder(java, "-version").start().also { it.waitFor() }
        val ended = processRunName(other.pid())
        assertEquals(false, systemRuns.running(ended, null))

        val parent = ProcessHandle.current().parent().orElse(null) ?: return@runBlocking
        val started = parent.info().startInstant().orElse(null) ?: return@runBlocking
        for (name in listOf(processRunName(parent.pid()), "${parent.pid()}")) {
            assertEquals(true, systemRuns.running(name, "$started"), name)
            assertEquals(false, systemRuns.running(name, "${started.minusSeconds(60)}"), "$name, a run before it with its id")
        }
    }
}
