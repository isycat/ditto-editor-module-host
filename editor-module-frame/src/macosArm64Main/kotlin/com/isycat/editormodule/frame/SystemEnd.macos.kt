@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import platform.Foundation.NSAppleEventManager
import platform.darwin.DISPATCH_SOURCE_TYPE_SIGNAL
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_resume
import platform.darwin.dispatch_source_create
import platform.darwin.dispatch_source_set_event_handler
import platform.darwin.dispatch_source_t
import platform.posix.SIGTERM
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.signal

/**
 * macOS's: a log-off, shutdown or restart quits each program with an Apple event that says why, which reaches its delegate
 * as the person's Quit does ([LastWindowEnds]); a program stopped otherwise (launchd, a shell) gets SIGTERM.
 */
internal object MacSystemEnd {
    private var end = SystemEnd()
    private var quit: () -> Unit = {}

    /** Held here, as long as the process runs. */
    private var signals: dispatch_source_t = null

    /** From here on [end] is told of SIGTERM, on the main thread, and [quit] then ends the program. */
    fun listen(end: SystemEnd, quit: () -> Unit) {
        this.end = end
        this.quit = quit
        if (signals != null) return
        // The source hears a signal beside its handler, which must be there, as the default ends the process: one of the C
        // library's that does nothing. Not SIG_IGN, which the processes the program starts would take over.
        signal(SIGTERM, dlsym(dlopen(null, 0), "abs")?.reinterpret() ?: return)
        val source = dispatch_source_create(DISPATCH_SOURCE_TYPE_SIGNAL, SIGTERM.convert(), 0u, dispatch_get_main_queue()) ?: return
        dispatch_source_set_event_handler(source) {
            this.end.now()
            this.quit()
        }
        dispatch_resume(source)
        signals = source
    }

    /** Whether the Quit being answered is the session's end, by the reason its Apple event gives (kAEQuitReason). */
    fun sessionEnds(): Boolean {
        val why = NSAppleEventManager.sharedAppleEventManager().currentAppleEvent?.attributeDescriptorForKeyword(code("why?")) ?: return false
        return why.enumCodeValue in REASONS || why.typeCodeValue in REASONS
    }

    private fun code(four: String): UInt = four.fold(0u) { code, char -> (code shl 8) or char.code.toUInt() }

    /** kAELogOut, kAEReallyLogOut, kAEShowRestartDialog, kAERestart, kAEShowShutdownDialog, kAEShutDown. */
    private val REASONS = setOf("logo", "rlgo", "rrst", "rest", "rsdn", "shut").mapTo(HashSet(), ::code)
}
