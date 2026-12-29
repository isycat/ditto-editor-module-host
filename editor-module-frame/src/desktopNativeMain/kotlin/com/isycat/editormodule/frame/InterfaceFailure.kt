@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.concurrent.ObsoleteWorkersApi::class)

package com.isycat.editormodule.frame

import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.time.Duration.Companion.seconds

/**
 * An error in a native program's interface ends the program: its crash report is written, the program keeps what it has
 * unsaved ([OwnWindow.onFailure]), and the process ends, whatever becomes of that work.
 *
 * Such an error comes three ways: it ends a window's composition ([ended], as those of its effects and of its clicks do),
 * it leaves the event loop ([during], Linux's keys), or it leaves a call of the system's, where the runtime ends the
 * process as soon as the hook for uncaught errors returns (Windows' keys). That hook also hears of errors of a coroutine
 * of the program's own, after which it goes on: they are left alone.
 */
internal object InterfaceFailure {
    private var work: () -> ((Throwable) -> Unit)? = { null }
    private var main = -1

    /** 1 from the first error that ends the program on. */
    private val ending = AtomicInt(0)

    /** Runs [window], the program's, on this, the main thread: an error that ends the program meanwhile has it do its [work] first, as that stands then. */
    fun during(work: () -> ((Throwable) -> Unit)?, window: () -> Unit) {
        this.work = work
        main = Worker.current.id
        val before = setUnhandledExceptionHook(null)
        val hook: ReportUnhandledExceptionHook = { failure -> uncaught(failure, before) }
        setUnhandledExceptionHook(hook)
        try {
            window()
        } catch (failure: Throwable) {
            // A program that has nothing to do then may still catch it.
            if (work() != null) ended(failure)
            throw failure
        } finally {
            this.work = { null }
            // One the program set since then stays, and calls this one, which has no work any more.
            val last = setUnhandledExceptionHook(before)
            if (last !== hook) setUnhandledExceptionHook(last)
        }
    }

    /** [failure] ended the interface: ends the program, unless another error does already. */
    fun ended(failure: Throwable) {
        if (!ending.compareAndSet(0, 1)) return
        // Its report first, which nothing that follows may lose. Without a hook the runtime would end the process there.
        RunCrashes.ends(failure)
        val hook = setUnhandledExceptionHook(null)
        setUnhandledExceptionHook(hook)
        runCatching { hook?.invoke(failure) }
        keep(failure)
        terminateWithUnhandledException(failure)
    }

    private fun uncaught(failure: Throwable, before: ReportUnhandledExceptionHook?) {
        before?.invoke(failure)
        val goesOn = before != null && ofCoroutine(failure)
        if (!goesOn && Worker.current.id == main && ending.compareAndSet(0, 1)) {
            keep(failure)
            if (before == null) terminateWithUnhandledException(failure)
        }
        // As the runtime does where nobody set a hook; not while [ended] has the process end.
        if (before == null && ending.value == 0) terminateWithUnhandledException(failure)
    }

    /** Whether a coroutine nobody waits for failed with it: kotlinx.coroutines then says which, in an error added to it, as it tells the hook. */
    private fun ofCoroutine(failure: Throwable) = failure.suppressedExceptions.any { it::class.simpleName == "DiagnosticCoroutineContextException" }

    /** Has the program keep what it has unsaved. What fails there is added to [failure]; after [WITHIN] the process ends, as the thread cannot be taken from it. */
    private fun keep(failure: Throwable) {
        val work = runCatching(work).getOrNull() ?: return
        val said = "${failure.stackTraceToString()}\nThe program did not keep its unsaved work within $WITHIN, and was ended.\n"
        val over = AtomicInt(0)
        Worker.start(name = "ends a hung program").execute(TransferMode.SAFE, { over to said }) { (over, said) ->
            platform.posix.usleep(WITHIN.inWholeMicroseconds.toUInt())
            if (over.compareAndSet(0, 1)) endAtOnce(said)
        }
        try {
            work(failure)
        } catch (another: Throwable) {
            if (another !== failure) failure.addSuppressed(another)
        }
        // Ended by the other thread at this very moment: it is to say so whole.
        if (!over.compareAndSet(0, 1)) while (true) platform.posix.usleep(100_000u)
    }

    /** As [toolkit.ui.host.runApplication] waits on the JVM. */
    private val WITHIN = 10.seconds
}

/** Writes [said] to the errors and ends the process with a status that says it failed, running nothing more of it. */
internal expect fun endAtOnce(said: String): Nothing
