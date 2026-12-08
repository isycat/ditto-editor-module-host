package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.FileTree
import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.process.CommandLineArgumentProvider
import javax.inject.Inject

/**
 * What a task's actions copy, delete, unpack and gather files with, injected, so an action reaches no project (nor the build
 * script it was written in) as it runs, and the configuration cache keeps the task. Taken while the task is configured
 * ([fileServices]) and used in its actions in place of the project's `copy`, `delete` and `fileTree`.
 */
abstract class FileServices @Inject constructor(val fs: FileSystemOperations, val objects: ObjectFactory, val archives: ArchiveOperations) {
    /** The files under [dir] that [include] matches, as `project.fileTree(dir) { include(...) }`. */
    fun tree(dir: Any, vararg include: String): FileTree = tree(dir, include.asList())

    /** The files under [dir] that [include] matches. */
    fun tree(dir: Any, include: Iterable<String>): FileTree = objects.fileTree().from(dir).matching { include(include) }

    /** Deletes [paths], as `project.delete`. */
    fun delete(vararg paths: Any) {
        fs.delete { delete(*paths) }
    }

    /** Copies [from] into [into], as `project.copy { from(from); into(into) }`. */
    fun copy(from: Any, into: Any) {
        fs.copy { from(from); into(into) }
    }
}

/** This project's [FileServices], for a task's actions. */
val Project.fileServices: FileServices get() = objects.newInstance(FileServices::class.java)


/**
 * A system property naming [files] as a path (`-D<name>=<a>:<b>`), for a JVM a task starts, with the files its input:
 * a class of its own, so a task holding it reaches no build script and the configuration cache keeps the task.
 */
class PathProperty(@get:Input val name: String, @get:Classpath val files: FileCollection) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-D$name=${files.asPath}")
}

/** A JVM agent ([jar], one file) for a JVM a task starts (`-javaagent:<jar>`), the jar its input, as [PathProperty]. */
class JavaAgent(@get:Classpath val jar: FileCollection) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-javaagent:${jar.singleFile.absolutePath}")
}
