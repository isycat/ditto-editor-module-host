package toolkit.shell

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** The JVM's HTTP client. */
actual object Web {
    private val client: HttpClient by lazy { HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build() }

    actual fun get(url: String, timeoutMillis: Int): ByteArray? = runCatching {
        val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMillis.toLong())).GET().build()
        client.send(request, HttpResponse.BodyHandlers.ofByteArray()).takeIf { it.statusCode() == 200 }?.body()
    }.getOrNull()

    actual fun part(url: String, from: Long, length: Int, timeoutMillis: Int): ByteArray? = runCatching {
        val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMillis.toLong())).header("Range", "bytes=$from-${from + length - 1}").GET().build()
        client.send(request, HttpResponse.BodyHandlers.ofByteArray()).takeIf { it.statusCode() == 206 }?.body()
    }.getOrNull()

    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? = runCatching {
        val request = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofMillis(timeoutMillis.toLong()))
            .header("Content-Type", contentType)
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
        WebResponse(response.statusCode(), response.body())
    }.getOrNull()

    actual fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMillis: Int): WebResponse? = runCatching {
        val request = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofMillis(timeoutMillis.toLong()))
            .method(method, body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody())
        headers.forEach(request::header)
        val response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
        WebResponse(response.statusCode(), response.body())
    }.getOrNull()
}
