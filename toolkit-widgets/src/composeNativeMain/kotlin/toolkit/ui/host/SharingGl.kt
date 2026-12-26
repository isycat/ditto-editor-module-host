@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import toolkit.pictures.SharedPictures

/** An OpenGL function of the context current on this thread, by name: null where the driver has none. */
internal expect fun glFunction(name: String): COpaquePointer?

/** The opaque handle type OpenGL imports this system's handles as (EXT_memory_object_fd's or _win32's). */
internal expect val glHandleType: UInt

/** The extensions this system's handles are imported through: the memory object's and the semaphore's. */
internal expect val glImportExtensions: List<String>

/**
 * What the interface's OpenGL imports another API's pictures with (EXT_memory_object, EXT_semaphore and this system's
 * handles), looked up on the context current as a window draws: null where the context lacks any of them.
 */
internal class SharingGl internal constructor(private val found: Map<String, COpaquePointer>) {
    private fun <F : Function<*>> function(name: String): CPointer<CFunction<F>> = found.getValue(name).reinterpret()

    fun genTexture(): UInt = memScoped {
        val texture = alloc<UIntVar>()
        function<(Int, CPointer<UIntVar>) -> Unit>("glGenTextures")(1, texture.ptr)
        texture.value
    }

    fun bindTexture(texture: UInt) = function<(UInt, UInt) -> Unit>("glBindTexture")(GL_TEXTURE_2D, texture)

    fun flush() = function<() -> Unit>("glFlush")()

    fun createMemoryObject(): UInt = memScoped {
        val memory = alloc<UIntVar>()
        function<(Int, CPointer<UIntVar>) -> Unit>("glCreateMemoryObjectsEXT")(1, memory.ptr)
        memory.value
    }

    fun deleteMemoryObject(memory: UInt) = memScoped {
        val names = alloc<UIntVar>().apply { value = memory }
        function<(Int, CPointer<UIntVar>) -> Unit>("glDeleteMemoryObjectsEXT")(1, names.ptr)
    }

    /** Marks [memory] as one image's own, as the producer allocated it. */
    fun dedicated(memory: UInt) = memScoped {
        val value = alloc<kotlinx.cinterop.IntVar>().apply { this.value = GL_TRUE }
        function<(UInt, UInt, CPointer<kotlinx.cinterop.IntVar>) -> Unit>("glMemoryObjectParameterivEXT")(memory, GL_DEDICATED_MEMORY_OBJECT_EXT, value.ptr)
    }

    /** Imports [handle] into [memory] ([size] bytes): the handle is the caller's no more. */
    fun importMemory(memory: UInt, size: Long, handle: Long) = importMemoryHandle(this, memory, size, handle)

    fun texStorageMem(width: Int, height: Int, memory: UInt) =
        function<(UInt, Int, UInt, Int, Int, UInt, ULong) -> Unit>("glTexStorageMem2DEXT")(GL_TEXTURE_2D, 1, GL_RGBA8, width, height, memory, 0uL)

    fun genSemaphore(): UInt = memScoped {
        val semaphore = alloc<UIntVar>()
        function<(Int, CPointer<UIntVar>) -> Unit>("glGenSemaphoresEXT")(1, semaphore.ptr)
        semaphore.value
    }

    fun deleteSemaphore(semaphore: UInt) = memScoped {
        val names = alloc<UIntVar>().apply { value = semaphore }
        function<(Int, CPointer<UIntVar>) -> Unit>("glDeleteSemaphoresEXT")(1, names.ptr)
    }

    /** Imports [handle] into [semaphore]: the handle is the caller's no more. */
    fun importSemaphore(semaphore: UInt, handle: Long) = importSemaphoreHandle(this, semaphore, handle)

    /** Has the GPU wait on [semaphore] before reading [texture], laid out to be read by shaders. */
    fun waitSemaphore(semaphore: UInt, texture: UInt) = memScoped {
        val textures = alloc<UIntVar>().apply { value = texture }
        val layouts = alloc<UIntVar>().apply { value = GL_LAYOUT_SHADER_READ_ONLY_EXT }
        function<(UInt, UInt, COpaquePointer?, UInt, CPointer<UIntVar>, CPointer<UIntVar>) -> Unit>("glWaitSemaphoreEXT")(semaphore, 0u, null, 1u, textures.ptr, layouts.ptr)
    }

    /** Signals [semaphore] once the GPU's reading of [texture] so far is done. */
    fun signalSemaphore(semaphore: UInt, texture: UInt) = memScoped {
        val textures = alloc<UIntVar>().apply { value = texture }
        val layouts = alloc<UIntVar>().apply { value = GL_LAYOUT_SHADER_READ_ONLY_EXT }
        function<(UInt, UInt, COpaquePointer?, UInt, CPointer<UIntVar>, CPointer<UIntVar>) -> Unit>("glSignalSemaphoreEXT")(semaphore, 0u, null, 1u, textures.ptr, layouts.ptr)
    }

    /** The device the context draws on, as Vulkan names it (EXT_memory_object's UUIDs). */
    fun device(): SharedPictures.Device = memScoped {
        val bytes = allocArray<UByteVar>(GL_UUID_SIZE_EXT)
        function<(UInt, UInt, CPointer<UByteVar>) -> Unit>("glGetUnsignedBytei_vEXT")(GL_DEVICE_UUID_EXT, 0u, bytes)
        val device = bytes.readBytes(GL_UUID_SIZE_EXT)
        function<(UInt, CPointer<UByteVar>) -> Unit>("glGetUnsignedBytevEXT")(GL_DRIVER_UUID_EXT, bytes)
        SharedPictures.Device(device, bytes.readBytes(GL_UUID_SIZE_EXT))
    }

    internal fun <F : Function<*>> named(name: String): CPointer<CFunction<F>> = function(name)

    companion object {
        private val core = listOf("glGenTextures", "glBindTexture", "glFlush", "glGetIntegerv", "glGetStringi")
        private val shared = listOf(
            "glCreateMemoryObjectsEXT", "glDeleteMemoryObjectsEXT", "glMemoryObjectParameterivEXT", "glTexStorageMem2DEXT",
            "glGenSemaphoresEXT", "glDeleteSemaphoresEXT", "glWaitSemaphoreEXT", "glSignalSemaphoreEXT",
            "glGetUnsignedBytei_vEXT", "glGetUnsignedBytevEXT",
        )

        /**
         * Looks the functions up on the context current now, a window's as it draws: null where it lacks
         * GL_EXT_memory_object, GL_EXT_semaphore or this system's handles' extensions.
         */
        fun find(): SharingGl? {
            val found = HashMap<String, COpaquePointer>()
            for (name in core + shared + importFunctions) found[name] = glFunction(name) ?: return null
            val gl = SharingGl(found)
            val extensions = gl.extensions()
            if (!extensions.containsAll(listOf("GL_EXT_memory_object", "GL_EXT_semaphore") + glImportExtensions)) return null
            return gl
        }
    }

    private fun extensions(): Set<String> = memScoped {
        val count = alloc<kotlinx.cinterop.IntVar>()
        function<(UInt, CPointer<kotlinx.cinterop.IntVar>) -> Unit>("glGetIntegerv")(GL_NUM_EXTENSIONS, count.ptr)
        val stringi = function<(UInt, UInt) -> CPointer<kotlinx.cinterop.ByteVar>?>("glGetStringi")
        (0 until count.value).mapNotNull { stringi(GL_EXTENSIONS, it.toUInt())?.toKString() }.toSet()
    }
}

/** The functions importing this system's handles, as [importMemoryHandle] and [importSemaphoreHandle] call them. */
internal expect val importFunctions: List<String>

internal expect fun importMemoryHandle(gl: SharingGl, memory: UInt, size: Long, handle: Long)

internal expect fun importSemaphoreHandle(gl: SharingGl, semaphore: UInt, handle: Long)

internal const val GL_TEXTURE_2D = 0x0DE1u
internal const val GL_RGBA8 = 0x8058u
internal const val GL_TRUE = 1
internal const val GL_EXTENSIONS = 0x1F03u
internal const val GL_NUM_EXTENSIONS = 0x821Du
internal const val GL_DEDICATED_MEMORY_OBJECT_EXT = 0x9581u
internal const val GL_LAYOUT_SHADER_READ_ONLY_EXT = 0x9591u
internal const val GL_UUID_SIZE_EXT = 16
internal const val GL_DEVICE_UUID_EXT = 0x9597u
internal const val GL_DRIVER_UUID_EXT = 0x9598u
internal const val GL_HANDLE_TYPE_OPAQUE_FD_EXT = 0x9586u
internal const val GL_HANDLE_TYPE_OPAQUE_WIN32_EXT = 0x9587u
