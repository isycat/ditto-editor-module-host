package com.isycat.editormodule.host

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.EagerInitialization
import kotlin.native.NoInline
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/**
 * Has Kotlin's garbage collector start its finalizer thread before `main`, in every Windows program on the host, while
 * the program has no thread of its own. Kotlin otherwise starts it in the first collection that finds something to
 * finalize, soon after the start, and that could stop the program for good (Kotlin 2.4.21, EDITOR-95; about 1 start in 1,000):
 * - an ending thread runs its destructors under winpthreads' one global lock, and the runtime's waits there for the lock
 *   of all workers;
 * - a thread that gives a worker a job holds that lock while it pauses, as the heap has outgrown its target, until the
 *   next collection is done;
 * - the collector doesn't get to it: it is in pthread_create for the finalizer thread, which needs winpthreads' lock.
 *
 * The thread stays for the whole run, so once is enough. Only winpthreads runs destructors under a lock that starting a
 * thread takes: glibc and macOS don't, so Linux and macOS need none of this.
 *
 * Kotlin deprecates [EagerInitialization] but has no other way to run a library's code before `main`. Should it go while
 * the runtime still has the fault, [startFinalizerThread] becomes public, for programs to call first in their `main`.
 */
@Suppress("unused", "DEPRECATION")
@OptIn(ExperimentalStdlibApi::class)
@EagerInitialization
private val started: Unit = startFinalizerThread()

/** Collects once with one object to finalize, and notes in [FinalizerThread] whether the collection took it. */
@OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)
private fun startFinalizerThread() {
    val dropped = drop()
    GC.collect()
    FinalizerThread.started = dropped.get() == null
}

/** An object nothing holds, which the collector has to finalize as a weak reference was made to it. Apart, as the caller's stack would still hold it. */
@OptIn(ExperimentalNativeApi::class)
@NoInline
private fun drop(): WeakReference<Any> = WeakReference(Any())
