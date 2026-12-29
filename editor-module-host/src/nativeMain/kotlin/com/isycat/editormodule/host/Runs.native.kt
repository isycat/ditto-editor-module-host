package com.isycat.editormodule.host

import toolkit.shell.Processes

/** Processes, by the system's own record of them ([Processes]): an id ([processRunName]), and its start in the system's own count. */
actual val systemRuns: Runs = object : Runs {
    override val own: String = processRunName(Processes.own)
    override val started: String? = Processes.started(Processes.own)

    override suspend fun running(name: String, started: String?): Boolean {
        if (name == own) return true
        // Another run of this process's id has ended: this one has the id now.
        val id = processOfRun(name)?.takeIf { it != Processes.own } ?: return false
        val at = Processes.started(id) ?: return false
        return started == null || at == started
    }
}
