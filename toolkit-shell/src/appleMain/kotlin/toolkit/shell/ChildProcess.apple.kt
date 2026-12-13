@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import platform.Foundation.NSFileHandle
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTask
import platform.Foundation.NSURL
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_t
import platform.darwin.dispatch_semaphore_wait

internal actual fun ownEnvironment(): List<String> =
    NSProcessInfo.processInfo.environment.entries.map { (name, value) -> "$name=$value" }

/** macOS: an NSTask (macOS's own library has no posix_spawn for a Kotlin program), its program found by env on the PATH. */
internal actual fun spawnPiped(command: List<String>, environment: List<String>, input: Int, output: Int, errors: Int): Spawned? {
    val task = NSTask()
    task.executableURL = NSURL.fileURLWithPath("/usr/bin/env")
    task.arguments = command
    task.environment = environment.associate { it.substringBefore('=') to it.substringAfter('=') }
    task.standardInput = NSFileHandle(fileDescriptor = input, closeOnDealloc = false)
    task.standardOutput = NSFileHandle(fileDescriptor = output, closeOnDealloc = false)
    task.standardError = NSFileHandle(fileDescriptor = errors, closeOnDealloc = false)
    val ended = dispatch_semaphore_create(0)
    task.terminationHandler = { _ -> dispatch_semaphore_signal(ended) }
    return if (task.launchAndReturnError(null)) Task(task, ended) else null
}

/** An NSTask, which waits for its process itself: its status read from it, never by waitpid. */
private class Task(private val task: NSTask, private val ended: dispatch_semaphore_t) : Spawned {
    override val id: Long get() = task.processIdentifier.toLong()

    override fun waitFor(): Int {
        // Its termination handler signals once; each waiter passes the signal on to the next.
        dispatch_semaphore_wait(ended, DISPATCH_TIME_FOREVER)
        dispatch_semaphore_signal(ended)
        return exitCode ?: -1
    }

    override val exitCode: Int?
        get() = if (task.running) null else if (task.terminationReason == platform.Foundation.NSTaskTerminationReasonUncaughtSignal) 128 + task.terminationStatus else task.terminationStatus

    override fun end() {
        if (task.running) platform.posix.kill(task.processIdentifier, platform.posix.SIGKILL)
    }
}
