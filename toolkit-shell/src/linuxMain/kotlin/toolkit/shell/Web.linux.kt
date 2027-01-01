@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toCStringArray
import kotlinx.cinterop.usePinned
import toolkit.shell.curl.toolkit_web_body
import toolkit.shell.curl.toolkit_web_free
import toolkit.shell.curl.toolkit_web_get
import toolkit.shell.curl.toolkit_web_send

/** Linux: libcurl, loaded as it is first asked for (src/nativeInterop/cinterop/curl.def); nothing where the system has none. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? = read(url, null, 200L, timeoutMillis)

    actual fun part(url: String, from: Long, length: Int, timeoutMillis: Int): ByteArray? = read(url, "$from-${from + length - 1}", 206L, timeoutMillis)

    /** What [url] holds, or its bytes [range], where it is answered with [wanted]. */
    private fun read(url: String, range: String?, wanted: Long, timeoutMillis: Int): ByteArray? = memScoped {
        val body = alloc<toolkit_web_body>()
        body.data = null
        body.length = 0u
        body.failed = 0
        try {
            val status = toolkit_web_get(url, range, timeoutMillis.toLong(), body.ptr)
            if (status != wanted) null else body.data?.readBytes(body.length.toInt()) ?: ByteArray(0)
        } finally {
            toolkit_web_free(body.ptr)
        }
    }

    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? =
        send("POST", url, mapOf("Content-Type" to contentType, "Accept" to "application/json"), body, timeoutMillis)

    actual fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMillis: Int): WebResponse? = memScoped {
        val answer = alloc<toolkit_web_body>()
        answer.data = null
        answer.length = 0u
        answer.failed = 0
        val lines = headers.map { (name, value) -> "$name: $value" }.toCStringArray(this)
        try {
            val status = (body ?: ByteArray(0)).asUByteArray().usePinned {
                toolkit_web_send(
                    method, url, lines, headers.size, if (it.get().isEmpty()) null else it.addressOf(0),
                    (body?.size ?: -1).toLong(), timeoutMillis.toLong(), answer.ptr,
                )
            }
            if (status <= 0L) null else WebResponse(status.toInt(), answer.data?.readBytes(answer.length.toInt()) ?: ByteArray(0))
        } finally {
            toolkit_web_free(answer.ptr)
        }
    }
}
