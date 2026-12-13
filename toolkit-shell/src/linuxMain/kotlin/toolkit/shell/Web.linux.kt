@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import toolkit.shell.curl.toolkit_web_body
import toolkit.shell.curl.toolkit_web_free
import toolkit.shell.curl.toolkit_web_get

/** Linux: libcurl, loaded as it is first asked for (src/nativeInterop/cinterop/curl.def); nothing where the system has none. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? = memScoped {
        val body = alloc<toolkit_web_body>()
        body.data = null
        body.length = 0u
        body.failed = 0
        try {
            val status = toolkit_web_get(url, timeoutMillis.toLong(), body.ptr)
            if (status != 200L) null else body.data?.readBytes(body.length.toInt()) ?: ByteArray(0)
        } finally {
            toolkit_web_free(body.ptr)
        }
    }
}
