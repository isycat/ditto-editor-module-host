@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.hostChord
import com.isycat.editormodule.host.hostTitle
import com.isycat.editormodule.host.systemHost
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.runBlocking
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSApplicationDelegateProtocol
import platform.Foundation.NSBundle
import platform.darwin.NSObject
import platform.darwin.CTL_KERN
import platform.darwin.KERN_PROC
import platform.darwin.KERN_PROC_PID
import platform.posix.getpid
import platform.posix.gettimeofday
import platform.darwin.kinfo_proc
import platform.posix.size_tVar
import platform.darwin.sysctl
import platform.posix.timeval
import toolkit.appshell.keys.chordOf
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.ui.EditorTheme
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.useSymbolFont
import kotlin.system.exitProcess

/**
 * Runs [program] made of [modules] on the host as a native macOS program, in one window of Compose's own on AppKit, and
 * ends the process once it closes: 0 where it ran well, 2 where [args] were wrong.
 *
 * ```
 * <program> [--quit-after <seconds>] [--timed] [file ...]
 * ```
 *
 * It opens the files given. What the person chose (their keys, the interface's size, the files opened lately) is kept in
 * [home]'s `preferences`. `--quit-after` ends it after that many seconds; `--timed` says on its output how long after
 * the process started its window composed its first frame. Its popups, quick search and save prompt are layers of its window
 * ([InWindowLayers]); its tabs stay on its bar. Toolkit Symbols is read from `fonts/toolkit-symbols.ttf` beside it.
 */
fun runEditor(
    program: EditorProgram,
    args: Array<String>,
    modules: List<EditorExtension>,
    /** Where it keeps the person's choices: its own directory in its product's ([Product.home]), which they can see. */
    home: FilePath = Product.home().resolve(program.id),
): Nothing {
    val run = NativeRun.of(args) ?: exitProcess(2)
    val application = NSApplication.sharedApplication
    application.setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
    val delegate = LastWindowEnds()
    application.delegate = delegate
    val beside = NSBundle.mainBundle.executablePath?.let(FilePath::of)?.parent
    val preferences = Preferences(home.resolve("preferences"))
    beside?.resolve("fonts/toolkit-symbols.ttf")?.let { font ->
        runCatching { runBlocking { systemHost.files.read(font) } }.getOrNull()?.let { useSymbolFont(it) }
    }
    val extensions = HostExtensions.of(modules)
    val log = Log()
    Window(hostTitle(program), SIZE) {
        val scope = rememberCoroutineScope()
        val state = remember {
            val settings = HostSettings(preferences, Command.STANDARD, program.keyScopes, program.mainView)
            HostDocuments(program.name, extensions, log, MacDialogs, scope, preferences, settings, onQuit = { application.terminate(null) })
                .also { state -> run.files.forEach(state::open) }
        }
        var searching by remember { mutableStateOf(false) }
        val search = {
            state.lookForFiles()
            searching = true
        }
        if (run.timed) LaunchedEffect(Unit) {
            withFrameNanos {}
            println("${program.name}: first frame composed ${millisSinceStart()} ms after the process started")
        }
        run.quitAfter?.let { seconds ->
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay((seconds * 1000).toLong())
                application.terminate(null)
            }
        }
        CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat()) {
            EditorTheme {
                // AppKit keeps the window's own title bar, as the JVM host's does on macOS: the tab bar stands under it.
                HostScreen(
                    state, program, controls = null, onSearch = search, searching = searching,
                    // Its keys come through Compose alone, as a page's: each pressed that nothing in the window took.
                    onPreviewKey = { event ->
                        event.type == KeyEventType.KeyDown && chordOf(event)?.let { hostChord(state, it, interfaceHasKeys = false, onSearch = search) } == true
                    },
                    tearsOff = false,
                )
                InWindowLayers(state, program, searching, search) { searching = false }
            }
        }
    }
    application.activateIgnoringOtherApps(true)
    application.run()
    exitProcess(0)
}

/** What [runEditor] was asked to do: the files to open, when to end by itself, and whether to time its start. */
internal class NativeRun(val files: List<FilePath>, val quitAfter: Double?, val timed: Boolean) {
    companion object {
        /** [args] read, or null with what was wrong said on the error stream. */
        fun of(args: Array<String>, said: (String) -> Unit = { platform.posix.fprintf(platform.posix.stderr, "%s\n", it) }): NativeRun? {
            val files = ArrayList<FilePath>()
            var quitAfter: Double? = null
            var timed = false
            var i = 0
            while (i < args.size) {
                when (val argument = args[i]) {
                    "--timed" -> timed = true
                    "--quit-after" -> quitAfter = args.getOrNull(++i)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null.also { said("--quit-after needs seconds") }
                    else -> if (argument.startsWith("--")) return null.also { said("unknown option $argument") } else files += absolute(argument)
                }
                i++
            }
            return NativeRun(files, quitAfter, timed)
        }

        private fun absolute(argument: String): FilePath {
            val path = FilePath.of(argument)
            if (path.isAbsolute) return path
            val here = memScoped {
                val buffer = allocArray<kotlinx.cinterop.ByteVar>(platform.posix.PATH_MAX)
                platform.posix.getcwd(buffer, platform.posix.PATH_MAX.convert())?.toKString()
            } ?: return path
            return FilePath.of(here).resolve(path)
        }
    }
}

/** The program ends as its window closes. */
private class LastWindowEnds : NSObject(), NSApplicationDelegateProtocol {
    override fun applicationShouldTerminateAfterLastWindowClosed(sender: NSApplication): Boolean = true
}

/** How long ago the process started, by the system's own record of it, in milliseconds. */
private fun millisSinceStart(): Long = memScoped {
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

/** The size the window opens at, as the JVM host's the first time. */
private val SIZE = DpSize(1500.dp, 920.dp)
