package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.NativeCallback
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.ULONG

/**
 * The screen's refreshes on macOS, as Windows' DwmFlush and X11's Present give them ([X11Vblank]): a Core Video display
 * link, whose callback comes on a thread of Core Video's at each refresh of the display it follows, which [next] waits
 * for. The link runs only while frames are paced by it: [rest] stops it as the interface rests, so an idle editor is not
 * woken every refresh, and [next] starts it again.
 *
 * Calls come from one thread, the one pacing the interface's frames.
 */
internal class MacRefreshes private constructor(private val link: Long, private val calls: Calls) : ScreenRefreshes {
    private val lock = Object()

    /** Refreshes the link has told, under [lock]. */
    private var count = 0L

    // CVReturn (*)(CVDisplayLinkRef, const CVTimeStamp *now, const CVTimeStamp *output, CVOptionFlags, CVOptionFlags *, void *).
    private val callback = NativeCallback(INT, POINTER, POINTER, POINTER, ULONG, POINTER, POINTER) {
        synchronized(lock) {
            count++
            lock.notifyAll()
        }
        0L
    }

    private var running = false

    init {
        check(calls.setCallback.call(link, callback.address, 0L) == 0L) { "the display link takes no callback" }
    }

    override fun next(): Boolean {
        if (!running) {
            if (calls.start.call(link) != 0L) return false
            running = true
        }
        val deadline = System.nanoTime() + X11Vblank.MAX_WAIT_MILLIS * 1_000_000
        synchronized(lock) {
            val seen = count
            while (count == seen) {
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0) return false
                lock.wait(left)
            }
        }
        return true
    }

    override val alive: Boolean get() = true

    override fun rest() {
        if (!running) return
        calls.stop.call(link)
        running = false
    }

    override fun close() {
        rest()
        calls.release.call(link)
        callback.close()
    }

    private class Calls {
        private val video = Objc.load("CoreVideo")

        private fun f(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) =
            NativeFunction(video.getFunctionAddress(name).also { check(it != 0L) { "Core Video has no $name" } }, returns, *arguments)

        val create = f("CVDisplayLinkCreateWithActiveCGDisplays", INT, POINTER)
        val setCallback = f("CVDisplayLinkSetOutputCallback", INT, POINTER, POINTER, POINTER)
        val start = f("CVDisplayLinkStart", INT, POINTER)
        val stop = f("CVDisplayLinkStop", INT, POINTER)
        val release = f("CVDisplayLinkRelease", NativeFunction.Type.VOID, POINTER)
    }

    companion object {
        /** The refreshes of the display the link follows; null where Core Video gives no link (no display). */
        fun open(): MacRefreshes? = runCatching {
            val calls = Calls()
            val link = MemoryStack.stackPush().use { stack ->
                val made = stack.mallocPointer(1)
                if (calls.create.call(MemoryUtil.memAddress(made)) != 0L) 0L else made.get(0)
            }
            if (link == 0L) null else MacRefreshes(link, calls)
        }.getOrNull()
    }
}
