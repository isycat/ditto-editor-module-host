package toolkit.pictures

/**
 * The Windows handles of the pictures an interface imports ([SharedPictures.Transport.WIN32_HANDLE]), for the host's own
 * views, on the interface's thread. Vulkan exports an object's handle once (VUID-VkMemoryGetWin32HandleInfoKHR-handleType-00663,
 * VUID-VkSemaphoreGetWin32HandleInfoKHR-handleType-01127), and a view gone and shown again imports the same pictures
 * again. So each picture is asked for its handles once ([SharedPictures.Picture.takeHandles]), however often it is
 * imported; they stay open for as long as it may be imported again, and are closed once, when it is retired and no view
 * has it, or it is gone. Closed before, it could never be had again: NVIDIA's driver answers a second export of an object
 * with the number of the first, open or not (measured on an RTX 4080), which the system soon gives to something else.
 *
 * OpenGL leaves a handle it imports open (EXT_external_objects_win32). None is closed on that word alone: a handle of
 * this class's own ([Kept.twins]), which no driver knows, tells whether a number still names what it did.
 */
class PictureHandles(private val system: System) {
    /** What this asks of the system the handles are of. */
    interface System {
        /** Another handle to what [handle] names; 0 where it is no open handle. */
        fun twin(handle: Long): Long

        /** Whether both are open handles to one object. */
        fun same(one: Long, other: Long): Boolean

        fun close(handle: Long)

        /** Gives [picture] for as long as something else holds it, null after. */
        fun weakly(picture: SharedPictures.Picture): () -> SharedPictures.Picture?
    }

    private class Kept(val picture: () -> SharedPictures.Picture?, val handles: LongArray, val twins: LongArray) {
        /** How many views have it imported. */
        var views = 0
    }

    private val kept = ArrayList<Kept>()

    /** The handles to import [picture] by, which stay this class's to close. Each call is one view's, until it [letGo]es. */
    fun of(picture: SharedPictures.Picture): SharedPictures.Handles {
        val known = kept.firstOrNull { it.picture() === picture } ?: take(picture)
        for (i in known.handles.indices) {
            // Closed by another since, against the rules: its number may name anything now.
            if (known.twins[i] != 0L && !system.same(known.handles[i], known.twins[i])) known.handles[i] = system.twin(known.twins[i])
        }
        known.views++
        return SharedPictures.Handles(known.handles[0], known.handles[1], known.handles[2])
    }

    private fun take(picture: SharedPictures.Picture): Kept {
        val given = picture.takeHandles()
        val handles = longArrayOf(given.memory, given.ready, given.done)
        // A producer may give one number twice, for a picture it wraps anew: it is closed once, by the newest that has it.
        for (other in kept) for (i in other.handles.indices) if (other.handles[i] in handles) other.handles[i] = 0L
        return Kept(system.weakly(picture), handles, LongArray(handles.size) { system.twin(handles[it]) }).also { kept += it }
    }

    /** A view that asked for [picture]'s handles ([of]) has deleted what it made of them. */
    fun letGo(picture: SharedPictures.Picture) {
        kept.firstOrNull { it.picture() === picture }?.let { it.views-- }
        sweep()
    }

    /** Closes the handles of pictures that never come again; whether others wait for that with no view to say so. */
    fun sweep(): Boolean {
        val gone = kept.filter { known -> val picture = known.picture(); picture == null || picture.retired && known.views <= 0 }
        kept.removeAll(gone)
        for (known in gone) for (i in known.handles.indices) {
            if (known.twins[i] == 0L) continue
            if (system.same(known.handles[i], known.twins[i])) system.close(known.handles[i])
            system.close(known.twins[i])
        }
        return kept.any { it.views <= 0 }
    }
}
