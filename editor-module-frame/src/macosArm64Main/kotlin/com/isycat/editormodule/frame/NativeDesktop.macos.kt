@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.Window
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSApplicationDelegateProtocol
import platform.AppKit.NSApplicationTerminateReply
import platform.AppKit.NSTerminateCancel
import platform.AppKit.NSTerminateNow
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowDelegateProtocol
import platform.darwin.CTL_KERN
import platform.darwin.KERN_PROC
import platform.darwin.KERN_PROC_PID
import platform.darwin.NSObject
import platform.darwin.kinfo_proc
import platform.darwin.sysctl
import platform.posix.getpid
import platform.posix.gettimeofday
import platform.posix.size_tVar
import platform.posix.timeval
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.toKString
import platform.posix.PATH_MAX
import platform.posix.getcwd
import toolkit.files.FilePath

/** macOS: Compose's own window on AppKit, AppKit's panels, and the kernel's record of the process. */
internal actual object NativeDesktop {
    actual fun workingDirectory(): FilePath? = memScoped {
        val buffer = allocArray<ByteVar>(PATH_MAX)
        getcwd(buffer, PATH_MAX.convert())?.toKString()?.let(FilePath::of)
    }

    actual fun millisSinceStart(): Long = memScoped {
        val info = alloc<kinfo_proc>()
        val size = alloc<size_tVar>()
        size.value = sizeOf<kinfo_proc>().convert()
        val name = allocArray<kotlinx.cinterop.IntVar>(4)
        name[0] = CTL_KERN
        name[1] = KERN_PROC
        name[2] = KERN_PROC_PID
        name[3] = getpid()
        sysctl(name, 4u, info.ptr, size.ptr, null, 0u)
        val started = info.kp_proc.p_un.__p_starttime
        val now = alloc<timeval>()
        gettimeofday(now.ptr, null)
        (now.tv_sec - started.tv_sec) * 1000L + (now.tv_usec - started.tv_usec) / 1000L
    }

    actual val dialogs: HostDialogs get() = SystemDialogs

    // Compose's own window loop paces the frames, at the display's refreshes.
    actual val frames: Pair<Long, Long>? get() = null

    /** The system keeps the window's own title bar here. */
    actual val controls: toolkit.ui.WindowControls? get() = null

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {}

    private var mainWindow: NSWindow? = null

    actual fun focusWindow() {
        mainWindow?.makeKeyWindow()
    }

    /** The window's delegate, held here: AppKit holds a window's delegate weakly. */
    private var closeAsks: CloseAsks? = null

    /** Compose's macOS window opens centred, [centred] or not. */
    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, content: @Composable (quit: () -> Unit) -> Unit) {
        val application = NSApplication.sharedApplication
        application.setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
        val delegate = LastWindowEnds(onCloseRequest)
        application.delegate = delegate
        val quit = {
            delegate.ending = true
            application.terminate(null)
        }
        // The window's close button asks as Quit does, and the window stays until the program ends.
        val closing = CloseAsks(onCloseRequest)
        closeAsks = closing
        // macOS shows no window's icon: the Dock shows the app's bundle's, as for the JVM host's windows. So no [icon].
        Window(title, size) {
            DisposableEffect(window) {
                mainWindow = window
                window.delegate = closing
                onDispose {
                    if (mainWindow === window) mainWindow = null
                    window.delegate = null
                }
            }
            val parent = androidx.compose.runtime.remember(window) { { window.contentView?.objcPtr()?.toLong() ?: 0L } }
            androidx.compose.runtime.CompositionLocalProvider(LocalEditorParent provides parent) { content(quit) }
        }
        application.activateIgnoringOtherApps(true)
        application.run()
    }
}

/** The program ends as its window closes; Quit from the system's menu asks first ([onQuitAsked]), ending once told to. */
private class LastWindowEnds(private val onQuitAsked: () -> Unit) : NSObject(), NSApplicationDelegateProtocol {
    /** Whether the program said it ends: Quit then ends it at once. */
    var ending = false

    override fun applicationShouldTerminateAfterLastWindowClosed(sender: NSApplication): Boolean = true

    override fun applicationShouldTerminate(sender: NSApplication): NSApplicationTerminateReply {
        if (ending) return NSTerminateNow
        onQuitAsked()
        return NSTerminateCancel
    }
}

/** A window whose close button asks the program ([onCloseRequest]) rather than closing: Quit's path, as on Linux and Windows. */
internal class CloseAsks(private val onCloseRequest: () -> Unit) : NSObject(), NSWindowDelegateProtocol {
    override fun windowShouldClose(sender: NSWindow): Boolean {
        onCloseRequest()
        return false
    }
}
