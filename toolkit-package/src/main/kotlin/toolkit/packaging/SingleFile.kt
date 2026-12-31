package toolkit.packaging

import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/**
 * An app directory (a launcher, its jars and its Java runtime, as jpackage makes one) as one program: the toolkit's
 * single-file launcher (toolkit-single-native) with the directory carried after it. Its first run unpacks the directory
 * beside the program, into `apps/<name>-<key>` in the program's own directory (never the account's app data), and
 * every run starts the directory's launcher there with its own arguments, handles and working directory, and old versions are
 * removed once nothing runs from them (src/native/single.c and single_posix.c in that module). On Windows it wears the
 * directory's launcher's icon and version, so it shows as the app does; on Linux each file keeps its permissions. A single
 * program for Windows is written on any system, from an app directory exported for Windows; one for Linux on Linux, which
 * reads each file's permissions.
 *
 * Given a home, a directory's name (`.acme`), it unpacks into `<home>/apps` in the person's home directory instead,
 * wherever the program is: for a program people keep in a synced or backed up place, or download again and again, as every
 * copy shares that one directory. It then also leaves nothing there but one version and what its last few bad ends left,
 * and its first start removes what an earlier one left beside the program (single.c, "An app kept in the person's home").
 *
 * The app's own JVM keeps its temporary files, crash logs and heap dumps beside it too, in `apps/temp/<name>` and
 * `apps/launches/<name>`: options added to the launcher's .cfg as it is carried ([withAppOptions]), never set through the
 * environment, which every program the app starts (a terminal, the person's Gradle) would inherit.
 *
 * Given the app's splash (a directory toolkit.ui.OpeningCard.writeSplash wrote), it shows the app's opening card the
 * moment it starts, before it unpacks or starts anything, and the app's own card takes its place once Java is up.
 */
object SingleFile {
    /** Where a system's single-file launcher rides on the class path: on Windows, for a [console] launcher, its console build. */
    private fun stub(system: PackageSystem, console: Boolean = false) = when {
        system == PackageSystem.LINUX -> "toolkit/single/native/linux-x86_64/toolkit-single"
        console -> "toolkit/single/native/windows-x86_64/toolkit-single-console.exe"
        else -> "toolkit/single/native/windows-x86_64/toolkit-single.exe"
    }

    /**
     * The format's version: each file carries its modified time to the nanosecond, which the JVM's class cache checks the
     * jars by, on Linux its permissions too, and its bytes in blocks of [BLOCK] bytes, each a zstd frame where that is
     * smaller ([compressed]), which the launcher writes side by side.
     */
    private fun version(@Suppress("UNUSED_PARAMETER") system: PackageSystem) = 8

    /**
     * The bytes of each block a file is carried in, the last holding what is left (the launchers' BLOCK): the blocks of
     * a large file are unpacked side by side, so no one file keeps a thread writing alone at the end (a 178 MB class
     * cache did, half the unpack's time).
     */
    internal const val BLOCK = 8 shl 20

    /** The largest file held whole to compress: a larger one goes as it is. */
    private const val LARGEST_HELD = 1L shl 30

    /**
     * The zstd level files are compressed at where a build says nothing. The launchers decompress every level alike, at about
     * the same speed; a program for people to download takes [SMALLEST] (docs/single-file.md).
     */
    const val LEVEL: Int = 9

    /** The level that packs smallest: zstd's higher ones take still longer and more memory for next to nothing. Some twenty times slower than [LEVEL]. */
    const val SMALLEST: Int = 19

    /**
     * [bytes] as a zstd frame, where that is at least 3% smaller; else null, and the file is carried as it is: an already
     * compressed file (a jar, a picture, a sound) gains nothing, and its copy out costs no decompression. The first start
     * after an install reads and writes less, and Windows has a smaller new program to look at before it runs it.
     */
    internal fun compressed(bytes: ByteArray, level: Int = LEVEL): ByteArray? {
        if (bytes.isEmpty()) return null
        val frame = com.github.luben.zstd.Zstd.compress(bytes, level)
        return frame.takeIf { it.size < bytes.size - bytes.size / 33 }
    }
    /**
     * The icon resources of the .ico file [ico]: each of its pictures as an icon (ids from 1), and the group naming them
     * (id 1), as a resource compiler writes them, in US English as jpackage's launcher carries its own.
     */
    internal fun icons(ico: ByteArray): List<PeResources.Data> {
        val b = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN)
        require(ico.size >= 6 && b.getShort(0).toInt() == 0 && b.getShort(2).toInt() == 1) { "not an .ico file" }
        val count = b.getShort(4).toInt() and 0xFFFF
        require(count > 0 && ico.size >= 6 + 16 * count) { "an .ico file with no pictures" }
        val group = ByteBuffer.allocate(6 + 14 * count).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(1).putShort(count.toShort())
        val pictures = (0 until count).map { i ->
            val entry = 6 + 16 * i
            val size = b.getInt(entry + 8)
            val offset = b.getInt(entry + 12)
            require(size > 0 && offset >= 0 && offset.toLong() + size <= ico.size) { "an .ico file's picture ${i + 1} lies outside it" }
            // Width, height, colours, reserved, planes and bits per pixel as the file has them; its size; its resource's id.
            group.put(ico, entry, 12).putShort((i + 1).toShort())
            PeResources.Data(RT_ICON, i + 1, US_ENGLISH, ico.copyOfRange(offset, offset + size))
        }
        return pictures + PeResources.Data(RT_GROUP_ICON, 1, US_ENGLISH, group.array())
    }

    private const val US_ENGLISH = 1033

    /** [bytes] as the file carries them: in blocks of [BLOCK] bytes, each [compressed] where that is smaller, side by side. */
    internal fun blocks(bytes: ByteArray, level: Int = LEVEL): List<ByteArray> =
        java.util.stream.IntStream.range(0, (bytes.size + BLOCK - 1) / BLOCK).parallel().mapToObj { block ->
            val part = bytes.copyOfRange(block * BLOCK, minOf(bytes.size, (block + 1) * BLOCK))
            compressed(part, level) ?: part
        }.toList()
    private const val RT_ICON = 3
    private const val RT_GROUP_ICON = 14
    private const val RT_VERSION = 16

    /**
     * [cfg], a jpackage launcher's .cfg, with the options that name the apps directory beside the single program to the app
     * (toolkit.files.Install) and keep its temporary files, crash logs and heap dumps there, for the app [name] (its launcher's name, as the single-file launcher
     * names its directories). `$ROOTDIR` is the unpacked directory, `apps/<name>-<key>`.
     */
    fun withAppOptions(cfg: String, name: String, product: String): String {
        val options = listOf(
            // The apps directory itself, which toolkit.files.Install keeps the large files the app makes again in.
            "-D${toolkit.files.Install.propertyOf(product)}=\$ROOTDIR/..",
            "-Djava.io.tmpdir=\$ROOTDIR/../temp/$name",
            "-XX:ErrorFile=\$ROOTDIR/../launches/$name/hs_err_pid%p.log",
            "-XX:+HeapDumpOnOutOfMemoryError",
            "-XX:HeapDumpPath=\$ROOTDIR/../launches/$name",
            // No performance data file, which the JVM writes to the system's temporary directory whatever java.io.tmpdir says
            // (hsperfdata_<user>, in AppData on Windows), for tools listing JVMs (jps) alone.
            "-XX:-UsePerfData",
        ).joinToString("") { "java-options=$it\n" }
        val lines = cfg.lines()
        val section = lines.indexOfFirst { it.trim() == "[JavaOptions]" }
        if (section < 0) return cfg.trimEnd('\r', '\n') + "\n[JavaOptions]\n" + options
        return (lines.take(section + 1) + options.trimEnd('\n') + lines.drop(section + 1)).joinToString("\n")
    }

    /**
     * Writes [directory] as the single program [out], which starts [launcher], the directory's own launcher as a path in it
     * ('/' between names), for the product [product] (toolkit.files.Product.id), and is named after it, showing [splash] as it starts where one is given, for [system]: this
     * machine's unless given. [out] is written beside itself and moved into place whole. On Windows it wears the launcher's
     * icon, or [icon] (a .ico file) where given: a native program's launcher is its library (program.h), which has none.
     * It unpacks into `apps` in [home], a directory in the person's home, or beside itself where that is null. Its files are
     * compressed at zstd's [level].
     */
    fun write(directory: Path, launcher: String, out: Path, product: String, splash: Path? = null, system: PackageSystem? = PackageSystem.host(), icon: Path? = null, home: String? = defaultHome(product), level: Int = LEVEL) {
        require(level in 1..SMALLEST) { "no level $level: 1 to $SMALLEST" }
        require(system == PackageSystem.WINDOWS || (system == PackageSystem.LINUX && PackageSystem.host() == PackageSystem.LINUX)) {
            "single-file apps are for Windows, written on any system, and for Linux, written on Linux; not for ${system?.label ?: "this system"}"
        }
        val linux = system == PackageSystem.LINUX
        val files = Files.walk(directory).use { paths ->
            paths.filter { it.isRegularFile() }.map { directory.relativize(it).toString().replace('\\', '/') }.toList().sorted()
        }
        Files.createDirectories(out.toAbsolutePath().parent)
        val partial = out.resolveSibling("${out.name}.partial")
        try {
            stubWearing(directory, launcher, system, console = false, partial, icon)
            val homeBlock = home?.let(::homeBlock)
            homeBlock?.let { Files.write(partial, it, java.nio.file.StandardOpenOption.APPEND) }
            val splashBlock = splash?.let(::splashBlock)
            splashBlock?.let { Files.write(partial, it, java.nio.file.StandardOpenOption.APPEND) }
            val offset = Files.size(partial)
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            BufferedOutputStream(Files.newOutputStream(partial, java.nio.file.StandardOpenOption.APPEND), 1 shl 20).use { stream ->
                fun put(bytes: ByteArray, length: Int = bytes.size) {
                    stream.write(bytes, 0, length)
                    digest.update(bytes, 0, length)
                    size += length
                }
                fun name(path: String) {
                    val utf8 = path.toByteArray(Charsets.UTF_8)
                    require(utf8.size <= 0xFFFF) { "$path is too long a path" }
                    put(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(utf8.size.toShort()).array())
                    put(utf8)
                }
                name(launcher.replace('\\', '/'))
                // The app's name, as the single-file launcher takes it: its launcher's file name, on Windows without its extension.
                val app = launcher.replace('\\', '/').substringAfterLast('/').let { if (linux) it else it.substringBeforeLast('.') }
                // Each file read and compressed on a thread of its own, a few ahead of the one being written (at most 512 MB
                // of them held at once), which go in in order: the payload is the same whatever the threads.
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
                val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
                try {
                    // A file too large to hold goes as it is, read as it is written (null here).
                    val ahead = java.util.ArrayDeque<java.util.concurrent.Future<Pair<Long, List<ByteArray>>?>>()
                    fun read(path: String, size: Long) = pool.submit<Pair<Long, List<ByteArray>>?> {
                        val file = directory.resolve(path)
                        // A launcher's options in the app directory (`app/` on Windows, `lib/app/` on Linux), with the app's own added.
                        val options = path.endsWith(".cfg") && path.substringBeforeLast('/') == (if (linux) "lib/app" else "app")
                        when {
                            options -> withAppOptions(Files.readString(file), app, product).toByteArray(Charsets.UTF_8).let { it.size.toLong() to blocks(it, level) }
                            size > LARGEST_HELD -> null
                            else -> Files.readAllBytes(file).let { it.size.toLong() to blocks(it, level) }
                        }
                    }
                    val sizes = LongArray(files.size)
                    var next = 0
                    var held = 0L
                    for ((index, path) in files.withIndex()) {
                        while (next < files.size && (ahead.isEmpty() || (ahead.size < threads * 2 && held < 512L shl 20))) {
                            sizes[next] = Files.size(directory.resolve(files[next]))
                            held += sizes[next].coerceAtMost(LARGEST_HELD)
                            ahead.add(read(files[next], sizes[next]))
                            next++
                        }
                        val read = ahead.removeFirst().get()
                        held -= sizes[index].coerceAtMost(LARGEST_HELD)
                        val file = directory.resolve(path)
                        name(path)
                        if (linux) {
                            // Its permissions, a program's to run among them.
                            val mode = Files.getPosixFilePermissions(file).sumOf { 1 shl (8 - it.ordinal) }
                            put(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(mode).array())
                        }
                        // Its modified time, in nanoseconds since 1970 (UTC), whole, so the class cache made against it holds: on
                        // Windows the JVM checks a jar by its 100 ns ticks, and in milliseconds no unpacked jar matched (0 classes from the cache).
                        put(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(Files.getLastModifiedTime(file).to(TimeUnit.NANOSECONDS)).array())
                        // Its length, then the length each block is carried in: the block's where it goes as it is, else its
                        // zstd frame's; then the blocks.
                        fun lengths(length: Long, carried: (Int) -> Long) {
                            val blocks = ((length + BLOCK - 1) / BLOCK).toInt()
                            val head = ByteBuffer.allocate(8 + 8 * blocks).order(ByteOrder.LITTLE_ENDIAN).putLong(length)
                            for (block in 0 until blocks) head.putLong(carried(block))
                            put(head.array())
                        }
                        if (read == null) {
                            val length = sizes[index]
                            lengths(length) { block -> minOf(BLOCK.toLong(), length - block.toLong() * BLOCK) }
                            val buffer = ByteArray(1 shl 20)
                            var left = length
                            Files.newInputStream(file).use { input ->
                                while (left > 0) {
                                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                                    check(n > 0) { "$file changed while it was written" }
                                    put(buffer, n)
                                    left -= n
                                }
                            }
                            continue
                        }
                        val (length, blocks) = read
                        lengths(length) { blocks[it].size.toLong() }
                        for (block in blocks) put(block)
                    }
                } finally {
                    pool.shutdownNow()
                }
                val key = digest.digest().take(16).joinToString("") { "%02x".format(it) }
                val trailer = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
                trailer.put("MSSINGLE".toByteArray(Charsets.US_ASCII)).putLong(offset).putLong(size)
                trailer.put(key.toByteArray(Charsets.US_ASCII)).putInt(version(system)).putInt(splashBlock?.size ?: 0)
                stream.write(trailer.array())
            }
            if (linux) Files.setPosixFilePermissions(partial, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"))
            Files.move(partial, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    /**
     * The directory in the person's home an app of [product] unpacks into where its packaging says nothing: none, so beside
     * the program. To keep every app in its product's home, this gives `.$product`.
     */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun defaultHome(product: String): String? = null

    /** The block that names [home] to the launcher (src/native/single.c, "An app kept in the person's home"). */
    internal fun homeBlock(home: String): ByteArray {
        require(isHome(home)) { "\"$home\" is no directory for the person's home: letters, digits, dots, hyphens and underscores, as .acme" }
        val name = home.toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(name.size + 10).order(ByteOrder.LITTLE_ENDIAN).put(name).putShort(name.size.toShort()).put("MSSHOMED".toByteArray(Charsets.US_ASCII)).array()
    }

    /** Whether [home] names a directory of the product's own in the person's home; never the system's for application data. */
    internal fun isHome(home: String): Boolean = Regex("\\.?[A-Za-z0-9]([A-Za-z0-9._-]{0,98}[A-Za-z0-9_-])?").matches(home) && !home.equals("AppData", ignoreCase = true)

    /**
     * Writes the companion of [program], the single program [write] made of [directory]: another of the directory's launchers,
     * [launcher] (its path in the directory, '/' between names; the editor's command line), as a program of its own beside
     * [program], named as the launcher is, which starts that launcher from the directory [program] unpacks, unpacking it
     * where no run has yet. It carries no app (src/native/single.c, "A companion"). On Windows it is the launcher's
     * console build, wearing [launcher]'s icons and version, as a command line is a console program there. Gives its path.
     */
    fun writeCompanion(directory: Path, launcher: String, program: Path, system: PackageSystem? = PackageSystem.host()): Path {
        require(system == PackageSystem.WINDOWS || (system == PackageSystem.LINUX && PackageSystem.host() == PackageSystem.LINUX)) {
            "single-file apps are for Windows, written on any system, and for Linux, written on Linux; not for ${system?.label ?: "this system"}"
        }
        val out = program.resolveSibling(launcher.substringAfterLast('/'))
        require(out != program) { "$launcher is the app's own launcher" }
        val partial = out.resolveSibling("${out.name}.partial")
        try {
            stubWearing(directory, launcher, system, console = true, partial)
            val name = program.name.toByteArray(Charsets.UTF_8)
            val path = launcher.toByteArray(Charsets.UTF_8)
            require(name.size <= 0xFFFF && path.size <= 0xFFFF) { "$program or $launcher is too long a name" }
            val trailer = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            trailer.put("MSSINGLC".toByteArray(Charsets.US_ASCII)).putShort(name.size.toShort()).putShort(path.size.toShort()).putInt(version(system))
            Files.write(partial, name + path + trailer.array(), java.nio.file.StandardOpenOption.APPEND)
            if (system == PackageSystem.LINUX) Files.setPosixFilePermissions(partial, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"))
            Files.move(partial, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(partial)
        }
        return out
    }

    /**
     * Writes [system]'s single-file launcher ([console]: its console build) to [to], wearing the icons and version of
     * [launcher], a launcher in [directory], on Windows: they go on first, as Windows' resource updating drops what is
     * carried after them.
     */
    private fun stubWearing(directory: Path, launcher: String, system: PackageSystem, console: Boolean, to: Path, icon: Path? = null) {
        val resource = stub(system, console)
        val launcherFile = directory.resolve(launcher)
        require(launcherFile.isRegularFile()) { "$directory has no launcher $launcher" }
        val stub = SingleFile::class.java.classLoader.getResourceAsStream(resource)?.use { it.readBytes() }
            ?: error("the single-file launcher is not on the class path ($resource): toolkit-single-native was not built for ${system.label}")
        Files.createDirectories(to.toAbsolutePath().parent)
        Files.write(to, stub)
        if (system == PackageSystem.LINUX) return
        val own = PeResources.of(stub).filter { it.type == RT_ICON || it.type == RT_GROUP_ICON || it.type == RT_VERSION }
        if (icon != null) {
            PeResources.write(to, remove = own.filter { it.type == RT_ICON || it.type == RT_GROUP_ICON }, put = icons(Files.readAllBytes(icon)))
            return
        }
        val program = Files.readAllBytes(launcherFile)
        val worn = PeResources.of(program).filter { it.type == RT_ICON || it.type == RT_GROUP_ICON || it.type == RT_VERSION }
        if (worn.isNotEmpty()) PeResources.write(to, remove = own, put = worn.map { PeResources.Data(it.type, it.id, it.language, it.bytes(program)) })
    }

    /**
     * The splash block the launcher shows (src/native/single.c, "The splash"), from [directory]'s `splash.txt` and the
     * pictures it names: `card <width> <height>` in the interface's units; `quiet <option>` for each option with which
     * the app shows no card; `off-screen <option>`; and `image <scale %> <width> <height> <bar x> <y> <width> <height>
     * <empty.png> <full.png> <half.png>` for each scale, in pixels, the bar empty, full and half full.
     */
    internal fun splashBlock(directory: Path): ByteArray {
        val lines = Files.readAllLines(directory.resolve("splash.txt")).map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(' ') }
        val card = lines.single { it[0] == "card" }.drop(1).map(String::toInt)
        val quiet = lines.filter { it[0] == "quiet" }.joinToString("\n") { it[1] }.toByteArray(Charsets.UTF_8)
        val offScreen = lines.singleOrNull { it[0] == "off-screen" }?.get(1).orEmpty().toByteArray(Charsets.UTF_8)
        val images = lines.filter { it[0] == "image" }.map { it.drop(1) }
        require(card.size == 2 && images.isNotEmpty()) { "${directory.resolve("splash.txt")} names no card size or no image" }
        val pictures = images.map { image ->
            val (width, height, barX, barY, barW, barH) = image.subList(1, 7).map(String::toInt)
            val empty = premultiplied(directory.resolve(image[7]), width, height)
            val full = premultiplied(directory.resolve(image[8]), width, height)
            // The track full, then the bar's round right end over the track, from the card half full, whose bar ends
            // at a whole pixel.
            require(barW % 2 == 0) { "the bar of ${image[7]} is not an even number of pixels wide" }
            val half = premultiplied(directory.resolve(image[9]), width, height)
            val ends = (barH + 1) / 2
            val bar = IntArray(barW * barH) { full[(barY + it / barW) * width + barX + it % barW] }
            val end = IntArray(ends * barH) { half[(barY + it / ends) * width + barX + barW / 2 - ends + it % ends] }
            listOf(runs(empty), pixels(bar + end))
        }
        val header = 24 + images.size * 44 + 2 + quiet.size + 2 + offScreen.size
        val size = header + pictures.sumOf { pair -> pair.sumOf { it.size } }
        val block = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        block.put("MSSPLASH".toByteArray(Charsets.US_ASCII)).putInt(header).putInt(card[0]).putInt(card[1]).putInt(images.size)
        var at = header
        for ((image, pair) in images.zip(pictures)) {
            for (number in image.take(7)) block.putInt(number.toInt())
            for (picture in pair) {
                block.putInt(at).putInt(picture.size)
                at += picture.size
            }
        }
        block.putShort(quiet.size.toShort()).put(quiet).putShort(offScreen.size.toShort()).put(offScreen)
        for (pair in pictures) for (picture in pair) block.put(picture)
        check(!block.hasRemaining())
        return block.array()
    }

    private operator fun <T> List<T>.component6(): T = this[5]

    /** The picture [file], [width] by [height], as premultiplied ARGB, as Windows composes a layered window's pixels. */
    private fun premultiplied(file: Path, width: Int, height: Int): IntArray {
        val image = javax.imageio.ImageIO.read(file.toFile()) ?: error("$file is not a picture")
        require(image.width == width && image.height == height) { "$file is ${image.width} by ${image.height}, not $width by $height" }
        return image.getRGB(0, 0, width, height, null, 0, width).map { argb ->
            val a = argb ushr 24
            fun channel(shift: Int) = ((argb ushr shift and 0xFF) * a + 127) / 255 shl shift
            (a shl 24) or channel(16) or channel(8) or channel(0)
        }.toIntArray()
    }

    /** [argb] as the launcher reads it, each pixel a little-endian u32, so B, G, R, A in memory. */
    private fun pixels(argb: IntArray): ByteArray =
        ByteBuffer.allocate(argb.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { buffer -> argb.forEach { buffer.putInt(it) } }.array()

    /**
     * [argb] as runs (single.c's unrun): a u32 with its top bit set repeats the pixel after it that many times; one
     * without is followed by that many pixels as they are. A card is mostly flat colour, so it packs to a little of its size.
     */
    private fun runs(argb: IntArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val word = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        fun put(value: Int) = out.write(word.clear().putInt(value).array(), 0, 4)
        var at = 0
        while (at < argb.size) {
            var same = 1
            while (at + same < argb.size && argb[at + same] == argb[at]) same++
            if (same >= 3) {
                put(same or Int.MIN_VALUE)
                put(argb[at])
                at += same
            } else {
                // Pixels as they are, up to where three alike begin.
                var end = at
                while (end < argb.size && !(end + 2 < argb.size && argb[end] == argb[end + 1] && argb[end] == argb[end + 2])) end++
                put(end - at)
                for (i in at until end) put(argb[i])
                at = end
            }
        }
        return out.toByteArray()
    }

    /** The key [program], a single-file app, unpacks under: its directory is `<name>-<key>`. */
    fun key(program: Path): String {
        val bytes = Files.newByteChannel(program).use { channel ->
            channel.position(channel.size() - 64)
            ByteBuffer.allocate(64).also { while (it.hasRemaining() && channel.read(it) > 0) Unit }.array()
        }
        require(String(bytes, 0, 8, Charsets.US_ASCII) == "MSSINGLE") { "$program is not a single-file app" }
        return String(bytes, 24, 32, Charsets.US_ASCII)
    }
}
