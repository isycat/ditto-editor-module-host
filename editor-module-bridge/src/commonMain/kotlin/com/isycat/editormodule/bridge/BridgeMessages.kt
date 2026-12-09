package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceFailure

/**
 * What crosses between a host and a part's runtime, besides each call's own message: the part opened (its codec's
 * class, id and version, its implementation, its class path) as a handle, and each reply, its result or its failure.
 */
internal object BridgeMessages {
    class Opening(val codecClass: String, val id: String, val version: Int, val implementation: String, val classPath: List<String>)

    fun opening(opening: Opening): ByteArray = MessageWriter().apply {
        string(opening.codecClass)
        string(opening.id)
        int(opening.version)
        string(opening.implementation)
        list(opening.classPath) { string(it) }
    }.toBytes()

    fun opening(bytes: ByteArray): Opening = MessageReader(bytes).run {
        Opening(string(), string(), int(), string(), list { string() })
    }

    /** A reply: [result]'s bytes, or the failure it threw, its message and its stack trace. */
    inline fun reply(result: () -> ByteArray): ByteArray = try {
        val bytes = result()
        MessageWriter().apply { boolean(true); bytes(bytes) }.toBytes()
    } catch (failed: Throwable) {
        MessageWriter().apply {
            boolean(false)
            string(failed.message ?: failed::class.simpleName ?: "failure")
            string(failed.stackTraceToString())
        }.toBytes()
    }

    /** A reply's result; throws [ServiceFailure] where the part failed. */
    fun result(reply: ByteArray): ByteArray = MessageReader(reply).run {
        if (boolean()) bytes() else throw ServiceFailure(string(), string())
    }

    fun handle(handle: Int): ByteArray = MessageWriter().apply { int(handle) }.toBytes()

    fun handle(bytes: ByteArray): Int = MessageReader(bytes).int()
}
