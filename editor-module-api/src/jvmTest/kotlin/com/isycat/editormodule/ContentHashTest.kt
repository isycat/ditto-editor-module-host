package com.isycat.editormodule

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** The browser's SHA-256, in Kotlin, hashes as Java's does, at every length around a block's edges. */
class ContentHashTest {
    @Test
    fun kotlinsHashIsJavas() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha256Hex(ByteArray(0)))
        val random = Random(7)
        for (size in (0..200) + listOf(1000, 4096, 65_537)) {
            val bytes = random.nextBytes(size)
            assertEquals(contentHash(bytes), sha256Hex(bytes), "$size bytes")
        }
    }
}
