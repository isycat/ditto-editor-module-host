package com.isycat.editormodule.host

/** Processes, by the JVM's ProcessHandle: an id, and its start, a second's slack between the clocks' grains. */
actual val systemRuns: Runs = object : Runs {
    private val process = ProcessHandle.current()
    override val own: String = process.pid().toString()
    override val started: String? = process.info().startInstant().orElse(null)?.toString()

    override suspend fun running(name: String, started: String?): Boolean {
        val id = name.toLongOrNull() ?: return false
        val other = ProcessHandle.of(id).orElse(null)?.takeIf { it.isAlive } ?: return false
        val at = other.info().startInstant().orElse(null) ?: return true
        val said = started?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() } ?: return true
        return java.time.Duration.between(said, at).abs() <= java.time.Duration.ofSeconds(1)
    }
}
