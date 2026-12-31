@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package toolkit.bugs

import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.posix.getenv
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.shown
import toolkit.files.systemFiles
import toolkit.shell.Outside
import kotlin.concurrent.AtomicReference
import kotlin.experimental.ExperimentalNativeApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private val registeredSource = AtomicReference<BugSource?>(null)

internal actual fun bugFilingSource(): BugSource? = registeredSource.value

internal actual fun setBugFilingSource(source: BugSource?) {
    registeredSource.value = source
}

internal actual fun bugEnv(name: String): String? = getenv(name)?.toKString()

@OptIn(ExperimentalNativeApi::class)
internal actual fun bugSystemInfo(): String =
    "${Platform.osFamily.name} ${Platform.cpuArchitecture.name} (native)"

internal actual fun openUrlInDefaultBrowser(url: String): Boolean = Outside.browse(url)

internal actual fun openTabAhead(): AheadTab? = null

internal actual val laterPost: (suspend (url: String, contentType: String, body: ByteArray) -> toolkit.shell.WebResponse?)? = null

internal actual suspend fun learnSystem() {}

private val PRETTY = Json { prettyPrint = true }
private val RESERVED = setOf("report.json", "screenshot.png", "full.png", "original.png")

@OptIn(ExperimentalTime::class)
actual fun defaultBugFiler(): BugFiler? = BugFiler { description, source, window, crop, full, screenshot, original, marks, feedback ->
    val root = Product.home().resolve("bug-reports")
    val now = Clock.System.now()
    val stamp = now.toString().replace(":", "").replace("-", "").replace(".", "").take(18)
    val safeApp = source.app.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { Product.id }
    val id = "$stamp-$safeApp"
    val dir = root.resolve(id)
    val openProject = runCatching(source.project).getOrNull()
    val reportJson = buildJsonObject {
        put("format", 1)
        put("id", id)
        put("time", now.toString())
        put("app", source.app)
        put("version", source.version)
        put("project", openProject)
        put("description", description.trim())
        put("type", feedback.type.id)
        feedback.vibe?.let { put("vibe", it.id) }
        put("status", "new")
        put("window", buildJsonObject {
            put("x", window.x); put("y", window.y); put("width", window.width); put("height", window.height)
        })
        put("crop", buildJsonObject {
            put("x", crop.x); put("y", crop.y); put("width", crop.width); put("height", crop.height)
        })
        put("system", bugSystemInfo())
        if (marks.isNotEmpty()) {
            put("marks", buildJsonArray {
                for (mark in marks) {
                    add(buildJsonObject {
                        put("kind", mark.kind)
                        put("area", buildJsonObject {
                            put("x", mark.area.x); put("y", mark.area.y); put("width", mark.area.width); put("height", mark.area.height)
                        })
                        if (mark.text != null) put("text", mark.text)
                    })
                }
            })
        }
        put("history", buildJsonArray {
            add(buildJsonObject {
                put("status", "new")
                put("time", now.toString())
                put("note", null as String?)
            })
        })
    }
    runBlocking {
        systemFiles.write(dir.resolve("full.png"), full)
        systemFiles.write(dir.resolve("screenshot.png"), screenshot)
        if (original != null) systemFiles.write(dir.resolve("original.png"), original)
        for ((name, bytes) in runCatching(source.attachments).getOrDefault(emptyMap())) {
            if (name.isNotBlank() && name.none { it in "/\\:" } && !name.startsWith(".") && name !in RESERVED) {
                systemFiles.write(dir.resolve(name), bytes)
            }
        }
        systemFiles.write(dir.resolve("report.json"), (PRETTY.encodeToString(reportJson) + "\n").encodeToByteArray())
    }
    dir.shown
}
