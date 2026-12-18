package toolkit.packaging

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A Windows app directory is written as one Windows program on any machine: Windows' launcher, then the directory after it,
 * closed by the trailer the launcher reads (format 2, which carries no permissions).
 */
class SingleFileForWindowsTest {
    private val scratch: Path = Files.createTempDirectory("toolkit-single-windows")

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun aWindowsAppDirectoryIsWrittenAsOneWindowsProgramOnAnyMachine() {
        val stub = javaClass.classLoader.getResourceAsStream("toolkit/single/native/windows-x86_64/toolkit-single.exe")!!.use { it.readBytes() }
        val directory = scratch.resolve("app").also { Files.createDirectories(it.resolve("app")) }
        // The directory's launcher: a Windows program, whose resources the single program takes on.
        Files.write(directory.resolve("app.exe"), stub)
        Files.writeString(directory.resolve("app/app.cfg"), "[Application]\n")
        // A file of three blocks: two that compress, then one that does not, shorter, as a file's last block is.
        val random = java.util.Random(7)
        val large = ByteArray(2 * SingleFile.BLOCK + 12345) { if (it < 2 * SingleFile.BLOCK) (it % 13).toByte() else random.nextInt().toByte() }
        Files.write(directory.resolve("app/large.bin"), large)
        // A time finer than a millisecond, as NTFS keeps it and the JVM's class cache checks it on Windows.
        Files.setLastModifiedTime(directory.resolve("app.exe"), FileTime.from(Instant.ofEpochSecond(1_700_000_000, 123_456_700)))
        val out = scratch.resolve("app-single.exe")

        SingleFile.write(directory, "app.exe", out, "app", system = PackageSystem.WINDOWS)

        val program = Files.readAllBytes(out)
        assertEquals("MZ", String(program, 0, 2, Charsets.US_ASCII), "not a Windows program")
        val trailer = ByteBuffer.wrap(program, program.size - 64, 64).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("MSSINGLE", String(ByteArray(8).also { trailer.get(it) }, Charsets.US_ASCII))
        val offset = trailer.long
        val size = trailer.long
        trailer.position(trailer.position() + 32)
        assertEquals(8, trailer.int, "not the format the launchers read")
        assertEquals(program.size - 64L, offset + size, "the directory does not end at the trailer")

        // The launcher's name, then each file by name, modified time, length, the length each block of it is carried in (a
        // zstd frame where that is smaller), and the blocks, as the launcher unpacks them.
        val body = ByteBuffer.wrap(program, offset.toInt(), size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        fun name() = String(ByteArray(body.short.toInt() and 0xFFFF).also { body.get(it) }, Charsets.UTF_8)
        assertEquals("app.exe", name())
        val files = buildMap {
            while (body.hasRemaining()) {
                val name = name()
                assertEquals(Files.getLastModifiedTime(directory.resolve(name)).to(TimeUnit.NANOSECONDS), body.long, "$name's modified time, in nanoseconds")
                val length = body.long.toInt()
                val blocks = (length + SingleFile.BLOCK - 1) / SingleFile.BLOCK
                val carried = IntArray(blocks) { body.long.toInt() }
                val bytes = java.io.ByteArrayOutputStream()
                for ((block, size) in carried.withIndex()) {
                    val part = minOf(SingleFile.BLOCK, length - block * SingleFile.BLOCK)
                    val stored = ByteArray(size).also { body.get(it) }
                    bytes.write(if (size == part) stored else com.github.luben.zstd.Zstd.decompress(stored, part))
                }
                put(name, bytes.toByteArray())
            }
        }
        assertEquals(listOf("app.exe", "app/app.cfg", "app/large.bin"), files.keys.toList())
        assertContentEquals(large, files["app/large.bin"])
        // The launcher's options keep the app's temporary files, crash logs and heap dumps beside the program.
        assertEquals(
            "[Application]\n[JavaOptions]\njava-options=-Dapp.apps=\$ROOTDIR/..\njava-options=-Djava.io.tmpdir=\$ROOTDIR/../temp/app\njava-options=-XX:ErrorFile=\$ROOTDIR/../launches/app/hs_err_pid%p.log\n" +
                "java-options=-XX:+HeapDumpOnOutOfMemoryError\njava-options=-XX:HeapDumpPath=\$ROOTDIR/../launches/app\njava-options=-XX:-UsePerfData\n",
            String(files["app/app.cfg"]!!, Charsets.UTF_8),
        )
    }

    @Test
    fun aNativeProgramsLibraryIsItsLauncherAndTheProgramWearsTheIconGiven() {
        val directory = scratch.resolve("native").also { Files.createDirectories(it) }
        // A native program's directory: its library (program.h), which carries no icon, and what it reads beside it.
        Files.write(directory.resolve("app.dll"), byteArrayOf(0x4D, 0x5A))
        Files.writeString(directory.resolve("fonts.txt"), "beside it")
        // An .ico of two pictures (PNG-compressed, as large icons are), whose bytes stand for themselves.
        val pictures = listOf(ByteArray(40) { it.toByte() }, ByteArray(70) { (it * 3).toByte() })
        val ico = ByteBuffer.allocate(6 + 16 * 2 + pictures.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(1).putShort(2)
        var at = 6 + 16 * 2
        for ((i, picture) in pictures.withIndex()) {
            ico.put((16 * (i + 1)).toByte()).put((16 * (i + 1)).toByte()).put(0).put(0).putShort(1).putShort(32).putInt(picture.size).putInt(at)
            at += picture.size
        }
        pictures.forEach { ico.put(it) }
        val icon = scratch.resolve("app.ico").also { Files.write(it, ico.array()) }
        val out = scratch.resolve("native-single.exe")

        SingleFile.write(directory, "app.dll", out, "app", system = PackageSystem.WINDOWS, icon = icon)

        val program = Files.readAllBytes(out)
        val resources = PeResources.of(program)
        assertEquals(pictures.map { it.toList() }, resources.filter { it.type == 3 }.sortedBy { it.id }.map { it.bytes(program).toList() }, "the .ico's pictures, as icons 1 and 2")
        val group = ByteBuffer.wrap(resources.single { it.type == 14 }.bytes(program)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(0, 1, 2), listOf(group.short.toInt(), group.short.toInt(), group.short.toInt()), "an icon group of two")
        for (i in 1..2) {
            assertEquals(16 * i, group.get().toInt() and 0xFF, "picture $i's width")
            group.position(group.position() + 7)
            assertEquals(pictures[i - 1].size, group.int, "picture $i's size")
            assertEquals(i, group.short.toInt(), "picture $i's icon")
        }
        // The payload's offset, after the trailer's "MSSINGLE".
        val offset = ByteBuffer.wrap(program, program.size - 56, 8).order(ByteOrder.LITTLE_ENDIAN).long
        val body = ByteBuffer.wrap(program, offset.toInt(), 2 + "app.dll".length).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("app.dll", String(ByteArray(body.short.toInt()).also { body.get(it) }, Charsets.UTF_8), "the library is the launcher")
    }

    @Test
    fun aCompanionIsAWindowsConsoleProgramNamingTheAppBesideIt() {
        val stub = javaClass.classLoader.getResourceAsStream("toolkit/single/native/windows-x86_64/toolkit-single.exe")!!.use { it.readBytes() }
        val directory = scratch.resolve("app").also { Files.createDirectories(it.resolve("app")) }
        Files.write(directory.resolve("app.exe"), stub)
        Files.write(directory.resolve("app-cli.exe"), stub)
        Files.writeString(directory.resolve("app/app.cfg"), "[Application]\n")
        val out = scratch.resolve("app.exe")
        SingleFile.write(directory, "app.exe", out, "app", system = PackageSystem.WINDOWS)

        val companion = SingleFile.writeCompanion(directory, "app-cli.exe", out, PackageSystem.WINDOWS)

        assertEquals(scratch.resolve("app-cli.exe"), companion)
        val program = Files.readAllBytes(companion)
        assertEquals("MZ", String(program, 0, 2, Charsets.US_ASCII), "not a Windows program")
        val pe = ByteBuffer.wrap(program).order(ByteOrder.LITTLE_ENDIAN).getInt(60)
        assertEquals(3, ByteBuffer.wrap(program).order(ByteOrder.LITTLE_ENDIAN).getShort(pe + 92).toInt(), "a console program, as a command line is")
        val trailer = ByteBuffer.wrap(program, program.size - 16, 16).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("MSSINGLC", String(ByteArray(8).also { trailer.get(it) }, Charsets.US_ASCII))
        val name = trailer.short.toInt()
        val launcher = trailer.short.toInt()
        assertEquals(8, trailer.int, "the format the launchers read")
        assertEquals("app.exeapp-cli.exe", String(program, program.size - 16 - name - launcher, name + launcher, Charsets.UTF_8), "the app beside it, then its launcher in the app's directory")
        assertTrue(program.size < 2 shl 20, "it carries no app: ${program.size} bytes")
    }

    @Test
    fun theAppsOptionsJoinTheLaunchersOwn() {
        val cfg = "[Application]\napp.mainclass=a.Main\n\n[JavaOptions]\njava-options=-Xss4m\n\n[ArgOptions]\n"
        val with = SingleFile.withAppOptions(cfg, "ide", "app")
        assertEquals(
            listOf("[JavaOptions]", "java-options=-Dapp.apps=\$ROOTDIR/.."),
            with.lines().dropWhile { it != "[JavaOptions]" }.take(2),
        )
        assertTrue("java-options=-Xss4m\n\n[ArgOptions]" in with, with)
        assertEquals(1, with.lines().count { it == "[JavaOptions]" })
    }
}
