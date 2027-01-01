package com.isycat.ditto.github

import kotlinx.coroutines.test.runTest
import toolkit.files.Disk
import toolkit.files.FilePath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The store of the system the test runs on; where it has none, as on a build machine, what is kept while the app runs. */
class SystemCredentialsTest {
    private val account = "https://sign.example/${Random.nextLong()}/"
    private val linux = FilePath.of("/proc/self").let { Disk.kind(it) != null }

    private fun store() = SystemCredentials("ditto test", account, "ditto.github.test")

    @Test
    fun whatIsKeptIsReadReplacedAndForgotten() = runTest {
        val store = store()
        if (!linux) assertTrue(store.lasts, "Windows and the Mac always have a store")
        assertNull(store.kept())
        try {
            listOf("first", "sécond, ${"long ".repeat(200)}").forEach { value ->
                store.keep(value)
                assertEquals(value, store.kept())
                if (!linux) assertTrue(store.lasts, "the system took it")
                if (store.lasts) assertEquals(value, store().kept(), "the next start reads it")
            }
        } finally {
            store.keep(null)
        }
        assertNull(store.kept())
        assertNull(store().kept())
    }
}
