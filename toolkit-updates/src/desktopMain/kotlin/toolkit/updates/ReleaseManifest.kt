package toolkit.updates

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.io.encoding.Base64

/** Why an update was not made: the [problem] the program is told of, and more in words for its log. */
internal class UpdateFailure(val problem: UpdateProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

/** One file of a release for one system, known to be its maker's: its signature was checked. */
internal class ReleaseFile(val version: Version, val tag: String, val name: String, val size: Long, val sha256: String)

/**
 * What a release's manifest says, `sign-release`'s (toolkit-package):
 *
 * ```
 * {"program":"ide","version":"1.4.0","files":{"windows-x64":{"name":"ide.exe","size":123,"sha256":"…","signature":"…"}}}
 * ```
 *
 * Each file's signature is ECDSA's on P-256 with SHA-256 (64 bytes, in base64) over [signedText], which names the program,
 * the version and the system as well as the file, so that nothing signed for one passes for another.
 */
internal object ReleaseManifest {
    /** What is signed of a file: a line each. */
    fun signedText(program: String, version: String, system: String, name: String, size: Long, sha256: String): String =
        listOf("toolkit-release", program, version, system, name, size, sha256).joinToString("\n")

    /** The file for [system] that [json], the manifest of the release [tag], names, signed with any of [publicKeys]; null where it has none for it. */
    fun file(json: String, program: String, version: Version, tag: String, system: String, publicKeys: List<String>): ReleaseFile? {
        val whole = read(json) as? JsonObject ?: throw UpdateFailure(UpdateProblem.DAMAGED, "the release's manifest cannot be read")
        val file = (whole["files"] as? JsonObject)?.get(system) as? JsonObject ?: return null
        val said = whole.text("version")
        if (whole.text("program") != program || said == null || Version.of(said) != version) throw UpdateFailure(UpdateProblem.DAMAGED, "the release's manifest is another program's or version's")
        val name = file.text("name").orEmpty()
        val size = (file["size"] as? JsonPrimitive)?.longOrNull ?: 0
        val sha256 = file.text("sha256").orEmpty().lowercase()
        val signature = runCatching { Base64.decode(file.text("signature").orEmpty()) }.getOrNull() ?: ByteArray(0)
        val signed = signedText(program, said, system, name, size, sha256).encodeToByteArray()
        if (publicKeys.none { P256.verify(signed, signature, it) }) {
            throw UpdateFailure(UpdateProblem.DAMAGED, "the release is not signed with a key this program knows")
        }
        if (size !in 1..MOST_BYTES || name.isEmpty() || name.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it !in "._-" }) throw UpdateFailure(UpdateProblem.DAMAGED, "the release names a file it cannot have")
        return ReleaseFile(version, tag, name, size, sha256)
    }

    /** The releases [format] tells in [json], a page of what GitHub's API lists, over [than], each with its tag; with how many the page lists. */
    fun newer(json: String, format: ReleaseFormat, than: Version): Pair<List<Pair<Version, String>>, Int> {
        val listed = read(json) as? JsonArray ?: throw UpdateFailure(UpdateProblem.DAMAGED, "the list of releases cannot be read")
        val found = listed.filterIsInstance<JsonObject>().mapNotNull { release ->
            if (release.flag("draft") || release.flag("prerelease") && !format.prereleases) return@mapNotNull null
            val tag = release.text("tag_name") ?: return@mapNotNull null
            // A release still being made has its manifest last, or not yet.
            val holds = (release["assets"] as? JsonArray).orEmpty().any { (it as? JsonObject)?.text("name") == format.manifest }
            format.versionOf(tag)?.takeIf { holds && it > than }?.let { it to tag }
        }
        return found to listed.size
    }

    private fun read(json: String): JsonElement? = runCatching { Json.parseToJsonElement(json) }.getOrNull()
    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.flag(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull == true

    /** A larger file than any program is a mistake. */
    private const val MOST_BYTES = 4L shl 30
}
