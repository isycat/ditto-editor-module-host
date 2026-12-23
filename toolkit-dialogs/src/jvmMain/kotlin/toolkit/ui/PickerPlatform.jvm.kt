package toolkit.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.filePath
import java.awt.datatransfer.DataFlavor
import java.nio.file.Path
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal actual suspend fun <T> onInterfaceThread(work: suspend () -> T): T = withContext(Dispatchers.Swing) { work() }

internal actual val systemName: String = System.getProperty("os.name").orEmpty()

private val MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

internal actual fun minuteOf(millis: Long): String = MINUTE.format(Instant.ofEpochMilli(millis))

internal actual val decimalSign: String get() = DecimalFormatSymbols.getInstance(Locale.getDefault(Locale.Category.FORMAT)).decimalSeparator.toString()

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun DragAndDropEvent.bringsFiles(): Boolean = awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun DragAndDropEvent.filesDropped(): List<FilePath> = runCatching {
    (awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<java.io.File>().map { it.toPath().filePath }
}.getOrDefault(emptyList())

/** A [FilePlace] of the JVM's path to its directory. */
fun FilePlace(name: String, directory: Path, icon: ImageVector = Icons.Directory): FilePlace = FilePlace(name, directory.filePath, icon)
