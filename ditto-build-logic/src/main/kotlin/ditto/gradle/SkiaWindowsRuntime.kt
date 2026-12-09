package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.KonanTarget
import javax.inject.Inject

/**
 * Skia on Windows native: compose-native's skiko library for mingwX64 calls skiko's bridges and Skia in a DLL of their
 * own (compose-native/skia-windows), published beside it as its `runtime` zip with ICU's data. Each Windows program and
 * test a project links gets the two beside it, from the skiko the program resolved, as Windows loads a DLL from beside
 * the program.
 */
object SkiaWindowsRuntime {
    private const val CONFIGURATION = "skiaWindowsRuntime"

    /** Adds the runtime to [project]'s Windows binaries, once however many times it is asked. */
    fun apply(project: Project) = project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
        if (project.configurations.findByName(CONFIGURATION) != null) return@withId
        val runtime = project.configurations.create(CONFIGURATION) {
            isCanBeConsumed = false
            isTransitive = false
            // The version the program's own skiko resolved to: its Windows library and its DLL are one build.
            withDependencies {
                val skiko = project.configurations.findByName("mingwX64CompileKlibraries")
                    ?.incoming?.resolutionResult?.allComponents
                    ?.firstOrNull { it.moduleVersion?.group == "com.isycat.compose" && it.moduleVersion?.name == "skiko-mingwx64" }
                    ?.moduleVersion?.version ?: return@withDependencies
                add(project.dependencies.create("com.isycat.compose:skiko-mingwx64:$skiko:runtime@zip"))
            }
        }
        val operations = project.objects.newInstance(Operations::class.java)
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).targets
            .withType(KotlinNativeTarget::class.java)
            .matching { it.konanTarget == KonanTarget.MINGW_X64 }
            .configureEach {
                binaries.all {
                    val directory = outputDirectory
                    linkTaskProvider.configure {
                        val zips = runtime.incoming.files
                        inputs.files(zips)
                        doLast {
                            for (zip in zips) operations.files.copy {
                                from(operations.archives.zipTree(zip))
                                into(directory)
                            }
                        }
                    }
                }
            }
    }

    /** The services a link task's last step copies with, which the configuration cache keeps. */
    interface Operations {
        @get:Inject val files: FileSystemOperations
        @get:Inject val archives: ArchiveOperations
    }
}
