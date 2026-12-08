package com.isycat.editormodule

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@Suppress("NOTHING_TO_INLINE")
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = synchronized(lock, work)

internal actual fun nowMillis(): Long = System.currentTimeMillis()

internal actual fun localFields(millis: Long): IntArray =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).let { intArrayOf(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute, it.second) }

internal actual fun printError(line: String) = System.err.println(line)
