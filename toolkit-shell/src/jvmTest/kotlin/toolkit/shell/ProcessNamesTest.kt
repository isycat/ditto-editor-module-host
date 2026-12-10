package toolkit.shell

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A name a process holds is listed while it holds it, and gone once it lets go or ends, a hard kill included. */
class ProcessNamesTest {
    private val prefix = "toolkit-test-${ProcessHandle.current().pid()}-"

    @Test
    fun aNameIsListedWhileHeldAndGoneOnceClosed() {
        val name = prefix + "held"
        ProcessNames.publish(name).use {
            assertEquals(listOf(name), ProcessNames.named(prefix))
        }
        assertTrue(ProcessNames.named(prefix).isEmpty(), "closed")
    }

    @Test
    fun aNameGoesWithItsProcessKilledHard() {
        val name = prefix + "child"
        val java = ProcessHandle.current().info().command().orElseThrow()
        val child = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), ProcessNamesChild::class.java.name, name)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            // The child says when it holds the name.
            val said = child.inputReader().readLine()
            assertEquals("holding $name", said)
            assertEquals(listOf(name), ProcessNames.named(prefix))
        } finally {
            child.destroyForcibly()
            assertTrue(child.waitFor(30, TimeUnit.SECONDS), "the child ended")
        }
        // The system drops it as it closes the dead process's handles, which Windows may finish just after the
        // process reads as ended: looked for until it is gone, the time it took printed.
        val ended = System.nanoTime()
        while (name in ProcessNames.named(prefix) && System.nanoTime() - ended < 10_000_000_000L) Thread.sleep(10)
        println("ProcessNames: ${name} gone ${(System.nanoTime() - ended) / 1_000_000} ms after its process ended")
        assertFalse(name in ProcessNames.named(prefix), "the system dropped the name with the process")
    }
}

/** A process that holds the name its argument gives until it is ended. */
object ProcessNamesChild {
    @JvmStatic
    fun main(args: Array<String>) {
        ProcessNames.publish(args[0])
        println("holding ${args[0]}")
        System.out.flush()
        Thread.sleep(Long.MAX_VALUE)
    }
}
