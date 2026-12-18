package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart
import com.sun.jna.Callback
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The callback copies the native library's reply while the library still owns it. */
internal fun interface NativeReply : Callback {
    fun receive(data: Pointer, size: Int)
}

internal actual fun <S : Any> nativePart(codec: ServiceCodec<S>, part: ServicePart.Native): S {
    val library = File(part.library)
    require(library.isAbsolute && part.entry.isNotBlank()) { "Expected an absolute library path and an entry point" }
    val function by lazy { NativeLibrary.getInstance(library.canonicalPath).getFunction(part.entry) }
    return nativeClient(codec) { request ->
        withContext(Dispatchers.IO) {
            var result: ByteArray? = null
            val receive = NativeReply { data, size -> result = data.getByteArray(0L, size) }
            function.invokeVoid(arrayOf(request, request.size, receive))
            checkNotNull(result) { "${part.entry} returned without a reply" }
        }
    }
}
