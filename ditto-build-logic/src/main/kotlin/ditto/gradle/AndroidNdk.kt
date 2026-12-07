package ditto.gradle

import java.io.File
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.ZipFile

/**
 * Android's system headers and libraries (the NDK's sysroot), which the pinned Zig builds moonshine's Android libraries
 * against: bionic's headers, and for each ABI the libraries of [API] (libc, libm, libdl, libandroid, libaaudio, ...) and
 * the start and end objects a library links with. Taken from Google's NDK release [VERSION], downloaded once per machine
 * and checked by SHA-256, keeping only the sysroot: no program of the NDK's is run, Zig compiles and links.
 */
object AndroidNdk {
    const val VERSION = "r28c"

    /** Android 10, the oldest moonshine's games run on (moonshine.tools.AndroidApk.MIN_SDK). */
    const val API = 29

    private const val ARCHIVE = "android-ndk-$VERSION-linux.zip"
    private const val SHA256 = "dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f"

    /** The sysroot's directory in the archive: the same headers and libraries the NDK has for every host. */
    private const val SYSROOT = "android-ndk-$VERSION/toolchains/llvm/prebuilt/linux-x86_64/sysroot/"

    /** Each Kotlin/Native Android target moonshine builds for, as its ABI's triple names it. */
    val TRIPLES = mapOf("androidNativeArm64" to "aarch64-linux-android", "androidNativeX64" to "x86_64-linux-android")

    /** The sysroot, under [gradleUserHome], unpacked first where it is not. */
    @Synchronized
    fun sysroot(gradleUserHome: File): File {
        val root = File(gradleUserHome, "caches/moonshine/android-ndk")
        val home = File(root, "$VERSION/sysroot")
        val done = File(home, ".complete")
        if (done.isFile) return home
        root.mkdirs()
        FileChannel.open(File(root, ".lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                if (done.isFile) return home
                root.listFiles { f -> f.isDirectory && f.name != VERSION }?.forEach { it.deleteRecursively() }
                install(home)
                done.writeText("$VERSION\n")
            }
        }
        return home
    }

    /**
     * What Zig takes for Android's C library for [triple] (its `ZIG_LIBC` file): where the headers are, the ABI's own
     * headers, and the libraries and start objects of [API].
     */
    fun libcFile(gradleUserHome: File, triple: String, into: File): File {
        val sysroot = sysroot(gradleUserHome)
        val lib = File(sysroot, "usr/lib/$triple/$API")
        check(lib.isDirectory) { "the NDK's sysroot has no libraries of Android $API for $triple" }
        return into.apply {
            parentFile.mkdirs()
            writeText(
                "include_dir=${File(sysroot, "usr/include").absolutePath}\n" +
                    "sys_include_dir=${File(sysroot, "usr/include/$triple").absolutePath}\n" +
                    "crt_dir=${lib.absolutePath}\n" +
                    "msvc_lib_dir=\nkernel32_lib_dir=\ngcc_dir=\n",
            )
        }
    }

    /** The system's libraries an Android library of moonshine's may load: Android's own, which every device has. */
    val SYSTEM_LIBRARIES = setOf("libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libaaudio.so", "libvulkan.so", "libnativewindow.so")

    /**
     * Checks [library], a 64-bit ELF library, as Android loads one: every loadable segment aligned to 16 KB at least,
     * which devices with 16 KB pages need, and only Android's own libraries ([SYSTEM_LIBRARIES]) or moonshine's
     * (`libmoonshine-*.so`) needed beside it, so none is missing on a device (libc++_shared.so among them).
     */
    fun checkLibrary(library: File) {
        val bytes = library.readBytes()
        val b = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        check(bytes.size > 64 && b.getInt(0) == 0x464c457f && bytes[4].toInt() == 2) { "${library.name} is no 64-bit ELF file" }
        val programs = b.getLong(0x20).toInt()
        val programSize = b.getShort(0x36).toInt()
        var dynamic = -1L
        var dynamicSize = 0L
        // Each loadable segment's file offset, address and size in the file, to find the string table by its address.
        val segments = ArrayList<Triple<Long, Long, Long>>()
        for (i in 0 until (b.getShort(0x38).toInt() and 0xFFFF)) {
            val at = programs + i * programSize
            when (b.getInt(at)) {
                1 -> {
                    val align = b.getLong(at + 48)
                    check(align >= 16384) { "${library.name} has a segment aligned to $align bytes, not to Android's 16 KB pages" }
                    segments += Triple(b.getLong(at + 8), b.getLong(at + 16), b.getLong(at + 32))
                }
                2 -> { dynamic = b.getLong(at + 8); dynamicSize = b.getLong(at + 32) }
            }
        }
        check(segments.isNotEmpty()) { "${library.name} has no loadable segment" }
        check(dynamic >= 0) { "${library.name} has no dynamic section" }
        // DT_NEEDED entries are offsets into DT_STRTAB, which the dynamic section gives as an address.
        val needed = ArrayList<Long>()
        var strtab = 0L
        var at = dynamic
        while (at < dynamic + dynamicSize) {
            val tag = b.getLong(at.toInt())
            val value = b.getLong(at.toInt() + 8)
            if (tag == 0L) break
            if (tag == 1L) needed += value
            if (tag == 5L) strtab = value
            at += 16
        }
        val strings = segments.firstOrNull { (_, address, size) -> strtab in address until address + size }
            ?.let { (offset, address, _) -> strtab - address + offset }
        checkNotNull(strings) { "${library.name}'s string table is in no segment" }
        for (name in needed) {
            val start = (strings + name).toInt()
            var end = start
            while (bytes[end] != 0.toByte()) end++
            val dependency = String(bytes, start, end - start)
            check(dependency in SYSTEM_LIBRARIES || (dependency.startsWith("libmoonshine-") && dependency.endsWith(".so"))) {
                "${library.name} needs $dependency, which Android does not have on every device"
            }
        }
    }

    /** Downloads the NDK, checks it, and unpacks its sysroot's headers and the libraries of [API] for [TRIPLES] as [home]. */
    private fun install(home: File) {
        val archive = File.createTempFile("moonshine-ndk-", ".zip")
        try {
            URI("https://dl.google.com/android/repository/$ARCHIVE").toURL().openStream().use { input ->
                Files.copy(input, archive.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            val digest = PinnedArchive.sha256(archive)
            check(digest == SHA256) { "the Android NDK $ARCHIVE has SHA-256 $digest, expected $SHA256" }
            val staging = File(home.parentFile, "${home.name}.partial").apply { deleteRecursively(); mkdirs() }
            val kept = listOf("usr/include/") + TRIPLES.values.map { "usr/lib/$it/$API/" }
            ZipFile(archive).use { zip ->
                for (entry in zip.entries()) {
                    if (entry.isDirectory || !entry.name.startsWith(SYSROOT)) continue
                    val inside = entry.name.removePrefix(SYSROOT)
                    // The C++ headers are Zig's own, which it builds its libc++ with; the NDK's would clash.
                    if (kept.none { inside.startsWith(it) } || inside.startsWith("usr/include/c++/")) continue
                    val target = File(staging, inside).canonicalFile
                    check(target.toPath().startsWith(staging.canonicalFile.toPath())) { "NDK archive entry escapes: ${entry.name}" }
                    target.parentFile.mkdirs()
                    zip.getInputStream(entry).use { Files.copy(it, target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                }
            }
            home.deleteRecursively()
            check(staging.renameTo(home)) { "could not move the NDK's sysroot into $home" }
        } finally {
            archive.delete()
        }
    }
}
