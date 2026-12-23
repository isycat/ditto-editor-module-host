package toolkit.shell

import toolkit.files.FilePath

internal actual fun thisSystemsPlaces(): SystemPlaces = LinuxPlaces()

// The mounts' table names each volume's file system (LinuxPlaces): nothing asks for one by its path.
internal actual fun fileSystemType(path: FilePath): String = ""
