package ditto.gradle

import java.io.File

/**
 * A packaged image's class cache (Java 25's AOT cache, on the pinned Java, [PinnedJava]): the classes a start loads and
 * links, and their profiles, made by a first start off the screen as packaging ends ([train]) and kept beside the jars,
 * which every start then maps in. It takes the jars where they are when it is read, so it moves with the image and with
 * every copy of it, so long as the jars' modified times are kept (SingleFile keeps them to the nanosecond).
 */
object ClassArchive {
    /**
     * Makes the class cache of [image], an image on the pinned Java ([PinnedJava]), beside its jars: started as a person
     * starts it, with [training]'s arguments and [scratch] for what it writes, the JVM caching the classes it loaded as it
     * holds them, which its launcher then names ([cache]). Unlike Java 21's archive, the pinned Java's cache takes the
     * jars where they are when it is read, so it moves with the image and with every app copied from it. Fails, saying
     * why, unless the JVM then takes it.
     *
     * One JVM must make the cache: the one that runs the start. A start off the screen on Windows, run on the person's
     * desktop, starts again on a private desktop (toolkit.ui.host.PrivateDesktop), and then two JVMs hold the cache's file:
     * the one that waits and loaded 1.7k classes writes it over the other's 18k, which cannot (12-10, measured: 16 MB
     * against 163 MB). So on Windows the start runs on a private desktop from its first process, through [desktop] (the
     * toolkit's desktop program, [desktopProgram]), where it needs no second JVM; and the run fails where one was started.
     */
    fun train(image: File, launcher: String, scratch: File, display: String? = null, desktop: File? = null, training: (scratch: File) -> List<String>) {
        val app = File(image, Packaging.APP_DIRECTORY)
        val options = File(app, "$launcher.cfg")
        val exe = File(image, Packaging.launcher(launcher))
        val cache = cache(image, launcher)
        val named = "-XX:AOTCache=\$APPDIR/${cache.name}"
        val original = options.readText().let { text -> text.lines().filterNot { it == "java-options=$named" }.joinToString(System.lineSeparator()) }
        scratch.deleteRecursively()
        scratch.mkdirs()
        cache.apply { setWritable(true) }.delete()
        try {
            options.writeText(withOptions(original, listOf("-XX:AOTCacheOutput=\$APPDIR/${cache.name}", "-Xlog:aot=error,cds=error")))
            run((if (WINDOWS) listOfNotNull(desktop?.absolutePath) else emptyList()) + listOf(exe.absolutePath) + training(scratch), scratch, display, "training the class cache of $launcher")
            if (WINDOWS) restarted(scratch)?.let { error("$launcher's training start started itself again ($it): its class cache would hold the waiting JVM's classes, not the start's; run it through the desktop program") }
            check(cache.isFile && cache.length() > 0) { "$launcher's class cache was not written (${cache.name})" }
        } finally {
            options.writeText(if (cache.isFile) withOptions(original, listOf(named)) else original)
            File(app, "${cache.name}.config").delete()
        }
        Packaging.resign(image)
        checkTaken(image, launcher, scratch)
        scratch.deleteRecursively()
    }

    /**
     * Fails, saying why, unless a start of [image]'s [launcher] takes its class cache: the launcher itself, with its own
     * options and class path, told to say its Java's version and nothing more (`-version`), and to fail where it cannot
     * use the cache (`-XX:AOTMode=on`), as for a jar changed since, a cache cut short or none. Nothing of the program's
     * runs. Not `-XX:+PrintSharedArchiveAndExit`, which prints every class in the cache: 570 MB of text for a large
     * program, and more processor time than a check is given on GitHub's Windows machines (EDITOR-34). Leaves the options as they were.
     */
    internal fun checkTaken(image: File, launcher: String, scratch: File) {
        val options = File(File(image, Packaging.APP_DIRECTORY), "$launcher.cfg")
        val original = options.readBytes()
        scratch.mkdirs()
        val log = File(scratch, "check.log")
        val exit = try {
            options.writeText(withLastOptions(String(original), listOf("-XX:AOTMode=on", "-version")))
            val check = ProcessBuilder(File(image, Packaging.launcher(launcher)).absolutePath).directory(scratch).redirectErrorStream(true).redirectOutput(log).start()
            try {
                CHECK.await(check, "checking $launcher's class cache")
            } catch (over: IllegalStateException) {
                error("${over.message}; ${said(log, scratch)}")
            }
            check.exitValue()
        } finally {
            options.writeBytes(original)
        }
        val said = log.readLines()
        // Its version said is a JVM that came up, not a program that ran or a launcher that did nothing.
        check(exit == 0 && said.any { "Server VM" in it }) {
            "the JVM does not take $launcher's class cache in $image (exit $exit):\n" + said.takeLast(20).joinToString("\n")
        }
    }

    /** The toolkit's desktop program, which runs a start on a private desktop: written into [into] from the jar among [jars] that holds it; null off Windows. */
    fun desktopProgram(jars: Iterable<File>, into: File): File? {
        if (!WINDOWS) return null
        val entry = "toolkit/single/native/windows-x86_64/toolkit-desktop.exe"
        for (jar in jars.filter { it.isFile && it.name.endsWith(".jar") }) {
            java.util.zip.ZipFile(jar).use { zip ->
                val found = zip.getEntry(entry) ?: return@use
                into.mkdirs()
                return File(into, "toolkit-desktop.exe").also { target -> zip.getInputStream(found).use { input -> target.outputStream().use { input.copyTo(it) } } }
            }
        }
        error("no jar of the packaging tool holds $entry")
    }

    /** What a start that started itself again left in [scratch]: the desktop program it writes out for that (its name ends in `-desktop-<hash>.exe`), else null. */
    private fun restarted(scratch: File): String? =
        File(scratch, "temp").walkTopDown().firstOrNull { it.isFile && Regex(".+-desktop-[0-9a-f]+\\.exe").matches(it.name) }?.path

    private val WINDOWS = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** The class cache of [image]'s launcher [launcher] on the pinned Java, beside its jars. */
    fun cache(image: File, launcher: String) = File(File(image, Packaging.APP_DIRECTORY), "$launcher.aot")



    /** The launcher's options file [text] with [extra] Java options added. */
    private fun withOptions(text: String, extra: List<String>): String {
        val at = text.indexOf("[JavaOptions]")
        require(at >= 0) { "the launcher's options file has no [JavaOptions]" }
        val end = text.indexOf('\n', at) + 1
        return text.substring(0, end) + extra.joinToString("") { "java-options=$it\n" } + text.substring(end)
    }

    /** [text] with [last] after every Java option it has: Java reads none after `-version`. */
    internal fun withLastOptions(text: String, last: List<String>): String {
        val lines = text.lines()
        val from = lines.indexOf("[JavaOptions]")
        require(from >= 0) { "the launcher's options file has no [JavaOptions]" }
        val next = (from + 1 until lines.size).firstOrNull { lines[it].startsWith("[") } ?: lines.size
        val end = (from until next).last { lines[it].isNotBlank() } + 1
        return (lines.take(end) + last.map { "java-options=$it" } + lines.drop(end)).joinToString("\n")
    }

    private fun run(command: List<String>, scratch: File, display: String?, what: String) {
        WindowsArguments.check(command, what)
        val log = File(scratch, "run.log")
        val process = ProcessBuilder(command).directory(scratch).redirectErrorStream(true).redirectOutput(log).apply {
            // Where a start writes caches and settings: the scratch directory, never the person's.
            environment()["APPDATA"] = File(scratch, "appdata").absolutePath
            environment()["LOCALAPPDATA"] = File(scratch, "localappdata").absolutePath
            // Linux's and macOS's own places for them.
            environment()["XDG_CONFIG_HOME"] = File(scratch, "config").absolutePath
            environment()["XDG_DATA_HOME"] = File(scratch, "data").absolutePath
            environment()["XDG_CACHE_HOME"] = File(scratch, "cache").absolutePath
            // Where a start writes the programs it starts itself (the system's temporary directory).
            File(scratch, "temp").mkdirs()
            environment()["TEMP"] = File(scratch, "temp").absolutePath
            environment()["TMP"] = File(scratch, "temp").absolutePath
            display?.let { environment()["DISPLAY"] = it }
        }.start()
        // Measured by its work, as the archive's check is, so a machine busy with other tasks of the build ends no
        // run; past the limits the run is given (the editor's: quit within 120 s once settled or not), so one that
        // ends itself says why first; one that does not is ended, and what it wrote says where it stood.
        try {
            START.await(process, what)
        } catch (over: IllegalStateException) {
            error("${over.message}; ${said(log, scratch)}")
        }
        check(process.exitValue() == 0) { "$what failed (exit ${process.exitValue()}); ${said(log, scratch)}" }
    }

    /**
     * What a failed run wrote, for its failure: every exception it reported, whole, with each cause (an uncaught one on
     * the interface's thread comes long before the run's last lines), then its last lines; and where its whole log is
     * kept, beside [scratch], which is deleted.
     */
    private fun said(log: File, scratch: File): String {
        if (!log.isFile) return "it wrote nothing"
        val kept = File(scratch.parentFile, "${scratch.name}-failed.log")
        log.copyTo(kept, overwrite = true)
        return "its whole log is $kept\n" + said(log.readLines())
    }

    /** [lines]' exceptions, whole, each where it starts and with the frames and causes under it, then their last 20. */
    internal fun said(lines: List<String>): String {
        val thrown = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            if (EXCEPTION.containsMatchIn(lines[i])) {
                thrown += lines[i++]
                while (i < lines.size && (lines[i].startsWith("\t") || lines[i].startsWith(" ") || lines[i].startsWith("Caused by:") || lines[i].startsWith("Suppressed:"))) thrown += lines[i++]
            } else i++
        }
        val tail = lines.takeLast(20)
        return (if (thrown.isEmpty()) "" else "what it threw:\n" + thrown.joinToString("\n") + "\n") + "the last it wrote:\n" + tail.joinToString("\n")
    }

    /**
     * A check's limit: 2 minutes of its own processor time, where a check takes seconds. Its work, not the clock, so a
     * build beside it on the machine (an install's next build) slows it without failing it.
     */
    private val CHECK = WorkLimit(java.time.Duration.ofMinutes(2))

    /** A start's, listing its classes or archiving them: one measured on an idle machine used 73 s of processor time (11-30). */
    private val START = WorkLimit(java.time.Duration.ofMinutes(5))

    /** A line that starts an exception's report: `Exception in thread "AWT-EventQueue-0" java.lang...`, or a bare `...Exception: ...`. */
    private val EXCEPTION = Regex("""^(Exception in thread |(\S+\.)?\S*(Exception|Error)(: |$))""")
}
