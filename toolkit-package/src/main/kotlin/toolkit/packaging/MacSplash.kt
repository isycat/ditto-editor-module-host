package toolkit.packaging

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/**
 * A macOS app bundle made to show the app's opening card the moment it starts, as Windows' and Linux's single programs
 * do (SingleFile): a Mac app is its bundle, which Finder already shows and starts as one item. Java shows the card,
 * drawn at the app's build as its own card first shows (a directory toolkit.ui.OpeningCard.writeSplash wrote), as it
 * starts, before Java is up (its `-splash` option, with the picture for Retina screens beside it as `@2x`); the app's
 * card takes its place (toolkit.shell.LauncherSplash). A run with an option with which the app shows no card, or the
 * one that runs it off the screen, shows none: the bundle's program is the toolkit's front (toolkit-single-native,
 * src/native/front_mac.c), which becomes jpackage's launcher with the splash or without it.
 */
object MacSplash {
    /** Where the front for the Mac [platform] (`macos-aarch64`) rides on the class path. */
    fun front(platform: String): String = "toolkit/single/native/$platform/toolkit-front"

    /** The Mac this runs on, as the toolkit's native directories name it. */
    private val hostPlatform: String
        get() = "macos-" + if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "aarch64" else "x86_64"

    /**
     * Copies the bundle [bundle], whose launcher is [launcher] (`Contents/MacOS/<name>`), to [out] (a bundle, replaced
     * whole), made to show [splash] as it starts, and signs it again with [sign] (as MacBundle.sign), as a bundle changed
     * must be: why it could not be signed, or null. [front] is the front's program, this Mac's unless given.
     */
    fun write(bundle: Path, launcher: String, out: Path, splash: Path, sign: (Path) -> String?, front: ByteArray? = null): String? {
        require(bundle.resolve("Contents/Info.plist").isRegularFile()) { "$bundle is not an app bundle" }
        val program = bundle.resolve(launcher)
        require(program.isRegularFile() && program.parent.name == "MacOS") { "$bundle has no launcher $launcher in Contents/MacOS" }
        val frontBytes = front ?: MacSplash::class.java.classLoader.getResourceAsStream(front(hostPlatform))?.use { it.readBytes() }
            ?: error("the Mac's front launcher is not on the class path (${front(hostPlatform)}): toolkit-single-native was not built for this Mac")
        val partial = out.resolveSibling("${out.name}.partial")
        deleteTree(partial)
        copyTree(bundle, partial)
        make(partial, program.name, splash, frontBytes)
        sign(partial)?.let { why ->
            deleteTree(partial)
            return why
        }
        deleteTree(out)
        Files.move(partial, out, StandardCopyOption.ATOMIC_MOVE)
        return null
    }

    /** Makes the bundle [bundle], whose launcher is `Contents/MacOS/[name]`, show [splash] as it starts, before [front]. */
    internal fun make(bundle: Path, name: String, splash: Path, front: ByteArray) {
        val contents = bundle.resolve("Contents")
        val programs = contents.resolve("MacOS")
        val app = contents.resolve("app")
        val config = app.resolve("$name.cfg")
        require(config.isRegularFile()) { "$bundle has no launcher settings app/$name.cfg" }
        val lines = Files.readAllLines(splash.resolve("splash.txt")).map { it.trim().split(' ') }
        // The card at the interface's scale 1, and at 2 for Retina screens, where Java looks for it as <name>@2x.
        val pictures = lines.filter { it[0] == "image" }.associate { it[1] to it[8] }
        val plain = pictures["100"] ?: error("${splash.resolve("splash.txt")} has no card at 100%")
        Files.copy(splash.resolve(plain), app.resolve(PICTURE), StandardCopyOption.REPLACE_EXISTING)
        pictures["200"]?.let { Files.copy(splash.resolve(it), app.resolve(PICTURE_2X), StandardCopyOption.REPLACE_EXISTING) }
        val quiet = lines.filter { it[0] == "quiet" || it[0] == "off-screen" }.map { it[1] }
        Files.write(app.resolve(QUIET), quiet)
        // jpackage's launcher, twice: each finds its settings by its own name, the one with the splash with Java's option.
        val launcher = programs.resolve(name)
        Files.copy(launcher, programs.resolve("$name-splash"), StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING)
        Files.move(launcher, programs.resolve("$name-plain"), StandardCopyOption.REPLACE_EXISTING)
        Files.copy(config, app.resolve("$name-splash.cfg"), StandardCopyOption.REPLACE_EXISTING)
        Files.move(config, app.resolve("$name-plain.cfg"), StandardCopyOption.REPLACE_EXISTING)
        addJavaOption(app.resolve("$name-splash.cfg"), "-splash:\$APPDIR/$PICTURE")
        Files.write(launcher, front)
        runCatching {
            Files.setPosixFilePermissions(launcher, Files.getPosixFilePermissions(programs.resolve("$name-plain")) + PosixFilePermission.OWNER_EXECUTE)
        }
    }

    /** The card Java shows as the app starts, in the bundle's app directory; at twice the size as [PICTURE_2X]. */
    const val PICTURE = "splash.png"
    const val PICTURE_2X = "splash@2x.png"

    /** The options, one a line, with which the front starts the launcher with no splash. */
    const val QUIET = "splash-quiet.txt"

    private fun addJavaOption(config: Path, option: String) {
        val lines = Files.readAllLines(config).toMutableList()
        var at = lines.indexOfLast { it.startsWith("java-options=") }
        if (at < 0) {
            at = lines.indexOf("[JavaOptions]")
            if (at < 0) {
                lines.add("[JavaOptions]")
                at = lines.lastIndex
            }
        }
        lines.add(at + 1, "java-options=$option")
        Files.write(config, lines)
    }

    private fun copyTree(from: Path, to: Path) {
        Files.walk(from).use { paths ->
            for (path in paths) {
                val target = to.resolve(from.relativize(path).toString())
                when {
                    Files.isSymbolicLink(path) -> Files.createSymbolicLink(target, Files.readSymbolicLink(path))
                    path.isDirectory() -> Files.createDirectories(target)
                    else -> Files.copy(path, target, StandardCopyOption.COPY_ATTRIBUTES)
                }
            }
        }
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
    }
}
