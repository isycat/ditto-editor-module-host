package toolkit.ui

/*
 * What the file picker ([FilePicker]) asks of the system it runs on, apart from its files ([toolkit.files.Disk]) and
 * places ([toolkit.shell.SystemPlaces]).
 */

/** Runs [work] where the window's state is changed: on the JVM AWT's event thread; natively any thread may change it. */
internal expect suspend fun <T> onInterfaceThread(work: suspend () -> T): T

/** When [millis] (since 1970) was in the computer's own time zone, as `2026-12-23 14:05`. */
internal expect fun minuteOf(millis: Long): String
