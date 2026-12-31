package toolkit.appshell

import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.files.path
import toolkit.shell.Associations
import toolkit.shell.FileOpener
import java.nio.file.Path
import kotlin.coroutines.CoroutineContext

internal actual val offerContext: CoroutineContext get() = Dispatchers.IO

/** The offer with the JVM's [Associations] and the launcher's [Path]. */
fun FileTypesOffer(settings: FileTypesChoice, associations: Associations?, launcher: Path?, app: FileOpener): FileTypesOffer =
    FileTypesOffer(
        settings,
        associations?.let { system ->
            object : FileTypesSystem {
                override fun associated(app: FileOpener, launcher: FilePath) = system.associated(app, launcher.path)
                override fun associate(app: FileOpener, launcher: FilePath) = system.associate(app, launcher.path)
                override fun tidy() = system.tidy()
                override fun tidy(app: FileOpener, launcher: FilePath) = system.tidy(app, launcher.path)
            }
        },
        launcher?.filePath, app,
    )
