package com.isycat.editormodule.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

/**
 * The examples an app opens from its start page. An app carries its examples in itself (its jar's resources under
 * [DIRECTORY]), so they open at once and with no network; only a build that carries none fetches one from where the web
 * reads it, and then within a time, with what went wrong said in words.
 */
object ExampleFiles {
    /** The resources directory an app's examples are in, each app's in a directory of its own name under it. */
    const val DIRECTORY = "editor-module-examples"

    /** Seconds a fetch waits to connect, and again for each read, before it gives up. */
    const val PATIENCE = 20

    /**
     * The bytes of the example at [resource] (a path under [DIRECTORY], as "sfx/Door.sfx") in [app]'s jar; where the build
     * carries none, fetched from [url]. Blocks: call it away from the interface's thread. Throws [IOException] saying
     * why it could not be had.
     */
    fun bytes(app: Class<*>, resource: String, url: String): ByteArray =
        (if (fetched) null else carried(app, resource)) ?: fetch(url)

    /** Whether every example is fetched though the app carries it: a check of the way to the web asks for it ([ExampleCheck]). */
    @Volatile
    var fetched = false

    /** The example at [resource] as [app] carries it, or null where it carries none. */
    fun carried(app: Class<*>, resource: String): ByteArray? =
        app.classLoader.getResourceAsStream("$DIRECTORY/$resource")?.use { it.readBytes() }

    /**
     * What [url] answers, waiting [seconds] to connect and for each read. Through java.base's own connection, which
     * every runtime an app ships with has. Throws [IOException] in words a person can act on.
     */
    fun fetch(url: String, seconds: Int = PATIENCE): ByteArray {
        val host = runCatching { URI(url).host }.getOrNull() ?: url
        try {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = seconds * 1000
            connection.readTimeout = seconds * 1000
            connection.instanceFollowRedirects = true
            try {
                val status = connection.responseCode
                if (status != 200) throw IOException("$host answered $status")
                return connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        } catch (failure: SocketTimeoutException) {
            throw IOException("$host did not answer within $seconds seconds", failure)
        } catch (failure: UnknownHostException) {
            throw IOException("$host could not be found: is this computer online?", failure)
        } catch (failure: javax.net.ssl.SSLException) {
            throw IOException("no secure connection to $host could be made (${failure.message})", failure)
        }
    }
}
