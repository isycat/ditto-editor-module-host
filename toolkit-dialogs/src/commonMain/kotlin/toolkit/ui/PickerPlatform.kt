package toolkit.ui

import androidx.compose.ui.draganddrop.DragAndDropEvent
import toolkit.files.FilePath

/*
 * What the file picker ([FilePicker]) asks of the system it runs on, apart from its files ([toolkit.files.Disk]) and
 * places ([toolkit.shell.SystemPlaces]).
 */

/** Runs [work] where the window's state is changed: on the JVM AWT's event thread; natively any thread may change it. */
internal expect suspend fun <T> onInterfaceThread(work: suspend () -> T): T

/** The system's name as Java names it: `Windows` and a version, `Mac OS X`, `Linux`. */
internal expect val systemName: String

/** When [millis] (since 1970) was in the computer's own time zone, as `2026-12-23 14:05`. */
internal expect fun minuteOf(millis: Long): String

/** What the system writes between a number's whole and its tenths: `.` or `,`. */
internal expect val decimalSign: String

/** Whether files are being dragged, as from the file manager. */
internal expect fun DragAndDropEvent.bringsFiles(): Boolean

/** The files and directories dropped; none where something else was. */
internal expect fun DragAndDropEvent.filesDropped(): List<FilePath>
