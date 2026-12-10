package toolkit.shell

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/**
 * [ProcessNames] on macOS, which has neither named pipes nor abstract sockets: a thread of the process named [name]
 * (pthread_setname_np names only the calling thread), waiting until the handle closes; the name goes with the thread,
 * and with the process however it ends. Listed through libproc: this user's processes (proc_listpids), their threads
 * (PROC_PIDLISTTHREADS) and each thread's name (PROC_PIDTHREADINFO); a process libproc will not read is left out.
 */
internal object MacNames {
    private interface Libc : Library {
        fun pthread_setname_np(name: String): Int
        fun getuid(): Int
    }

    private interface Proc : Library {
        fun proc_listpids(type: Int, typeInfo: Int, buffer: Memory?, size: Int): Int
        fun proc_pidinfo(pid: Int, flavor: Int, arg: Long, buffer: Memory?, size: Int): Int
    }

    private val libc: Libc by lazy { Native.load("c", Libc::class.java) }
    private val proc: Proc by lazy { Native.load("proc", Proc::class.java) }

    private const val PROC_UID_ONLY = 4
    private const val PROC_PIDLISTTHREADS = 6
    private const val PROC_PIDTHREADINFO = 5

    /** sizeof(struct proc_threadinfo): two uint64 times, eight int32 fields, then pth_name[64]. */
    private const val THREAD_INFO_SIZE = 112
    private const val NAME_OFFSET = 48

    /** The most threads of one process read: past it, a process's later threads are not looked at. */
    private const val MAX_THREADS = 8192

    fun publish(name: String): AutoCloseable {
        val named = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val thread = Thread({
            val result = libc.pthread_setname_np(name)
            if (result != 0) failure.set(IOException("thread name $name: error $result"))
            named.countDown()
            if (result != 0) return@Thread
            try {
                while (true) Thread.sleep(Long.MAX_VALUE)
            } catch (_: InterruptedException) {
            }
        }, name).apply { isDaemon = true }
        thread.start()
        named.await()
        failure.get()?.let { throw it }
        return AutoCloseable { thread.interrupt(); thread.join() }
    }

    fun named(prefix: String): List<String> {
        val uid = libc.getuid()
        val count = proc.proc_listpids(PROC_UID_ONLY, uid, null, 0) / 4
        if (count <= 0) return emptyList()
        val pids = Memory(4L * (count + 16))
        val listed = proc.proc_listpids(PROC_UID_ONLY, uid, pids, pids.size().toInt()) / 4
        val found = mutableListOf<String>()
        val info = Memory(THREAD_INFO_SIZE.toLong())
        val threads = Memory(8L * MAX_THREADS)
        for (i in 0 until listed) {
            val pid = pids.getInt(4L * i).takeIf { it > 0 } ?: continue
            val bytes = proc.proc_pidinfo(pid, PROC_PIDLISTTHREADS, 0, threads, threads.size().toInt())
            for (t in 0 until bytes / 8) {
                if (proc.proc_pidinfo(pid, PROC_PIDTHREADINFO, threads.getLong(8L * t), info, THREAD_INFO_SIZE) != THREAD_INFO_SIZE) continue
                val name = info.getString(NAME_OFFSET.toLong(), "US-ASCII")
                if (name.startsWith(prefix)) found += name
            }
        }
        return found.distinct()
    }
}
