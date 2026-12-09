@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.FocusListener
import java.text.BreakIterator
import java.util.Locale
import javax.accessibility.Accessible
import javax.accessibility.AccessibleAction
import javax.accessibility.AccessibleComponent
import javax.accessibility.AccessibleContext
import javax.accessibility.AccessibleEditableText
import javax.accessibility.AccessibleRole
import javax.accessibility.AccessibleState
import javax.accessibility.AccessibleStateSet
import javax.accessibility.AccessibleText
import javax.accessibility.AccessibleValue
import javax.swing.text.AttributeSet
import javax.swing.text.SimpleAttributeSet

/**
 * A window's interface as screen readers and other assistive technology read and drive it, through Java's
 * accessibility (the Java Access Bridge on Windows): the window's one canvas answers with [root], whose children are
 * the scene's semantics, node by node (the main content and each popup, menu or dialog layer above it). What each node
 * is (its role), says (its name, its text, its value) and is (enabled, focused, checked, selected) comes from its
 * semantics as the interface sets them; its actions (a click, a focus, an edit) run the interface's own.
 *
 * Where the keyboard's focus moves within the interface, the root says so as its active descendant changes, as
 * Swing's lists and trees say which of their rows has it. All of it runs on AWT's event thread, where the scene lives
 * and where the access bridge calls.
 */
internal class SceneAccessibility(
    private val canvas: java.awt.Canvas,
    /** The scene's pixels per logical pixel of the canvas. */
    private val scale: () -> Float,
) : PlatformContext.SemanticsOwnerListener {
    /** The scene's semantics owners, the main content's first and each layer above it after. */
    private val owners = ArrayList<SemanticsOwner>()

    /** The scene's semantics owners as they stand, the main content's first. On AWT's event thread. */
    val semanticsOwners: List<SemanticsOwner> get() = owners.toList()

    /** The accessibles made for nodes so far, kept so a screen reader finds the same one for a node each time it asks. */
    private val made = HashMap<SemanticsOwner, HashMap<Int, NodeAccessible>>()

    /** Whether anything has asked for the interface's accessibility: until then, nothing is kept up to date. */
    private var asked = false

    /** The node the keyboard's focus is on, as last said; null for none. */
    private var focused: NodeAccessible? = null

    /** The canvas's accessible context: the window's interface, standing for none of its own. */
    val root: AccessibleContext by lazy {
        asked = true
        RootContext()
    }

    override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) {
        owners += semanticsOwner
        if (asked) root.firePropertyChange(AccessibleContext.ACCESSIBLE_CHILD_PROPERTY, null, accessibleOf(semanticsOwner, semanticsOwner.rootSemanticsNode))
    }

    override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) {
        owners -= semanticsOwner
        val gone = made.remove(semanticsOwner)
        if (focused?.owner === semanticsOwner) focused = null
        if (asked) root.firePropertyChange(AccessibleContext.ACCESSIBLE_CHILD_PROPERTY, gone?.get(semanticsOwner.rootSemanticsNode.id), null)
    }

    override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {
        if (!asked) return
        // What each node already handed out says now, where it changed.
        made[semanticsOwner]?.values?.toList()?.forEach { it.update() }
        // Where the focus went: the newest layer's focused node, as popups take the keyboard from what they open over.
        val now = owners.asReversed().firstNotNullOfOrNull { owner -> focusedNode(owner.rootSemanticsNode)?.let { accessibleOf(owner, it) } }
        if (now !== focused) {
            val before = focused
            focused = now
            root.firePropertyChange(AccessibleContext.ACCESSIBLE_ACTIVE_DESCENDANT_PROPERTY, before, now)
        }
    }

    override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {
        // Bounds are read as they are asked for.
    }

    private fun focusedNode(node: SemanticsNode): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.Focused) == true) return node
        for (child in node.children) focusedNode(child)?.let { return it }
        return null
    }

    private fun accessibleOf(owner: SemanticsOwner, node: SemanticsNode): NodeAccessible =
        made.getOrPut(owner) { HashMap() }.getOrPut(node.id) { NodeAccessible(owner, node.id) }

    /** The node of [id] in [owner]'s merged tree as it is now; null once it is gone. */
    private fun nodeOf(owner: SemanticsOwner, id: Int): SemanticsNode? {
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.id == id) return node
            for (child in node.children) find(child)?.let { return it }
            return null
        }
        return find(owner.rootSemanticsNode)
    }

    /** A rectangle of the scene's, in its pixels, in the canvas's logical pixels on the screen. */
    private fun onScreen(bounds: Rect): Rectangle {
        val origin = if (canvas.isShowing) canvas.locationOnScreen else Point(0, 0)
        val s = scale()
        return Rectangle(origin.x + (bounds.left / s).toInt(), origin.y + (bounds.top / s).toInt(), (bounds.width / s).toInt(), (bounds.height / s).toInt())
    }

    /** What the window's canvas answers with: its interface's layers as its children, standing for nothing itself. */
    private inner class RootContext : AccessibleContext(), AccessibleComponent {
        override fun getAccessibleRole(): AccessibleRole = AccessibleRole.UNKNOWN
        override fun getAccessibleStateSet() = AccessibleStateSet(arrayOf(AccessibleState.ENABLED, AccessibleState.VISIBLE, AccessibleState.SHOWING))
        override fun getAccessibleParent(): Accessible? = canvas.parent as? Accessible
        override fun getAccessibleIndexInParent(): Int = 0
        override fun getAccessibleChildrenCount(): Int = owners.size
        override fun getAccessibleChild(i: Int): Accessible? = owners.getOrNull(i)?.let { accessibleOf(it, it.rootSemanticsNode) }
        override fun getLocale(): Locale = Locale.getDefault()
        override fun getAccessibleComponent(): AccessibleComponent = this

        override fun getAccessibleAt(p: Point): Accessible? {
            val onScreen = Point(p.x + locationOnScreen.x, p.y + locationOnScreen.y)
            for (owner in owners.asReversed()) {
                val top = accessibleOf(owner, owner.rootSemanticsNode)
                top.deepestAt(onScreen)?.let { return it }
            }
            return null
        }

        override fun getLocationOnScreen(): Point = if (canvas.isShowing) canvas.locationOnScreen else Point(0, 0)
        override fun getLocation(): Point = Point(0, 0)
        override fun getBounds(): Rectangle = Rectangle(0, 0, canvas.width, canvas.height)
        override fun getSize(): Dimension = canvas.size
        override fun contains(p: Point): Boolean = bounds.contains(p)
        override fun isShowing(): Boolean = canvas.isShowing
        override fun isVisible(): Boolean = canvas.isVisible
        override fun isEnabled(): Boolean = true
        override fun isFocusTraversable(): Boolean = false
        override fun requestFocus() = Unit
        override fun setLocation(p: Point?) = Unit
        override fun setBounds(r: Rectangle?) = Unit
        override fun setSize(d: Dimension?) = Unit
        override fun setVisible(b: Boolean) = Unit
        override fun setEnabled(b: Boolean) = Unit
        override fun getBackground(): Color? = null
        override fun setBackground(c: Color?) = Unit
        override fun getForeground(): Color? = null
        override fun setForeground(c: Color?) = Unit
        override fun getCursor(): Cursor? = canvas.cursor
        override fun setCursor(cursor: Cursor?) = Unit
        override fun getFont(): Font? = null
        override fun setFont(f: Font?) = Unit
        override fun getFontMetrics(f: Font?): FontMetrics? = null
        override fun addFocusListener(l: FocusListener?) = canvas.addFocusListener(l)
        override fun removeFocusListener(l: FocusListener?) = canvas.removeFocusListener(l)
    }

    /** One node of the interface's semantics, its merged tree's, as an accessible. */
    inner class NodeAccessible(val owner: SemanticsOwner, private val id: Int) : Accessible {
        private val context = Context()

        override fun getAccessibleContext(): AccessibleContext = context

        private val node: SemanticsNode? get() = nodeOf(owner, id)

        /** What it said when last asked or said, to say what changed. */
        private var saidName: String? = null
        private var saidValue: Number? = null
        private var saidStates: Set<AccessibleState> = emptySet()
        private var saidText: String? = null

        /** Says what changed in it since it last said. */
        fun update() {
            val name = context.accessibleName
            if (name != saidName) context.firePropertyChange(AccessibleContext.ACCESSIBLE_NAME_PROPERTY, saidName, name).also { saidName = name }
            val states = context.accessibleStateSet.toArray().toSet()
            for (gone in saidStates - states) context.firePropertyChange(AccessibleContext.ACCESSIBLE_STATE_PROPERTY, gone, null)
            for (came in states - saidStates) context.firePropertyChange(AccessibleContext.ACCESSIBLE_STATE_PROPERTY, null, came)
            saidStates = states
            val value = context.currentAccessibleValue
            if (value != saidValue) context.firePropertyChange(AccessibleContext.ACCESSIBLE_VALUE_PROPERTY, saidValue, value).also { saidValue = value }
            val text = textOf(node)
            if (text != saidText) context.firePropertyChange(AccessibleContext.ACCESSIBLE_TEXT_PROPERTY, saidText, text).also { saidText = text }
        }

        /** The deepest accessible under [onScreen] at or below this one; null where this does not stand there. */
        fun deepestAt(onScreen: Point): Accessible? {
            val here = node ?: return null
            if (!onScreen(here.boundsInRoot).contains(onScreen)) return null
            for (child in here.children.asReversed()) accessibleOf(owner, child).deepestAt(onScreen)?.let { return it }
            return this
        }

        private fun textOf(node: SemanticsNode?): String? {
            val config = node?.config ?: return null
            config.getOrNull(SemanticsProperties.EditableText)?.let { return it.text }
            return config.getOrNull(SemanticsProperties.Text)?.joinToString(" ", transform = AnnotatedString::text)
        }

        inner class Context : AccessibleContext(), AccessibleComponent, AccessibleAction, AccessibleEditableText, AccessibleValue {
            private val config get() = node?.config

            override fun getAccessibleName(): String? {
                val config = config ?: return null
                config.getOrNull(SemanticsProperties.ContentDescription)?.takeIf { it.isNotEmpty() }?.let { return it.joinToString(" ") }
                if (config.getOrNull(SemanticsActions.SetText) != null) return null
                return textOf(node)
            }

            override fun getAccessibleDescription(): String? = config?.getOrNull(SemanticsProperties.StateDescription)

            override fun getAccessibleRole(): AccessibleRole {
                val config = config ?: return AccessibleRole.UNKNOWN
                when (config.getOrNull(SemanticsProperties.Role)) {
                    Role.Button -> return AccessibleRole.PUSH_BUTTON
                    Role.Checkbox, Role.Switch -> return AccessibleRole.CHECK_BOX
                    Role.RadioButton -> return AccessibleRole.RADIO_BUTTON
                    Role.Tab -> return AccessibleRole.PAGE_TAB
                    Role.DropdownList -> return AccessibleRole.COMBO_BOX
                    Role.Image -> return AccessibleRole.ICON
                    else -> Unit
                }
                return when {
                    config.getOrNull(SemanticsProperties.Password) != null -> AccessibleRole.PASSWORD_TEXT
                    config.getOrNull(SemanticsActions.SetText) != null -> AccessibleRole.TEXT
                    config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null ->
                        if (config.getOrNull(SemanticsActions.SetProgress) != null) AccessibleRole.SLIDER else AccessibleRole.PROGRESS_BAR
                    config.getOrNull(SemanticsActions.OnClick) != null -> AccessibleRole.PUSH_BUTTON
                    config.getOrNull(SemanticsActions.ScrollBy) != null -> AccessibleRole.SCROLL_PANE
                    config.getOrNull(SemanticsProperties.Text) != null -> AccessibleRole.LABEL
                    else -> AccessibleRole.PANEL
                }
            }

            override fun getAccessibleStateSet(): AccessibleStateSet = AccessibleStateSet().apply {
                val config = config ?: return@apply
                val enabled = config.getOrNull(SemanticsProperties.Disabled) == null
                if (enabled) add(AccessibleState.ENABLED)
                add(AccessibleState.VISIBLE)
                add(AccessibleState.SHOWING)
                config.getOrNull(SemanticsProperties.Focused)?.let { focused ->
                    add(AccessibleState.FOCUSABLE)
                    if (focused) add(AccessibleState.FOCUSED)
                }
                if (config.getOrNull(SemanticsProperties.Selected) == true) add(AccessibleState.SELECTED)
                when (config.getOrNull(SemanticsProperties.ToggleableState)) {
                    ToggleableState.On -> add(AccessibleState.CHECKED)
                    ToggleableState.Indeterminate -> add(AccessibleState.INDETERMINATE)
                    else -> Unit
                }
                if (config.getOrNull(SemanticsActions.SetText) != null && enabled) add(AccessibleState.EDITABLE)
                if (config.getOrNull(SemanticsActions.Expand) != null) add(AccessibleState.COLLAPSED)
                if (config.getOrNull(SemanticsActions.Collapse) != null) add(AccessibleState.EXPANDED)
            }

            override fun getAccessibleParent(): Accessible? {
                val parent = node?.parent ?: return canvas
                return accessibleOf(owner, parent)
            }

            override fun getAccessibleIndexInParent(): Int {
                val here = node ?: return -1
                val parent = here.parent ?: return owners.indexOf(owner)
                return parent.children.indexOfFirst { it.id == id }
            }

            override fun getAccessibleChildrenCount(): Int = node?.children?.size ?: 0
            override fun getAccessibleChild(i: Int): Accessible? = node?.children?.getOrNull(i)?.let { accessibleOf(owner, it) }
            override fun getLocale(): Locale = Locale.getDefault()
            override fun getAccessibleComponent(): AccessibleComponent = this
            override fun getAccessibleAction(): AccessibleAction? = if (actions().isEmpty()) null else this
            override fun getAccessibleText(): AccessibleText? = if (textOf(node) != null) this else null
            override fun getAccessibleEditableText(): AccessibleEditableText? = if (config?.getOrNull(SemanticsActions.SetText) != null) this else null
            override fun getAccessibleValue(): AccessibleValue? = if (config?.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null) this else null

            // Where it stands.
            private val screenBounds: Rectangle get() = node?.let { onScreen(it.boundsInRoot) } ?: Rectangle()
            override fun getLocationOnScreen(): Point = screenBounds.location
            override fun getLocation(): Point {
                val parent = (accessibleParent?.accessibleContext as? AccessibleComponent)?.locationOnScreen ?: return screenBounds.location
                return Point(screenBounds.x - parent.x, screenBounds.y - parent.y)
            }
            override fun getBounds(): Rectangle = Rectangle(location, size)
            override fun getSize(): Dimension = screenBounds.size
            override fun contains(p: Point): Boolean = Rectangle(size).contains(p)
            override fun getAccessibleAt(p: Point): Accessible? =
                deepestAt(Point(p.x + locationOnScreen.x, p.y + locationOnScreen.y))
            override fun isShowing(): Boolean = node != null && canvas.isShowing
            override fun isVisible(): Boolean = node != null
            override fun isEnabled(): Boolean = config?.getOrNull(SemanticsProperties.Disabled) == null
            override fun isFocusTraversable(): Boolean = config?.getOrNull(SemanticsProperties.Focused) != null
            override fun requestFocus() {
                config?.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
            }
            override fun setLocation(p: Point?) = Unit
            override fun setBounds(r: Rectangle?) = Unit
            override fun setSize(d: Dimension?) = Unit
            override fun setVisible(b: Boolean) = Unit
            override fun setEnabled(b: Boolean) = Unit
            override fun getBackground(): Color? = null
            override fun setBackground(c: Color?) = Unit
            override fun getForeground(): Color? = null
            override fun setForeground(c: Color?) = Unit
            override fun getCursor(): Cursor? = canvas.cursor
            override fun setCursor(cursor: Cursor?) = Unit
            override fun getFont(): Font? = null
            override fun setFont(f: Font?) = Unit
            override fun getFontMetrics(f: Font?): FontMetrics? = null
            // The interface's focus is told by the root's active descendant, not to a node's own listeners.
            override fun addFocusListener(l: FocusListener?) = Unit
            override fun removeFocusListener(l: FocusListener?) = Unit

            // What it does: the interface's own actions, by their names.
            private fun actions(): List<Pair<String, () -> Unit>> {
                val config = config ?: return emptyList()
                return buildList {
                    config.getOrNull(SemanticsActions.OnClick)?.let { add((it.label ?: AccessibleAction.CLICK) to { it.action?.invoke() }) }
                    config.getOrNull(SemanticsActions.OnLongClick)?.let { add((it.label ?: "long click") to { it.action?.invoke() }) }
                    config.getOrNull(SemanticsActions.Expand)?.let { add((it.label ?: "expand") to { it.action?.invoke() }) }
                    config.getOrNull(SemanticsActions.Collapse)?.let { add((it.label ?: "collapse") to { it.action?.invoke() }) }
                    config.getOrNull(SemanticsActions.Dismiss)?.let { add((it.label ?: "dismiss") to { it.action?.invoke() }) }
                }
            }

            override fun getAccessibleActionCount(): Int = actions().size
            override fun getAccessibleActionDescription(i: Int): String? = actions().getOrNull(i)?.first
            override fun doAccessibleAction(i: Int): Boolean {
                val action = actions().getOrNull(i) ?: return false
                action.second()
                return true
            }

            // Its text, read through.
            private val text: String get() = textOf(node).orEmpty()

            override fun getIndexAtPoint(p: Point?): Int = -1
            override fun getCharacterBounds(i: Int): Rectangle? = null
            override fun getCharCount(): Int = text.length
            override fun getCaretPosition(): Int = config?.getOrNull(SemanticsProperties.TextSelectionRange)?.end ?: text.length

            override fun getAtIndex(part: Int, index: Int): String? = piece(part, index, 0)
            override fun getAfterIndex(part: Int, index: Int): String? = piece(part, index, 1)
            override fun getBeforeIndex(part: Int, index: Int): String? = piece(part, index, -1)

            /** The character, word or sentence at [index] in its text, or the one after or before it. */
            private fun piece(part: Int, index: Int, step: Int): String? {
                val all = text
                if (index !in 0..all.length) return null
                val breaks = when (part) {
                    AccessibleText.CHARACTER -> BreakIterator.getCharacterInstance()
                    AccessibleText.WORD -> BreakIterator.getWordInstance()
                    AccessibleText.SENTENCE -> BreakIterator.getSentenceInstance()
                    else -> return null
                }
                breaks.setText(all)
                var start = if (index == all.length) breaks.last() else breaks.preceding(index + 1)
                if (start == BreakIterator.DONE) start = 0
                when (step) {
                    1 -> start = breaks.following(index).takeIf { it != BreakIterator.DONE } ?: return null
                    -1 -> start = breaks.preceding(start).takeIf { it != BreakIterator.DONE } ?: return null
                }
                val end = breaks.following(start).takeIf { it != BreakIterator.DONE } ?: all.length
                return all.substring(start, end)
            }

            override fun getCharacterAttribute(i: Int): AttributeSet = SimpleAttributeSet()
            override fun getSelectionStart(): Int = config?.getOrNull(SemanticsProperties.TextSelectionRange)?.min ?: caretPosition
            override fun getSelectionEnd(): Int = config?.getOrNull(SemanticsProperties.TextSelectionRange)?.max ?: caretPosition
            override fun getSelectedText(): String? = text.substring(selectionStart.coerceIn(0, text.length), selectionEnd.coerceIn(0, text.length))

            // Edited through the field's own action.
            private fun setAll(value: String) {
                config?.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(value))
            }
            override fun setTextContents(s: String) = setAll(s)
            override fun insertTextAtIndex(index: Int, s: String) = setAll(text.substring(0, index) + s + text.substring(index))
            override fun getTextRange(startIndex: Int, endIndex: Int): String = text.substring(startIndex, endIndex)
            override fun delete(startIndex: Int, endIndex: Int) = setAll(text.removeRange(startIndex, endIndex))
            override fun cut(startIndex: Int, endIndex: Int) {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(getTextRange(startIndex, endIndex)), null)
                delete(startIndex, endIndex)
            }
            override fun paste(startIndex: Int) {
                val pasted = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as String }.getOrNull() ?: return
                insertTextAtIndex(startIndex, pasted)
            }
            override fun replaceText(startIndex: Int, endIndex: Int, s: String) = setAll(text.substring(0, startIndex) + s + text.substring(endIndex))
            override fun selectText(startIndex: Int, endIndex: Int) {
                config?.getOrNull(SemanticsActions.SetSelection)?.action?.invoke(startIndex, endIndex, false)
            }
            override fun setAttributes(startIndex: Int, endIndex: Int, attributes: AttributeSet?) = Unit

            // Its value, for a slider or a progress bar.
            private val range get() = config?.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
            override fun getCurrentAccessibleValue(): Number? = range?.current
            override fun setCurrentAccessibleValue(n: Number?): Boolean {
                val set = config?.getOrNull(SemanticsActions.SetProgress)?.action ?: return false
                return set(n?.toFloat() ?: return false)
            }
            override fun getMinimumAccessibleValue(): Number? = range?.range?.start
            override fun getMaximumAccessibleValue(): Number? = range?.range?.endInclusive
        }
    }
}
