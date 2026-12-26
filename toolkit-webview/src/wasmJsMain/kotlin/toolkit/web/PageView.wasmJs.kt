// The canvas a composition is drawn on is known to Compose alone. Were it gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package toolkit.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.LocalComposeWindow
import kotlinx.coroutines.flow.conflate
import toolkit.files.BrowserFileStore
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.LocalPageFiles

actual val webViews: Boolean get() = true

/** The page in a frame of the browser's, under the canvas the interface is drawn on ([PageFrames]). */
@Composable
internal actual fun PageView(file: FilePath, text: String, modifier: Modifier, onLink: (String) -> Unit) {
    // Null where the interface is drawn on no page, as in a test of its own.
    val canvas = LocalComposeWindow.current?.htmlCanvas ?: return Box(modifier) {}
    val link by rememberUpdatedState(onLink)
    val frames = remember(canvas) { PageFrames(canvas) { link(it) } }
    DisposableEffect(frames) {
        frames.open()
        onDispose { frames.close() }
    }
    LaunchedEffect(frames, file, text) { frames.again() }
    Box(modifier) {
        if (frames.leaves) Unshown("The page left for another address".loc, "", Modifier.align(Alignment.Center)) { frames.again() }
        else Page(frames, file, text)
    }
}

@Composable
private fun Page(frames: PageFrames, file: FilePath, text: String) {
    val density = LocalDensity.current.density
    val given = LocalPageFiles.current
    val kept = remember(given) { PageText.Kept() }
    val newest by rememberUpdatedState(file to text)
    // The texts that come while one is on its way to stand are not shown, but for the last.
    LaunchedEffect(frames, given, frames.left) {
        snapshotFlow { newest }.conflate().collect { (file, text) ->
            val beside = file.parent ?: file
            val directory = given?.directory?.invoke()?.takeIf(file::startsWith) ?: beside
            frames.show(addressOf(file)) { script -> PageText(given?.files ?: BrowserFileStore, file, directory, kept).of(text, script) }
        }
    }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { at ->
                val root = at.findRootCoordinates()
                frames.place(root.localBoundingBoxOf(at, clipBounds = false), root.localBoundingBoxOf(at), density)
            }
            .pointerInput(frames) { awaitPointerEventScope { while (true) pass(awaitPointerEvent(), frames) } }
            // Where the page shows through the canvas.
            .drawBehind { if (frames.standing) drawRect(Color.Transparent, blendMode = BlendMode.Clear) },
    )
}

/** Has [frames] take the pointer that [event] tells is over the view, and does in the page what it can't have itself. */
private suspend fun AwaitPointerEventScope.pass(event: PointerEvent, frames: PageFrames) {
    val change = event.changes.firstOrNull() ?: return
    event.changes.forEach { it.consume() }
    if (event.type == PointerEventType.Exit) return
    if (event.type != PointerEventType.Press) {
        if (change.type == PointerType.Mouse && !change.pressed) frames.reached(change.position)
        return
    }
    // A finger, which the canvas keeps from its touching it to its leaving it.
    val from = change.position
    var dragged = false
    while (true) {
        val next = awaitPointerEvent()
        val now = next.changes.firstOrNull { it.id == change.id } ?: return
        val by = now.positionChange()
        next.changes.forEach { it.consume() }
        if (!now.pressed) break
        if (!dragged && (now.position - from).getDistance() < viewConfiguration.touchSlop) continue
        frames.pan(from, if (dragged) by else now.position - from)
        dragged = true
    }
    if (!dragged) frames.tap(from)
}
