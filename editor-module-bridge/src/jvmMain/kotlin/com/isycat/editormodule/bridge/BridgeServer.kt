package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCodec
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking

/**
 * A JVM part's end of the bridge, in the JVM a native host starts inside itself: it opens each service the host asks
 * for (its codec, an `object`, found by its class name and checked against the host's id and version; its
 * implementation made by its constructor with no arguments) and runs each call through the codec. The host calls it
 * through JNI from several threads at once: each call runs on the thread that made it, so a long call (an analysis)
 * holds back no other, and a call the host no longer waits for is cancelled ([cancel]).
 */
object BridgeServer {
    private class Opened<S : Any>(val codec: ServiceCodec<S>, val service: S) {
        suspend fun dispatch(method: Int, request: ByteArray): ByteArray =
            MessageWriter().also { codec.dispatch(service, method, MessageReader(request), it) }.toBytes()
    }

    private val lock = Any()

    // Guarded by [lock].
    private val opened = ArrayList<Opened<*>>()

    // The calls running, by the id the host gave each; guarded by [lock].
    private val running = HashMap<Long, Job>()

    // Calls cancelled before they started here, as the host's cancel can overtake its call; guarded by [lock]. A call
    // starts moments after its cancel at most, so the last few are enough; one whose call had already ended matches no
    // later call, as ids are never given twice.
    private val cancelledEarly = LinkedHashSet<Long>()
    private const val CANCELLED_KEPT = 64

    /** Opens the service a [BridgeMessages.Opening] names; replies with its handle. */
    @JvmStatic
    fun open(request: ByteArray): ByteArray = BridgeMessages.reply {
        loading()
        val opening = BridgeMessages.opening(request)
        val loader = JvmParts.loaderOf(opening.classPath)
        val codec = loader.loadClass(opening.codecClass).getField("INSTANCE").get(null) as ServiceCodec<*>
        check(codec.id == opening.id && codec.version == opening.version) {
            "${opening.id} ${opening.version} was asked for, and its part is ${codec.id} ${codec.version}"
        }
        val made = opened(codec, JvmParts.make(opening.implementation, opening.classPath))
        BridgeMessages.handle(synchronized(lock) { opened += made; opened.lastIndex })
    }

    /** Runs call [method] on the service [handle] names, with [request]'s arguments, as call [id]; replies with its result. */
    @JvmStatic
    fun call(handle: Int, method: Int, id: Long, request: ByteArray): ByteArray = BridgeMessages.reply {
        loading()
        runBlocking {
            val job = coroutineContext.job
            val service = synchronized(lock) {
                if (cancelledEarly.remove(id)) job.cancel() else running[id] = job
                opened[handle]
            }
            try {
                service.dispatch(method, request)
            } finally {
                synchronized(lock) { running.remove(id) }
            }
        }
    }

    /** Cancels call [id]: it ends where its code next checks, and its reply is a failure the host no longer reads. */
    @JvmStatic
    fun cancel(id: Long) {
        synchronized(lock) {
            val job = running[id]
            if (job != null) job.cancel()
            else {
                cancelledEarly += id
                if (cancelledEarly.size > CANCELLED_KEPT) cancelledEarly.remove(cancelledEarly.first())
            }
        }
    }

    /**
     * Gives the host's thread, which has no class loader of its own, the one a thread Java starts has. The threads it
     * makes take theirs from it, and libraries load by it: the Kotlin compiler's scripts fail on a thread without.
     */
    private fun loading() {
        val thread = Thread.currentThread()
        if (thread.contextClassLoader == null) thread.contextClassLoader = ClassLoader.getSystemClassLoader()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <S : Any> opened(codec: ServiceCodec<S>, service: Any) = Opened(codec, service as S)
}
