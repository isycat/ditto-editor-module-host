@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.invoke
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking

internal actual fun <S : Any> nativePart(codec: ServiceCodec<S>, part: ServicePart.Native): S =
    throw UnsupportedOperationException("A native host links ${codec.id} directly")

/**
 * A native module's exported C function forwards its three arguments here. Both memory ranges are borrowed
 * for the duration of their call only. The caller copies the reply before returning from [receive].
 */
class NativeEndpoint<S : Any>(private val codec: ServiceCodec<S>, private val service: S) {
    fun call(data: CPointer<ByteVar>, size: Int, receive: CPointer<CFunction<(CPointer<ByteVar>, Int) -> Unit>>) {
        val result = runBlocking { nativeReply(codec, service, data.readBytes(size)) }
        result.usePinned { receive(it.addressOf(0), result.size) }
    }
}
