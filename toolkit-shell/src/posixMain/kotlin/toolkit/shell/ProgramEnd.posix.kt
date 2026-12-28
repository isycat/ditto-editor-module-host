@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.concurrent.ObsoleteWorkersApi::class)

package toolkit.shell

import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.time.Duration.Companion.seconds
import platform.posix._exit
import platform.posix.fflush
import platform.posix.usleep

internal actual fun endAmongThreads(status: Int): Nothing {
    // Writing the output waits for a thread that is in the middle of its own, or for whoever reads it: not for long.
    Worker.start(name = "ends the program").execute(TransferMode.SAFE, { status }) {
        usleep(WITHIN.inWholeMicroseconds.toUInt())
        _exit(it)
    }
    OwnProcesses.stop()
    fflush(null)
    _exit(status)
    error("the process has ended")
}

private val WITHIN = 2.seconds
