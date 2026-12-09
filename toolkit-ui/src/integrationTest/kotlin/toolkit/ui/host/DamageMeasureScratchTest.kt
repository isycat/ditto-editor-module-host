package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test

/**
 * Scratch (IDE-77 step 1, not landed): what drawing only the damaged rectangle would save, measured before any Compose
 * change. A code editor's window (a file list, 60 lines of code, a caret, a status bar) at 1600x1000; each scenario's
 * damage is known here exactly (the caret, the typed line, the editor), standing in for the damage pass. Each scenario
 * runs as today (whole window), clipped on the window's surface, and clipped on a kept surface copied to the window.
 */
class DamageMeasureScratchTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(60, TimeUnit.SECONDS)
    }

    private val code = (1..60).map { i -> "    fun line$i(value: Int): Int = if (value > $i) value * $i + offset(\"text $i\") else helper(value, $i) // $i" }

    private var caretOn by mutableStateOf(true)
    private var typed by mutableStateOf("")
    private var scroll by mutableIntStateOf(0)
    private var caret = Rect.Zero
    private var line = Rect.Zero
    private var editor = Rect.Zero

    @Test
    fun damageSavings() {
        check(OffScreen.running) { "runs off the screen" }
        val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color(0xFFD4D4D4))
        val window = onAwt {
            SceneWindow("damage", java.awt.datatransfer.Clipboard("damage")) {
                Column(Modifier.fillMaxSize().background(Color(0xFF1E1E1E))) {
                    Row(Modifier.weight(1f)) {
                        Column(Modifier.width(260.dp).fillMaxHeight().background(Color(0xFF252526))) {
                            repeat(40) { BasicText("src/main/kotlin/File$it.kt", style = style) }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { editor = it.boundsInRoot() }) {
                            Column(Modifier.offset { IntOffset(0, -scroll) }) {
                                code.forEachIndexed { i, text ->
                                    if (i == 20) {
                                        Row(Modifier.fillMaxWidth().onGloballyPositioned { line = it.boundsInRoot() }) {
                                            BasicText(text + typed, style = style)
                                            Box(Modifier.size(2.dp, 16.dp).onGloballyPositioned { caret = it.boundsInRoot() }.background(if (caretOn) Color.White else Color.Transparent))
                                        }
                                    } else BasicText(text, style = style)
                                }
                            }
                        }
                    }
                    BasicText("Ln 21, Col 80    UTF-8    Kotlin", style = style, modifier = Modifier.fillMaxWidth().background(Color(0xFF007ACC)))
                }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 1600, 1000)) }
        }
        try {
            Thread.sleep(2000)
            val results = StringBuilder()
            for (mode in listOf("whole", "clipped", "kept")) {
                fun measure(name: String, damage: () -> Rect, seconds: Int, every: Long, step: () -> Unit) {
                    onAwt {
                        window.measureRetained = mode == "kept"
                        window.measureDamage = if (mode == "whole") null else ({ damage() })
                    }
                    // Settle: a first full frame for the kept surface.
                    onAwt { typed = ""; scroll = 0; caretOn = true }
                    Thread.sleep(500)
                    val frames = onAwt { window.frames }
                    val cpu = ProcessHandle.current().info().totalCpuDuration().get().toNanos()
                    val wall = System.nanoTime()
                    val end = wall + TimeUnit.SECONDS.toNanos(seconds.toLong())
                    while (System.nanoTime() < end) {
                        onAwt(step)
                        Thread.sleep(every)
                    }
                    val spent = (ProcessHandle.current().info().totalCpuDuration().get().toNanos() - cpu) / 1e9
                    val took = (System.nanoTime() - wall) / 1e9
                    val drawn = onAwt { window.frames } - frames
                    val line = "damage $name $mode: ${"%.1f".format(100 * spent / took)}% of a core, $drawn frames, ${"%.2f".format(1000 * spent / drawn.coerceAtLeast(1))} ms CPU a frame"
                    println(line)
                    results.appendLine(line)
                }
                // The caret's rectangle, a pixel round it; the typed line and the caret; the editor (scrolling moves all of it).
                measure("blink", { caret.inflate(1f) }, 10, 500) { caretOn = !caretOn }
                measure("typing", { line.inflate(1f) }, 6, 100) { typed += "x"; if (typed.length > 30) typed = "" }
                measure("scrolling", { editor }, 5, 16) { scroll = (scroll + 3) % 400 }
            }
            java.io.File("build/damage-measure.txt").writeText(results.toString())
        } finally {
            onAwt { window.close() }
        }
    }
}
