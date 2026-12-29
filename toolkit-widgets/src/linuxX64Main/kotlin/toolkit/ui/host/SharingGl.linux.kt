@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import platform.posix.RTLD_LAZY
import platform.posix.dlopen
import platform.posix.dlsym

// The window's OpenGL is GLX's (compose-native's X11 window): every function, core or extension, comes through
// glXGetProcAddressARB of the libGL the window already loaded.
private val getProcAddress: CPointer<CFunction<(CPointer<kotlinx.cinterop.ByteVar>) -> COpaquePointer?>>? by lazy {
    dlopen("libGL.so.1", RTLD_LAZY)?.let { library -> dlsym(library, "glXGetProcAddressARB")?.reinterpret() }
}

internal actual fun glFunction(name: String): COpaquePointer? = memScoped { getProcAddress?.invoke(name.cstr.ptr) }

internal actual val glHandleType: UInt = GL_HANDLE_TYPE_OPAQUE_FD_EXT

internal actual val glImportExtensions: List<String> = listOf("GL_EXT_memory_object_fd", "GL_EXT_semaphore_fd")

internal actual val importFunctions: List<String> = listOf("glImportMemoryFdEXT", "glImportSemaphoreFdEXT")

/** OpenGL owns a file descriptor it imports, and closed it. */
internal actual val systemHandles: toolkit.pictures.PictureHandles.System? = null

internal actual fun importMemoryHandle(gl: SharingGl, memory: UInt, size: Long, handle: Long) =
    gl.named<(UInt, ULong, UInt, Int) -> Unit>("glImportMemoryFdEXT")(memory, size.toULong(), glHandleType, handle.toInt())

internal actual fun importSemaphoreHandle(gl: SharingGl, semaphore: UInt, handle: Long) =
    gl.named<(UInt, UInt, Int) -> Unit>("glImportSemaphoreFdEXT")(semaphore, glHandleType, handle.toInt())
