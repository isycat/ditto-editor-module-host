package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Checks that no Linux library among [libraries] (files, or directories of them) asks for a glibc newer than the one the
 * toolkit builds for ([OLDEST_GLIBC]): it would load on no older system.
 */
@DisableCachingByDefault(because = "it reads a few files")
abstract class OldestGlibcCheck : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: ConfigurableFileCollection

    @TaskAction
    fun check() {
        val found = libraries.asFileTree.files.filter { it.extension == "so" }
        check(found.isNotEmpty()) { "no Linux library in ${libraries.files.joinToString()}" }
        val newer = found.mapNotNull { file ->
            // The versions a library asks for stand in it by name.
            val asked = Regex("""GLIBC_(\d+)\.(\d+)""").findAll(file.readBytes().toString(Charsets.ISO_8859_1)).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
            val newest = asked.maxWithOrNull(compareBy({ it.first }, { it.second })) ?: return@mapNotNull null
            val oldest = OLDEST_GLIBC.split('.').map(String::toInt)
            "${file.name} asks for glibc ${newest.first}.${newest.second}".takeIf { compareValuesBy(newest, oldest[0] to oldest[1], { it.first }, { it.second }) > 0 }
        }
        check(newer.isEmpty()) { newer.joinToString("\n") + "\nIt loads only where glibc is as new; it is to run from $OLDEST_GLIBC on." }
    }
}
