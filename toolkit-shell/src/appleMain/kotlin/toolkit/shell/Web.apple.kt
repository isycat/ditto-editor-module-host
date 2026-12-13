@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestUseProtocolCachePolicy
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithRequest
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.memcpy

/** macOS: NSURLSession's shared session, which follows redirects; its answer waited for. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? {
        val address = NSURL.URLWithString(url) ?: return null
        val request = NSURLRequest.requestWithURL(address, NSURLRequestUseProtocolCachePolicy, timeoutMillis / 1000.0)
        val done = dispatch_semaphore_create(0)
        var body: ByteArray? = null
        NSURLSession.sharedSession.dataTaskWithRequest(request) { data: NSData?, response, error ->
            if (error == null && (response as? NSHTTPURLResponse)?.statusCode == 200L && data != null) body = data.toByteArray()
            dispatch_semaphore_signal(done)
        }.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        return body
    }

    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        val out = ByteArray(size)
        if (size > 0) out.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        return out
    }
}
