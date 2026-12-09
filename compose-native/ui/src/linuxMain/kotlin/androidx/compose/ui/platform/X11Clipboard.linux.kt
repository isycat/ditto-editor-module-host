@file:OptIn(ExperimentalForeignApi::class)

package androidx.compose.ui.platform

import androidx.compose.ui.platform.x11.*
import kotlinx.cinterop.*
import platform.posix.POLLIN
import platform.posix.poll
import platform.posix.pollfd
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The X11 clipboard (the CLIPBOARD selection) as text: what the program copies it offers as UTF8_STRING and STRING from
 * a window of its own, and what another program holds it asks for as UTF8_STRING, waiting up to a second for the answer.
 */
internal class X11Clipboard(private val display: CPointer<Display>) : DesktopNativeClipboard {
    val owner: Window = XCreateSimpleWindow(display, XDefaultRootWindow(display), 0, 0, 1u, 1u, 0u, 0u, 0u)
    private val clipboard = XInternAtom(display, "CLIPBOARD", 0)
    private val utf8 = XInternAtom(display, "UTF8_STRING", 0)
    private val targets = XInternAtom(display, "TARGETS", 0)
    private val received = XInternAtom(display, "COMPOSE_CLIPBOARD", 0)
    private var held: ByteArray? = null

    override fun setText(text: String?) {
        held = text?.encodeToByteArray()
        XSetSelectionOwner(display, clipboard, if (text == null) 0UL else owner, CurrentTime.toULong())
        XFlush(display)
    }

    override fun text(): String? {
        val holder = XGetSelectionOwner(display, clipboard)
        if (holder == owner) return held?.decodeToString()
        if (holder == 0UL) return null
        XConvertSelection(display, clipboard, utf8, received, owner, CurrentTime.toULong())
        XFlush(display)
        return memScoped {
            val event = alloc<XEvent>()
            val until = TimeSource.Monotonic.markNow() + 1.seconds
            while (XCheckTypedWindowEvent(display, owner, SelectionNotify, event.ptr) == 0) {
                if (until.hasPassedNow()) return null
                val fd = alloc<pollfd>()
                fd.fd = XConnectionNumber(display)
                fd.events = POLLIN.toShort()
                poll(fd.ptr, 1u, 50)
            }
            if (event.xselection.property == 0UL) return null
            val type = alloc<AtomVar>()
            val format = alloc<IntVar>()
            val count = alloc<ULongVar>()
            val after = alloc<ULongVar>()
            val data = alloc<CPointerVar<UByteVar>>()
            XGetWindowProperty(
                display, owner, received, 0, Int.MAX_VALUE.toLong() / 4, 1, AnyPropertyType.toULong(),
                type.ptr, format.ptr, count.ptr, after.ptr, data.ptr,
            )
            val bytes = data.value?.let { pointer -> pointer.readBytes(count.value.toInt()).also { XFree(pointer) } }
            bytes?.decodeToString()
        }
    }

    /** Answers another program's request for what this one holds, and lets go when another takes the clipboard. */
    fun handle(event: XEvent) {
        when (event.type) {
            SelectionClear -> held = null
            SelectionRequest -> memScoped {
                val request = event.xselectionrequest
                val reply = alloc<XEvent>()
                reply.xselection.type = SelectionNotify
                reply.xselection.requestor = request.requestor
                reply.xselection.selection = request.selection
                reply.xselection.target = request.target
                reply.xselection.time = request.time
                reply.xselection.property = request.property
                val text = held
                when {
                    text == null -> reply.xselection.property = 0UL
                    request.target == targets -> {
                        val offered = allocArray<AtomVar>(3)
                        offered[0] = targets
                        offered[1] = utf8
                        offered[2] = XA_STRING
                        XChangeProperty(display, request.requestor, request.property, XA_ATOM, 32, PropModeReplace, offered.reinterpret(), 3)
                    }
                    request.target == utf8 || request.target == XA_STRING -> text.usePinned { pinned ->
                        XChangeProperty(
                            display, request.requestor, request.property, request.target, 8, PropModeReplace,
                            if (text.isEmpty()) null else pinned.addressOf(0).reinterpret(), text.size,
                        )
                    }
                    else -> reply.xselection.property = 0UL
                }
                XSendEvent(display, request.requestor, 0, 0, reply.ptr)
                XFlush(display)
            }
        }
    }
}
