@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import platform.windows.*
import toolkit.text.loc

/**
 * Windows': a log-off, shutdown or restart, or an installer that closes what it replaces (Restart Manager), asks the window
 * (WM_QUERYENDSESSION), then tells it (WM_ENDSESSION), after which it may end the process at any time. What takes the
 * program longer than some seconds Windows shows the person, with the reason given it.
 */
internal object Win32SystemEnd {
    private var hwnd: HWND? = null
    private var previous: WNDPROC? = null
    private var end = SystemEnd()
    private var ask: () -> Unit = {}
    private var quit: () -> Unit = {}

    /** From here on [end] is told of [window]'s; [ask] asks the person where the program holds it up, and [quit] closes the window. */
    fun listen(window: HWND, end: SystemEnd, ask: () -> Unit, quit: () -> Unit) {
        this.end = end
        this.ask = ask
        this.quit = quit
        // Before its launcher, whose end would end this process: Windows ends the higher first, and 0x280 is the default.
        SetProcessShutdownParameters(BEFORE_OTHERS, 0u)
        val old = SetWindowLongPtrW(window, GWLP_WNDPROC, staticCFunction(::systemEndProcedure).rawValue.toLong())
        previous = old.toCPointer() ?: return
        hwnd = window
    }

    fun handle(window: HWND?, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT {
        when (message.toInt()) {
            WM_QUERYENDSESSION -> {
                val held = if (lParam and CRITICAL != 0L) null else end.holds()
                reason(window, held ?: "Your work is being kept".loc())
                // Asked once this has answered: Windows waits for that.
                if (held != null) CoroutineScope(NativeDesktop.mainThread).launch { ask() }
                return if (held == null) 1 else 0
            }
            WM_ENDSESSION -> {
                // 0 where the log-off was called off.
                if (wParam != 0uL) end.now()
                reason(window, null)
                if (wParam != 0uL) quit()
                return 0
            }
        }
        val old = previous.takeIf { window == hwnd } ?: return DefWindowProcW(window, message, wParam, lParam)
        return CallWindowProcW(old, window, message, wParam, lParam)
    }

    /** What Windows shows the person of [window] while it holds the log-off up; null for nothing more. */
    private fun reason(window: HWND?, text: String?) {
        if (text == null) destroyReason?.invoke(window) else memScoped { createReason?.invoke(window, text.take(LONGEST).wcstr.ptr) }
    }

    private val createReason: CPointer<CFunction<(HWND?, LPCWSTR?) -> Int>>? by lazy {
        GetProcAddress(GetModuleHandleW("user32.dll"), "ShutdownBlockReasonCreate")?.reinterpret()
    }

    private val destroyReason: CPointer<CFunction<(HWND?) -> Int>>? by lazy {
        GetProcAddress(GetModuleHandleW("user32.dll"), "ShutdownBlockReasonDestroy")?.reinterpret()
    }

    private const val BEFORE_OTHERS = 0x2FFu

    /** ENDSESSION_CRITICAL: the system ends the program whatever it answers. */
    private const val CRITICAL = 0x40000000L

    /** MAX_STR_BLOCKREASON, less the end. */
    private const val LONGEST = 255
}

private fun systemEndProcedure(window: HWND?, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT = Win32SystemEnd.handle(window, message, wParam, lParam)
