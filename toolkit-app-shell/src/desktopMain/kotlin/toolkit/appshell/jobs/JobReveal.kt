package toolkit.appshell.jobs

import toolkit.files.FilePath

/** Shows a job's [output] in the system's file manager. */
internal expect fun reveal(output: FilePath)
