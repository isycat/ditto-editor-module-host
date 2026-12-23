package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime

/**
 * Checks [ClassArchive] on this system: packages a program of a few lines with the pinned Java, makes its class cache,
 * and has the check take it, print none of it, and refuse it for a jar changed since, a cache cut short and none at all.
 */
@DisableCachingByDefault(because = "it checks this machine's own Java and launcher")
abstract class ClassArchiveCheck : DefaultTask() {
    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @get:OutputDirectory
    abstract val directory: DirectoryProperty

    @TaskAction
    fun check() {
        val root = directory.get().asFile
        root.deleteRecursively()
        val windows = System.getProperty("os.name").startsWith("Windows")
        val bin = File(PinnedJava.home(gradleUserHome.get().asFile), "bin")
        fun tool(name: String, vararg arguments: String) {
            val process = ProcessBuilder(listOf(File(bin, if (windows) "$name.exe" else name).absolutePath) + arguments).redirectErrorStream(true).start()
            val said = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { "$name failed:\n$said" }
        }
        val source = File(root, "source/Main.java").apply { parentFile.mkdirs() }
        source.writeText("public class Main { public static void main(String[] a) { System.out.println(new java.util.TreeMap<>(java.util.Map.of(1, 2))); } }")
        val jars = File(root, "jars").apply { mkdirs() }
        tool("javac", "-d", "$root/classes", source.path)
        tool("jar", "cf", "$jars/main.jar", "-C", "$root/classes", ".")
        // The runtime keeps its `java`, which the JVM starts to put the cache together.
        tool("jpackage", "--jlink-options", "--strip-debug", "--type", "app-image", "--name", APP, "--input", jars.path, "--main-jar", "main.jar", "--main-class", "Main", "--add-modules", "java.base", "--dest", "$root/image")
        val image = File(root, "image").listFiles()!!.single()
        val scratch = File(root, "scratch")
        val options = File(image, "${Packaging.APP_DIRECTORY}/$APP.cfg")
        ClassArchive.train(image, APP, scratch) { emptyList() }

        val trained = options.readText()
        ClassArchive.checkTaken(image, APP, scratch)
        check(options.readText() == trained) { "the check left the launcher's options changed:\n${options.readText()}" }
        val said = File(scratch, "check.log")
        check(said.length() < 4_000) { "the check prints ${said.length()} bytes: the cache's contents?" }

        fun refused(what: String) {
            val taken = runCatching { ClassArchive.checkTaken(image, APP, scratch) }
            check(taken.exceptionOrNull() is IllegalStateException) { "the check passes with $what" }
            check(options.readText() == trained) { "a failed check left the launcher's options changed" }
        }
        val jar = File(image, "${Packaging.APP_DIRECTORY}/main.jar").toPath()
        // Whole, as the file system keeps it: Windows' Java compares more than its milliseconds.
        val modified = Files.getLastModifiedTime(jar)
        Files.setLastModifiedTime(jar, FileTime.from(modified.toInstant().minusSeconds(60)))
        refused("a jar changed since")
        Files.setLastModifiedTime(jar, modified)
        ClassArchive.checkTaken(image, APP, scratch)
        val cache = ClassArchive.cache(image, APP)
        val whole = cache.readBytes()
        cache.setWritable(true)
        cache.writeBytes(whole.copyOf(whole.size / 2))
        refused("a cache cut short")
        check(cache.delete()) { "$cache did not go" }
        refused("no cache")
        root.deleteRecursively()
    }

    private companion object {
        const val APP = "sample"
    }
}
