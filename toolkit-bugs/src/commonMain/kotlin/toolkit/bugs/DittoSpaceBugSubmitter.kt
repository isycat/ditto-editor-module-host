package toolkit.bugs

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import toolkit.shell.Web
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Stages a bug report on dittoSPACE (`POST /api/reports/stage`) and opens the returned review URL in the system's
 * default browser (Windows, macOS, Linux via `toolkit.shell.Outside.browse`).
 *
 * Uses [DEFAULT_URL] (`https://dittospace.isy.cat`), overridable via the `DITTOSPACE_URL` environment variable.
 */
class DittoSpaceBugSubmitter(
    private val baseUrlProvider: () -> String = { resolveDittoSpaceUrl() },
    private val post: (url: String, contentType: String, body: ByteArray) -> toolkit.shell.WebResponse? = { url, ct, body ->
        Web.post(url, ct, body, timeoutMillis = 30_000)
    },
    private val browse: (String) -> Boolean = ::openUrlInDefaultBrowser,
) : BugSubmitter {
    @OptIn(ExperimentalEncodingApi::class)
    override fun submit(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
    ): String {
        val base = validateBaseUrl(baseUrlProvider().trim().trimEnd('/'))
        val openProject = runCatching(source.project).getOrNull()?.takeIf { it.isNotBlank() }
        val attached = runCatching(source.attachments).getOrDefault(emptyMap())

        val payload = buildJsonObject {
            put("project", source.app)
            put("app", source.app)
            put("app_name", source.name)
            put("version", source.version)
            put("system", bugSystemInfo())
            put("description", description.trim())
            if (screenshot.isNotEmpty()) {
                put("screenshot_png_base64", Base64.encode(screenshot))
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
            if (attached.isNotEmpty()) {
                put("attachments", buildJsonArray {
                    for ((name, bytes) in attached.entries.take(MAX_ATTACHMENTS)) {
                        val text = bytes.takeIf { it.size <= MAX_TEXT_ATTACHMENT_BYTES }?.decodeToString()
                        add(buildJsonObject {
                            put("name", name)
                            put("content_type", "text/plain")
                            if (text != null) {
                                put("text", text)
                            }
                        })
                    }
                })
            }
        }

        val bodyBytes = JSON.encodeToString(payload).encodeToByteArray()
        val endpoint = "$base/api/reports/stage"
        val response = post(endpoint, "application/json", bodyBytes)
            ?: error("could not reach dittoSPACE at $base")

        val responseText = response.body.decodeToString()
        if (response.status !in 200..299) {
            val detail = runCatching {
                val obj = JSON.parseToJsonElement(responseText).jsonObject
                obj["message"]?.jsonPrimitive?.contentOrNull ?: obj["error"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            error("dittoSPACE rejected the report (HTTP ${response.status}${detail?.let { ": $it" }.orEmpty()})")
        }

        val obj = runCatching { JSON.parseToJsonElement(responseText).jsonObject }.getOrNull()
            ?: error("unexpected response from dittoSPACE")
        val url = resolveSafeReportUrl(
            base = base,
            token = obj["token"]?.jsonPrimitive?.contentOrNull,
            returnedUrl = obj["url"]?.jsonPrimitive?.contentOrNull,
        )

        check(browse(url)) { "could not open $url in the default browser" }
        return url
    }

    companion object {
        const val DEFAULT_URL = "https://dittospace.isy.cat"
        const val ENV_URL = "DITTOSPACE_URL"
        private const val MAX_ATTACHMENTS = 10
        private const val MAX_TEXT_ATTACHMENT_BYTES = 128 * 1024
        private val JSON = Json { ignoreUnknownKeys = true }
        private val SAFE_TOKEN_RE = Regex("^[A-Za-z0-9_-]{8,128}$")
        private val SAFE_BASE_URL_RE = Regex("^https?://[A-Za-z0-9._:-]+(?:/[A-Za-z0-9._~/-]*)?$")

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

internal expect fun bugFilingSource(): BugSource?
internal expect fun setBugFilingSource(source: BugSource?)
internal expect fun bugEnv(name: String): String?
internal expect fun bugSystemInfo(): String
internal expect fun openUrlInDefaultBrowser(url: String): Boolean

/** Default local [BugFiler] for this platform, or null where local saving is unsupported (browser). */
expect fun defaultBugFiler(): BugFiler?

/** Default dittoSPACE [BugSubmitter] for this platform. */
fun defaultBugSubmitter(): BugSubmitter = DittoSpaceBugSubmitter()
