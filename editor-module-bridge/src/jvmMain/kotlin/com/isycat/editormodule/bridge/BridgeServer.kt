package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCodec
import kotlinx.coroutines.runBlocking

/**
 * A JVM part's end of the bridge, in the JVM a native host starts inside itself: it opens each service the host asks
 * for (its codec, an `object`, found by its class name and checked against the host's id and version; its
 * implementation made by its constructor with no arguments) and runs each call through the codec. The host calls it
 * through JNI, on the bridge's one thread, so it holds no lock.
 */
object BridgeServer {
    private class Opened<S : Any>(val codec: ServiceCodec<S>, val service: S) {
        suspend fun dispatch(method: Int, request: ByteArray): ByteArray =
            MessageWriter().also { codec.dispatch(service, method, MessageReader(request), it) }.toBytes()
    }

    private val opened = ArrayList<Opened<*>>()

    /** Opens the service a [BridgeMessages.Opening] names; replies with its handle. */
    @JvmStatic
    fun open(request: ByteArray): ByteArray = BridgeMessages.reply {
        val opening = BridgeMessages.opening(request)
        val loader = JvmParts.loaderOf(opening.classPath)
        val codec = loader.loadClass(opening.codecClass).getField("INSTANCE").get(null) as ServiceCodec<*>
        check(codec.id == opening.id && codec.version == opening.version) {
            "${opening.id} ${opening.version} was asked for, and its part is ${codec.id} ${codec.version}"
        }
        opened += opened(codec, JvmParts.make(opening.implementation, opening.classPath))
        BridgeMessages.handle(opened.lastIndex)
    }

    /** Runs call [method] on the service [handle] names, with [request]'s arguments; replies with its result. */
    @JvmStatic
    fun call(handle: Int, method: Int, request: ByteArray): ByteArray = BridgeMessages.reply {
        runBlocking { opened[handle].dispatch(method, request) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <S : Any> opened(codec: ServiceCodec<S>, service: Any) = Opened(codec, service as S)
}
