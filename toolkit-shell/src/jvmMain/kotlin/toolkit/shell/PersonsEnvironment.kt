package toolkit.shell

/**
 * The environment a program started for the person gets (their file manager, code editor, a Gradle build of their
 * project): this app's, but for what its own launchers set for it alone, so the program runs as it would from a
 * terminal at the same directory.
 */
object PersonsEnvironment {
    /**
     * What the single-file launcher (toolkit-single-native, single.c and single_posix.c) sets for the app it
     * starts, jpackage's launcher for the JVM it starts, and a native program for the JVM inside it (OwnProcesses).
     */
    val LAUNCHERS: Set<String> = setOf("TOOLKIT_LAUNCHED", "TOOLKIT_SPLASH", "TOOLKIT_SPLASH_TIMES", "TOOLKIT_SINGLE_FILE", "TOOLKIT_LAUNCH_RECORD", "TOOLKIT_KEEPER", "_JPACKAGE_LAUNCHER")

    /** [environment] without [LAUNCHERS]. */
    fun of(environment: Map<String, String> = System.getenv()): Map<String, String> = environment.filterKeys { it !in LAUNCHERS }

    /** [builder], to start with the person's environment. */
    fun applyTo(builder: ProcessBuilder): ProcessBuilder = builder.also { it.environment().keys.removeAll(LAUNCHERS) }
}
