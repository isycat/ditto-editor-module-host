package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import toolkit.shell.Web
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A browser coming back from GitHub, stood in for by this system's own requests. */
class CallbackTest {
    @Test
    fun theBrowserIsSentOnAndWhatItCameBackWithIsKept() = runTest {
        val after = Callback("/after", "http://127.0.0.1:1/")
        val callback = Callback("/callback", "http://127.0.0.1:${after.port}/connected")
        try {
            val home = "http://127.0.0.1:${callback.port}"
            withContext(Dispatchers.IO) {
                assertEquals(404, Web.send("GET", "$home/favicon.ico")?.status)
                assertEquals(404, Web.send("GET", "$home/callback?code=a%20b&state=c%2Bd")?.status, "sent on to a page that is not there")
            }
            assertEquals(mapOf("code" to "a b", "state" to "c+d"), valuesOf(callback.returned()))
        } finally {
            callback.close()
            after.close()
        }
    }

    @Test
    fun onceClosedNothingAnswers() = runTest {
        val callback = Callback("/callback", "http://127.0.0.1:1/").also { it.close() }
        withContext(Dispatchers.IO) { assertNull(Web.send("GET", "http://127.0.0.1:${callback.port}/other", timeoutMillis = 2_000)) }
    }

    @Test
    fun aQueryIsReadAsItWasWritten() {
        assertEquals(mapOf("a" to "é 1", "b" to "", "c" to "%zz=x"), valuesOf("a=%C3%A9+1&b=&alone&c=%zz=x"))
        assertTrue(valuesOf("").isEmpty())
    }
}
