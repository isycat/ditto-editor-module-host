@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestUseProtocolCachePolicy
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setHTTPShouldHandleCookies
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.memcpy

/** macOS: NSURLSession's shared session, which follows redirects; its answer waited for. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? {
        val address = NSURL.URLWithString(url) ?: return null
        return read(NSURLRequest.requestWithURL(address, NSURLRequestUseProtocolCachePolicy, timeoutMillis / 1000.0), 200L)
    }

    actual fun part(url: String, from: Long, length: Int, timeoutMillis: Int): ByteArray? {
        val address = NSURL.URLWithString(url) ?: return null
        val request = NSMutableURLRequest.requestWithURL(address, NSURLRequestReloadIgnoringLocalCacheData, timeoutMillis / 1000.0)
        request.setValue("bytes=$from-${from + length - 1}", forHTTPHeaderField = "Range")
        return read(request, 206L)
    }

    /** What [request] is answered with, where that is [status]. */
    private fun read(request: NSURLRequest, status: Long): ByteArray? {
        val done = dispatch_semaphore_create(0)
        var body: ByteArray? = null
        NSURLSession.sharedSession.dataTaskWithRequest(request) { data: NSData?, response, error ->
            if (error == null && (response as? NSHTTPURLResponse)?.statusCode == status && data != null) body = data.toByteArray()
            dispatch_semaphore_signal(done)
        }.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        return body
    }

    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? {
        val address = NSURL.URLWithString(url) ?: return null
        val request = NSMutableURLRequest.requestWithURL(address, NSURLRequestUseProtocolCachePolicy, timeoutMillis / 1000.0)
        request.setHTTPMethod("POST")
        request.setValue(contentType, forHTTPHeaderField = "Content-Type")
        request.setValue("application/json", forHTTPHeaderField = "Accept")
        request.setHTTPBody(body.toNSData())
        return answered(request)
    }

    actual fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMillis: Int): WebResponse? {
        val address = NSURL.URLWithString(url) ?: return null
        val request = NSMutableURLRequest.requestWithURL(address, NSURLRequestReloadIgnoringLocalCacheData, timeoutMillis / 1000.0)
        request.setHTTPMethod(method)
        request.setHTTPShouldHandleCookies(false)
        headers.forEach { (name, value) -> request.setValue(value, forHTTPHeaderField = name) }
        body?.let { request.setHTTPBody(it.toNSData()) }
        return answered(request)
    }

    /** What [request] is answered with, whatever its status; null where nothing answered. */
    private fun answered(request: NSURLRequest): WebResponse? {
        val done = dispatch_semaphore_create(0)
        var result: WebResponse? = null
        NSURLSession.sharedSession.dataTaskWithRequest(request) { data: NSData?, response, error ->
            val http = response as? NSHTTPURLResponse
            if (error == null && http != null) {
                result = WebResponse(http.statusCode.toInt(), data?.toByteArray() ?: ByteArray(0))
            }
            dispatch_semaphore_signal(done)
        }.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        return result
    }

    private fun ByteArray.toNSData(): NSData =
        if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        val out = ByteArray(size)
        if (size > 0) out.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        return out
    }
}
