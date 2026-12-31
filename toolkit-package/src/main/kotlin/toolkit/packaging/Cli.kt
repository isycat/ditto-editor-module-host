package toolkit.packaging

import toolkit.updates.ReleaseKeys
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * The packaging tool, as a program's build runs it (ditto.gradle.singleFileTask):
 *
 * `single-file <app directory> <program> --product <id> [--launcher <path in it>] [--splash <directory>] [--system <id>] [--icon <.ico>] [--home <directory name>] [--level <1 to 19>] [--companion <path in it>]...`
 * writes the app directory jpackage made as one program ([SingleFile]); on a Mac, its bundle made to show the splash as
 * it starts and signed again ([MacSplash]). With `--home .acme` the program unpacks into `~/.acme/apps`, not beside itself.
 * `--level 19` packs it smallest, and takes some twenty times as long.
 *
 * `linux-front <app directory> <launcher>...` makes the toolkit's front (toolkit-single-native, front_posix.c) each
 * named launcher of the Linux app directory jpackage made ([LinuxFront]).
 *
 * `release-key new` prints a new key to sign releases with, and its public half on the error stream; `release-key public`
 * prints the public half of the key on the input.
 *
 * `sign-release <manifest> --program <id> --version <version> [--public <key's public half>]... <system>=<file>...` writes the
 * manifest of a release, each file signed with the key on the input ([ReleaseSigning]), which is one of those the program
 * carries: those the updater knows by itself (toolkit.updates.ReleaseKeys), or each given with a `--public`.
 */
object Cli {
    @JvmStatic
    fun main(args: Array<String>) {
        val code = when (args.firstOrNull()) {
            "single-file" -> singleFile(args.drop(1))
            "linux-front" -> linuxFront(args.drop(1))
            "release-key" -> releaseKey(args.drop(1))
            "sign-release" -> signRelease(args.drop(1))
            else -> usage("commands: single-file, linux-front, release-key, sign-release")
        }
        kotlin.system.exitProcess(code)
    }

    private fun singleFile(args: List<String>): Int {
        val dir = args.getOrNull(0)?.takeIf { !it.startsWith("--") }?.let(Path::of) ?: return usage("single-file needs an app directory")
        val output = args.getOrNull(1)?.takeIf { !it.startsWith("--") }?.let(Path::of) ?: return usage("single-file needs the program to write")
        if ("--launcher" in args && option(args, "--launcher") == null) return usage("--launcher needs the launcher's path in the directory")
        val launcher = option(args, "--launcher") ?: "${dir.toAbsolutePath().normalize().fileName}.exe"
        if ("--splash" in args && option(args, "--splash") == null) return usage("--splash needs the directory of the app's splash")
        val system = if ("--system" in args) {
            val id = option(args, "--system") ?: return usage("--system needs a system: windows-x86_64 or linux-x86_64")
            PackageSystem.of(id) ?: return usage("no system $id: windows-x86_64 or linux-x86_64")
        } else {
            PackageSystem.host()
        }
        if (system == PackageSystem.MAC || system == PackageSystem.MAC_INTEL) {
            // A Mac app is its bundle, one item as Finder shows it: made to show the splash as it starts, and signed again.
            val splash = option(args, "--splash")?.let(Path::of) ?: return usage("single-file on a Mac needs --splash: the bundle is already one item")
            MacSplash.write(dir, launcher, output, splash, ::sign)?.let { why ->
                println("could not sign $output again: $why")
                return 1
            }
            println("wrote $dir as $output, showing its card as it starts")
            return 0
        }
        val product = option(args, "--product") ?: return usage("single-file needs --product: the id of the product it packages")
        val companions = args.indices.filter { args[it] == "--companion" }
            .map { args.getOrNull(it + 1)?.takeIf { value -> !value.startsWith("--") } ?: return usage("--companion needs another launcher's path in the directory") }
        if ("--icon" in args && option(args, "--icon") == null) return usage("--icon needs the program's .ico file")
        val home = option(args, "--home")
        if ("--home" in args && (home == null || !SingleFile.isHome(home))) return usage("--home needs the name of a directory of the product's in the person's home, as .acme")
        val level = option(args, "--level")?.toIntOrNull()
        if ("--level" in args && (level == null || level !in 1..SingleFile.SMALLEST)) return usage("--level needs a number from 1 to ${SingleFile.SMALLEST}")
        SingleFile.write(dir, launcher, output, product, option(args, "--splash")?.let(Path::of), system, option(args, "--icon")?.let(Path::of), home ?: SingleFile.defaultHome(product), level ?: SingleFile.LEVEL)
        println("wrote $dir as $output (${Files.size(output) / (1 shl 20)} MB, key ${SingleFile.key(output)})")
        for (companion in companions) println("wrote its launcher $companion as ${SingleFile.writeCompanion(dir, companion, output, system)}")
        return 0
    }

    private fun linuxFront(args: List<String>): Int {
        val dir = args.getOrNull(0)?.let(Path::of) ?: return usage("linux-front needs the app directory")
        val names = args.drop(1).ifEmpty { return usage("linux-front needs the launchers to make the front") }
        LinuxFront.install(dir, names)
        println("made the toolkit's front ${names.joinToString()} in $dir")
        return 0
    }

    private fun releaseKey(args: List<String>): Int {
        val key = when (args.singleOrNull()) {
            "new" -> ReleaseSigning.newKey().also(::println)
            "public" -> null
            else -> return usage("release-key: new or public")
        }
        val signing = ReleaseSigning.read(key?.byteInputStream() ?: System.`in`) ?: return usage(NO_KEY)
        if (key == null) println(signing.publicKey) else System.err.println("public half: ${signing.publicKey}")
        return 0
    }

    private fun signRelease(args: List<String>): Int {
        val manifest = args.getOrNull(0)?.takeIf { !it.startsWith("--") }?.let(Path::of) ?: return usage("sign-release needs the manifest to write")
        val program = option(args, "--program") ?: return usage("sign-release needs --program: the program's id")
        val version = option(args, "--version") ?: return usage("sign-release needs --version")
        val public = args.indices.filter { args[it] == "--public" }.map { args.getOrNull(it + 1).orEmpty().lowercase() }
            .ifEmpty { ReleaseKeys.ISYCAT }
        if (public.any { !Regex("[0-9a-f]{128}").matches(it) }) return usage("--public needs 128 hex digits: a public key the program carries")
        val files = LinkedHashMap<String, Path>()
        for (argument in args.drop(1).filter { '=' in it }) {
            val file = Path.of(argument.substringAfter('='))
            if (!Files.isRegularFile(file)) return usage("there is no file $file")
            if (files.put(argument.substringBefore('='), file) != null) return usage("two files for ${argument.substringBefore('=')}")
        }
        val signing = ReleaseSigning.read(System.`in`) ?: return usage(NO_KEY)
        if (signing.publicKey !in public) return usage("the key on the input is not one the program carries")
        if (public.distinct().size < 2) System.err.println("warning: $program carries one key alone, so the copies people have can never be given another (docs/updates.md)")
        try {
            Files.writeString(manifest, signing.manifest(program, version, files))
        } catch (unfit: IllegalArgumentException) {
            return usage(unfit.message.orEmpty())
        }
        println("signed $program $version for ${files.keys.joinToString()} in $manifest")
        return 0
    }

    private const val NO_KEY = "the key on the input is missing or damaged"

    /** Signs the Mac bundle [bundle] ad hoc, as a bundle changed after jpackage signed it must be; null where it was. */
    private fun sign(bundle: Path): String? {
        val process = ProcessBuilder("codesign", "--force", "--deep", "--sign", "-", bundle.toString()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(5, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            return "codesign took over 5 minutes"
        }
        return if (process.exitValue() == 0) null else "codesign failed (exit ${process.exitValue()}): ${output.trim()}"
    }

    private fun usage(why: String): Int {
        System.err.println(why)
        return 2
    }

    private fun option(args: List<String>, name: String): String? = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
}
