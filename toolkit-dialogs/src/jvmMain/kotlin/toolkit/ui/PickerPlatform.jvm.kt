package toolkit.ui

import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import toolkit.files.filePath
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal actual suspend fun <T> onInterfaceThread(work: suspend () -> T): T = withContext(Dispatchers.Swing) { work() }

private val MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

internal actual fun minuteOf(millis: Long): String = MINUTE.format(Instant.ofEpochMilli(millis))

/** A [FilePlace] of the JVM's path to its directory. */
fun FilePlace(name: String, directory: Path, icon: ImageVector = Icons.Directory): FilePlace = FilePlace(name, directory.filePath, icon)
