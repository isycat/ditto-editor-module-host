package toolkit.web

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import toolkit.files.FilePath
import toolkit.shell.ChildProcess

/** Whether this program can draw a page with the system's web engine: on the desktop. A browser page starts no other process. */
expect val webViews: Boolean

/** Where a program's blocking reads and writes wait. */
internal expect val waiting: CoroutineDispatcher

/** toolkit-web as this program has it, and the directory it may keep what its engine must write in; null where the program carries none. */
internal class WebProgram(val file: FilePath, val data: FilePath)

internal expect fun webProgram(): WebProgram?

/** Why no page shows, as toolkit-web's web.h names it. */
internal object WebFailure {
    const val NO_ENGINE = 1
    const val NO_DISPLAY = 2
    const val ENDED = 3
}

/**
 * One toolkit-web, running: the page it shows, the newest of its pictures and what it says. It draws a picture only once
 * the one before was [taken], so a page animating is drawn as often as the interface shows it, and one no view shows not at all.
 */
internal class WebEngine private constructor(private val process: ChildProcess) {
    private val scope = CoroutineScope(SupervisorJob() + waiting)
    private val asked = Channel<ByteArray>(Channel.UNLIMITED)
    private val said = Channel<WebNews>(Channel.UNLIMITED)
    private val drawn = MutableStateFlow<Image?>(null)

    /** The page's newest picture; null before its first. */
    val picture: StateFlow<Image?> get() = drawn

    /** What it says, each once, to whichever view shows it. */
    val news: Flow<WebNews> = said.receiveAsFlow()

    /** Whether it ended, or is ending: it shows no page again. */
    @Volatile
    var ended = false
        private set

    /** The address and the text shown last. */
    private var address: String? = null
    private var text: String? = null

    init {
        scope.launch {
            for (message in asked) if (!process.write(message)) break
        }
        // What its engine prints says nothing to the person, but unread it would fill the pipe and stop the engine.
        val errors = scope.launch {
            val buffer = ByteArray(4096)
            while (process.readErrors(buffer) >= 0) continue
        }
        scope.launch {
            hear()
            process.end()
            process.waitFor()
            errors.join()
            asked.close()
            process.close()
        }
    }

    /** Another page than the one drawn was asked for, and does not stand yet: a picture still on its way is of the one before. */
    @Volatile
    private var awaiting = false

    /** The picture's pixels as they are now, which each message changes some rows of. */
    private var pixels = ByteArray(0)

    private fun hear() {
        val reader = WebReader(process::read)
        val head = ByteArray(5)
        var why: WebNews.Failed? = null
        while (reader.fill(head)) {
            val length = head.intAt(0) - 1
            if (length < 0) break
            val kind = head[4].toInt()
            if (kind == WebNews.PICTURE) {
                if (!picture(reader, length)) break
                continue
            }
            val body = ByteArray(length)
            if (!reader.fill(body)) break
            if (kind == WebNews.STANDS) awaiting = false
            val news = WebNews.of(kind, body) ?: continue
            if (news is WebNews.Failed) why = news else said.trySend(news)
        }
        val ending = ended
        ended = true
        if (!ending) said.trySend(why ?: WebNews.Failed(WebFailure.ENDED, ""))
    }

    /** Reads a picture's changed rows; false where the messages ended. */
    private fun picture(reader: WebReader, length: Int): Boolean {
        val head = ByteArray(16)
        if (length < head.size || !reader.fill(head)) return false
        val width = head.intAt(0)
        val height = head.intAt(4)
        val row = width * 4
        val from = head.intAt(8) * row
        val until = from + head.intAt(12) * row
        if (width <= 0 || height <= 0 || from < 0 || until - from != length - head.size) return false
        if (pixels.size != row * height) pixels = ByteArray(row * height)
        if (until > pixels.size || !reader.fill(pixels, from, until)) return false
        if (awaiting) {
            ask(WebMessage.taken())
            return true
        }
        // The picture's own copy: the rows of the next are written over these.
        drawn.value = Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), pixels, row)
        return true
    }

    fun ask(message: ByteArray) {
        asked.trySend(message)
    }

    /** Shows [text] as the page at [address], keeping where it is scrolled to where it is the page shown already. */
    fun show(address: String, text: String) {
        if (address == this.address && text == this.text) return
        if (address != this.address) {
            awaiting = true
            drawn.value = null
        }
        this.address = address
        this.text = text
        ask(WebMessage.show(address, text))
    }

    fun end() {
        ended = true
        asked.close()
        process.end()
    }

    companion object {
        /** Starts toolkit-web; null where the program carries none, or the system starts none. */
        fun start(): WebEngine? {
            val program = webProgram() ?: return null
            return ChildProcess.start(listOf(program.file.text, program.data.text))?.let(::WebEngine)
        }
    }
}

/**
 * The engine the last view gone let go of, for the next view: going from a page's preview to its source and back shows the
 * page as it was at once, scrolled where it was, and another page needs no engine started. One is kept, for [KEPT_MILLIS]. On the interface's thread.
 */
internal object WebEngines {
    private var kept: WebEngine? = null
    private var ending: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + waiting)

    /** An engine for a view: the one kept, showing its last page still, else a new one; null where none starts. */
    fun take(): WebEngine? {
        val engine = kept?.takeIf { !it.ended }
        forget()
        return engine ?: WebEngine.start()
    }

    /** [engine]'s view is gone. */
    fun give(engine: WebEngine) {
        val before = kept
        forget()
        before?.end()
        if (engine.ended) return
        kept = engine
        ending = scope.launch {
            delay(KEPT_MILLIS)
            engine.end()
        }
    }

    private fun forget() {
        ending?.cancel()
        ending = null
        kept = null
    }

    private const val KEPT_MILLIS = 60_000L
}
