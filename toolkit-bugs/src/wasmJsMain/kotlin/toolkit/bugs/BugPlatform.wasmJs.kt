@file:OptIn(ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package toolkit.bugs

import toolkit.shell.WebResponse
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

private var registeredSource: BugSource? = null

internal actual fun bugFilingSource(): BugSource? = registeredSource

internal actual fun setBugFilingSource(source: BugSource?) {
    registeredSource = source
}

internal actual fun bugEnv(name: String): String? = null

/** The browser and its system, and once [learnSystem] has asked, its graphics. */
internal actual fun bugSystemInfo(): String = listOfNotNull("Web", browserName(), graphics).joinToString(", ").take(SYSTEM_LENGTH)

/** What the page can draw with, once asked. */
private var graphics: String? = null

internal actual suspend fun learnSystem() {
    if (graphics != null) return
    graphics = suspendCoroutine { found -> askGraphics(GRAPHICS_MILLIS) { found.resume(it) } }
}

/** The browser with its version and the system it runs on, such as "Chrome 140 on Windows". */
private fun browserName(): String = js(
    """{
        const agent = navigator.userAgent;
        const data = navigator.userAgentData;
        const brands = data ? data.brands.filter((it) => !/not.?a.?brand/i.test(it.brand.replace(/[^a-z ]/gi, ' '))) : [];
        const brand = brands.find((it) => it.brand !== 'Chromium') || brands[0];
        let name = brand ? brand.brand + ' ' + brand.version : null;
        if (!name) {
            for (const [pattern, as] of [[/Edg\/(\d+)/, 'Edge'], [/OPR\/(\d+)/, 'Opera'], [/Firefox\/([\d.]+)/, 'Firefox'], [/Chrome\/(\d+)/, 'Chrome'], [/Version\/([\d.]+).*Safari/, 'Safari']]) {
                const found = agent.match(pattern);
                if (found) { name = as + ' ' + found[1]; break; }
            }
        }
        const system = (data && data.platform) || (/Android/.test(agent) ? 'Android' : /iPhone|iPad/.test(agent) ? 'iOS' : /Windows/.test(agent) ? 'Windows' : /Mac/.test(agent) ? 'macOS' : /Linux/.test(agent) ? 'Linux' : '');
        return (name || 'unknown browser') + (system ? ' on ' + system : '');
    }""",
)

/** Has [found] say whether the page has WebGPU and on whose graphics, within [millis]. */
private fun askGraphics(millis: Int, found: (String) -> Unit): Unit = js(
    """{
        let said = false;
        const say = (what) => { if (!said) { said = true; found(what); } };
        if (!navigator.gpu) return say('no WebGPU');
        setTimeout(() => say('WebGPU not answering'), millis);
        navigator.gpu.requestAdapter().then((adapter) => {
            if (!adapter) return say('no WebGPU');
            const info = adapter.info || {};
            const card = info.description || [info.vendor, info.architecture].filter(Boolean).join(' ');
            say(card ? 'WebGPU (' + card + ')' : 'WebGPU');
        }).catch(() => say('no WebGPU'));
    }""",
)

private const val GRAPHICS_MILLIS = 2000

/** The most the server takes of what a report says of its system. */
private const val SYSTEM_LENGTH = 200

/**
 * Opens [url] in a new tab, which can't reach this page; false where the browser blocked it, as it may where no press
 * led here. The tab opens empty and lets go of its opener before it goes to [url]: asked for with `noopener`, a tab
 * that opened would answer as one that was blocked.
 */
internal actual fun openUrlInDefaultBrowser(url: String): Boolean = openTab(url)

private fun openTab(url: String): Boolean = js(
    """{
        const tab = window.open('', '_blank');
        if (!tab) return false;
        tab.opener = null;
        tab.location.replace(url);
        return true;
    }""",
)

internal actual fun openTabAhead(): AheadTab? {
    val tab = emptyTab("Sending your feedback…") ?: return null
    return object : AheadTab {
        override fun show(url: String) = showIn(tab, url)
        override fun close() = closeTab(tab)
    }
}

/** An empty tab that says [text], and can't reach this page; null where the browser blocked it. */
private fun emptyTab(text: String): JsAny? = js(
    """{
        const tab = window.open('', '_blank');
        if (!tab) return null;
        try {
            tab.opener = null;
            const page = tab.document;
            page.title = text;
            page.body.textContent = text;
            page.body.style.cssText = 'margin: 0; height: 100vh; display: grid; place-items: center; background: #1a1b26; color: #c0caf5; font: 16px system-ui, sans-serif';
        } catch (unwritten) {}
        return tab;
    }""",
)

private fun showIn(tab: JsAny, url: String): Boolean = js("{ if (tab.closed) return false; tab.location.replace(url); return true; }")

private fun closeTab(tab: JsAny): Unit = js("tab.close()")

internal actual val laterPost: (suspend (url: String, contentType: String, body: ByteArray) -> WebResponse?)? = { url, _, body ->
    val bytes = page(body)
    suspendCoroutine { answered ->
        fetched(url, bytes, postMillis(body), { status, answer -> answered.resume(WebResponse(status, kotlin(answer))) }, { answered.resume(null) })
    }
}

/**
 * Posts [body] with no cookies, nor what type it is of: a type such as JSON would have the browser ask the server first
 * whether the page may, which it answers for no page.
 */
private fun fetched(url: String, body: JsAny, millis: Int, answered: (Int, JsAny) -> Unit, failed: () -> Unit): Unit = js(
    """{
        fetch(url, { method: 'POST', body: body, credentials: 'omit', referrerPolicy: 'origin', signal: AbortSignal.timeout(millis) })
            .then((answer) => answer.arrayBuffer().then((bytes) => ({ status: answer.status, bytes: new Uint8Array(bytes) })))
            .then((read) => answered(read.status, read.bytes), () => failed());
    }""",
)

/** [bytes] as the page holds them, copied a piece at a time through this module's own memory. */
private fun page(bytes: ByteArray): JsAny {
    val out = newBytes(bytes.size)
    if (bytes.isEmpty()) return out
    withScopedMemoryAllocator { memory ->
        val piece = memory.allocate(minOf(bytes.size, PIECE))
        for (from in bytes.indices step PIECE) {
            val count = minOf(PIECE, bytes.size - from)
            for (i in 0 until count) (piece + i).storeByte(bytes[from + i])
            fromMemory(wasmMemory, piece.address.toInt(), out, from, count)
        }
    }
    return out
}

/** [bytes] of the page's as Kotlin holds them. */
private fun kotlin(bytes: JsAny): ByteArray {
    val out = ByteArray(byteCount(bytes))
    if (out.isEmpty()) return out
    withScopedMemoryAllocator { memory ->
        val piece = memory.allocate(minOf(out.size, PIECE))
        for (from in out.indices step PIECE) {
            val count = minOf(PIECE, out.size - from)
            intoMemory(wasmMemory, piece.address.toInt(), bytes, from, count)
            for (i in 0 until count) out[from + i] = (piece + i).loadByte()
        }
    }
    return out
}

private const val PIECE = 1 shl 16

private fun newBytes(size: Int): JsAny = js("new Uint8Array(size)")

private fun byteCount(bytes: JsAny): Int = js("bytes.length")

private fun fromMemory(memory: JsAny, address: Int, into: JsAny, at: Int, count: Int): Unit =
    js("into.set(new Uint8Array(memory.buffer, address, count), at)")

private fun intoMemory(memory: JsAny, address: Int, from: JsAny, at: Int, count: Int): Unit =
    js("new Uint8Array(memory.buffer, address, count).set(from.subarray(at, at + count))")

actual fun defaultBugFiler(): BugFiler? = null
