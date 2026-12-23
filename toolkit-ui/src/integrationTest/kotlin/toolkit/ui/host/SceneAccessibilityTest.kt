package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import toolkit.ui.Button
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import toolkit.ui.MenuItem
import toolkit.ui.OffScreen
import toolkit.ui.PopupMenu
import toolkit.ui.Theme
import java.awt.EventQueue
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.accessibility.Accessible
import javax.accessibility.AccessibleContext
import javax.accessibility.AccessibleRole
import javax.accessibility.AccessibleState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The one-window host's interface as a screen reader reads and drives it through Java's accessibility, as the Java
 * Access Bridge does on Windows: a button by its name and role, pressed through its action; a text field's text, read
 * and set; a toggle's state; the focus moving to a field as the root's active descendant; a menu opening as a layer of
 * its own. Off every screen.
 */
class SceneAccessibilityTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(HUNG_SECONDS, TimeUnit.SECONDS)
    }

    private fun frame(window: SceneWindow) = onAwt { window.capture() }.get(HUNG_SECONDS, TimeUnit.SECONDS)

    /** Every accessible under [context], depth first. */
    private fun all(context: AccessibleContext): List<AccessibleContext> = buildList {
        for (i in 0 until context.accessibleChildrenCount) {
            val child = context.getAccessibleChild(i)?.accessibleContext ?: continue
            add(child)
            addAll(all(child))
        }
    }

    @Test
    fun aScreenReaderReadsAndDrivesTheInterface() {
        val pressed = AtomicInteger()
        var text by mutableStateOf("hello")
        var on by mutableStateOf(false)
        var menu by mutableStateOf(false)
        val window = onAwt {
            SceneWindow("accessibility test") {
                EditorTheme {
                    Column(Modifier.fillMaxSize().background(Theme.colors.window)) {
                        Button("Save", onClick = { pressed.incrementAndGet() })
                        BasicTextField(text, { text = it }, Modifier.size(200.dp, 30.dp))
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(30.dp).semantics { contentDescription = "Snap" }.toggleable(on) { on = it },
                        )
                        if (menu) PopupMenu(listOf(MenuItem("Open"), MenuItem("Close")), onDismiss = { menu = false })
                    }
                }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 500, 400)) }
        }
        try {
            frame(window)
            val root = onAwt { window.canvas.accessibleContext }
            val events = CopyOnWriteArrayList<String>()
            onAwt { root.addPropertyChangeListener { if (it.propertyName == AccessibleContext.ACCESSIBLE_ACTIVE_DESCENDANT_PROPERTY) events += ((it.newValue as? Accessible)?.accessibleContext?.accessibleRole?.toDisplayString() ?: "none") } }
            // The button, by its name and role, pressed as a screen reader presses it.
            val save = onAwt { all(root).firstOrNull { it.accessibleName == "Save" } }
            assertNotNull(save, "the button is there by its name: ${onAwt { all(root).map { "${it.accessibleRole}:${it.accessibleName}" } }}")
            assertEquals(AccessibleRole.PUSH_BUTTON, onAwt { save.accessibleRole })
            onAwt { save.accessibleAction.doAccessibleAction(0) }
            assertEquals(1, pressed.get(), "its action presses it")
            // The field's text, read, then set.
            val field = onAwt { all(root).first { it.accessibleRole == AccessibleRole.TEXT } }
            assertEquals("hello", onAwt { field.accessibleText.charCount.let { field.accessibleEditableText.getTextRange(0, it) } })
            assertEquals("hello", onAwt { field.accessibleText.getAtIndex(javax.accessibility.AccessibleText.WORD, 1) })
            onAwt { field.accessibleEditableText.setTextContents("bye") }
            frame(window)
            assertEquals("bye", text, "setting its text edits the field")
            // The toggle's state follows it.
            val snap = onAwt { all(root).first { it.accessibleName == "Snap" } }
            assertTrue(onAwt { AccessibleState.CHECKED !in snap.accessibleStateSet.toArray() })
            onAwt { snap.accessibleAction.doAccessibleAction(0) }
            frame(window)
            assertTrue(onAwt { AccessibleState.CHECKED in snap.accessibleStateSet.toArray() }, "checked once toggled")
            // The focus moving into the field, as a click puts it there: said as the root's active descendant.
            val at = onAwt { field.accessibleComponent.locationOnScreen to window.canvas.locationOnScreen }
            onAwt {
                val canvas = window.canvas
                val x = at.first.x - at.second.x + 5
                val y = at.first.y - at.second.y + 5
                fun mouse(id: Int, modifiers: Int, button: Int) = canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), modifiers, x, y, 1, false, button))
                mouse(MouseEvent.MOUSE_MOVED, 0, MouseEvent.NOBUTTON)
                mouse(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
                mouse(MouseEvent.MOUSE_RELEASED, 0, MouseEvent.BUTTON1)
            }
            frame(window)
            frame(window)
            assertEquals(AccessibleRole.TEXT.toDisplayString(), events.lastOrNull(), "the focus said to have gone to the field: $events")
            // A menu opens as a layer of its own beside the content.
            val before = onAwt { root.accessibleChildrenCount }
            onAwt { menu = true }
            frame(window)
            frame(window)
            assertEquals(before + 1, onAwt { root.accessibleChildrenCount }, "the menu is a layer of its own")
            assertTrue(onAwt { all(root).any { it.accessibleName == "Open" } }, "its entries read by name")
        } finally {
            onAwt { window.close() }
        }
    }

    /** What is read follows the interface as it changes, though its nodes are looked up once between changes (EDITOR-26). */
    @Test
    fun whatIsReadFollowsTheInterface() {
        var rows by mutableStateOf(listOf("One", "Two", "Three"))
        var wide by mutableStateOf(40)
        val window = onAwt {
            SceneWindow("accessibility change test") {
                EditorTheme {
                    Column {
                        for (row in rows) androidx.compose.runtime.key(row) {
                            Button(row, onClick = { rows = rows - row }, modifier = Modifier.size(wide.dp, 24.dp))
                        }
                    }
                }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 500, 400)) }
        }
        try {
            frame(window)
            val root = onAwt { window.canvas.accessibleContext }
            fun buttons() = onAwt { all(root).filter { it.accessibleRole == AccessibleRole.PUSH_BUTTON } }
            fun names() = onAwt { all(root).filter { it.accessibleRole == AccessibleRole.PUSH_BUTTON }.map { it.accessibleName } }
            assertEquals(listOf("One", "Two", "Three"), names())
            val (one, two, three) = buttons()
            // Each is its parent's child at its place.
            onAwt { for (each in listOf(one, two, three)) assertEquals(each, each.accessibleParent.accessibleContext.getAccessibleChild(each.accessibleIndexInParent).accessibleContext) }
            val before = onAwt { three.accessibleComponent.bounds }
            onAwt { wide = 90 }
            frame(window)
            assertEquals(before.width * 90 / 40, onAwt { three.accessibleComponent.bounds.width }, "its size as it is laid out now")
            // One goes, by its own action, and those after it move up.
            onAwt { two.accessibleAction.doAccessibleAction(0) }
            frame(window)
            frame(window)
            assertEquals(listOf("One", "Three"), names())
            assertEquals(1, onAwt { three.accessibleIndexInParent })
            assertTrue(onAwt { three.accessibleComponent.bounds.y } < before.y)
            assertEquals(null, onAwt { two.accessibleName }, "it is gone")
            assertEquals(-1, onAwt { two.accessibleIndexInParent })
            onAwt { rows = listOf("Three", "Four", "One") }
            frame(window)
            frame(window)
            assertEquals(listOf("Three", "Four", "One"), names())
            assertEquals(listOf(three, one), buttons().let { listOf(it.first(), it.last()) }, "the same accessibles for the same nodes")
        } finally {
            onAwt { window.close() }
        }
    }

    /** Reading a whole large window takes about as long for each node as reading a small one (EDITOR-26). */
    @Test
    fun aLargeWindowIsReadInOneGo() {
        val window = onAwt {
            SceneWindow("accessibility size test") {
                EditorTheme { Row { repeat(8) { column -> Column { repeat(100) { row -> Row { Label("Name $column $row"); Button("Set $column $row", onClick = {}) } } } } } }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 500, 400)) }
        }
        try {
            frame(window)
            val (read, millis) = onAwt {
                val began = System.nanoTime()
                val read = all(window.canvas.accessibleContext)
                for (each in read) listOf(each.accessibleName, each.accessibleRole, each.accessibleStateSet, each.accessibleComponent.bounds, each.accessibleIndexInParent)
                read to (System.nanoTime() - began) / 1_000_000
            }
            assertEquals(1600, read.count { it.accessibleRole == AccessibleRole.LABEL || it.accessibleRole == AccessibleRole.PUSH_BUTTON })
            // Tens of milliseconds; it was 5.5 s while each question looked its node up from the root.
            assertTrue(millis < 1_000, "read in $millis ms")
        } finally {
            onAwt { window.close() }
        }
    }

    private companion object {
        const val HUNG_SECONDS = 120L
    }
}
