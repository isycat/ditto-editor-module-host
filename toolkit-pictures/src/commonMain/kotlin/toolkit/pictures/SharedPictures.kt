package toolkit.pictures

/**
 * Pictures one graphics API draws on a device for another on the same device to show, shared by the platform's own
 * kind of handle ([Transport]): a view's Vulkan frames, which the interface's OpenGL draws in its window. The one drawing is the producer; the one
 * showing, the consumer.
 *
 * The consumer [takeNewer]s the newest picture finished, waits on its ready semaphore once before reading it, and shows
 * it until it takes another; then signals the done semaphore of the one before, once its own work reading it is
 * submitted, and [release]s it. A picture it cannot import it [refuse]s. A picture's handles are taken by [Picture.takeHandles].
 */
interface SharedPictures {
    /** Draws the pictures to come at [width] × [height] device pixels, as the consumer shows them; 0 while hidden. */
    fun resize(width: Int, height: Int)

    /** How many pictures the producer has finished so far, from any thread: a consumer sees a new one is there. */
    val finished: Long

    /** The newest picture finished since the last call, the consumer's to show from now; null when none is newer. */
    fun takeNewer(): Picture?

    /** The consumer no longer reads [picture]: it signalled its done semaphore in work it submitted. */
    fun release(picture: Picture)

    /**
     * The consumer could not import [picture], taken by [takeNewer], and gives it up: it neither waited on its ready
     * semaphore nor will ever signal its done semaphore, which nothing may wait on. A producer that does nothing here never
     * draws into this one again, as if it were shown for good; one that has it drawn into again waits on ready itself, not on done.
     */
    fun refuse(picture: Picture) = Unit

    interface Picture {
        val width: Int
        val height: Int

        /** The size of the picture's memory, in bytes, as the importer gives it. */
        val memorySize: Long

        /** Whether the producer has made its pictures anew since: this one never comes again, once released. */
        val retired: Boolean

        /**
         * Where the semaphores count ([Transport.METAL]'s shared events): the value its ready event reaches as this
         * picture is finished, which the consumer waits for, and the value it signals its done event to once it no longer
         * reads it. 0 where the semaphores are binary (Windows handles, file descriptors).
         */
        val sequence: Long get() = 0L

        /**
         * Handles to the picture's memory and its ready and done semaphores, the caller's to close as [Handles] says. The host
         * asks a picture for its Windows handles once, however often it is shown: Vulkan exports each object's once. Another
         * importer beside it is to be given duplicates (DuplicateHandle). File descriptors are new each call.
         */
        fun takeHandles(): Handles
    }

    /**
     * Windows handles, file descriptors or Metal objects, as [Transport.native] says: an importer owns each, and closes it:
     * a file descriptor by importing it, a Windows handle once the picture never comes again ([PictureHandles]), a Metal
     * object by releasing it.
     */
    class Handles(val memory: Long, val ready: Long, val done: Long)

    /**
     * How memory and semaphores pass between the two APIs: opaque Windows handles on Windows (Vulkan's
     * external_memory_win32, OpenGL's EXT_memory_object_win32), opaque file descriptors on Linux (external_memory_fd,
     * EXT_memory_object_fd), and on macOS the Metal objects MoltenVK draws with (VK_EXT_metal_objects): the image's
     * MTLTexture and two MTLSharedEvents counting [Picture.sequence], each retained for the importer. Both sides pick the
     * same one through [native].
     */
    enum class Transport {
        WIN32_HANDLE,
        FILE_DESCRIPTOR,
        METAL;

        companion object {
            /** This platform's transport; null where pictures pass between no two APIs (a page). */
            val native: Transport? get() = nativeTransport
        }
    }

    /**
     * A device as both APIs name it: they share only where both UUIDs, the device's and its driver's, are the same. On
     * macOS, where Vulkan runs on Metal itself, [uuid] is the Metal device's registry ID (8 bytes, little-endian) and
     * [driver] is empty.
     */
    class Device(val uuid: ByteArray, val driver: ByteArray)
}

/** The transport of the system the program runs on ([SharedPictures.Transport.native]). */
internal expect val nativeTransport: SharedPictures.Transport?
