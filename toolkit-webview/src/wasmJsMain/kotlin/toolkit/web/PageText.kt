@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalEncodingApi::class)

package toolkit.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.w3c.dom.Document
import org.w3c.dom.Element
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * The text of the page at [file] as its frame shows it: with what it names of the program's [files] put into it as `data:`
 * addresses. The frame has an origin of its own, so no address the program could make of a file loads there but one that
 * holds the file.
 *
 * What a page shows is not trusted, and its scripts read whatever stands in it. So a file is put in only where it is in
 * [directory], and is a picture, font, style, script, sound or film where the page wants one: a page cannot have the
 * person's other files by naming them as its pictures. What a script names as it runs is not put in.
 */
internal class PageText(private val files: FileStore, private val file: FilePath, private val directory: FilePath, private val kept: Kept) {
    /** The files read for the page before, for the next text of it: pictures seldom change as the text does. */
    class Kept {
        internal class Address(val size: Long, val modified: Long?, val address: String)

        internal val addresses = HashMap<FilePath, Address>()
    }

    private enum class Wanted(vararg val types: Pair<String, String>) {
        PICTURE(
            "png" to "image/png", "apng" to "image/apng", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif", "webp" to "image/webp",
            "avif" to "image/avif", "svg" to "image/svg+xml", "ico" to "image/x-icon", "bmp" to "image/bmp",
        ),
        FILM(
            "mp4" to "video/mp4", "webm" to "video/webm", "ogv" to "video/ogg", "ogg" to "audio/ogg", "mp3" to "audio/mpeg", "wav" to "audio/wav",
            "m4a" to "audio/mp4", "flac" to "audio/flac", "vtt" to "text/vtt",
        ),
        FONT("woff2" to "font/woff2", "woff" to "font/woff", "ttf" to "font/ttf", "otf" to "font/otf"),
        STYLE("css" to "text/css"),
        SCRIPT("js" to "text/javascript", "mjs" to "text/javascript"),
    }

    /** The page's own address, which names in it are read from; its `<base>`'s where it has one. */
    private val address = addressOf(file)
    private var base = address

    /** Every module the page's scripts import, by its address: they reach one another by the page's import map, in circles too. */
    private val modules = LinkedHashMap<String, String?>()

    /** What may still be put into this page: beyond it, a page with a disk's worth of pictures would stop the program's own. */
    private var room = MOST

    /** [text] with its files in it, and [script] the first thing to run in it. */
    suspend fun of(text: String, script: String): String {
        val page = parsed(text)
        val head = page.head ?: return text
        val bases = page.all("base[href]")
        bases.firstOrNull()?.let { first -> resolved(first.getAttribute("href").orEmpty(), address)?.let { base = it } }
        bases.forEach { it.removeAttribute("href") }

        for (style in page.all("style")) style.textContent = css(style.textContent.orEmpty(), base, emptySet())
        for (styled in page.all("[style]")) styled.setAttribute("style", css(styled.getAttribute("style").orEmpty(), base, emptySet()))
        for (link in page.all("link[href]")) {
            if ("stylesheet" !in link.getAttribute("rel").orEmpty().lowercase().split(' ')) continue
            val at = resolved(link.getAttribute("href").orEmpty(), base) ?: continue
            link.put("href", style(at, emptySet()))
        }
        for (shown in page.all("img[src], input[src]")) shown.put("src", put(shown.getAttribute("src"), Wanted.PICTURE))
        for (shown in page.all("video[poster]")) shown.put("poster", put(shown.getAttribute("poster"), Wanted.PICTURE))
        for (shown in page.all("image[href]")) shown.put("href", put(shown.getAttribute("href"), Wanted.PICTURE))
        for (shown in page.all("img[srcset], source[srcset]")) shown.setAttribute("srcset", choices(shown.getAttribute("srcset").orEmpty()))
        for (played in page.all("video[src], audio[src], source[src], track[src]")) played.put("src", put(played.getAttribute("src"), Wanted.FILM))
        scripts(page, head)

        head.prepended(page, "base").setAttribute("href", base)
        head.prepended(page, "script").textContent = script
        return doctype(page) + page.documentElement!!.outerHTML
    }

    private fun Element.put(name: String, address: String?) {
        if (address == null) return
        setAttribute(name, address)
        // They speak of the file as a server would have sent it.
        removeAttribute("integrity")
        removeAttribute("crossorigin")
    }

    private suspend fun scripts(page: Document, head: Element) {
        for (script in page.all("script")) {
            val type = script.getAttribute("type").orEmpty().trim().lowercase()
            if (type.isNotEmpty() && type != "module" && !type.endsWith("javascript")) continue
            val source = script.getAttribute("src")
            if (source == null) {
                importsOf(script.textContent.orEmpty(), base)
                continue
            }
            val at = resolved(source, base) ?: continue
            script.put("src", script(at))
        }
        // The page's own import map, whose modules may be files of its own too.
        val own = page.all("script").firstOrNull { it.getAttribute("type").orEmpty().trim().lowercase() == "importmap" && !it.hasAttribute("src") }
        val map = own?.let { runCatching { Json.parseToJsonElement(it.textContent.orEmpty()).jsonObject }.getOrNull() }
        if (own != null && map == null) return
        val named = (map?.get("imports") as? JsonObject).orEmpty().mapValues { (_, to) ->
            val at = (to as? JsonPrimitive)?.takeIf { it.isString }?.let { resolved(it.content, base) }
            at?.let { module(it) }?.let(::JsonPrimitive) ?: to
        }
        if (modules.values.all { it == null } && map == null) return
        val whole = buildJsonObject {
            map?.forEach { (name, value) -> put(name, value) }
            put("imports", JsonObject(named + modules.mapNotNull { (at, to) -> to?.let { at to JsonPrimitive(it) as JsonElement } }))
        }
        own?.remove()
        head.prepended(page, "script").apply {
            setAttribute("type", "importmap")
            textContent = whole.toString().replace("<", "\\u003c")
        }
    }

    /** The module at [at] and those it imports, read into [modules]; its address, null where it is none of the page's files. */
    private suspend fun module(at: String): String? {
        if (at !in modules) {
            modules[at] = null
            modules[at] = script(at)
        }
        return modules[at]
    }

    private suspend fun script(at: String): String? = read(at, Wanted.SCRIPT) { it.replacedWith(IMPORT, importsOf(it, at)) }

    /** What [code], a script at [from], imports by relative addresses: each by its whole address, and its module read. */
    private suspend fun importsOf(code: String, from: String): List<String> = IMPORT.findAll(code).toList().map { found ->
        val (before, quote, name) = found.destructured
        val at = resolved(name, from) ?: return@map found.value
        module(at)
        "$before$quote$at$quote"
    }

    /** [css] at [from] with the styles, pictures and fonts it names put in; [within] are the styles that import it. */
    private suspend fun css(css: String, from: String, within: Set<String>): String = css.replacedWith(
        NAMED_IN_STYLES,
        NAMED_IN_STYLES.findAll(css).toList().map { found ->
            val imported = found.groupValues[1].ifEmpty { found.groupValues[2] }.ifEmpty { found.groupValues[3] }
            val named = imported.ifEmpty { found.groupValues[4].ifEmpty { found.groupValues[5] }.ifEmpty { found.groupValues[6] } }.trim()
            // One within the page itself: a gradient's.
            if (named.isEmpty() || named.startsWith('#')) return@map found.value
            val at = resolved(named, from) ?: return@map found.value
            val whole = if (imported.isNotEmpty()) style(at, within) else read(at, Wanted.PICTURE, Wanted.FONT)
            // Not one of the files, but named from this one: said whole, as the style stands elsewhere now.
            val put = "url(\"${whole ?: at.replace("\"", "%22")}\")"
            if (imported.isNotEmpty()) "@import $put" else put
        },
    )

    private suspend fun style(at: String, within: Set<String>): String? = if (at in within) null else read(at, Wanted.STYLE) { css(it, at, within + at) }

    /** The pictures of a `srcset`, each with its width or density after it. */
    private suspend fun choices(set: String): String = CHOICE.findAll(set).toList().map { found ->
        val named = found.groupValues[1]
        (put(named, Wanted.PICTURE) ?: named) + found.groupValues[2].trimEnd()
    }.joinToString(", ")

    private suspend fun put(named: String?, wanted: Wanted): String? = named?.let { resolved(it, base) }?.let { read(it, wanted) }

    /** The file at the address [at] as an address that holds it, its text [changed] first; null where it is none the page may have. */
    private suspend fun read(at: String, vararg wanted: Wanted, changed: (suspend (String) -> String)? = null): String? {
        val path = pathOf(at)?.let(FilePath::of) ?: return null
        val extension = path.extension.lowercase()
        val type = wanted.firstNotNullOfOrNull { kind -> kind.types.firstOrNull { it.first == extension }?.second } ?: return null
        if (!path.startsWith(directory)) return null
        // A file that is not there, or cannot be read, is a picture that does not show, as in any browser.
        return runCatching {
            if (files.kind(path) != FileKind.FILE || !files.realPath(path).startsWith(files.realPath(directory))) return null
            val size = files.size(path) ?: return null
            if (size > room) return null
            room -= size
            if (changed != null) return dataAddress(type, changed(files.read(path).decodeToString().removePrefix("\uFEFF")).encodeToByteArray())
            val modified = files.modified(path)
            kept.addresses[path]?.takeIf { it.size == size && it.modified == modified && modified != null }?.let { return it.address }
            dataAddress(type, files.read(path)).also { kept.addresses[path] = Kept.Address(size, modified, it) }
        }.onFailure { if (it is kotlin.coroutines.cancellation.CancellationException) throw it }.getOrNull()
    }

    private fun dataAddress(type: String, bytes: ByteArray) = "data:$type;base64,${Base64.encode(bytes)}"

    private companion object {
        /** The most of the files' bytes put into one page. */
        const val MOST = 64L * 1024 * 1024

        /** `import "./x.js"`, `from "./x.js"` and `import("./x.js")`: relative ones alone, as others are the web's or the import map's. */
        val IMPORT = Regex("""(\bfrom\s*|\bimport\s*\(?\s*)(["'])(\.{0,2}/[^"'\n]*)\2""")

        /** `@import`, by a text or a `url()`, and any other `url()`; each in double quotes, single ones or none. */
        val NAMED_IN_STYLES = Regex(
            """@import\s+(?:url\(\s*([^"')\s]+)\s*\)|(?:url\(\s*)?(?:"([^"\n]*)"|'([^'\n]*)')(?:\s*\))?)|\burl\(\s*(?:"([^"\n]*)"|'([^'\n]*)'|([^"')\s]+))\s*\)""",
            RegexOption.IGNORE_CASE,
        )

        val CHOICE = Regex("""([^\s,]\S*[^\s,]|[^\s,])(\s+[^,\s]+)?\s*(?:,|$)""")
    }
}

/** This with each place [found] in it replaced by the one of [by] at its turn. */
private fun String.replacedWith(found: Regex, by: List<String>): String {
    var turn = 0
    return found.replace(this) { by[turn++] }
}

private fun Document.all(selector: String): List<Element> = querySelectorAll(selector).let { found -> (0 until found.length).map { found.item(it) as Element } }

private fun Element.prepended(page: Document, name: String): Element = page.createElement(name).also { insertBefore(it, firstChild) }

private fun parsed(text: String): Document = js("new DOMParser().parseFromString(text, 'text/html')")

private fun doctype(page: Document): String = js("page.doctype ? new XMLSerializer().serializeToString(page.doctype) : ''")

/** [name] as an address, read from [base]; null for one that is none. */
private fun resolved(name: String, base: String): String? = js("{ try { return new URL(name, base).href; } catch { return null; } }")

/** The path a `file:` address of this computer names; null for any other. */
private fun pathOf(address: String): String? =
    js("{ try { const at = new URL(address); return at.protocol === 'file:' && at.host === '' ? decodeURIComponent(at.pathname) : null; } catch { return null; } }")
