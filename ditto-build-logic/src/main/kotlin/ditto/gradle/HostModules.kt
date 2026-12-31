package ditto.gradle

import org.gradle.api.GradleException
import org.gradle.api.Project
import java.io.File

/**
 * The modules that follow the host's version and can have a fix published alone (docs/github-module.md): on a host already
 * published, `-Pversion`, as the next last number of it, `-PgithubVersion`.
 */
object HostModules {
    private val RELEASE = Regex("""(\d+)\.(\d+)\.(\d+)""")

    /** Fails unless [alone] is a later last number of [host]'s own version: 0.70.1 or 0.70.2 for 0.70.0. */
    fun check(host: String, alone: String) {
        val (from, to) = listOf(host, alone).map { version ->
            RELEASE.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt)
                ?: throw GradleException("A fix of the GitHub modules alone is a release for a released host, such as 0.70.1 for 0.70.0, not $alone for $host.")
        }
        if (from.take(2) != to.take(2) || to[2] <= from[2]) {
            throw GradleException("A fix of the GitHub modules alone for host $host is ${from[0]}.${from[1]}.${from[2] + 1} or later in ${from[0]}.${from[1]}, not $alone.")
        }
    }

    /**
     * The host's module [name], as a GitHub module depends on it: this checkout's own, or, for a fix published alone, the
     * published one of the host it is for, so that the fix can use nothing that host lacks.
     */
    fun of(project: Project, name: String): Any =
        if (project.providers.gradleProperty("githubVersion").isPresent) "com.isycat:$name:${project.providers.gradleProperty("version").get()}" else project.project(":$name")

    /** Whether [project] holds any code of its own yet. */
    fun hasCode(project: Project): Boolean =
        project.file("src").listFiles().orEmpty().any { set -> set.name.endsWith("Main") && holdsKotlin(set) }

    private fun holdsKotlin(directory: File): Boolean =
        directory.listFiles().orEmpty().any { if (it.isDirectory) holdsKotlin(it) else it.name.endsWith(".kt") }

    /** The list of versions the host was published with, which a fix published alone goes out with. */
    fun publishedList(project: Project): File {
        val host = project.providers.gradleProperty("version").get()
        val list = project.configurations.detachedConfiguration(project.dependencies.create("com.isycat:ditto-versions:$host@toml"))
        return list.singleFile
    }
}
