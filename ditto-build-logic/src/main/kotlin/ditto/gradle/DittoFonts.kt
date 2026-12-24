package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider

/**
 * The ditto design's fonts with their licences, as `ditto-fonts/` in the task's directory, from the jar of its parts
 * (compose-lib-ditto), which the JVM reads them from by itself: for what has no class path, a native program that reads them
 * from beside itself and a page that fetches them.
 */
object DittoFonts {
    /** The task that unpacks them for [project], from the version of [parts] it builds on. */
    fun files(project: Project, parts: Provider<MinimalExternalModuleDependency>): TaskProvider<Sync> {
        val jar = project.configurations.create("dittoFonts") {
            isCanBeConsumed = false
            isTransitive = false
        }
        project.dependencies.addProvider(jar.name, parts.map { project.dependencies.create("${it.module.group}:${it.module.name}-jvm:${it.version}") })
        val archives = project.objects.newInstance(Archives::class.java).archives
        return project.tasks.register("dittoFonts", Sync::class.java) {
            from(jar.elements.map { files -> files.map { archives.zipTree(it) } }) { include("ditto-fonts/**") }
            into(project.layout.buildDirectory.dir("ditto-fonts"))
        }
    }

    internal abstract class Archives {
        @get:javax.inject.Inject
        abstract val archives: org.gradle.api.file.ArchiveOperations
    }
}
