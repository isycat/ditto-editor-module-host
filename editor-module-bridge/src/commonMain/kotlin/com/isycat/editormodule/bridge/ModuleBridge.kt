package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart

/**
 * Makes a module's services whose implementation lives in another runtime (docs/module-bridge.md). In a JVM host a JVM
 * part is made beside the module and called directly. In a native host it runs in a JVM the host starts inside its own
 * process on the first call that needs it, never before, so a host with no JVM part pays nothing; the JVM then lives
 * until the process ends, every call made on its one thread. [javaHome] is the Java it starts: where not given, the one
 * a terminal here would run (JAVA_HOME, else `java` on the path).
 */
class ModuleBridge(private val javaHome: String? = null) {
    /** [codec]'s service, its calls carried to [part]. */
    fun <S : Any> service(codec: ServiceCodec<S>, part: ServicePart): S = when (part) {
        is ServicePart.Jvm -> jvmPart(codec, part, javaHome)
    }
}

internal expect fun <S : Any> jvmPart(codec: ServiceCodec<S>, part: ServicePart.Jvm, javaHome: String?): S
