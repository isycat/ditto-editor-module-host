// Compose gives a window's scene, and what its popups are made by, to itself alone. Were they gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE")
@file:OptIn(InternalComposeUiApi::class, ComposeCompilerApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeCompilerApi
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.scene.ComposeSceneLayer
import androidx.compose.ui.scene.LocalComposeScene
import androidx.compose.ui.scene.LocalComposeSceneContext
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/** A text one of the program's windows shows ([OwnWindow.texts]). */
class ShownText internal constructor(
    val text: String,
    /** What of it is seen, in the pixels of the window's content, from its corner. */
    val bounds: Rect,
)

/** One of the program's windows, as its own checks see and drive it. [of] is null for the main one, [parent] its system's window. */
internal class StagedWindow(val of: OpenWindow?, private val parent: () -> Long, val use: WindowUse) {
    var scene: ComposeScene? = null

    /** The root of its content, then of each popup open over it. */
    private val roots = ArrayList<LayoutNode>()

    /** As the JVM's SceneWindow tells them. */
    val semanticsOwners: List<SemanticsOwner> get() = roots.mapNotNull { it.owner?.semanticsOwner }

    /** The texts seen, in the order of the interface, what is over the rest last. */
    fun texts(): List<ShownText> {
        val size = scene?.size ?: return emptyList()
        val window = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())
        return semanticsOwners.flatMap { owner ->
            owner.getAllSemanticsNodes(mergingEnabled = false).flatMap { node ->
                // A list keeps rows scrolled out of sight for the next ones, with the place they last had.
                if (!node.layoutInfo.isPlaced) return@flatMap emptyList()
                val bounds = node.boundsInRoot
                if (bounds.isEmpty || !bounds.overlaps(window)) return@flatMap emptyList()
                val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty() + listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText))
                texts.filter { it.isNotEmpty() }.map { ShownText(it.text, bounds.intersect(window)) }
            }
        }
    }

    /** Where [at] in its content is on the screen; null where the system does not say. */
    fun toScreen(at: Offset): Offset? {
        val (corner, pixels) = onScreen() ?: return null
        return corner + at / pixels
    }

    fun fromScreen(at: Offset): Offset? {
        val (corner, pixels) = onScreen() ?: return null
        return (at - corner) * pixels
    }

    private fun onScreen(): Pair<Offset, Float>? {
        val window = parent().takeIf { it != 0L } ?: return null
        val content = systemPointer.contentOnScreen(window) ?: return null
        return Offset(content.left.toFloat(), content.top.toFloat()) to systemPointer.pixels(window).toFloat()
    }

    fun holds(at: Offset): Boolean = scene?.size?.let { at.x >= 0 && at.y >= 0 && at.x < it.width && at.y < it.height } == true

    /** Has the content of its composition known by its root: called in the window's own and in each popup's. */
    @Composable
    fun Rooted() {
        val root = (currentComposer.applier as? AbstractApplier<*>)?.root as? LayoutNode ?: return
        DisposableEffect(root) {
            roots += root
            onDispose { roots -= root }
        }
    }

    /** [context], with each popup it opens known here too: Compose tells of those only to who made the scene, on macOS its own window. */
    class Popups(private val context: ComposeSceneContext, private val window: StagedWindow) : ComposeSceneContext by context {
        override fun createLayer(density: Density, layoutDirection: LayoutDirection, focusable: Boolean, consumePointerInputOutside: Boolean): ComposeSceneLayer {
            val layer = context.createLayer(density, layoutDirection, focusable, consumePointerInputOutside)
            return object : ComposeSceneLayer by layer {
                override fun setContent(parentCompositionContext: CompositionContext, content: @Composable () -> Unit) = layer.setContent(parentCompositionContext) {
                    window.Rooted()
                    content()
                }
            }
        }
    }
}

/** [content] of a window that [parent] gives, known to the program's own checks; while they drive it, it has the keyboard where [use] says so. */
@Composable
internal fun Staged(parent: () -> Long, use: WindowUse, content: @Composable () -> Unit) {
    val of = LocalOpenWindow.current
    val scene = LocalComposeScene.current
    val context = LocalComposeSceneContext.current
    val system = LocalWindowInfo.current
    val window = remember(of, use) { StagedWindow(of, parent, use) }
    window.scene = scene
    DisposableEffect(window) {
        StagedHand.opened(window)
        onDispose {
            StagedHand.closed(window)
            window.scene = null
        }
    }
    window.Rooted()
    val popups = remember(window, context) { context?.let { StagedWindow.Popups(it, window) } }
    val info = remember(system, use) {
        object : WindowInfo by system {
            override val isWindowFocused: Boolean get() = if (StagedHand.on) use.inUse else system.isWindowFocused
        }
    }
    CompositionLocalProvider(LocalComposeSceneContext provides popups, LocalWindowInfo provides info, content = content)
}

/** The hand of [StagedInput]: its pointer, what it holds down, and the window it turned to. On the main thread, outside a frame. */
internal object StagedHand {
    /** Whether the program is driven by it. */
    var on: Boolean by mutableStateOf(false)
        private set

    private val windows = ArrayList<StagedWindow>()

    /** Where the pointer is on the screen; null before it went anywhere. */
    private var at: Offset? = null

    /** The window under the pointer, and where in it that was last told so. */
    private var over: StagedWindow? = null
    private var told = Offset.Zero

    /** The window its buttons are held on. */
    private var pressed: StagedWindow? = null
    private val buttons = HashSet<PointerButton>()
    private val keys = HashSet<Key>()

    private var hold: SystemHold? = null

    /** The window of [of], the main one where null: the last to open, as one of a run before may linger (macOS's tests). */
    fun window(of: OpenWindow?): StagedWindow? {
        // Closed, its content leaves the composition only with the next frame where its system keeps the window for another (macOS).
        if (of != null && of.window == null) return null
        return windows.lastOrNull { it.of === of }
    }

    fun opened(window: StagedWindow) {
        windows += window
        // As its system gives it the keyboard.
        if (on) turnTo(window)
    }

    fun closed(window: StagedWindow) {
        windows -= window
        if (over === window) over = null
        if (pressed === window) {
            pressed = null
            buttons.clear()
        }
        if (on && window.use.inUse) {
            window.use.become(false)
            windows.maxByOrNull { it.use.inFront() }?.let(::turnTo)
        }
    }

    fun stage() {
        if (on) return
        NativeWindowPointer.letGo()
        on = true
        (windows.lastOrNull { it.use.inUse } ?: window(null))?.let(::turnTo)
    }

    /** The program's window opens: what a run before staged is over. */
    fun begin() {
        on = false
        at = null
        over = null
        pressed = null
        hold = null
        buttons.clear()
        keys.clear()
    }

    /** The program brought [of]'s window to the front, the main one where null. */
    fun raised(of: OpenWindow?) {
        if (on) window(of)?.let(::turnTo)
    }

    private fun turnTo(window: StagedWindow) {
        for (other in windows) if (other !== window && other.use.inUse) other.use.become(false)
        if (!window.use.inUse) window.use.become(true)
    }

    fun move(window: StagedWindow, to: Offset) {
        val target = pressed ?: window
        val screen = window.toScreen(to)
        val from = at
        at = screen
        // Held, it rests where it is: the view hears how far the hand went.
        hold?.let { hold ->
            if (from != null && screen != null) hold.moved((screen.x - from.x).toDouble(), (screen.y - from.y).toDouble())
            return
        }
        val place = if (target === window) to else screen?.let(target::fromScreen) ?: return
        if (over !== target) leave()
        if (buttons.isEmpty() && !target.holds(place)) return leave()
        over = target
        told = place
        target.send(PointerEventType.Move, place)
    }

    /** The pointer is over no window. */
    private fun leave() {
        val window = over ?: return
        over = null
        window.send(PointerEventType.Exit, told)
    }

    fun press(window: StagedWindow, at: Offset, button: PointerButton) {
        move(window, at)
        val target = over ?: return
        if (!buttons.add(button)) return
        pressed = target
        turnTo(target)
        target.send(PointerEventType.Press, told, button)
    }

    fun release(window: StagedWindow, at: Offset, button: PointerButton) {
        move(window, at)
        val target = pressed ?: return
        if (!buttons.remove(button)) return
        target.send(PointerEventType.Release, told, button)
        if (buttons.isNotEmpty()) return
        pressed = null
        if (!target.holds(told)) leave()
    }

    fun wheel(window: StagedWindow, at: Offset, steps: Offset) {
        move(window, at)
        val target = over ?: return
        val turn = wheelTurn(steps)
        target.scene?.sendPointerEvent(PointerEventType.Scroll, told, scrollDelta = turn.delta, buttons = held(), keyboardModifiers = modifiers(), nativeEvent = turn.event)
    }

    fun key(window: StagedWindow, key: Key, down: Boolean, codePoint: Int) {
        turnTo(window)
        if (key != Key.Unknown) if (down) keys += key else keys -= key
        window.scene?.sendKeyEvent(
            KeyEvent(
                key, if (down) KeyEventType.KeyDown else KeyEventType.KeyUp, codePoint,
                isCtrlPressed = ctrl, isMetaPressed = meta, isAltPressed = alt, isShiftPressed = shift,
                // Compose takes an event without one for a test's, and gives it the modifiers it last saw itself.
                nativeEvent = this,
            ),
        )
    }

    private val ctrl get() = Key.CtrlLeft in keys || Key.CtrlRight in keys
    private val meta get() = Key.MetaLeft in keys || Key.MetaRight in keys
    private val alt get() = Key.AltLeft in keys || Key.AltRight in keys
    private val shift get() = Key.ShiftLeft in keys || Key.ShiftRight in keys

    private fun modifiers() = PointerKeyboardModifiers(isCtrlPressed = ctrl, isMetaPressed = meta, isAltPressed = alt, isShiftPressed = shift)

    private fun held() = PointerButtons(
        isPrimaryPressed = PointerButton.Primary in buttons,
        isSecondaryPressed = PointerButton.Secondary in buttons,
        isTertiaryPressed = PointerButton.Tertiary in buttons,
        isBackPressed = PointerButton.Back in buttons,
        isForwardPressed = PointerButton.Forward in buttons,
    )

    private fun StagedWindow.send(type: PointerEventType, at: Offset, button: PointerButton? = null) {
        scene?.sendPointerEvent(type, at, buttons = held(), keyboardModifiers = modifiers(), button = button)
    }

    /** The hand's pointer, as a system's: nothing of it calls the system but to ask where a window stands. */
    object Pointer : SystemPointer {
        override fun contentOnScreen(window: Long): IntRect? = systemPointer.contentOnScreen(window)
        override fun pointer(): IntOffset? = at?.let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
        override fun pixels(window: Long): Double = systemPointer.pixels(window)

        override fun hold(window: Long, at: Offset?, hold: SystemHold): () -> Unit {
            this@StagedHand.hold?.lost()
            this@StagedHand.hold = hold
            val home = this@StagedHand.at
            return {
                this@StagedHand.hold = null
                this@StagedHand.at = home
            }
        }
    }
}

/** A turn of the wheel as this system's windows tell their scene of one. */
internal class WheelTurn(val delta: Offset, val event: Any?)

/** The wheel turned by [steps], positive down and right. */
internal expect fun wheelTurn(steps: Offset): WheelTurn
