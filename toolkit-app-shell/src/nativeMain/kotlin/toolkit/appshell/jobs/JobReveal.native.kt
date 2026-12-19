package toolkit.appshell.jobs

import toolkit.files.FilePath

internal actual fun reveal(output: FilePath) {
    toolkit.shell.Outside.reveal(output)
}
