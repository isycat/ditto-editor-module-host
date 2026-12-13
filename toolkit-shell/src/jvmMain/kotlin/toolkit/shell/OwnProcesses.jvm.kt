package toolkit.shell

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import java.io.IOException
import java.nio.file.Path

actual object OwnProcesses {
    private val os = System.getProperty("os.name").orEmpty()
    private val windows = os.startsWith("Windows")

    @Volatile
    private var contained = false

    // Linux and macOS: the keeper, which ends what this program started once it has ended, and starts the person's.
    @Volatile
    private var keeper: Process? = null

    /** The keeper's state, for a program's own record: running, ended (its exit code), or why it did not start. */
    internal fun keeperState(): String = keeper?.let { if (it.isAlive) "running" else "ended with ${it.exitValue()}" }
        ?: "not started: ${keeperFailure ?: "no toolkit-keeper for this system"}"

    /** Why the keeper did not start, where it did not. */
    @Volatile
    internal var keeperFailure: Throwable? = null
        private set

    actual fun contain() {
        if (contained) return
        contained = true
        if (windows) {
            WindowsJob.enter()
            return
        }
        runCatching { PosixGroup.lead() }
        keeper = runCatching { startKeeper() }.onFailure { keeperFailure = it }.getOrNull()
        Runtime.getRuntime().addShutdownHook(Thread({ stopAll() }, "toolkit-own-processes"))
    }

    /**
     * Linux and macOS: has the keeper start [command] for the person, in [directory] with [environment], in a session of
     * its own, so it outlives the program: false where no keeper runs (the program does not contain its processes).
     */
    internal fun startForPerson(command: List<String>, directory: Path?, environment: Map<String, String>): Boolean {
        val pipe = keeper?.takeIf { it.isAlive }?.outputStream ?: return false
        val fields = listOf(directory?.toString().orEmpty(), environment.size.toString()) +
            environment.map { (name, value) -> "$name=$value" } + command
        val record = java.io.ByteArrayOutputStream()
        record.write("start ${fields.size}\n".toByteArray())
        for (field in fields) {
            val bytes = field.toByteArray()
            record.write("${bytes.size}:".toByteArray())
            record.write(bytes)
            record.write(','.code)
        }
        return synchronized(this) {
            runCatching {
                pipe.write(record.toByteArray())
                pipe.flush()
            }.isSuccess
        }
    }

    /** Stops every process this one started, the latest first, as the program ends; the keeper ends after it. */
    private fun stopAll() {
        val kept = keeper?.pid()
        val own = ProcessHandle.current().descendants().filter { it.pid() != kept }.toList()
        for (process in own.asReversed()) process.destroyForcibly()
    }

    /**
     * Starts toolkit-keeper (toolkit-single-native's, for this system), written out of this program's classes once per
     * version of it, into the install's cache (toolkit.files.Install): it ends this program's processes once this
     * program has ended, a kill included. Its standard input is the pipe [startForPerson] writes to; its end closing says
     * the program has ended.
     */
    private fun startKeeper(): Process? {
        val arch = when (System.getProperty("os.arch").lowercase()) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "aarch64"
            else -> return null
        }
        val platform = (if (os.startsWith("Mac")) "macos-" else "linux-") + arch
        val bytes = OwnProcesses::class.java.classLoader.getResourceAsStream("toolkit/single/native/$platform/toolkit-keeper")?.use { it.readBytes() } ?: return null
        val key = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        val base = toolkit.files.Install.cache("keeper")
        val file = base.resolve("toolkit-keeper-$key")
        if (!java.nio.file.Files.isRegularFile(file) || java.nio.file.Files.size(file) != bytes.size.toLong()) {
            java.nio.file.Files.createDirectories(base)
            val partial = java.nio.file.Files.createTempFile(base, "toolkit-keeper", ".partial")
            java.nio.file.Files.write(partial, bytes)
            partial.toFile().setExecutable(true)
            runCatching { java.nio.file.Files.move(partial, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
                .onFailure { java.nio.file.Files.deleteIfExists(partial) }
        }
        return ProcessBuilder(file.toString(), ProcessHandle.current().pid().toString())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    }
}

/**
 * Linux and macOS: the program leads a process group of its own, which what it starts is in, and stays in as its
 * starter ends: the keeper ends the group once the program has ended. Not where a terminal runs the program in its
 * foreground, whose Ctrl+C ends the terminal's foreground group: there the keeper follows its process tree alone.
 */
internal object PosixGroup {
    private interface C : Library {
        fun getpid(): Int
        fun getpgrp(): Int
        fun setpgid(pid: Int, group: Int): Int
        fun isatty(descriptor: Int): Int
        fun tcgetpgrp(descriptor: Int): Int
    }

    fun lead() {
        val c = Native.load("c", C::class.java)
        val pid = c.getpid()
        if (c.getpgrp() == pid) return
        if (c.isatty(0) == 1 && c.tcgetpgrp(0) == c.getpgrp()) return
        c.setpgid(0, 0)
    }
}

/**
 * The Windows job the program is in ([OwnProcesses]): every process it starts is in it too, and the system ends them all
 * once the program's process ends, which closes its one handle to the job. What [Outside] starts for the person breaks
 * away from it ([startApart]).
 */
internal object WindowsJob {
    private val kernel by lazy { Native.load("kernel32", Kernel::class.java) }

    /** Puts this process in a job of its own that ends every process in it as this one ends. */
    fun enter() {
        val job = kernel.CreateJobObjectW(null, null) ?: return
        // JOBOBJECT_EXTENDED_LIMIT_INFORMATION: its basic limits' LimitFlags lie after two 64-bit time limits.
        val limits = Memory(EXTENDED_LIMIT_SIZE.toLong()).apply { clear() }
        limits.setInt(LIMIT_FLAGS_OFFSET.toLong(), JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE or JOB_OBJECT_LIMIT_BREAKAWAY_OK)
        if (!kernel.SetInformationJobObject(job, JOB_OBJECT_EXTENDED_LIMIT_INFORMATION, limits, EXTENDED_LIMIT_SIZE)) return
        // The handle stays open as long as the process runs: its closing, as the process ends, ends the job's processes.
        kernel.AssignProcessToJobObject(job, kernel.GetCurrentProcess())
    }

    /**
     * Starts [line], a command line as Windows takes one ([commandLine]), apart from the program's job, so it outlives the
     * program: in [directory] where one is named, with [environment], without a console window, its output nowhere, as
     * Java starts a process: its process id. Throws where it cannot start.
     */
    @Throws(IOException::class)
    fun startApart(line: String, directory: Path?, environment: Map<String, String>): Long {
        val writable = Memory((line.length + 1) * 2L).apply { setWideString(0, line) }
        val block = environmentBlock(environment)
        val startup = Memory(STARTUP_SIZE.toLong()).apply { clear(); setInt(0, STARTUP_SIZE) }
        val started = Memory(PROCESS_INFORMATION_SIZE.toLong()).apply { clear() }
        val flags = CREATE_NO_WINDOW or CREATE_UNICODE_ENVIRONMENT
        // Out of the job where it lets one go; where a job the program was started in does not, as part of it.
        val ok = kernel.CreateProcessW(null, writable, null, null, false, flags or CREATE_BREAKAWAY_FROM_JOB, block, directory?.toString()?.let(::WString), startup, started) ||
            (Native.getLastError() == ERROR_ACCESS_DENIED && kernel.CreateProcessW(null, writable, null, null, false, flags, block, directory?.toString()?.let(::WString), startup, started))
        if (!ok) throw IOException("Cannot run $line: Windows error ${Native.getLastError()}")
        kernel.CloseHandle(started.getPointer(0))
        kernel.CloseHandle(started.getPointer(Native.POINTER_SIZE.toLong()))
        // PROCESS_INFORMATION's process id follows its two handles.
        return started.getInt(2L * Native.POINTER_SIZE).toLong() and 0xffffffffL
    }

    /** [command] as one command line, quoted as programs' C runtimes split one back (CommandLineToArgvW's rules). */
    internal fun commandLine(command: List<String>): String = command.joinToString(" ") { word ->
        if (word.isNotEmpty() && word.none { it == ' ' || it == '\t' || it == '"' || it == '\n' }) return@joinToString word
        buildString {
            append('"')
            var slashes = 0
            for (c in word) {
                when (c) {
                    '\\' -> slashes++
                    '"' -> { repeat(slashes * 2 + 1) { append('\\') }; slashes = 0; append('"') }
                    else -> { repeat(slashes) { append('\\') }; slashes = 0; append(c) }
                }
            }
            repeat(slashes * 2) { append('\\') }
            append('"')
        }
    }

    /** [environment] as Windows takes one: `name=value` strings in UTF-16, sorted by name, ending with an empty one. */
    private fun environmentBlock(environment: Map<String, String>): Memory {
        val text = environment.entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
            .joinToString("") { "${it.key}=${it.value}\u0000" } + "\u0000"
        val block = Memory(text.length * 2L + 2)
        block.setWideString(0, text)
        return block
    }

    /** What of kernel32 the job and [startApart] use. */
    private interface Kernel : Library {
        fun CreateJobObjectW(attributes: Pointer?, name: WString?): Pointer?

        fun SetInformationJobObject(job: Pointer, kind: Int, information: Pointer, length: Int): Boolean

        fun AssignProcessToJobObject(job: Pointer, process: Pointer): Boolean

        fun GetCurrentProcess(): Pointer

        fun CreateProcessW(
            application: WString?, commandLine: Pointer, processAttributes: Pointer?, threadAttributes: Pointer?,
            inheritHandles: Boolean, flags: Int, environment: Pointer?, directory: WString?, startup: Pointer, information: Pointer,
        ): Boolean

        fun CloseHandle(handle: Pointer?): Boolean
    }

    private const val JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9
    private const val JOB_OBJECT_LIMIT_BREAKAWAY_OK = 0x800
    private const val JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x2000
    private const val CREATE_BREAKAWAY_FROM_JOB = 0x01000000
    private const val CREATE_UNICODE_ENVIRONMENT = 0x400
    private const val CREATE_NO_WINDOW = 0x08000000
    private const val ERROR_ACCESS_DENIED = 5

    // The 64-bit layouts: JOBOBJECT_EXTENDED_LIMIT_INFORMATION, STARTUPINFOW and PROCESS_INFORMATION.
    private const val EXTENDED_LIMIT_SIZE = 144
    private const val LIMIT_FLAGS_OFFSET = 16
    private const val STARTUP_SIZE = 104
    private const val PROCESS_INFORMATION_SIZE = 24
}
