package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.PlatformManager
import javax.inject.Inject

/**
 * Compiles C [sources] for one Kotlin/Native target ([konanTarget]) with Kotlin/Native's own clang, as it compiles its
 * own C, into [outputDir]'s `lib<library>.a`, which a cinterop of the target links in (`staticLibraries`, with the
 * directory as its `-libraryPath`). The target's toolchain is fetched as Kotlin/Native fetches it for its own compiles:
 * a native program's C needs no other compiler (no Zig) on any machine that builds the target.
 */
@CacheableTask
abstract class KonanClangLibrary @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input abstract val konanTarget: Property<String>
    @get:Input abstract val konanHome: Property<String>
    @get:Input abstract val library: Property<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    /** Headers the sources include, from their directories. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val includes: ConfigurableFileCollection
    @get:Input abstract val flags: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compile() {
        val dir = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val platform = PlatformManager(konanHome.get()).let { it.platform(it.targetByName(konanTarget.get())) }
        platform.downloadDependencies()
        val tool = konanHome.get() + "/bin/run_konan" + if (HostManager.hostIsMingw) ".bat" else ""
        val includeDirs = includes.files.map { if (it.isDirectory) it else it.parentFile }.distinct().flatMap { listOf("-I", it.absolutePath) }
        val files = sources.files.sortedBy { it.name }
        // clang's arguments in a response file: run_konan.bat splits an argument at its '=' (-std=c11).
        val arguments = listOf("-O2", "-fPIC", "-c") + flags.get() + includeDirs + files.map { it.absolutePath }
        val responseFile = dir.resolve("clang.rsp")
        responseFile.writeText(arguments.joinToString("\n") { "\"" + it.replace('\\', '/') + "\"" })
        exec.exec {
            workingDir = dir
            commandLine(tool, "clang", "clang", konanTarget.get(), "@" + responseFile.absolutePath.replace('\\', '/'))
        }
        exec.exec {
            workingDir = dir
            commandLine(listOf(tool, "llvm", "llvm-ar", "rcs", "lib${library.get()}.a") + files.map { it.nameWithoutExtension + ".o" })
        }
    }

    companion object {
        /**
         * Each native target of [project] gets [library] compiled from [sources] by [configure]'s task, linked in through
         * its cinterop [cinterop] (whose definition names `staticLibraries = lib<library>.a`). A target is compiled only
         * where the host builds it, as the plugin's own tasks.
         */
        fun register(project: Project, cinterop: String, library: String, configure: KonanClangLibrary.() -> Unit) {
            val version = project.getKotlinPluginVersion()
            val host = when {
                HostManager.hostIsMingw -> "windows-x86_64"
                HostManager.hostIsMac -> "macos-aarch64"
                else -> "linux-x86_64"
            }
            val home = project.providers.gradleProperty("kotlin.native.home")
                .orElse(
                    project.providers.environmentVariable("KONAN_DATA_DIR").orElse("${System.getProperty("user.home")}/.konan")
                        .map { "$it/kotlin-native-prebuilt-$host-$version" },
                )
            project.extensions.getByType(KotlinMultiplatformExtension::class.java).targets.withType(KotlinNativeTarget::class.java).configureEach {
                val target = this
                val out = project.layout.buildDirectory.dir("c/${target.konanTarget.name}")
                val compile = project.tasks.register("compile${library.split('-').joinToString("") { it.replaceFirstChar(Char::uppercase) }}${target.name.replaceFirstChar(Char::uppercase)}", KonanClangLibrary::class.java) {
                    description = "Compiles lib$library.a for ${target.konanTarget.name} with Kotlin/Native's clang."
                    konanTarget.set(target.konanTarget.name)
                    konanHome.set(home)
                    this.library.set(library)
                    outputDir.set(out)
                    val buildable = HostManager().isEnabled(target.konanTarget)
                    onlyIf { buildable }
                    // Kotlin/Native (its clang among it) provisioned first, as the plugin does for its own native tasks.
                    dependsOn("downloadKotlinNativeDistribution")
                    configure()
                }
                target.compilations.getByName("main").cinterops.named(cinterop) {
                    extraOpts("-libraryPath", out.get().asFile.path)
                    project.tasks.named(interopProcessingTaskName) { dependsOn(compile) }
                }
            }
        }
    }
}
