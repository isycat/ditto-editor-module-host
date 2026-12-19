package toolkit.shell

/**
 * A kind of file a program opens, which it registers itself as an opener of on the person's computer: its [extension]
 * without its dot, what it is called ([description], "dittoCAD part"), its [mimeType] (Linux's shared MIME database
 * names it so) and its [identifier], the uniform type identifier macOS knows it by. A type the program [declares] is its
 * own to name to the system, as an app's own files are; one it does not, as Kotlin's `text/x-kotlin`, the system knows
 * already, and the program is only one more opener of it. When [thumbnail] is true, the system is also registered to ask
 * the program (or its cached/embedded preview) for generated preview thumbnails of files of this type.
 */
class FileType(
    val extension: String,
    val description: String,
    val mimeType: String,
    val identifier: String,
    val declares: Boolean = true,
    val thumbnail: Boolean = false,
) {
    /** Binary-compatible constructor without [thumbnail]. */
    constructor(extension: String, description: String, mimeType: String, identifier: String, declares: Boolean = true) :
        this(extension, description, mimeType, identifier, declares, thumbnail = false)
}

/**
 * A program that opens files of its own, and registers itself as their opener on the person's computer: its [id], unique
 * among the programs, its [name], and the [fileTypes] it opens.
 */
interface FileOpener {
    val id: String
    val name: String
    val fileTypes: List<FileType>

    /**
     * Whether it becomes the default opener of its types, the program a double-click starts, as an app does of its own
     * files; false for one only listed among those the system offers (Windows' and Linux's Open with, macOS's Open With
     * menu), never taking a type from the program the person opens it with, as the IDE is for code.
     */
    val takesDefault: Boolean get() = true

    /** Where a Linux desktop lists it among programs, as its desktop entry's `Categories` names them. */
    val categories: List<String> get() = listOf("Graphics", "3DGraphics")

    /** Whether any of [fileTypes] requests generated preview thumbnails from the OS shell. */
    val hasThumbnails: Boolean get() = fileTypes.any { it.thumbnail }
}
