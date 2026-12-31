package toolkit.bugs

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import toolkit.shell.Web
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Stages a bug report, or a crash an earlier run left, on dittoSPACE (`POST /api/reports/stage`) and opens the returned review URL in the system's
 * default browser (Windows, macOS, Linux via `toolkit.shell.Outside.browse`).
 *
 * Files go after it, one request each, to the address its answer names and within the limits it names; the browser opens
 * once they are there. One over a limit stays behind, and the rest still goes.
 *
 * The names of people's home directories are taken out of all it says ([withoutUserNames]), but not out of the files a
 * person attached, which are sent as they are.
 *
 * In a web page it is [send] that works: a page's web never answers at once. The page sends no cookies and nothing that
 * says who the person is; they sign in, if they do, on the review page alone.
 *
 * Uses [DEFAULT_URL] (`https://dittospace.isy.cat`), overridable via the `DITTOSPACE_URL` environment variable.
 */
class DittoSpaceBugSubmitter(
    private val baseUrlProvider: () -> String = { resolveDittoSpaceUrl() },
    private val post: (url: String, contentType: String, body: ByteArray) -> toolkit.shell.WebResponse? = SYSTEM_POST,
    private val browse: (String) -> Boolean = ::openUrlInDefaultBrowser,
) : BugSubmitter, CrashSubmitter {
    /** The tab opened as the person pressed Submit ([pressed]), until the review page is shown in it. */
    private var tab: AheadTab? = null

    override fun submit(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
        feedback: Feedback,
    ): String = submit(description, source, window, crop, full, screenshot, original, marks, feedback, emptyList()).url

    override fun submit(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
        feedback: Feedback,
        files: List<FeedbackFile>,
    ): SubmittedFeedback = atOnce { submitted(description, source, window, crop, screenshot, marks, feedback, files, post) }

    override fun pressed() {
        tab = openTabAhead()
    }

    override fun dropped() {
        tab?.close()
        tab = null
    }

    override suspend fun send(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
        feedback: Feedback,
        files: List<FeedbackFile>,
    ): SubmittedFeedback {
        val later = laterPost.takeIf { post === SYSTEM_POST }
        try {
            learnSystem()
            return submitted(description, source, window, crop, screenshot, marks, feedback, files, later ?: { url, type, body -> post(url, type, body) })
        } finally {
            // Still here where it failed: an empty tab is not left in front of the card, which is back.
            dropped()
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun submitted(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        screenshot: ByteArray,
        marks: List<BugMark>,
        feedback: Feedback,
        files: List<FeedbackFile>,
        post: Post,
    ): SubmittedFeedback {
        val openProject = runCatching(source.project).getOrNull()?.takeIf { it.isNotBlank() }
        val attached = runCatching(source.attachments).getOrDefault(emptyMap())
        // Short texts go within the report, where its page shows them; whatever else the program attached goes as a file.
        val texts = attached.entries.mapNotNull { (name, bytes) -> shortText(bytes)?.let { name to it } }.take(MAX_ATTACHMENTS - 1).toMap()
        val others = attached.filterKeys { it !in texts }.map { (name, bytes) -> FeedbackFile(name, bytes.size.toLong()) { withoutUserNames(bytes) } }
        val pictureWithin = screenshot.size <= MAX_PICTURE_WITHIN_BYTES

        val payload = buildJsonObject {
            from(source)
            put("description", description.trim())
            put("type", feedback.type.id)
            feedback.vibe?.let { put("vibe", it.id) }
            if (screenshot.isNotEmpty() && pictureWithin) {
                put(SCREENSHOT, Base64.encode(screenshot))
            }
            put("window_size", "${window.width}x${window.height}")
            put("crop_area", "${crop.width}x${crop.height} at (${crop.x}, ${crop.y})")
            if (openProject != null) {
                put("context", buildJsonObject {
                    put("Open file / project", openProject)
                })
            }
            if (marks.isNotEmpty()) {
                put("marks", buildJsonArray {
                    for (mark in marks) {
                        add(buildJsonObject {
                            put("kind", mark.kind)
                            put("x", mark.area.x)
                            put("y", mark.area.y)
                            put("width", mark.area.width)
                            put("height", mark.area.height)
                            if (mark.text != null) put("text", mark.text)
                        })
                    }
                })
            }
            if (texts.isNotEmpty()) {
                put("attachments", buildJsonArray {
                    for ((name, text) in texts) {
                        add(buildJsonObject {
                            put("name", name)
                            put("content_type", "text/plain")
                            put("text", text)
                        })
                    }
                })
            }
        }

        val staged = stage(payload, post)
        val uploads = Uploads(
            staged, post,
            count = texts.size + if (screenshot.isNotEmpty() && pictureWithin) 1 else 0,
            bytes = texts.values.sumOf { it.encodeToByteArray().size.toLong() } + if (pictureWithin) screenshot.size else 0,
        )
        if (!pictureWithin) uploads.send(FeedbackFile("screenshot.png", screenshot.size.toLong()) { screenshot }, staged.pictureUrl, "image/png")
        // The person's own first: a long log of the program's never takes their room.
        for (file in files + others) uploads.send(file, staged.filesUrl?.let { "$it?name=${escaped(file.name)}" }, "application/octet-stream")
        val opened = tab?.let { ahead ->
            tab = null
            ahead.show(staged.url)
        } ?: browse(staged.url)
        // A page's browser may let no tab open; the person's own press opens it then.
        check(opened || laterPost != null) { "could not open ${staged.url} in the default browser" }
        return SubmittedFeedback(staged.url, uploads.unsent, staged.limits, opened)
    }

    /** What is sent after a report was [staged], which holds [count] files of [bytes] together already; [unsent] is what stayed behind. */
    private class Uploads(private val staged: Staged, private val post: Post, private var count: Int, private var bytes: Long) {
        val unsent = mutableListOf<UnsentFile>()

        /** Whether the server stopped answering: nothing more is tried, as each try could wait for minutes. */
        private var lost = false

        suspend fun send(file: FeedbackFile, url: String?, contentType: String) {
            val limits = staged.limits
            // Asked before it is read: a file over the limit may be larger than memory.
            val over = when {
                url == null || lost -> null
                limits.files != null && count >= limits.files -> FeedbackLimit.FILES
                limits.fileBytes != null && file.size > limits.fileBytes -> FeedbackLimit.FILE
                limits.reportBytes != null && bytes + file.size > limits.reportBytes -> FeedbackLimit.REPORT
                else -> null
            }
            val left = when {
                url == null -> UnsentFile(file.name, null, "files can't be sent there")
                lost -> UnsentFile(file.name, null, NO_ANSWER)
                over != null -> UnsentFile(file.name, over)
                else -> sent(file, url, contentType)
            }
            if (left != null) unsent += left
        }

        /** Sends [file], or says why it was not. */
        private suspend fun sent(file: FeedbackFile, url: String, contentType: String): UnsentFile? {
            val body = try {
                file.read()
            } catch (failure: Exception) {
                return UnsentFile(file.name, null, "it can't be read")
            }
            val response = post(url, contentType, body)
            if (response == null) {
                lost = true
                return UnsentFile(file.name, null, NO_ANSWER)
            }
            if (response.status in 200..299) {
                count++
                bytes += body.size
                return null
            }
            val refusal = Refusal.of(response)
            return UnsentFile(file.name, refusal.limit, refusal.message ?: "dittoSPACE refused it (HTTP ${response.status})")
        }
    }

    /** A report dittoSPACE holds until it is submitted: its review page, where its files and picture go, and the limits on them. */
    private class Staged(val url: String, val filesUrl: String?, val pictureUrl: String?, val limits: FeedbackLimits)

    /** Why dittoSPACE refused something, in its own words, and the limit it was over. */
    private class Refusal(val message: String?, val limit: FeedbackLimit?) {
        companion object {
            fun of(response: toolkit.shell.WebResponse): Refusal {
                val answer = runCatching { JSON.parseToJsonElement(response.body.decodeToString()).jsonObject }.getOrNull()
                fun said(name: String) = (answer?.get(name) as? JsonPrimitive)?.contentOrNull
                val limit = when (said("limit")) {
                    "file" -> FeedbackLimit.FILE
                    "report" -> FeedbackLimit.REPORT
                    "files" -> FeedbackLimit.FILES
                    else -> null
                }
                return Refusal(said("message") ?: said("error"), limit)
            }
        }
    }

    /** [bytes] as text where they are a short one, which goes within the report; null for a long one or none. */
    private fun shortText(bytes: ByteArray): String? = if (bytes.size > MAX_TEXT_ATTACHMENT_BYTES) null else textOf(bytes)

    private fun textOf(bytes: ByteArray): String? = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()?.takeIf { '\u0000' !in it }

    /** A file of the program's with no home directory's name in it, where it is text. */
    private fun withoutUserNames(bytes: ByteArray): ByteArray = textOf(bytes)?.let { withoutUserNames(it).encodeToByteArray() } ?: bytes

    /**
     * Stages [crash], its title and words saying what happened, with the start of each of its files: whole ones, every
     * thread's stack among them, stay where the crash left them.
     */
    override fun submit(crash: CrashFiling, source: BugSource): String = open(atOnce { stage(
        buildJsonObject {
            from(source)
            put("title", "Crash: ${crash.summary}")
            put("type", FeedbackType.BUG.id)
            put("description", "${source.name} closed unexpectedly at ${crash.time}: ${crash.summary}")
            put("attachments", buildJsonArray {
                for ((name, text) in crash.files.entries.take(MAX_ATTACHMENTS)) {
                    add(buildJsonObject {
                        put("name", name)
                        put("content_type", "text/plain")
                        put("text", if (text.length <= MAX_CRASH_FILE_CHARS) text else text.take(MAX_CRASH_FILE_CHARS) + "\n(cut here: ${text.length} characters in all)")
                    })
                }
            })
        },
        post,
    ) })

    /** What every report says of the program it comes from. */
    private fun JsonObjectBuilder.from(source: BugSource) {
        put("project", source.reportsTo)
        put("app", source.app)
        put("app_name", source.name)
        put("version", source.version)
        put("system", bugSystemInfo())
    }

    /** [json] with no home directory's name in any text of it ([withoutUserNames]); its picture as it is. */
    private fun withoutUserNames(json: JsonElement): JsonElement = when (json) {
        is JsonObject -> JsonObject(json.mapValues { (name, value) -> if (name == SCREENSHOT) value else withoutUserNames(value) })
        is JsonArray -> JsonArray(json.map(::withoutUserNames))
        is JsonPrimitive -> if (json.isString) JsonPrimitive(withoutUserNames(json.content)) else json
    }

    /** Stages [payload], which nothing is filed of before the person submits it on its page. */
    private suspend fun stage(payload: JsonObject, post: Post): Staged {
        val base = validateBaseUrl(baseUrlProvider().trim().trimEnd('/'))
        val bodyBytes = JSON.encodeToString(withoutUserNames(payload)).encodeToByteArray()
        val endpoint = "$base/api/reports/stage"
        val response = post(endpoint, "application/json", bodyBytes)
            ?: error("could not reach dittoSPACE at $base")

        if (response.status !in 200..299) {
            val detail = Refusal.of(response).message
            // Too much, or too soon after the last one: its own words name the limit.
            if (detail != null && (response.status == 413 || response.status == 429)) error(detail)
            error("dittoSPACE rejected the report (HTTP ${response.status}${detail?.let { ": $it" }.orEmpty()})")
        }

        val obj = runCatching { JSON.parseToJsonElement(response.body.decodeToString()).jsonObject }.getOrNull()
            ?: error("unexpected response from dittoSPACE")
        val url = resolveSafeReportUrl(
            base = base,
            token = obj["token"]?.jsonPrimitive?.contentOrNull,
            returnedUrl = obj["url"]?.jsonPrimitive?.contentOrNull,
        )

        val token = url.substringAfterLast('/')
        fun address(name: String, last: String) =
            "/api/reports/stage/$token/$last".takeIf { it == (obj[name] as? JsonPrimitive)?.contentOrNull }?.let { base + it }
        val limits = obj["limits"] as? JsonObject
        fun limit(name: String) = (limits?.get(name) as? JsonPrimitive)?.longOrNull
        return Staged(
            url, address("files_url", "files"), address("screenshot_url", "screenshot"),
            FeedbackLimits(limit("file_bytes"), limit("report_bytes"), limit("files")?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt()),
        )
    }

    /** Opens the review page of what was [staged], whose address it returns. */
    private fun open(staged: Staged): String {
        check(browse(staged.url)) { "could not open ${staged.url} in the default browser" }
        return staged.url
    }

    companion object {
        /** The system's own web ([Web]), which holds the thread until it answers. */
        private val SYSTEM_POST: (String, String, ByteArray) -> toolkit.shell.WebResponse? = { url, ct, body -> Web.post(url, ct, body, postMillis(body)) }

        const val DEFAULT_URL = "https://dittospace.isy.cat"
        private const val SCREENSHOT = "screenshot_png_base64"
        const val ENV_URL = "DITTOSPACE_URL"

        /** Files within a report itself, its picture among them; dittoSPACE refuses a report with more. */
        private const val MAX_ATTACHMENTS = 10

        /** The largest picture dittoSPACE takes within a report; a larger one goes by itself, as files do. */
        private const val MAX_PICTURE_WITHIN_BYTES = 10 * 1024 * 1024
        private const val NO_ANSWER = "dittoSPACE did not answer"
        private const val MAX_TEXT_ATTACHMENT_BYTES = 128 * 1024
        private const val MAX_CRASH_FILE_CHARS = 48 * 1024
        private val JSON = Json { ignoreUnknownKeys = true }
        private val SAFE_TOKEN_RE = Regex("^[A-Za-z0-9_-]{8,128}$")
        private val SAFE_BASE_URL_RE = Regex("^https?://[A-Za-z0-9._:-]+(?:/[A-Za-z0-9._~/-]*)?$")

        /** [text] as a value in an address: every byte but a plain letter, digit or mark as its number. */
        internal fun escaped(text: String): String = buildString {
            for (byte in text.encodeToByteArray()) {
                val char = (byte.toInt() and 0xFF).toChar()
                if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") append(char)
                else append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
            }
        }

        internal fun validateBaseUrl(base: String): String {
            check(base.isNotEmpty()) { "dittoSPACE URL is blank" }
            check(SAFE_BASE_URL_RE.matches(base)) { "unsafe dittoSPACE URL" }
            val isHttps = base.startsWith("https://")
            val isLocalHttp = base.startsWith("http://localhost") || base.startsWith("http://127.0.0.1")
            check(isHttps || isLocalHttp) { "dittoSPACE URL must use https" }
            return base
        }

        internal fun resolveSafeReportUrl(base: String, token: String?, returnedUrl: String?): String {
            val cleanToken = token?.trim()?.takeIf { SAFE_TOKEN_RE.matches(it) }
            if (cleanToken != null) {
                return "$base/report/$cleanToken"
            }
            val cleanUrl = returnedUrl?.trim().orEmpty()
            val prefix = "$base/report/"
            if (cleanUrl.startsWith(prefix)) {
                val suffix = cleanUrl.removePrefix(prefix)
                if (SAFE_TOKEN_RE.matches(suffix)) {
                    return "$prefix$suffix"
                }
            }
            error("dittoSPACE returned an invalid or unsafe report URL")
        }

        fun resolveDittoSpaceUrl(): String =
            bugEnv(ENV_URL)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_URL
    }
}

/** Sends a body to an address as a type of content; null where nothing answered. */
private typealias Post = suspend (url: String, contentType: String, body: ByteArray) -> toolkit.shell.WebResponse?

/** How long sending [body] may take: half a minute, and as long again as it takes on a slow line (100 kB a second). */
internal fun postMillis(body: ByteArray): Int = 30_000 + body.size / 100

/** What [work] gives, which never waits for anything but by holding the thread. */
private fun <T> atOnce(work: suspend () -> T): T {
    var done: Result<T>? = null
    work.startCoroutine(Continuation(EmptyCoroutineContext) { done = it })
    return checkNotNull(done) { "the web answers later here" }.getOrThrow()
}

/** A tab opened before what it is to show is there. */
internal interface AheadTab {
    /** Shows [url] in it; false where it was closed meanwhile. */
    fun show(url: String): Boolean

    fun close()
}

/** An empty tab for the review page, opened while the browser lets the page do so; null where it doesn't, and on a desktop, which needs none. */
internal expect fun openTabAhead(): AheadTab?

/** Sends without holding the thread where nothing may hold it, in a page; null where [Web] does. */
internal expect val laterPost: (suspend (url: String, contentType: String, body: ByteArray) -> toolkit.shell.WebResponse?)?

/** Finds out what [bugSystemInfo] says and can't be asked at once: a page's graphics. */
internal expect suspend fun learnSystem()

internal expect fun bugFilingSource(): BugSource?
internal expect fun setBugFilingSource(source: BugSource?)
internal expect fun bugEnv(name: String): String?
internal expect fun bugSystemInfo(): String
internal expect fun openUrlInDefaultBrowser(url: String): Boolean

/** Default local [BugFiler] for this platform, or null where local saving is unsupported (browser). */
expect fun defaultBugFiler(): BugFiler?

/** Default dittoSPACE [BugSubmitter] for this platform. */
fun defaultBugSubmitter(): BugSubmitter = DittoSpaceBugSubmitter()

/** Default dittoSPACE [CrashSubmitter] for this platform. */
fun defaultCrashSubmitter(): CrashSubmitter = DittoSpaceBugSubmitter()
