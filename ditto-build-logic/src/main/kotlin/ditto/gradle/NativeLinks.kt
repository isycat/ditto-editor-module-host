package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeLink

/**
 * As many Kotlin/Native links at once as Gradle's heap holds, [LINK_BYTES] each. The compiler links in Gradle's own
 * process, its heap shared: one release link of the desktop program, with the build around it, fits in 1.5 GB, but four
 * links at once (a program's debug and release, two test programs) ran that heap out (12-09, Linux), as three did a
 * 4 GB one on the macOS runner. Without a bound, how many start together follows the machine's processor count, not
 * its memory.
 */
abstract class NativeLinks : BuildService<BuildServiceParameters.None> {
    companion object {
        /** What one link takes of the heap, with room: the desktop program's release link and its build fit in 1.5 GB. */
        private const val LINK_BYTES = 2L shl 30

        fun apply(project: Project) {
            val holds = (Runtime.getRuntime().maxMemory() / LINK_BYTES).toInt().coerceAtLeast(1)
            val links = project.gradle.sharedServices.registerIfAbsent("kotlinNativeLinks", NativeLinks::class.java) { maxParallelUsages.set(holds) }
            project.tasks.withType(KotlinNativeLink::class.java).configureEach { usesService(links) }
        }
    }
}
