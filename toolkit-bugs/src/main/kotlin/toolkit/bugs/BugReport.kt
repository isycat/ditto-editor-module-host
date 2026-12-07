package toolkit.bugs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.OffsetDateTime

/** Where a report is in its triage. */
enum class BugStatus(val id: String) {
    /** Filed, not yet looked at. */
    NEW("new"),

    /** Looked at: understood, and handed to whoever fixes it. */
    TRIAGED("triaged"),

    /** Fixed: its [BugReport.Change.note] says where (a commit). */
    FIXED("fixed");

    companion object {
        fun of(id: String): BugStatus = entries.firstOrNull { it.id == id.lowercase() }
            ?: throw IllegalArgumentException("$id is not a status: ${entries.joinToString { it.id }}")
    }
}

/** A part of an image, in its pixels. */
data class PixelArea(val x: Int, val y: Int, val width: Int, val height: Int) {
    init {
        require(x >= 0 && y >= 0 && width > 0 && height > 0) { "the area $x,$y ${width}x$height is empty or outside" }
    }
}

/**
 * A mark the person drew on the picture before filing: its [kind] ("ellipse", "arrow", "text"…), the [area] it covers
 * in `full.png`'s pixels, and the words of a text mark ([text]). Listed in `report.json` so a reader finds what was
 * pointed at without looking.
 */
data class BugMark(val kind: String, val area: PixelArea, val text: String? = null)

/**
 * One bug report, as its directory's `report.json` holds it: what the person wrote, where they were (the [app], its
 * [version], the [project] open), when, the picture's size and the part of it they kept ([crop]), and its triage:
 * its [status] now and every change to it ([history]), oldest first.
 */
data class BugReport(
    /** Its directory's name: when it was filed and from which app, as `20261116-192400-123-editor`. */
    val id: String,
    val time: OffsetDateTime,
    val app: String,
    val version: String,
    val project: String?,
    val description: String,
    /** The whole window's picture, `full.png`, in device pixels. */
    val window: PixelArea,
    /** The part of it kept as `screenshot.png`, in `full.png`'s pixels; the whole picture where nothing was cut. */
    val crop: PixelArea,
    /** The system and runtime it ran on, as `Windows 11 10.0 amd64, Java 21.0.5`. */
    val system: String,
    val history: List<Change>,
    /** The marks drawn on the picture, flattened into `screenshot.png` and `full.png`; `original.png` is without them. */
    val marks: List<BugMark> = emptyList(),
) {
    /** One change of status, [note] saying why or where (a commit, a thread). */
    data class Change(val status: BugStatus, val time: OffsetDateTime, val note: String?)

    init {
        require(history.isNotEmpty()) { "a report has a status" }
    }

    val status: BugStatus get() = history.last().status

    /** The description's first line, as a listing shows it. */
    val title: String get() = description.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty().ifEmpty { "(no description)" }

    /** This report with its status changed to [status] at [time]. */
    fun changed(status: BugStatus, time: OffsetDateTime, note: String?): BugReport =
        copy(history = history + Change(status, time, note?.trim()?.takeIf { it.isNotEmpty() }))

    fun toJson(): JsonObject = buildJsonObject {
        put("format", FORMAT)
        put("id", id)
        put("time", time.toString())
        put("app", app)
        put("version", version)
        put("project", project)
        put("description", description)
        put("status", status.id)
        put("window", area(window))
        put("crop", area(crop))
        put("system", system)
        if (marks.isNotEmpty()) put("marks", buildJsonArray {
            for (mark in marks) add(buildJsonObject {
                put("kind", mark.kind)
                put("area", area(mark.area))
                if (mark.text != null) put("text", mark.text)
            })
        })
        put("history", buildJsonArray {
            for (change in history) add(buildJsonObject {
                put("status", change.status.id)
                put("time", change.time.toString())
                put("note", change.note)
            })
        })
    }

    companion object {
        /** The layout of `report.json`: raised when a field changes meaning, never for one added. */
        const val FORMAT = 1

        /** The report [text] holds, a `report.json`; throws [IllegalArgumentException] where it is not one. */
        fun parse(text: String): BugReport {
            val json = try {
                Json.parseToJsonElement(text).jsonObject
            } catch (failure: Exception) {
                throw IllegalArgumentException("not a report: ${failure.message}", failure)
            }
            fun string(name: String): String = json[name]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("the report has no $name")
            val format = json["format"]?.jsonPrimitive?.int ?: throw IllegalArgumentException("the report has no format")
            require(format <= FORMAT) { "the report is of format $format, newer than this program reads ($FORMAT)" }
            val history = (json["history"] as? JsonArray)?.map { change ->
                val entry = change.jsonObject
                Change(
                    BugStatus.of(entry["status"]!!.jsonPrimitive.content),
                    OffsetDateTime.parse(entry["time"]!!.jsonPrimitive.content),
                    entry["note"]?.jsonPrimitive?.contentOrNull,
                )
            }.orEmpty()
            return BugReport(
                id = string("id"),
                time = OffsetDateTime.parse(string("time")),
                app = string("app"),
                version = string("version"),
                project = json["project"]?.jsonPrimitive?.contentOrNull,
                description = string("description"),
                window = area(json["window"]),
                crop = area(json["crop"]),
                system = json["system"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                history = history.ifEmpty { throw IllegalArgumentException("the report has no history") },
                marks = (json["marks"] as? JsonArray)?.map { mark ->
                    val entry = mark.jsonObject
                    BugMark(
                        entry["kind"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("a mark has no kind"),
                        area(entry["area"]), entry["text"]?.jsonPrimitive?.contentOrNull,
                    )
                }.orEmpty(),
            )
        }

        private fun area(of: PixelArea): JsonObject = buildJsonObject {
            put("x", of.x)
            put("y", of.y)
            put("width", of.width)
            put("height", of.height)
        }

        private fun area(json: JsonElement?): PixelArea {
            val area = (json as? JsonObject) ?: throw IllegalArgumentException("the report has no area")
            fun value(name: String) = area[name]?.jsonPrimitive?.int ?: throw IllegalArgumentException("the area has no $name")
            return PixelArea(value("x"), value("y"), value("width"), value("height"))
        }

        /** JSON as the reports are written: indented, so a person reads and diffs it. */
        internal val PRETTY = Json { prettyPrint = true }
    }
}
