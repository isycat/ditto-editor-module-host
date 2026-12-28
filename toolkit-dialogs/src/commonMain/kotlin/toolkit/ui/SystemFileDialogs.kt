package toolkit.ui

import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.files.FilePath

/**
 * Where a window asks which file to open or save to, or which directory to use: a picker the
 * window draws itself ([FilePicker]), as every window does by default, or the system's own dialogs ([SystemFileDialogs]).
 * Code that belongs to no window asks in the one in use ([FrontFileDialogs]).
 */
interface FileDialogs {
    /**
     * A file to open, starting at [start], filtered to [patterns] such as `*.png`, described as [description]; null if
     * cancelled. With `*` among them every file shows, and a picker drawn in the window has the others as a kind to
     * choose. [within] keeps it to a part of the open project, its content or its source, for what belongs to the
     * project: a picker drawn in the window then shows that directory's tree and nothing above it. The system's dialogs
     * know no project and start at [start].
     */
    suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope? = null): FilePath?

    /** Any number of files to open, starting at [start]; none if cancelled. */
    suspend fun openFiles(title: String, start: FilePath?): List<FilePath>

    /**
     * Where to save a file, starting at [suggested]; null if cancelled. [within] keeps it to a part of the open project,
     * as [openFile]'s does, for a file that must be the project's.
     */
    suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope? = null): FilePath?

    /** A directory, starting at [start]; null if cancelled. */
    suspend fun chooseDirectory(title: String, start: FilePath?): FilePath?
}

/** Which part of the open project a file is chosen within: its content (the assets directory) or its source (game code). */
enum class FileScope { CONTENT, SOURCE }

/**
 * The system's own file and directory dialogs, so choosing a file never means typing a path: Windows' Common Item
 * Dialogs, macOS's open and save panels, and on Linux the desktop's own through xdg-desktop-portal (GNOME's, KDE's).
 * Each is held in front of the program's window until answered, while the window keeps drawing behind it.
 */
expect object SystemFileDialogs : FileDialogs {
    override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath?
    override suspend fun openFiles(title: String, start: FilePath?): List<FilePath>
    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath?
    override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath?
}

/** The file dialogs of the window being composed ([WindowFileDialogs]); outside any, those of the window in use. */
val LocalFileDialogs = staticCompositionLocalOf<FileDialogs> { FrontFileDialogs }
