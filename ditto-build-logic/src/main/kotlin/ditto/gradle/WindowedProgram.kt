package ditto.gradle

import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.konan.target.KonanTarget

/**
 * A native program that opens windows and has no console of its own: on Windows linked for the GUI subsystem, so it
 * starts with no console window beside it, as a JVM program started through javaw does. Its output still reaches a
 * terminal or a build that redirects it. Other systems have no such flag.
 */
object WindowedProgram {
    fun apply(executable: Executable) {
        if (executable.target.konanTarget == KonanTarget.MINGW_X64) executable.linkerOpts("-Wl,--subsystem,windows")
    }
}
