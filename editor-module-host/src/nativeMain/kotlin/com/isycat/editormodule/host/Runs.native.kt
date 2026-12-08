package com.isycat.editormodule.host

import toolkit.shell.Processes

/** Processes, by the system's own record of them ([Processes]): an id, and its start in the system's own count. */
actual val systemRuns: Runs = object : Runs {
    override val own: String = Processes.own.toString()
    override val started: String? = Processes.started(Processes.own)

    override suspend fun running(name: String, started: String?): Boolean {
        val id = name.toLongOrNull() ?: return false
        val at = Processes.started(id) ?: return false
        return started == null || at == started
    }
}
