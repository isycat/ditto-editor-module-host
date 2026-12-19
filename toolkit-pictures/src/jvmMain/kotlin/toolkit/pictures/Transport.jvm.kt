package toolkit.pictures

// The JVM's system by its name, as LWJGL's Platform reads it.
internal actual val nativeTransport: SharedPictures.Transport? = System.getProperty("os.name").orEmpty().let { name ->
    when {
        name.startsWith("Windows") -> SharedPictures.Transport.WIN32_HANDLE
        name.startsWith("Linux") || name.startsWith("FreeBSD") || name.startsWith("SunOS") || name.startsWith("Unix") -> SharedPictures.Transport.FILE_DESCRIPTOR
        name.startsWith("Mac OS X") || name.startsWith("Darwin") -> SharedPictures.Transport.METAL
        else -> null
    }
}
