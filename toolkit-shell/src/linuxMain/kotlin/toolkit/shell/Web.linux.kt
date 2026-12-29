@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.usePinned
import toolkit.shell.curl.toolkit_web_body
import toolkit.shell.curl.toolkit_web_free
import toolkit.shell.curl.toolkit_web_get
import toolkit.shell.curl.toolkit_web_post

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

    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? = memScoped {
        val responseBody = alloc<toolkit_web_body>()
        responseBody.data = null
        responseBody.length = 0u
        responseBody.failed = 0
        try {
            val status = if (body.isNotEmpty()) {
                body.usePinned {
                    toolkit_web_post(url, contentType, it.addressOf(0), body.size.convert(), timeoutMillis.toLong(), responseBody.ptr)
                }
            } else {
                toolkit_web_post(url, contentType, null, 0u, timeoutMillis.toLong(), responseBody.ptr)
            }
            if (status <= 0L) null
            else WebResponse(status.toInt(), responseBody.data?.readBytes(responseBody.length.toInt()) ?: ByteArray(0))
        } finally {
            toolkit_web_free(responseBody.ptr)
        }
    }
}
