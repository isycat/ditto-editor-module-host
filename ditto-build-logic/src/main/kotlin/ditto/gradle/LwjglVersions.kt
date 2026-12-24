package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * A program may bring a newer LWJGL than the host is built on, by a dependency of its own, and Gradle then gives it that
 * one alone: a call whose method went between the two fails only as it is first made, on the one system that makes it.
 * This reads every class of [modules] and fails, naming class and member, on a member of LWJGL's that any of the LWJGLs
 * in [older] and [newer] lacks, as Java 21 loads them and as Java 25 does (their multi-release classes). It finds what a
 * call misses, not what a method does differently: that is for the tests that run on both.
 */
@CacheableTask
abstract class LwjglVersionsCheck : DefaultTask() {
    /** The jars whose calls are checked. */
    @get:Classpath
    abstract val modules: ConfigurableFileCollection

    /** The jars of the LWJGL the host is built on. */
    @get:Classpath
    abstract val older: ConfigurableFileCollection

    /** The jars of the newer LWJGL programs bring. */
    @get:Classpath
    abstract val newer: ConfigurableFileCollection

    /** Classes made for [newer] alone, with those nested in them, which are not held to [older]. */
    @get:Input
    abstract val forNewer: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val used = modules.files.filter { it.isFile }.flatMap { jar ->
            classes(jar) { it.startsWith("META-INF/versions/") }.flatMap { type -> type.uses.filter { it.owner.startsWith(LWJGL) }.map { type.name to it } }
        }.distinct()
        check(used.isNotEmpty()) { "no class of ${modules.files} uses LWJGL" }
        val apart = forNewer.get()
        val found = listOf(older, newer).flatMap { jars ->
            val held = if (jars === older) used.filterNot { (type, _) -> type.substringBefore('$').replace('/', '.') in apart } else used
            listOf(21, 25).flatMap { java ->
                val library = library(jars.files, java)
                held.filterNot { (_, member) -> has(library, member.owner, member) }
                    .map { (type, member) -> "$type uses ${member.owner}.${member.name}${member.shape}, which ${named(jars.files)} lacks on Java $java" }
            }
        }.sorted()
        report.get().asFile.apply { parentFile.mkdirs() }.writeText("${used.size} uses of LWJGL\n" + found.joinToString("") { "$it\n" })
        if (found.isNotEmpty()) throw GradleException("Uses of LWJGL that a version programs bring does not have:\n" + found.joinToString("\n") { "  $it" })
    }

    private class Member(val owner: String, val name: String, val shape: String) {
        override fun equals(other: Any?) = other is Member && other.owner == owner && other.name == name && other.shape == shape
        override fun hashCode() = (owner.hashCode() * 31 + name.hashCode()) * 31 + shape.hashCode()
    }

    private class Type(val name: String, val parents: List<String>, val members: Set<Pair<String, String>>, val uses: Set<Member>)

    private fun named(jars: Set<File>) = jars.map { it.name.removeSuffix(".jar") }.minByOrNull { it.length }

    /** The library's classes as Java [java] loads them: a multi-release jar's own for it in place of the others. */
    private fun library(jars: Set<File>, java: Int): Map<String, Type> = buildMap {
        for (jar in jars) for (release in listOf(null) + (9..java)) {
            val at = release?.let { "META-INF/versions/$it/" }
            for (type in classes(jar) { if (at == null) it.startsWith("META-INF/") else !it.startsWith(at) }) put(type.name, type)
        }
    }

    /** Whether [owner], or what it extends or implements, declares [member]: what a class of Java's own gives it counts. */
    private fun has(library: Map<String, Type>, owner: String, member: Member): Boolean {
        val type = library[owner] ?: return !owner.startsWith(LWJGL) && javaHas(owner, member.name)
        // The class itself, named with no member of it.
        if (member.name.isEmpty()) return true
        return (member.name to member.shape) in type.members || type.parents.any { has(library, it, member) }
    }

    private fun javaHas(owner: String, name: String): Boolean {
        val type = runCatching { Class.forName(owner.replace('/', '.'), false, null) }.getOrNull() ?: return false
        return name != "<init>" && generateSequence(type) { it.superclass }.any { each -> each.declaredMethods.any { it.name == name } }
    }

    private fun classes(jar: File, skip: (String) -> Boolean): List<Type> = ZipFile(jar).use { zip ->
        zip.entries().asSequence().filter { it.name.endsWith(".class") && !it.name.endsWith("module-info.class") && !skip(it.name) }
            .map { entry -> zip.getInputStream(entry).use(::read) }.toList()
    }

    /** What the check needs of a class file (JVMS 4): its name, parents and members, and the members and classes it names. */
    private fun read(stream: InputStream): Type {
        val file = DataInputStream(stream.buffered())
        file.skipNBytes(8)
        val texts = HashMap<Int, String>()
        // Each constant's first two indexes, by its place and its tag.
        val tags = HashMap<Int, Int>()
        val first = HashMap<Int, Int>()
        val second = HashMap<Int, Int>()
        val count = file.readUnsignedShort()
        var index = 1
        while (index < count) {
            val tag = file.readUnsignedByte()
            tags[index] = tag
            when (tag) {
                1 -> texts[index] = file.readUTF()
                3, 4 -> file.skipNBytes(4)
                5, 6 -> file.skipNBytes(8).also { index++ }
                7, 8, 16, 19, 20 -> first[index] = file.readUnsignedShort()
                15 -> file.skipNBytes(3)
                9, 10, 11, 12, 17, 18 -> {
                    first[index] = file.readUnsignedShort()
                    second[index] = file.readUnsignedShort()
                }
                else -> error("a class file's constant of tag $tag")
            }
            index++
        }
        fun text(at: Int) = texts.getValue(at)
        fun type(at: Int) = text(first.getValue(at))
        file.skipNBytes(2)
        val name = type(file.readUnsignedShort())
        val parent = file.readUnsignedShort()
        val parents = listOfNotNull(parent.takeIf { it != 0 }?.let(::type)) + List(file.readUnsignedShort()) { type(file.readUnsignedShort()) }
        val members = HashSet<Pair<String, String>>()
        // Fields, then methods.
        repeat(2) {
            repeat(file.readUnsignedShort()) {
                file.skipNBytes(2)
                members += text(file.readUnsignedShort()) to text(file.readUnsignedShort())
                repeat(file.readUnsignedShort()) {
                    file.skipNBytes(2)
                    file.skipNBytes(file.readInt().toLong())
                }
            }
        }
        val uses = tags.mapNotNullTo(HashSet()) { (at, tag) ->
            when (tag) {
                7 -> Member(type(at).trimStart('[').removePrefix("L").removeSuffix(";"), "", "")
                9, 10, 11 -> second.getValue(at).let { Member(type(first.getValue(at)), text(first.getValue(it)), text(second.getValue(it))) }
                else -> null
            }
        }
        return Type(name, parents, members, uses)
    }

    private companion object {
        const val LWJGL = "org/lwjgl/"
    }
}
