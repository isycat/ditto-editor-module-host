package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * The window's wheel, turned by a program rather than a hand: [turn] scrolls what is under [at] (in the window's pixels)
 * by [notches] of the wheel (positive: down, right; fractions of one), as the person's wheel would there, at once and
 * unanimated. Each window's host gives its own ([LocalWindowWheel]); autoscroll ([AutoScrolling]) turns it.
 */
fun interface WindowWheel {
    fun turn(at: Offset, notches: Offset)
}

/** The wheel of the window the interface draws in, where its host can turn it; null where none can (a browser page). */
val LocalWindowWheel = staticCompositionLocalOf<WindowWheel?> { null }

/** Autoscroll in the window it is in ([AutoScrolling]), which what takes the middle button itself starts on a click of it. */
val LocalAutoScroll = staticCompositionLocalOf<AutoScroll?> { null }

/**
 * Autoscroll, as the middle button gives it in Windows' browsers and editors, the same on every system: a press of it
 * that nothing under it takes puts a mark there (the origin), and while the pointer is away from the origin, what is
 * under the origin scrolls towards the pointer, faster the further it is ([notches]). Let go of the button after
 * moving away, and it stops; let go where it was pressed (a click), and it goes on until the next press of any button,
 * Escape, a turn of the wheel, or the window losing focus.
 *
 * In the window's pixels, as [WindowWheel] takes them; [density] the window's pixels to a dp, which the speeds are in.
 */
class AutoScroll(private val density: Float) {
    /** Where it started, which what scrolls is under; null while it is off. */
    var origin: Offset? by mutableStateOf(null)
        private set

    /** Where the pointer is. */
    var pointer: Offset by mutableStateOf(Offset.Zero)
        private set

    val active: Boolean get() = origin != null

    /** Whether the middle button is still held from the press that started it. */
    private var held = false

    /** Whether the pointer has left the still circle round the origin since it started. */
    private var left = false

    /** Starts at [at], the middle button pressed there and held where [held], else from a click of it. */
    fun start(at: Offset, held: Boolean = false) {
        origin = at
        pointer = at
        this.held = held
        left = false
    }

    fun move(to: Offset) {
        pointer = to
        val from = origin ?: return
        if ((to - from).getDistance() > STILL_DP * density) left = true
    }

    /** The middle button let go: it stops where the pointer left the origin while it was held, else goes on. */
    fun release() {
        if (held && left) stop()
        held = false
    }

    fun stop() {
        origin = null
        held = false
    }

    /** The wheel's notches to turn for [seconds] at the pointer's distance from the origin, on each axis on its own. */
    fun notches(seconds: Float): Offset {
        val from = origin ?: return Offset.Zero
        val away = pointer - from
        return Offset(rate(away.x), rate(away.y)) * seconds
    }

    /** Notches a second at [distance] pixels: none within [STILL_DP], then growing faster than the distance does. */
    private fun rate(distance: Float): Float {
        val beyond = abs(distance) / density - STILL_DP
        if (beyond <= 0f) return 0f
        return sign(distance) * (beyond / SPEED_DP).pow(1.5f) * NOTCHES_A_SECOND
    }

    companion object {
        /** The radius round the origin in which nothing scrolls, the mark's own: a hand never holds a mouse still. */
        const val STILL_DP = 12f

        /** The distance past [STILL_DP] at which it scrolls [NOTCHES_A_SECOND]. */
        const val SPEED_DP = 40f

        /** Notches a second at [SPEED_DP] past the still circle: about a screen of code a second. */
        const val NOTCHES_A_SECOND = 8f
    }
}

/**
 * [content] with autoscroll ([AutoScroll]) over it, through the window's wheel ([LocalWindowWheel]): every view in
 * it that scrolls with the wheel autoscrolls, in every program on the host. Where the window has no wheel to turn,
 * [content] alone. Each window's host puts it round all the window draws.
 */
@Composable
fun AutoScrolling(content: @Composable () -> Unit) {
    val wheel = LocalWindowWheel.current
    val density = LocalDensity.current.density
    val scroll = remember(density) { AutoScroll(density) }
    val turned by rememberUpdatedState(wheel)
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (!focused) scroll.stop() }
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.active }.collect { active ->
            if (!active) return@collect
            var last = withFrameNanos { it }
            while (scroll.active) {
                val now = withFrameNanos { it }
                val notches = scroll.notches((now - last) / 1e9f)
                last = now
                val origin = scroll.origin ?: break
                // Each axis a turn of its own, as a wheel turns one way at a time: a list that scrolls one way takes its own.
                if (notches.y != 0f) turned?.turn(origin, Offset(0f, notches.y))
                if (notches.x != 0f) turned?.turn(origin, Offset(notches.x, 0f))
            }
        }
    }
    val colors = Theme.colors
    Box(
        Modifier.onPlaced { placed = it }
            .let { if (wheel == null) it else it.autoScrollInput(scroll) { local -> placed?.takeIf { p -> p.isAttached }?.localToWindow(local) ?: local } }
            .then(if (scroll.active) Modifier.pointerHoverIcon(widgetPlatform.scrollPointer, overrideDescendants = true) else Modifier)
            .drawWithContent {
                drawContent()
                scroll.origin?.let { origin ->
                    val at = placed?.takeIf { it.isAttached }?.windowToLocal(origin) ?: origin
                    drawOrigin(at, colors.panelRaised, colors.text, colors.borderStrong)
                }
            },
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalAutoScroll provides scroll.takeIf { wheel != null }, content = content)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
/** The pointer's part: a middle press nothing took starts it; while it is on, it takes every press, move and release. */
private fun Modifier.autoScrollInput(scroll: AutoScroll, toWindow: (Offset) -> Offset): Modifier = onPreviewKeyEvent { event ->
    (scroll.active && event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) scroll.stop() }
}.pointerInput(scroll) {
    awaitPointerEventScope {
        // Set when a press stopped it: the presses' releases are its too, until every button is up.
        var swallowing = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: continue
            if (swallowing) {
                if (event.type == PointerEventType.Release || event.type == PointerEventType.Press) event.changes.forEach { it.consume() }
                if (!event.buttons.isPrimaryPressed && !event.buttons.isSecondaryPressed && !event.buttons.isTertiaryPressed) swallowing = false
                continue
            }
            if (scroll.active) {
                when (event.type) {
                    PointerEventType.Move -> scroll.move(toWindow(change.position))
                    PointerEventType.Press -> {
                        scroll.stop()
                        swallowing = true
                    }
                    PointerEventType.Release -> if (event.button == PointerButton.Tertiary) scroll.release()
                    // A turn of the wheel stops it and scrolls as it always does.
                    PointerEventType.Scroll -> {
                        scroll.stop()
                        continue
                    }
                    else -> continue
                }
                event.changes.forEach { it.consume() }
                continue
            }
            if (event.type != PointerEventType.Press || event.button != PointerButton.Tertiary) continue
            if (event.buttons.isPrimaryPressed || event.buttons.isSecondaryPressed) continue
            // What is under the pointer has its say first: a tab closing, a graph panning, the code view's columns.
            val after = awaitPointerEvent(PointerEventPass.Final)
            if (after.type == PointerEventType.Press && after.changes.none { it.isConsumed }) {
                scroll.start(toWindow(change.position), held = true)
                after.changes.forEach { it.consume() }
            }
        }
    }
}

/** The origin's mark, as Windows draws it: a disc [radius] round with an arrow each way it scrolls and a dot where it started. */
private fun DrawScope.drawOrigin(at: Offset, fill: Color, ink: Color, edge: Color) {
    val radius = AutoScroll.STILL_DP * density
    drawCircle(fill, radius, at)
    drawCircle(edge, radius, at, style = Stroke(width = density))
    drawCircle(ink, 1.5f * density, at)
    val tip = radius - 3f * density
    val base = radius - 7f * density
    val half = 3.5f * density
    for ((x, y) in listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f)) {
        val path = Path().apply {
            moveTo(at.x + x * tip, at.y + y * tip)
            lineTo(at.x + x * base - y * half, at.y + y * base - x * half)
            lineTo(at.x + x * base + y * half, at.y + y * base + x * half)
            close()
        }
        drawPath(path, ink)
    }
}
