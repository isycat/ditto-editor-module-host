package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A program started for the person runs as from a terminal: nothing moonshine's launchers set for the app reaches it. */
class PersonsEnvironmentTest {
    @Test
    fun theLaunchersVariablesAreLeftOut() {
        val app = mapOf("PATH" to "/usr/bin", "JAVA_HOME" to "/jdk", "TOOLKIT_SINGLE_FILE" to "/apps/ide", "TOOLKIT_SPLASH" to "1 2", "_JPACKAGE_LAUNCHER" to "x")
        assertEquals(mapOf("PATH" to "/usr/bin", "JAVA_HOME" to "/jdk"), PersonsEnvironment.of(app))
        val builder = PersonsEnvironment.applyTo(ProcessBuilder("true").also { it.environment()["TOOLKIT_LAUNCHED"] = "1 2" })
        assertFalse("TOOLKIT_LAUNCHED" in builder.environment())
    }
}
