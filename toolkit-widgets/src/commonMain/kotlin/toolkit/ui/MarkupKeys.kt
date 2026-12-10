package toolkit.ui

import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.text.SourceText

/**
 * What the keyboard does to a bug report's picture while it has the keyboard: choose a tool, delete the mark picked,
 * undo and redo. Each is a command of the keymap, so the keys page lists and rebinds them; [defaults] are the keys it
 * starts with, as [KeyCodes]. [id] names it in the keymap file; [title] and what it [explains] are English, translated as shown.
 */
enum class MarkupCommand(val id: String, val title: SourceText, val explains: SourceText, vararg defaults: MarkupChord) {
    SELECT("select", "Select marks", "Picks, moves and resizes the marks drawn", MarkupChord(KeyCodes.V)),
    CROP("crop", "Crop", "Keeps part of the picture", MarkupChord(KeyCodes.C)),
    PEN("pen", "Pen", "Draws freehand", MarkupChord(KeyCodes.P)),
    HIGHLIGHTER("highlighter", "Highlighter", "Draws freehand, broad and see-through", MarkupChord(KeyCodes.H)),
    ARROW("arrow", "Arrow", "Draws an arrow to what it points at; Shift keeps it at 45° steps", MarkupChord(KeyCodes.A)),
    RECTANGLE("rectangle", "Rectangle", "Draws a rectangle; Shift keeps it square", MarkupChord(KeyCodes.R)),
    ELLIPSE("ellipse", "Ellipse", "Draws an ellipse round what it marks; Shift keeps it a circle", MarkupChord(KeyCodes.E)),
    TEXT("text", "Text", "Writes words on the picture", MarkupChord(KeyCodes.T)),
    PIXELATE("pixelate", "Pixelate", "Hides what is under it in coarse squares", MarkupChord(KeyCodes.B)),
    REDACT("redact", "Redact", "Covers what is under it in solid colour", MarkupChord(KeyCodes.X)),
    DELETE("delete", "Delete mark", "Deletes the mark picked", MarkupChord(KeyCodes.DELETE), MarkupChord(KeyCodes.BACK_SPACE)),
    UNDO("undo", "Undo", "Undoes the last mark or crop", MarkupChord(KeyCodes.Z, control = true)),
    REDO("redo", "Redo", "Does again what was last undone", MarkupChord(KeyCodes.Y, control = true), MarkupChord(KeyCodes.Z, control = true, shift = true)),
    ;

    val defaults: List<MarkupChord> = defaults.toList()

    /** The tool it chooses, or null for a command that is not a tool. */
    val tool: MarkupTool? get() = MarkupTool.entries.firstOrNull { it.command == this }
}

/** A key and the modifiers held with it, Ctrl standing for Cmd on macOS, as the keymap's chords are. */
data class MarkupChord(val key: Int, val control: Boolean = false, val shift: Boolean = false, val alt: Boolean = false)

/**
 * Which keys run the markup's commands: the program's keymap, which the program installs ([installed]) as it sets
 * [toolkit.bugs.BugReports.source], so the person's own keys apply; the defaults where none is installed.
 */
interface MarkupKeys {
    /** The command [chord] runs, or null for none; its key is a [KeyCodes] code, Cmd counting as Ctrl. */
    fun command(chord: MarkupChord): MarkupCommand?

    /** How [command]'s first key reads, for its tooltip, or null where it has none. */
    fun label(command: MarkupCommand): String?

    /** The commands' default keys. */
    object Defaults : MarkupKeys {
        override fun command(chord: MarkupChord) = MarkupCommand.entries.firstOrNull { chord in it.defaults }

        override fun label(command: MarkupCommand) = command.defaults.firstOrNull()?.let { KeyChord(it.key, it.control, it.shift, it.alt).text() }
    }

    companion object {
        /** The keys every bug report's markup in this program runs by. */
        @kotlin.concurrent.Volatile
        var installed: MarkupKeys = Defaults
    }
}

/** A tool of the markup's bar, as its [command] chooses it, drawing marks of [kind] (none for select and crop). */
enum class MarkupTool(val command: MarkupCommand, val kind: MarkKind?) {
    SELECT(MarkupCommand.SELECT, null),
    CROP(MarkupCommand.CROP, null),
    PEN(MarkupCommand.PEN, MarkKind.PEN),
    HIGHLIGHTER(MarkupCommand.HIGHLIGHTER, MarkKind.HIGHLIGHTER),
    ARROW(MarkupCommand.ARROW, MarkKind.ARROW),
    RECTANGLE(MarkupCommand.RECTANGLE, MarkKind.RECTANGLE),
    ELLIPSE(MarkupCommand.ELLIPSE, MarkKind.ELLIPSE),
    TEXT(MarkupCommand.TEXT, MarkKind.TEXT),
    PIXELATE(MarkupCommand.PIXELATE, MarkKind.PIXELATE),
    REDACT(MarkupCommand.REDACT, MarkKind.REDACT),
    ;

    val icon: androidx.compose.ui.graphics.vector.ImageVector
        get() = when (this) {
            SELECT -> Icons.Select
            CROP -> Icons.Crop
            PEN -> Icons.Pen
            HIGHLIGHTER -> Icons.Highlighter
            ARROW -> Icons.Arrow
            RECTANGLE -> Icons.Rectangle
            ELLIPSE -> Icons.Ellipse
            TEXT -> Icons.Text
            PIXELATE -> Icons.Pixelate
            REDACT -> Icons.Redact
        }
}
