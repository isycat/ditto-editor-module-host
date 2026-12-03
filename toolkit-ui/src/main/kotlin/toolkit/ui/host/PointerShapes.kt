package toolkit.ui.host

import androidx.compose.ui.input.pointer.PointerIcon
import java.awt.Cursor

/**
 * The system's pointer shapes as the interface names them. A shape is one icon, made once: an icon holds its cursor
 * out of reach, and one made anew from the same shape is a different icon, so interface code takes its shapes from
 * here and a host shows each as the cursor it was made from.
 */
object PointerShapes {
    private val made: Array<PointerIcon> = Array(Cursor.MOVE_CURSOR + 1) { type -> PointerIcon(Cursor.getPredefinedCursor(type)) }

    /** The icon for one of AWT's predefined cursors ([Cursor.E_RESIZE_CURSOR] and the rest). */
    fun of(type: Int): PointerIcon = made[type]

    private val cursors: Map<PointerIcon, Cursor> = buildMap {
        made.forEachIndexed { type, icon -> put(icon, Cursor.getPredefinedCursor(type)) }
        put(PointerIcon.Default, Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR))
        put(PointerIcon.Crosshair, Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR))
        put(PointerIcon.Text, Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR))
        put(PointerIcon.Hand, Cursor.getPredefinedCursor(Cursor.HAND_CURSOR))
    }

    /** Icons for cursors of the interface's own (a blank one, an image), made once each. */
    private val own = java.util.WeakHashMap<Cursor, PointerIcon>()
    private val ownCursors = java.util.WeakHashMap<PointerIcon, Cursor>()

    /** The icon for [cursor]: one of AWT's predefined cursors' or, for one made with an image, its own. */
    fun of(cursor: Cursor): PointerIcon {
        if (cursor.type != Cursor.CUSTOM_CURSOR) return of(cursor.type)
        return synchronized(own) {
            own.getOrPut(cursor) { PointerIcon(cursor).also { ownCursors[it] = cursor } }
        }
    }

    /** The cursor [icon] was made from: the arrow for one not made here. */
    fun cursorOf(icon: PointerIcon): Cursor = cursors[icon] ?: synchronized(own) { ownCursors[icon] } ?: Cursor.getDefaultCursor()
}
