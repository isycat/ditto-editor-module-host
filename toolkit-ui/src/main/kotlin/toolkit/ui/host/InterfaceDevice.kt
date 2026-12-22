package toolkit.ui.host

import java.util.concurrent.CompletableFuture

/** The graphics card the interface draws on, as other graphics APIs name it, to share pictures with it ([SharedView]). */
object InterfaceDevice {
    private val device = CompletableFuture<toolkit.pictures.SharedPictures.Device?>()
    private val readiedDevice = CompletableFuture<toolkit.pictures.SharedPictures.Device?>()

    /**
     * The device the interface's OpenGL context draws on, once the first window has made it; null where the context
     * cannot import pictures by the platform's handles: GL_EXT_memory_object_win32 and GL_EXT_semaphore_win32 on
     * Windows, GL_EXT_memory_object_fd and GL_EXT_semaphore_fd on Linux. On macOS, the interface's Metal device, by its
     * registry ID, which takes views' pictures as Metal objects.
     */
    val sharing: CompletableFuture<toolkit.pictures.SharedPictures.Device?> get() = device

    /**
     * The same device ([sharing]) as soon as it is known: on Windows and Linux as the interface's context is readied
     * while the program starts, before any window ([GlContext.prepare]); where that readied nothing, and on macOS, with
     * the first window. For a program that opens its own GPU on the device while no window shows yet.
     */
    val readied: CompletableFuture<toolkit.pictures.SharedPictures.Device?> get() = readiedDevice

    /** The first window made the context: on [found]. */
    internal fun found(found: toolkit.pictures.SharedPictures.Device?) {
        readiedDevice.complete(found)
        device.complete(found)
    }

    /** The context was readied before any window, on [found]. */
    internal fun readied(found: toolkit.pictures.SharedPictures.Device?) {
        readiedDevice.complete(found)
    }
}
