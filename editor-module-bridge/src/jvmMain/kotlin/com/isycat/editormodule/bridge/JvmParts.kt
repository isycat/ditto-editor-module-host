package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart
import java.io.File
import java.net.URLClassLoader
import java.util.concurrent.ConcurrentHashMap

// In a JVM host a JVM part is the module's own code: made here and called directly, its calls crossing no bytes.
internal actual fun <S : Any> jvmPart(codec: ServiceCodec<S>, part: ServicePart.Jvm, javaHome: String?, options: List<String>, added: List<String>): S {
    val made = JvmParts.make(part.implementation, part.classPath)
    @Suppress("UNCHECKED_CAST")
    return made as S
}

/** The classes of a JVM part, by its class path: the program's own where it already holds every jar of it. */
internal object JvmParts {
    private val loaders = ConcurrentHashMap<List<String>, ClassLoader>()

    fun loaderOf(classPath: List<String>): ClassLoader = loaders.getOrPut(classPath) {
        val own = System.getProperty("java.class.path").split(File.pathSeparatorChar).map { File(it).absoluteFile }.toSet()
        val missing = classPath.map { File(it).absoluteFile }.filter { it !in own }
        if (missing.isEmpty()) JvmParts::class.java.classLoader
        else URLClassLoader(missing.map { it.toURI().toURL() }.toTypedArray(), JvmParts::class.java.classLoader)
    }

    fun make(implementation: String, classPath: List<String>): Any =
        loaderOf(classPath).loadClass(implementation).getDeclaredConstructor().newInstance()
}
