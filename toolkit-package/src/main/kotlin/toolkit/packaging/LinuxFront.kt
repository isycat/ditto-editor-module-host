package toolkit.packaging

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * The toolkit's launcher of a Linux app directory jpackage made (toolkit-single-native, front_posix.c): for each of the
 * launchers named, `bin/<name>` is the toolkit's, which starts the JVM itself from the app's settings with a character
 * set that writes every file name whatever the locale, and jpackage's launcher library goes, as jpackage's asks dpkg and
 * rpm at every start whether a package installed it.
 */
object LinuxFront {
    /** Where the front rides on the class path. */
    const val RESOURCE = "toolkit/single/native/linux-x86_64/toolkit-front"

    fun install(directory: Path, names: List<String>) {
        val front = LinuxFront::class.java.classLoader.getResourceAsStream(RESOURCE)?.use { it.readBytes() }
            ?: error("the Linux front is not on the class path ($RESOURCE): toolkit-single-native was built without it")
        for (name in names) {
            val launcher = directory.resolve("bin").resolve(name)
            require(Files.isRegularFile(launcher)) { "$directory has no launcher bin/$name" }
            Files.write(launcher.resolveSibling("$name.partial"), front)
            Files.move(launcher.resolveSibling("$name.partial"), launcher, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        Files.deleteIfExists(directory.resolve("lib").resolve("libapplauncher.so"))
    }
}
