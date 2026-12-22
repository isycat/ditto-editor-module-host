package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart

// A browser runs no JVM: a module that ships to the web gives its service a part the browser can run.
internal actual fun <S : Any> jvmPart(codec: ServiceCodec<S>, part: ServicePart.Jvm, javaHome: String?, options: List<String>, added: List<String>): S =
    throw UnsupportedOperationException("${codec.id} lives in a JVM, which a browser cannot run")
