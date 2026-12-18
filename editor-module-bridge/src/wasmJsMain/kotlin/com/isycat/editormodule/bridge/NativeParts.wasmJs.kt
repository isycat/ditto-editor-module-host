package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart

internal actual fun <S : Any> nativePart(codec: ServiceCodec<S>, part: ServicePart.Native): S =
    throw UnsupportedOperationException("${codec.id} needs a native library, which a browser cannot load")
