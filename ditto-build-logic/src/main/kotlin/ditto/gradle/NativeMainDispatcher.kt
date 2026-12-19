package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * kotlinx.coroutines has a Main dispatcher on the JVM, in the browser and on Apple's systems, but none on Linux or Windows
 * native: `Dispatchers.Main` there throws as it is first used, at run time, on those two systems alone. A native desktop
 * program's main thread is compose-native's `DesktopNativeMainThread.dispatcher` (or the window's own), named as such.
 * This fails, naming each file and line, on `Dispatchers.Main` in code that compiles for linuxX64 or mingwX64: the source
 * sets those targets take (common, native, Linux, Windows, posix and their shared sets) of every module that builds for
 * either. Comments are not read.
 */
@CacheableTask
abstract class NativeMainDispatcherCheck : DefaultTask() {
    /** The build scripts of the modules, which say whether a module builds for Linux or Windows native. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildScripts: ConfigurableFileCollection

    /** The Kotlin sources of the source sets Linux and Windows native compile. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val root: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val root = root.get().asFile
        val native = buildScripts.files.filter { script ->
            NATIVE_TARGET.containsMatchIn(PlatformCode.withoutComments(script.readText()))
        }.mapTo(HashSet()) { it.parentFile.canonicalFile }
        val found = sources.files.sortedBy { it.path }.filter { file ->
            generateSequence(file.parentFile) { it.parentFile }.any { it.canonicalFile in native }
        }.flatMap { file ->
            PlatformCode.withoutComments(file.readText()).lines().withIndex()
                .filter { (_, line) -> MAIN.containsMatchIn(line) }
                .map { (index, _) -> "${file.relativeTo(root).invariantSeparatorsPath}:${index + 1}" }
        }
        report.get().asFile.apply { parentFile.mkdirs() }.writeText(found.joinToString("") { "$it\n" })
        if (found.isNotEmpty()) throw GradleException(
            "Dispatchers.Main in code Linux and Windows native compile, where kotlinx.coroutines has none (it throws as it " +
                "is first used there): use the program's main-thread dispatcher.\n" + found.joinToString("\n") { "  $it" },
        )
    }

    companion object {
        private val NATIVE_TARGET = Regex("""\b(linuxX64|mingwX64)\s*\(|NativeTargets\.add\(""")
        private val MAIN = Regex("""\bDispatchers\.Main\b""")

        /** The source sets whose code Linux or Windows native compile, as their directories under `src` name them. */
        val SOURCE_SETS = listOf(
            "commonMain", "nativeMain", "nonJvmMain", "posixMain", "linuxMain", "mingwMain", "linuxX64Main", "mingwX64Main",
            "desktopNativeMain", "composeNativeMain", "skikoNativeMain", "nativeJsMain",
        )
    }
}
