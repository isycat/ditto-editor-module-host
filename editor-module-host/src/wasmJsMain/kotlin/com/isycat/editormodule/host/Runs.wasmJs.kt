@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.host

import kotlinx.coroutines.await
import kotlin.js.Promise

/**
 * Pages, each tab its own run: named at random as it opens, never twice, and running while it holds the Web Lock of its
 * name, which the browser lets go as the tab closes or crashes.
 */
actual val systemRuns: Runs = object : Runs {
    override val own: String = randomName()
    override val started: String? = null

    init {
        holdLock(LOCK_PREFIX + own)
    }

    override suspend fun running(name: String, started: String?): Boolean =
        heldLocks().await<JsArray<JsString>>().let { held -> (0 until held.length).any { held[it].toString() == LOCK_PREFIX + name } }
}

/** What a run's lock is named by, before its name. */
private const val LOCK_PREFIX = "editor-module-host run "

// Begins with a word: an id alone may begin with figures only, and would read as a process's.
private fun randomName(): String = js("'tab-' + crypto.randomUUID()")

/** Takes the lock [name] and holds it for as long as the page lives. */
private fun holdLock(name: String): Unit = js("{ navigator.locks.request(name, () => new Promise(() => {})); }")

private fun heldLocks(): Promise<JsArray<JsString>> = js("navigator.locks.query().then(s => s.held.map(l => l.name))")
