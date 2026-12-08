@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule

/** A browser runs a page's code on one thread: nothing to hold. */
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = work()

internal actual fun nowMillis(): Long = dateNow().toLong()

internal actual fun localFields(millis: Long): IntArray {
    val at = millis.toDouble()
    return intArrayOf(dateField(at, 0), dateField(at, 1) + 1, dateField(at, 2), dateField(at, 3), dateField(at, 4), dateField(at, 5))
}

internal actual fun printError(line: String) = consoleError(line)

private fun dateNow(): Double = js("Date.now()")

// The [field]th of the local year, month (from 0), day, hours, minutes and seconds of the time [millis].
private fun dateField(millis: Double, field: Int): Int =
    js("(() => { const d = new Date(millis); return [d.getFullYear(), d.getMonth(), d.getDate(), d.getHours(), d.getMinutes(), d.getSeconds()][field]; })()")

private fun consoleError(line: String): Unit = js("console.error(line)")
