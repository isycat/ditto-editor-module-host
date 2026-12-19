package toolkit.appshell.jobs

import toolkit.files.FilePath
import toolkit.files.path

internal actual fun reveal(output: FilePath) {
    toolkit.shell.Outside.reveal(output.path)
}
