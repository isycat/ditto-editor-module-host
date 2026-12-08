package com.isycat.editormodule

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

@Suppress("NOTHING_TO_INLINE")
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = synchronized(lock, work)

internal actual fun nowMillis(): Long = System.currentTimeMillis()

internal actual fun clockText(millis: Long): String = LocalTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).toString()

internal actual fun printError(line: String) = System.err.println(line)
