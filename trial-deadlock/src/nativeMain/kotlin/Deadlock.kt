@file:OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class, kotlin.experimental.ExperimentalNativeApi::class)

import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.ref.createCleaner
import kotlin.time.TimeSource

// dittoCODE's measure/deadlock/Deadlock.kt (CODE-56) without its ways round. Each run ends in about half a second, or never.
// With "main" it ends as main begins, for the time up to there.
class Held(val n: Int) { val cleaner = createCleaner(n) { } }

val stop = AtomicInt(0)

fun main(args: Array<String>) {
    if (args.firstOrNull() == "main") return println("ended")
    val began = TimeSource.Monotonic.markNow()
    val target = List(2) { Worker.start() }
    val busy = List(3) { n -> Worker.start().also { w -> w.execute(TransferMode.SAFE, { n }) { while (stop.value == 0) Worker.start().run { execute(TransferMode.SAFE, {}) { }; requestTermination(true) } } } } +
        List(3) { n -> Worker.start().also { w -> w.execute(TransferMode.SAFE, { target[n % 2] }) { t -> while (stop.value == 0) t.executeAfter(0) { } } } } +
        List(2) { Worker.start().also { w -> w.execute(TransferMode.SAFE, {}) { val kept = ArrayList<ByteArray>(); var i = 0; while (stop.value == 0) { kept.add(ByteArray(2000)); Held(i++); if (kept.size > 30_000) kept.clear() } } } }
    while (began.elapsedNow().inWholeMilliseconds < 400) ByteArray(100)
    stop.value = 1
    busy.forEach { it.requestTermination(true).result }
    println("ended")
}
