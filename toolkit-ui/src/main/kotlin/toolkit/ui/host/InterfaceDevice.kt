package toolkit.ui.host

import java.util.concurrent.CompletableFuture

/** The graphics card the interface draws on, as other graphics APIs name it, to share pictures with it ([SharedView]). */
object InterfaceDevice {
    private val device = CompletableFuture<toolkit.pictures.SharedPictures.Device?>()

    /**
     * The device the interface's OpenGL context draws on, once the context is readied, which on Windows and
     * Linux is before any window ([GlContext.prepare]) or else as the first window makes it; null where the context
     * cannot import pictures by the platform's handles: GL_EXT_memory_object_win32 and GL_EXT_semaphore_win32 on
     * Windows, GL_EXT_memory_object_fd and GL_EXT_semaphore_fd on Linux. On macOS, the interface's Metal device, by its
     * registry ID, which takes views' pictures as Metal objects.
     */
    val sharing: CompletableFuture<toolkit.pictures.SharedPictures.Device?> get() = device

    internal fun found(found: toolkit.pictures.SharedPictures.Device?) {
        device.complete(found)
    }
}
