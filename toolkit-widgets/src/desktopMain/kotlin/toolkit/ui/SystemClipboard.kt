package toolkit.ui

import toolkit.files.FilePath

/**
 * The system's clipboard, as text, copied files and a copied picture, read and written at once, as a desktop allows (a page reads its clipboard only
 * later, with the person's leave). Another program can hold it a moment, so a read finds nothing and a write is lost.
 */
object SystemClipboard {
    /** The text on the clipboard, or null where it holds none or can't be read now. */
    fun text(): String? = clipboardText()

    /** The files and directories copied to the clipboard, as the system's file manager copies them; none where it holds none. */
    fun files(): List<FilePath> = clipboardFiles()

    /**
     * The picture on the clipboard as a PNG file's bytes, as a browser, a drawing program or the system's screenshots copy
     * one; null where it holds none or can't be read now. Another program may hold a large one ready only once asked, so this
     * takes as long as that program does. A copied file that is a picture is one of the [files], not this.
     */
    fun picture(): ByteArray? = clipboardPicture()

    /** Puts [text] on the clipboard, in place of what it held. */
    fun put(text: String) = putClipboardText(text)
}

internal expect fun clipboardText(): String?

internal expect fun clipboardFiles(): List<FilePath>

internal expect fun clipboardPicture(): ByteArray?

internal expect fun putClipboardText(text: String)
