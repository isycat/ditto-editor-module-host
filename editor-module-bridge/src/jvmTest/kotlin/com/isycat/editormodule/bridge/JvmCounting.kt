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

    override suspend fun window(): String {
        if (java.awt.GraphicsEnvironment.isHeadless()) return "headless"
        val shown = java.util.concurrent.CompletableFuture<javax.swing.JFrame>()
        javax.swing.SwingUtilities.invokeLater {
            val frame = javax.swing.JFrame("bridge window").apply {
                isUndecorated = true
                setBounds(-10_000, -10_000, 64, 64)
            }
            frame.addWindowListener(object : java.awt.event.WindowAdapter() {
                override fun windowOpened(event: java.awt.event.WindowEvent) {
                    shown.complete(frame)
                }
            })
            frame.isVisible = true
        }
        val frame = shown.get(30, java.util.concurrent.TimeUnit.SECONDS)
        val showing = frame.isShowing
        javax.swing.SwingUtilities.invokeAndWait { frame.dispose() }
        return if (showing) "shown" else "not showing"
    }

    override suspend fun classPath(): List<String> = System.getProperty("java.class.path").split(java.io.File.pathSeparator)

    override suspend fun loads(): Boolean = Thread.currentThread().contextClassLoader != null

    override suspend fun draw(): String = JvmDrawing.start()

    override suspend fun startApart(command: List<String>): Boolean = runCatching { toolkit.shell.Outside.startAnew(command) }.isSuccess

    private companion object {
        // Shared by every instance: the bridge's server and a JVM host each make their own.
        val holdsCancelled = MutableStateFlow(0)
        val holdsStarted = MutableStateFlow(0)
    }
}
