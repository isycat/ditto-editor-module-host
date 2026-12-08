@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule

/** A browser runs a page's code on one thread: nothing to hold. */
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = work()

internal actual fun nowMillis(): Long = dateNow().toLong()

internal actual fun clockText(millis: Long): String = clockOf(millis.toDouble())

internal actual fun printError(line: String) = consoleError(line)

private fun dateNow(): Double = js("Date.now()")

private fun clockOf(millis: Double): String =
    js("(() => { const d = new Date(millis); const p = (n, w) => String(n).padStart(w, '0'); return p(d.getHours(), 2) + ':' + p(d.getMinutes(), 2) + ':' + p(d.getSeconds(), 2) + '.' + p(d.getMilliseconds(), 3); })()")

private fun consoleError(line: String): Unit = js("console.error(line)")
