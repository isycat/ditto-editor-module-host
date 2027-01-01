package com.isycat.ditto.github

/** A working copy kept as long as the test runs. */
internal class InMemory : KeptCopy {
    var copy: WorkingCopy? = null
    val contents = mutableMapOf<String, ByteArray>()

    override suspend fun copy() = copy

    override suspend fun keep(copy: WorkingCopy) {
        this.copy = copy
    }

    override suspend fun content(blob: String) = contents[blob]

    override suspend fun keep(blob: String, content: ByteArray) {
        contents[blob] = content
    }

    override suspend fun drop(blobs: Set<String>) {
        contents -= blobs
    }

    override suspend fun forget() {
        copy = null
        contents.clear()
    }
}
