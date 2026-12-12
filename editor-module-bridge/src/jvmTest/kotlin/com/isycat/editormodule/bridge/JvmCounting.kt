package com.isycat.editormodule.bridge

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** [Counting] in the JVM: what a native host's call reaches. */
class JvmCounting : Counting {
    // The JVM's version, and the mark its starter gave it (-Dcounting.mark) where it gave one.
    override suspend fun words(text: String) = text.split(' ').filter { it.isNotEmpty() } + "java ${System.getProperty("java.specification.version")}" +
        listOfNotNull(System.getProperty("counting.mark"))

    override suspend fun fail(message: String): Int = throw IllegalStateException(message)

    override suspend fun hold(): Int = try {
        holdsStarted.update { it + 1 }
        awaitCancellation()
    } finally {
        holdsCancelled.update { it + 1 }
    }

    override suspend fun cancelled(count: Int): Int = holdsCancelled.first { it >= count }

    override suspend fun held(count: Int): Int = holdsStarted.first { it >= count }

    private companion object {
        // Shared by every instance: the bridge's server and a JVM host each make their own.
        val holdsCancelled = MutableStateFlow(0)
        val holdsStarted = MutableStateFlow(0)
    }
}
