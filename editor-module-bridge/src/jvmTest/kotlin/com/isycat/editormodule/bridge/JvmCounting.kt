package com.isycat.editormodule.bridge

/** [Counting] in the JVM: what a native host's call reaches. */
class JvmCounting : Counting {
    override suspend fun words(text: String) = text.split(' ').filter { it.isNotEmpty() } + "java ${System.getProperty("java.specification.version")}"

    override suspend fun fail(message: String): Int = throw IllegalStateException(message)
}
