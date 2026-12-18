package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls

/** One exported function per service. Check the service and its version before decoding any method. */
internal fun <S : Any> nativeClient(codec: ServiceCodec<S>, send: suspend (ByteArray) -> ByteArray): S =
    codec.client(ServiceCalls { method, request ->
        val message = MessageWriter().apply {
            string(codec.id)
            int(codec.version)
            int(method)
            bytes(request)
        }.toBytes()
        BridgeMessages.result(send(message))
    })

internal suspend fun <S : Any> nativeReply(codec: ServiceCodec<S>, service: S, message: ByteArray): ByteArray =
    BridgeMessages.reply {
        val input = MessageReader(message)
        val id = input.string()
        val version = input.int()
        check(id == codec.id && version == codec.version) {
            "$id $version was asked for, and its part is ${codec.id} ${codec.version}"
        }
        val reply = MessageWriter()
        codec.dispatch(service, input.int(), MessageReader(input.bytes()), reply)
        reply.toBytes()
    }
