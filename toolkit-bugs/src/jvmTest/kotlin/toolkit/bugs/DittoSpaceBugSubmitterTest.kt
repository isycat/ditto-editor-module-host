package toolkit.bugs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import toolkit.shell.WebResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DittoSpaceBugSubmitterTest {
    @Test
    fun stagesReportPayloadAndOpensReturnedUrlInBrowser() {
        var postedUrl: String? = null
        var postedBody: String? = null
        var openedUrl: String? = null
        val submitter = DittoSpaceBugSubmitter(
            baseUrlProvider = { "https://dittospace.isy.cat/" },
            post = { url, ct, body ->
                assertEquals("application/json", ct)
                postedUrl = url
                postedBody = body.decodeToString()
                WebResponse(201, """{"token":"tok_abc12345","url":"https://dittospace.isy.cat/report/tok_abc12345"}""".encodeToByteArray())
            },
            browse = { url ->
                openedUrl = url
                true
            },
        )

        val source = BugSource(
            app = "ditto3d",
            version = "0.2.0",
            name = "ditto3D",
            attachments = { mapOf("frames.csv" to "f,ms\n1,8.3".encodeToByteArray()) },
            project = { "scene.ditto3d" },
        )
        val resultUrl = submitter.submit(
            description = "Viewport flickers on zoom",
            source = source,
            window = PixelArea(0, 0, 1500, 920),
            crop = PixelArea(10, 20, 400, 300),
            full = byteArrayOf(1, 2, 3),
            screenshot = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
            original = null,
            marks = listOf(BugMark("arrow", PixelArea(10, 20, 50, 30))),
        )

        assertEquals("https://dittospace.isy.cat/api/reports/stage", postedUrl)
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", resultUrl)
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", openedUrl)

        val json = Json.parseToJsonElement(postedBody!!).jsonObject
        assertEquals("ditto3d", json["project"]?.jsonPrimitive?.content)
        assertEquals("ditto3D", json["app_name"]?.jsonPrimitive?.content)
        assertEquals("Viewport flickers on zoom", json["description"]?.jsonPrimitive?.content)
        assertTrue(!json["screenshot_png_base64"]?.jsonPrimitive?.content.isNullOrBlank())
        assertEquals(1, json["marks"]?.jsonArray?.size)
        assertEquals(1, json["attachments"]?.jsonArray?.size)
    }

    @Test
    fun reportsClearErrorWhenServerOrBrowserFails() {
        val offline = DittoSpaceBugSubmitter(
            baseUrlProvider = { "https://dittospace.isy.cat" },
            post = { _, _, _ -> null },
            browse = { true },
        )
        val source = BugSource("ditto3d", "0.1.0", "ditto3D")
        val err = assertFailsWith<IllegalStateException> {
            offline.submit("bug", source, PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList())
        }
        assertTrue(err.message.orEmpty().contains("could not reach dittoSPACE"))
    }

    @Test
    fun rejectsUnsafeSchemesRedirectsAndCommandInjectionUrls() {
        val source = BugSource("ditto3d", "0.1.0", "ditto3D")
        val badResponses = listOf(
            """{"url":"file:///C:/Windows/System32/cmd.exe"}""",
            """{"url":"javascript:alert(1)"}""",
            """{"url":"https://evil.example/report/tok_12345678"}""",
            """{"url":"https://dittospace.isy.cat/report/tok_12345678\" & calc.exe"}""",
            """{"token":"../../etc/passwd"}""",
        )
        for (body in badResponses) {
            var browseCalled = false
            val submitter = DittoSpaceBugSubmitter(
                baseUrlProvider = { "https://dittospace.isy.cat" },
                post = { _, _, _ -> WebResponse(201, body.encodeToByteArray()) },
                browse = { browseCalled = true; true },
            )
            assertFailsWith<IllegalStateException>("should reject $body") {
                submitter.submit("bug", source, PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList())
            }
            assertTrue(!browseCalled, "browse() must never be called for unsafe response: $body")
        }

        // Unsafe DITTOSPACE_URL (non-https remote or shell metacharacters) must also be rejected before any HTTP call
        val badBases = listOf("file:///tmp", "http://evil.example", "https://dittospace.isy.cat;calc.exe")
        for (badBase in badBases) {
            val submitter = DittoSpaceBugSubmitter(
                baseUrlProvider = { badBase },
                post = { _, _, _ -> error("must not post to unsafe base") },
                browse = { error("must not browse unsafe base") },
            )
            assertFailsWith<IllegalStateException>("should reject base $badBase") {
                submitter.submit("bug", source, PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList())
            }
        }
    }
}
