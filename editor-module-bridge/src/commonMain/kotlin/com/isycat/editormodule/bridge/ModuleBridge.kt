package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart

/**
 * Makes a module's services whose implementation lives in another runtime (docs/module-bridge.md). In a JVM host a JVM
 * part is made beside the module and called directly. In a native host it runs in a JVM the host starts inside its own
 * process on the first call that needs it, never before, so a host with no JVM part pays nothing; the JVM then lives
 * until the process ends. [javaHome] is the Java it starts: where not given, the one a terminal here would run
 * (JAVA_HOME, else `java` on the path). [options] are what it starts with beside its class path, as a launcher's
 * (`-Xmx2g`, `-Dname=value`): the host's own JVM's in a JVM host, which has them already. [added] are jars put at the end
 * of its class path once it has started, for a program's plugins: a JVM given them as it starts takes no class cache
 * (Java's AOT cache) made without them unless they lie in the directory of the jars it was made with.
 */
class ModuleBridge(private val javaHome: String? = null, private val options: List<String> = emptyList(), private val added: List<String> = emptyList()) {
    /** [codec]'s service, its calls carried to [part]. */
    fun <S : Any> service(codec: ServiceCodec<S>, part: ServicePart): S = when (part) {
        is ServicePart.Native -> nativePart(codec, part)
        is ServicePart.Jvm -> jvmPart(codec, part, javaHome, options, added)
    }
}

internal expect fun <S : Any> jvmPart(codec: ServiceCodec<S>, part: ServicePart.Jvm, javaHome: String?, options: List<String>, added: List<String>): S

internal expect fun <S : Any> nativePart(codec: ServiceCodec<S>, part: ServicePart.Native): S
