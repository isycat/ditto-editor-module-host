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

    // Linux and macOS: the keeper, which ends what this program started once it has ended, and the pipe it hears on.
    @Volatile
    private var keeper: Process? = null

    actual fun contain() {
        if (contained) return
        contained = true
        if (windows) {
            WindowsJob.enter()
            return
        }
        keeper = runCatching { startKeeper() }.getOrNull()
        Runtime.getRuntime().addShutdownHook(Thread({ stopAll() }, "toolkit-own-processes"))
    }

    /**
     * Linux and macOS: [pid], a process started for the person ([Outside]), and what it starts, are theirs: the keeper
     * leaves them running once the program has ended.
     */
    internal fun apart(pid: Long) {
        if (windows) return
        persons += pid
        val pipe = keeper?.outputStream ?: return
        synchronized(this) {
            runCatching {
                pipe.write("apart $pid\n".toByteArray())
                pipe.flush()
            }
        }
    }

    // Linux and macOS: the processes started for the person ([apart]).
    private val persons = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /**
     * Stops every process this one started, the latest first, as the program ends: the person's ([apart]) and theirs
     * run on, and the keeper ends after it.
     */
    private fun stopAll() {
        val spared = (listOfNotNull(keeper?.pid()) + persons.flatMap { pid ->
            ProcessHandle.of(pid).map { listOf(pid) + it.descendants().map(ProcessHandle::pid).toList() }.orElse(listOf(pid))
        }).toSet()
        val own = ProcessHandle.current().descendants().filter { it.pid() !in spared }.toList()
        for (process in own.asReversed()) process.destroyForcibly()
    }

    /**
     * Starts toolkit-keeper (toolkit-single-native's, for this system), written out of this program's classes once per
     * version of it, into the install's cache (toolkit.files.Install): it ends this program's processes once this
     * program has ended, a kill included. Its standard input is the pipe [apart] writes to; its end closing says the
     * program has ended.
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
