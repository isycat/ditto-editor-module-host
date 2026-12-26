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
            project = { "/Users/ada/scene.ditto3d" },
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
            feedback = Feedback(FeedbackType.FEATURE, Vibe.custom("🚀")),
        )

        assertEquals("https://dittospace.isy.cat/api/reports/stage", postedUrl)
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", resultUrl)
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", openedUrl)

        val json = Json.parseToJsonElement(postedBody!!).jsonObject
        assertEquals("ditto3d", json["project"]?.jsonPrimitive?.content)
        assertEquals("ditto3D", json["app_name"]?.jsonPrimitive?.content)
        assertEquals("/Users/[user]/scene.ditto3d", json["context"]!!.jsonObject["Open file / project"]!!.jsonPrimitive.content)
        assertEquals("Viewport flickers on zoom", json["description"]?.jsonPrimitive?.content)
        assertTrue(!json["screenshot_png_base64"]?.jsonPrimitive?.content.isNullOrBlank())
        assertEquals("feature", json["type"]?.jsonPrimitive?.content)
        assertEquals("🚀", json["vibe"]?.jsonPrimitive?.content)
        assertEquals(1, json["marks"]?.jsonArray?.size)
        assertEquals(1, json["attachments"]?.jsonArray?.size)
    }

    /** A dittoSPACE that takes files of [file] bytes, [report] in a report and [files] of them, and keeps what it is sent. */
    private class Space(val file: Long = 100, val report: Long = 250, val files: Int = 10, val answers: (String) -> WebResponse? = { WebResponse(201, "{}".encodeToByteArray()) }) {
        val sent = linkedMapOf<String, Pair<String, ByteArray>>()
        var staged = ""
        var sentAsItOpened = -1
        val submitter = DittoSpaceBugSubmitter(
            baseUrlProvider = { "https://dittospace.isy.cat" },
            post = { url, type, body ->
                if (url.endsWith("/stage")) {
                    staged = body.decodeToString()
                    val at = "/api/reports/stage/tok_abc12345"
                    WebResponse(201, """{"token":"tok_abc12345","files_url":"$at/files","screenshot_url":"$at/screenshot","limits":{"file_bytes":$file,"report_bytes":$report,"files":$files}}""".encodeToByteArray())
                } else {
                    val name = url.removePrefix("https://dittospace.isy.cat/api/reports/stage/tok_abc12345/")
                    answers(name).also { if (it?.status == 201) sent[name] = type to body }
                }
            },
            browse = { true.also { sentAsItOpened = sent.size } },
        )

        fun submit(vararg files: FeedbackFile, screenshot: ByteArray = ByteArray(10), attached: Map<String, ByteArray> = emptyMap()) = submitter.submit(
            "bug", BugSource("ditto3d", "0.1.0", attachments = { attached }), PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10),
            byteArrayOf(1), screenshot, null, emptyList(), Feedback(FeedbackType.BUG), files.toList(),
        )
    }

    private fun file(name: String, size: Int) = FeedbackFile(name, size.toLong()) { ByteArray(size) { 7 } }

    private fun unread(name: String, size: Long) = FeedbackFile(name, size) { error("$name is over a limit and never read") }

    @Test
    fun attachedFilesAreSentAsTheyAreBeforeTheBrowserOpens() {
        val space = Space()
        val path = "C:\\Users\\ada\\a.txt".encodeToByteArray()
        val done = space.submit(file("größe & more.bin", 100), FeedbackFile("notes.txt", path.size.toLong()) { path })
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", done.url)
        assertEquals(emptyList(), done.unsent)
        assertEquals(listOf("files?name=gr%C3%B6%C3%9Fe%20%26%20more.bin", "files?name=notes.txt"), space.sent.keys.toList())
        assertEquals(2, space.sentAsItOpened)
        assertEquals("application/octet-stream", space.sent.getValue("files?name=notes.txt").first)
        assertTrue(path.contentEquals(space.sent.getValue("files?name=notes.txt").second))
        assertEquals(100L, done.limits?.fileBytes)
    }

    @Test
    fun aFileOverALimitTheServerNamedStaysBehindUnreadAndTheRestGoes() {
        // The picture's 10 bytes and one place count.
        val sizes = Space().submit(unread("film.mp4", 101), file("a", 100), file("b", 100), unread("c", 41), file("d", 40))
        assertEquals(listOf("film.mp4" to FeedbackLimit.FILE, "c" to FeedbackLimit.REPORT), sizes.unsent.map { it.name to it.limit })
        val space = Space(files = 3)
        val count = space.submit(file("a", 1), file("b", 1), unread("c", 1))
        assertEquals(listOf("c" to FeedbackLimit.FILES), count.unsent.map { it.name to it.limit })
        assertEquals(2, space.sentAsItOpened, "the browser opens all the same")
    }

    @Test
    fun whatTheServerOrTheDiskRefusesIsNamedAndTheRestGoes() {
        val space = Space(answers = { name ->
            when {
                "grew" in name -> WebResponse(413, """{"error":"too_large","limit":"file","message":"This file is too big."}""".encodeToByteArray())
                "odd" in name -> WebResponse(404, """{"error":"not_found","message":"expired"}""".encodeToByteArray())
                else -> WebResponse(201, "{}".encodeToByteArray())
            }
        })
        val done = space.submit(file("grew", 1), file("odd", 1), FeedbackFile("gone", 1) { error("no such file") }, file("fine", 1))
        assertEquals(listOf(FeedbackLimit.FILE, null, null), done.unsent.map { it.limit })
        assertEquals(listOf("This file is too big.", "expired", "it can't be read"), done.unsent.map { it.why })
        assertEquals(setOf("files?name=fine"), space.sent.keys)

        var tries = 0
        val silent = Space(answers = { tries++; null }).submit(file("a", 1), file("b", 1))
        assertEquals(listOf("a", "b"), silent.unsent.map { it.name })
        assertEquals(1, tries, "a server that stopped answering is not waited for again")
    }

    @Test
    fun aLargePictureAndWhatDoesNotFitTheReportGoByThemselves() {
        val large = 100L * 1024 * 1024
        val space = Space(file = large, report = large)
        val log = ("/Users/ada/x\n" + "y".repeat(200_000)).encodeToByteArray()
        val binary = byteArrayOf(0, -1, -2)
        space.submit(screenshot = ByteArray(10 * 1024 * 1024 + 1), attached = mapOf("short.log" to "hi".encodeToByteArray(), "long.log" to log, "state.bin" to binary))
        assertEquals("image/png", space.sent.getValue("screenshot").first)
        assertTrue(space.sent.getValue("files?name=long.log").second.decodeToString().startsWith("/Users/[user]/x"))
        assertTrue(binary.contentEquals(space.sent.getValue("files?name=state.bin").second))
        val json = Json.parseToJsonElement(space.staged).jsonObject
        assertEquals(null, json["screenshot_png_base64"])
        assertEquals("short.log", json["attachments"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun aReportRefusedOverALimitSaysWhichInTheServersWords() {
        val submitter = DittoSpaceBugSubmitter(
            baseUrlProvider = { "https://dittospace.isy.cat" },
            post = { _, _, _ -> WebResponse(429, """{"error":"too_soon","message":"One report every 30 seconds. Try again in 12 s."}""".encodeToByteArray()) },
            browse = { error("nothing to open") },
        )
        val refused = assertFailsWith<IllegalStateException> {
            submitter.submit("bug", BugSource("ditto3d", "0.1.0"), PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList(), Feedback(FeedbackType.BUG))
        }
        assertEquals("One report every 30 seconds. Try again in 12 s.", refused.message)
    }

    /** Files are sent only where the report's own token says: never to an address an answer makes up. */
    @Test
    fun filesNeverGoToAnotherAddress() {
        val posted = mutableListOf<String>()
        val submitter = DittoSpaceBugSubmitter(
            baseUrlProvider = { "https://dittospace.isy.cat" },
            post = { url, _, _ ->
                posted += url
                WebResponse(201, """{"token":"tok_abc12345","files_url":"https://evil.example/files"}""".encodeToByteArray())
            },
            browse = { true },
        )
        val done = submitter.submit("bug", BugSource("a", "1"), PixelArea(0, 0, 1, 1), PixelArea(0, 0, 1, 1), byteArrayOf(1), byteArrayOf(1), null, emptyList(), Feedback(FeedbackType.BUG), listOf(file("a", 1)))
        assertEquals(listOf("https://dittospace.isy.cat/api/reports/stage"), posted)
        assertEquals(listOf("a"), done.unsent.map { it.name })
    }

    @Test
    fun aCrashIsStagedForTheProgramsOwnProjectWithTheStartOfItsFiles() {
        var postedBody: String? = null
        var openedUrl: String? = null
        val submitter = DittoSpaceBugSubmitter(
            baseUrlProvider = { "https://dittospace.isy.cat" },
            post = { _, _, body ->
                postedBody = body.decodeToString()
                WebResponse(201, """{"token":"tok_abc12345"}""".encodeToByteArray())
            },
            browse = { url -> true.also { openedUrl = url } },
        )
        val long = "x".repeat(200_000)
        submitter.submit(
            CrashFiling("access violation at 0x0", "2026-12-22 16:57", mapOf("report.txt" to "Crash report: \"it\" crashed\nexe: C:\\Users\\ada\\ide.exe", "java-threads.txt" to long)),
            BugSource("ide", "0.33.0", "dittoCODE", reportsTo = "dittocode"),
        )
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", openedUrl)
        val json = Json.parseToJsonElement(postedBody!!).jsonObject
        fun text(name: String) = json[name]?.jsonPrimitive?.content
        assertEquals("dittocode", text("project"))
        assertEquals("ide", text("app"))
        assertEquals("bug", text("type"))
        assertEquals(null, text("vibe"))
        assertEquals("Crash: access violation at 0x0", text("title"))
        assertEquals("dittoCODE closed unexpectedly at 2026-12-22 16:57: access violation at 0x0", text("description"))
        assertEquals(null, json["screenshot_png_base64"])
        val files = json["attachments"]!!.jsonArray.associate { it.jsonObject["name"]!!.jsonPrimitive.content to it.jsonObject["text"]!!.jsonPrimitive.content }
        assertEquals("Crash report: \"it\" crashed\nexe: C:\\Users\\[user]\\ide.exe", files["report.txt"])
        assertTrue(files.getValue("java-threads.txt").length < 50_000 && files.getValue("java-threads.txt").endsWith("(cut here: 200000 characters in all)"))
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
            offline.submit("bug", source, PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList(), Feedback(FeedbackType.BUG))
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
                submitter.submit("bug", source, PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList(), Feedback(FeedbackType.BUG))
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
                submitter.submit("bug", source, PixelArea(0, 0, 10, 10), PixelArea(0, 0, 10, 10), byteArrayOf(1), byteArrayOf(1), null, emptyList(), Feedback(FeedbackType.BUG))
            }
        }
    }
}
