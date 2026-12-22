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

    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? =
        send("POST", url, contentType, body, timeoutMillis)

    private fun send(method: String, url: String, contentType: String?, payload: ByteArray?, timeoutMillis: Int): WebResponse? = memScoped {
        // The address's parts, as WinHTTP reads them out of it.
        val parts = alloc<URL_COMPONENTS>()
        parts.dwStructSize = sizeOf<URL_COMPONENTS>().convert()
        parts.dwHostNameLength = UInt.MAX_VALUE
        parts.dwUrlPathLength = UInt.MAX_VALUE
        parts.dwExtraInfoLength = UInt.MAX_VALUE
        if (WinHttpCrackUrl(url, url.length.convert(), 0u, parts.ptr) == 0) run { println("PROBE null 1 error ${platform.windows.GetLastError()}"); return@memScoped null }
        val host = parts.lpszHostName?.let { wide(it, parts.dwHostNameLength.toInt()) } ?: run { println("PROBE null 2 error ${platform.windows.GetLastError()}"); return@memScoped null }
        val path = (parts.lpszUrlPath?.let { wide(it, parts.dwUrlPathLength.toInt()) } ?: "/") +
            (parts.lpszExtraInfo?.let { wide(it, parts.dwExtraInfoLength.toInt()) } ?: "")
        val session = WinHttpOpen("toolkit", ACCESS_TYPE_AUTOMATIC_PROXY, null, null, 0u) ?: run { println("PROBE null 3 error ${platform.windows.GetLastError()}"); return@memScoped null }
        try {
            WinHttpSetTimeouts(session, timeoutMillis, minOf(timeoutMillis, 10_000), timeoutMillis, timeoutMillis)
            val connection = WinHttpConnect(session, host, parts.nPort, 0u) ?: run { println("PROBE null 4 error ${platform.windows.GetLastError()}"); return@memScoped null }
            try {
                val secure = parts.nScheme.toInt() == INTERNET_SCHEME_HTTPS.toInt()
                val request = WinHttpOpenRequest(connection, method, path, null, null, null, if (secure) WINHTTP_FLAG_SECURE.convert() else 0u)
                    ?: run { println("PROBE null 5 error ${platform.windows.GetLastError()}"); return@memScoped null }
                try {
                    val headers = contentType?.let { "Content-Type: $it\r\nAccept: application/json\r\n" }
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
                    if (sent == 0) run { println("PROBE null 6 error ${platform.windows.GetLastError()}"); return@memScoped null }
                    if (WinHttpReceiveResponse(request, null) == 0) run { println("PROBE null 7 error ${platform.windows.GetLastError()}"); return@memScoped null }
                    val status = alloc<DWORDVar>()
                    val size = alloc<DWORDVar>().apply { value = 4u }
                    if (WinHttpQueryHeaders(request, (WINHTTP_QUERY_STATUS_CODE or WINHTTP_QUERY_FLAG_NUMBER).convert(), null, status.ptr, size.ptr, null) == 0) run { println("PROBE null 8 error ${platform.windows.GetLastError()}"); return@memScoped null }
                    val responseBody = read(request) ?: run { println("PROBE null 9 error ${platform.windows.GetLastError()}"); return@memScoped null }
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
            if (ok == 0) run { println("PROBE null 10 error ${platform.windows.GetLastError()}"); return@memScoped null }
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
