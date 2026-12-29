package com.isycat.editormodule

import androidx.compose.ui.geometry.Offset
import toolkit.files.FilePath

/**
 * What is carried over a window from another program before it is let go, as far as the system tells: a desktop names the
 * files, a browser says only how many there are and of what kinds.
 */
class Carried(
    /** The files by their paths; null where the system tells no names until they are let go. */
    val files: List<FilePath>?,
    /** The directories among what is carried; null where [files] is. */
    val directories: List<FilePath>?,
    /** The files' MIME types where a browser tells them, `image/png`; empty where [files] are named, and in a browser that tells none. */
    val kinds: List<String> = emptyList(),
    /** How many files and directories there are; null where that is not known, as in Safari. */
    val count: Int? = files?.let { it.size + directories.orEmpty().size },
    /** Whether it is text selected in another program, and no files. */
    val text: Boolean = false,
)

/** What was let go over a window. In a browser its [files] and [directories] are copies, kept among the program's files for good once taken. */
class LetGo(val files: List<FilePath>, val directories: List<FilePath> = emptyList(), val text: String? = null)

/** What letting go of what is carried does, which the system shows at the pointer. */
enum class DropEffect {
    /** Nothing: it can't be let go there. */
    NONE,
    COPY,

    /** A link to it; shown as a copy where the program it comes from allows no link. */
    LINK,
}

/**
 * What takes files, directories and selected text carried over a window from other programs, and hears where they are
 * before they are let go, so that it shows by itself where they would go. It is called on the interface's thread; places
 * are in the window's own pixels, as `boundsInRoot` gives them, anywhere in the window, over its panels and bars too.
 */
interface CarryTarget {
    /** [what] is [at] now: what letting go there does. Called as they come, at each move, and as the target comes to show under them. */
    fun over(what: Carried, at: Offset): DropEffect

    /** They left the window, were let go where they do nothing, or something else shows under them. Not called before [dropped]. */
    fun left()

    /** [what] was let go [at] a place where [over] answered more than [DropEffect.NONE]; whether it was taken. */
    fun dropped(what: LetGo, at: Offset): Boolean
}
