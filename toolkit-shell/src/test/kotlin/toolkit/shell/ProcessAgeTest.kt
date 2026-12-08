package toolkit.shell

import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProcessAgeTest {
    /**
     * The process started just before its JVM did: its age is the JVM's uptime and the little the launcher took, never
     * less and never a second more (Java's own start instant on Linux was 254 ms early on 12-02, rounded to the boot's
     * second). The launcher's part is the system's time to make the process and load the JVM: 250 ms on a busy Windows CI
     * runner (12-08).
     */
    @Test
    fun theProcessIsAsOldAsItsJvmAndItsLauncher() {
        val uptime = ManagementFactory.getRuntimeMXBean().uptime
        val age = assertNotNull(ProcessAge.millis())
        val after = ManagementFactory.getRuntimeMXBean().uptime
        assertTrue(age >= uptime - 20, "process $age ms old, its JVM $uptime ms")
        assertTrue(age <= after + 1000, "process $age ms old, its JVM $after ms")
    }
}
