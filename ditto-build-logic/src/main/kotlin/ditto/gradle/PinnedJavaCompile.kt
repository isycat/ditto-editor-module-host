package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Compiles Java [sources] with the pinned Java's javac ([PinnedJava]) for Java [release], into [output]: classes a
 * multi-release jar keeps for a later Java than the module's toolchain (META-INF/versions/<release>, JEP 238). The JDK
 * is installed when the task runs, never while the build is configured.
 */
@CacheableTask
abstract class PinnedJavaCompile : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    @get:Input
    abstract val release: Property<Int>

    @get:Input
    val javaVersion: String = PinnedJava.VERSION

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun compile() {
        val javac = PinnedJava.command(gradleUserHome.get().asFile, "javac")
        val directory = output.get().asFile.apply { deleteRecursively(); mkdirs() }
        val command = listOf(javac.absolutePath, "--release", release.get().toString(), "-encoding", "UTF-8", "-Xlint:all", "-Werror", "-d", directory.absolutePath) +
            (if (classpath.isEmpty) emptyList() else listOf("-cp", classpath.asPath)) + sources.files.map { it.absolutePath }
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "javac failed:\n$log" }
    }
}

/**
 * Runs the JUnit 4 tests in [testClasses] (each top-level class named `*Test`) on the pinned Java ([PinnedJava]), with
 * [classpath]: a multi-release jar's later classes tested on the Java programs ship with. The JDK is installed when the
 * task runs, so its java is never needed while the build is configured, as a Test task's is.
 */
abstract class PinnedJavaTest : DefaultTask() {
    @get:Classpath
    abstract val testClasses: ConfigurableFileCollection

    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    @get:Input
    val javaVersion: String = PinnedJava.VERSION

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun run() {
        val names = testClasses.files.filter { it.isDirectory }.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.name.endsWith("Test.class") && '$' !in it.name }
                .map { it.relativeTo(root).path.removeSuffix(".class").replace(File.separatorChar, '.') }.toList()
        }.sorted()
        check(names.isNotEmpty()) { "no tests in ${testClasses.files}" }
        val java = PinnedJava.command(gradleUserHome.get().asFile, "java")
        val command = listOf(java.absolutePath, "-cp", (testClasses + classpath).asPath, "org.junit.runner.JUnitCore") + names
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "tests failed on Java ${PinnedJava.VERSION}:\n$log" }
        logger.info(log)
    }
}
