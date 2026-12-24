@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.convert
import kotlinx.coroutines.delay
import platform.Foundation.NSAppleEventDescriptor
import platform.Foundation.NSAppleEventSendNoReply
import platform.Foundation.NSBundle
import platform.posix.SIGTERM
import platform.posix.kill
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.shell.ChildProcess

internal actual val ASKS = true
internal actual val ENDS_UNHEARD = false
internal actual val SIGNALS = true
internal actual val REPORTS = false

internal actual fun testProgram(): String = checkNotNull(NSBundle.mainBundle.executablePath)

/** The child sends it itself ([whileWaiting]): macOS lets no program quit another without the person's leave. */
internal actual fun endSession(child: ChildProcess, directory: FilePath) = Disk.write(directory.resolve(END), byteArrayOf(1))

internal actual fun terminate(child: ChildProcess) {
    kill(child.id.toInt(), SIGTERM)
}

internal actual suspend fun whileWaiting(directory: FilePath) {
    while (true) {
        delay(50)
        if (!exists(directory.resolve(END))) continue
        Disk.delete(directory.resolve(END))
        quitForLogOut()
    }
}

/** Quit as the login window sends it at a log-off: kAEQuitApplication, its reason kAEReallyLogOut. */
private fun quitForLogOut() {
    val quit = NSAppleEventDescriptor.appleEventWithEventClass(code("aevt"), code("quit"), NSAppleEventDescriptor.currentProcessDescriptor(), (-1).convert(), 0)
    quit.setAttributeDescriptor(NSAppleEventDescriptor.descriptorWithEnumCode(code("rlgo")), code("why?"))
    quit.sendEventWithOptions(NSAppleEventSendNoReply, 10.0, null)
}

private fun code(four: String): UInt = four.fold(0u) { code, char -> (code shl 8) or char.code.toUInt() }

private const val END = "end"
