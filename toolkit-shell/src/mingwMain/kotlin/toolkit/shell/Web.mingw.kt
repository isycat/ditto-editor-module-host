@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.get
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.UShortVar
import platform.posix.memset
import platform.windows.DWORDVar
import platform.winhttp.INTERNET_SCHEME_HTTPS
import platform.winhttp.URL_COMPONENTS
import platform.winhttp.WINHTTP_FLAG_SECURE
import platform.winhttp.WINHTTP_QUERY_FLAG_NUMBER
import platform.winhttp.WINHTTP_QUERY_STATUS_CODE
import platform.winhttp.WinHttpCloseHandle
import platform.winhttp.WinHttpConnect
import platform.winhttp.WinHttpCrackUrl
import platform.winhttp.WinHttpOpen
import platform.winhttp.WinHttpOpenRequest
import platform.winhttp.WinHttpQueryHeaders
import platform.winhttp.WinHttpReadData
import platform.winhttp.WinHttpReceiveResponse
import platform.winhttp.WinHttpSendRequest
import platform.winhttp.WinHttpSetTimeouts

/** WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY (Windows 8.1 on): the system's own proxy settings; MinGW's winhttp.h predates it. */
private const val ACCESS_TYPE_AUTOMATIC_PROXY: UInt = 4u

/** Windows: WinHTTP, through the system's proxy settings; it follows redirects itself. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? = send("GET", url, null, null, timeoutMillis)?.takeIf { it.status == 200 }?.body

    actual fun part(url: String, from: Long, length: Int, timeoutMillis: Int): ByteArray? =
        send("GET", url, null, null, timeoutMillis, "Range: bytes=$from-${from + length - 1}\r\n")?.takeIf { it.status == 206 }?.body

    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? =
        send("POST", url, contentType, body, timeoutMillis)

    // A session of its own for each request, as all here have, keeps no cookie, and WinHTTP has no cache.
    actual fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMillis: Int): WebResponse? =
        send(method, url, null, body, timeoutMillis, headers.entries.joinToString("") { (name, value) -> "$name: $value\r\n" }.ifEmpty { null })

    private fun send(method: String, url: String, contentType: String?, payload: ByteArray?, timeoutMillis: Int, more: String? = null): WebResponse? = memScoped {
        // The address's parts, copied into memory of our own: asked for no copy, WinHTTP points into the text it was given,
        // which is freed as the call returns.
        val room = url.length + 1
        val parts = alloc<URL_COMPONENTS>()
        memset(parts.ptr, 0, sizeOf<URL_COMPONENTS>().convert())
        parts.dwStructSize = sizeOf<URL_COMPONENTS>().convert()
        val hostName = allocArray<UShortVar>(room)
        val urlPath = allocArray<UShortVar>(room)
        val extraInfo = allocArray<UShortVar>(room)
        parts.lpszHostName = hostName
        parts.dwHostNameLength = room.convert()
        parts.lpszUrlPath = urlPath
        parts.dwUrlPathLength = room.convert()
        parts.lpszExtraInfo = extraInfo
        parts.dwExtraInfoLength = room.convert()
        if (WinHttpCrackUrl(url, url.length.convert(), 0u, parts.ptr) == 0) return@memScoped null
        val host = wide(hostName, parts.dwHostNameLength.toInt())
        val path = wide(urlPath, parts.dwUrlPathLength.toInt()).ifEmpty { "/" } + wide(extraInfo, parts.dwExtraInfoLength.toInt())
        val session = WinHttpOpen("toolkit", ACCESS_TYPE_AUTOMATIC_PROXY, null, null, 0u) ?: return@memScoped null
        try {
            WinHttpSetTimeouts(session, timeoutMillis, minOf(timeoutMillis, 10_000), timeoutMillis, timeoutMillis)
            val connection = WinHttpConnect(session, host, parts.nPort, 0u) ?: return@memScoped null
            try {
                val secure = parts.nScheme.toInt() == INTERNET_SCHEME_HTTPS.toInt()
                val request = WinHttpOpenRequest(connection, method, path, null, null, null, if (secure) WINHTTP_FLAG_SECURE.convert() else 0u)
                    ?: return@memScoped null
                try {
                    val headers = contentType?.let { "Content-Type: $it\r\nAccept: application/json\r\n" } ?: more
                    val sent = if (payload != null && payload.isNotEmpty()) {
                        payload.usePinned {
                            WinHttpSendRequest(
                                request, headers, (headers?.length ?: 0).convert(),
                                it.addressOf(0), payload.size.convert(), payload.size.convert(), 0u,
                            )
                        }
                    } else {
                        WinHttpSendRequest(request, headers, (headers?.length ?: 0).convert(), null, 0u, 0u, 0u)
                    }
                    if (sent == 0) return@memScoped null
                    if (WinHttpReceiveResponse(request, null) == 0) return@memScoped null
                    val status = alloc<DWORDVar>()
                    val size = alloc<DWORDVar>().apply { value = 4u }
                    if (WinHttpQueryHeaders(request, (WINHTTP_QUERY_STATUS_CODE or WINHTTP_QUERY_FLAG_NUMBER).convert(), null, status.ptr, size.ptr, null) == 0) return@memScoped null
                    val responseBody = read(request) ?: return@memScoped null
                    WebResponse(status.value.toInt(), responseBody)
                } finally {
                    WinHttpCloseHandle(request)
                }
            } finally {
                WinHttpCloseHandle(connection)
            }
        } finally {
            WinHttpCloseHandle(session)
        }
    }

    /** The answer's body, read to its end. */
    private fun read(request: platform.winhttp.HINTERNET): ByteArray? = memScoped {
        val out = ArrayList<ByteArray>()
        var total = 0
        val chunk = ByteArray(64 * 1024)
        val got = alloc<DWORDVar>()
        while (true) {
            val ok = chunk.usePinned { WinHttpReadData(request, it.addressOf(0), chunk.size.convert(), got.ptr) }
            if (ok == 0) return@memScoped null
            val n = got.value.toInt()
            if (n == 0) break
            out += chunk.copyOf(n)
            total += n
        }
        val body = ByteArray(total)
        var at = 0
        for (part in out) {
            part.copyInto(body, at)
            at += part.size
        }
        body
    }

    private fun wide(at: kotlinx.cinterop.CPointer<UShortVar>, length: Int): String =
        CharArray(length) { at[it].toInt().toChar() }.concatToString()
}
