@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServiceFailure
import com.isycat.editormodule.services.ServicePart
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext

// In a native host a JVM part runs in the JVM started inside the process (JvmInProcess), its calls carried as bytes.
internal actual fun <S : Any> jvmPart(codec: ServiceCodec<S>, part: ServicePart.Jvm, javaHome: String?): S {
    val codecClass = checkNotNull(codec::class.qualifiedName) { "${codec.id}'s codec has no class name" }
    val opening = BridgeMessages.Opening(codecClass, codec.id, codec.version, part.implementation, part.classPath)
    var handle = -1
    return codec.client(
        ServiceCalls { method, request ->
            withContext(JvmInProcess.thread) {
                val jvm = JvmInProcess.started(javaHome, part.classPath)
                if (handle < 0) handle = BridgeMessages.handle(BridgeMessages.result(jvm.open(BridgeMessages.opening(opening))))
                BridgeMessages.result(jvm.call(handle, method, request))
            }
        },
    )
}

/**
 * A JVM inside this process, through JNI's invocation interface: its library loaded from a Java home ([JvmLibrary]),
 * `JNI_CreateJavaVM` called with the first part's class path, and [BridgeServer]'s two methods called through the JNI
 * function table, which needs no headers. A process holds one JVM; it is made and called on [thread] alone, the one
 * thread JNI then has attached.
 */
internal class JvmInProcess private constructor(private val env: COpaquePointer, private val server: COpaquePointer) {
    private val table = env.reinterpret<COpaquePointerVar>()[0]!!.reinterpret<COpaquePointerVar>()
    private val openMethod = method(server, "open", "([B)[B")
    private val callMethod = method(server, "call", "(II[B)[B")

    fun open(request: ByteArray): ByteArray = callServer(openMethod, 1, request) { }

    fun call(handle: Int, method: Int, request: ByteArray): ByteArray = callServer(callMethod, 3, request) { arguments ->
        arguments[0] = handle.toLong()
        arguments[1] = method.toLong()
    }

    /** Calls static [method] of the server, of [count] arguments, [request] the last, after those [before] sets. */
    private fun callServer(method: COpaquePointer, count: Int, request: ByteArray, before: (CPointer<LongVar>) -> Unit): ByteArray = memScoped {
        val array = bytesToJava(request)
        // jvalue[]: eight bytes each; an int is the low four, which a little-endian long write puts there.
        val arguments = allocArray<LongVar>(count)
        before(arguments)
        arguments[count - 1] = array.toLong()
        val reply = fn<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<LongVar>?) -> COpaquePointer?>(CALL_STATIC_OBJECT_A)(env, server, method, arguments)
        deleteLocal(array)
        thrown()?.let { throw ServiceFailure("the bridge's JVM threw as it was called", it) }
        val bytes = bytesFromJava(checkNotNull(reply))
        deleteLocal(reply)
        bytes
    }

    private fun bytesToJava(bytes: ByteArray): COpaquePointer {
        val array = checkNotNull(fn<(COpaquePointer?, Int) -> COpaquePointer?>(NEW_BYTE_ARRAY)(env, bytes.size)) { "the bridge's JVM has no memory" }
        if (bytes.isNotEmpty()) bytes.usePinned {
            fn<(COpaquePointer?, COpaquePointer?, Int, Int, CPointer<ByteVar>?) -> Unit>(SET_BYTE_ARRAY_REGION)(env, array, 0, bytes.size, it.addressOf(0))
        }
        return array
    }

    private fun bytesFromJava(array: COpaquePointer): ByteArray {
        val size = fn<(COpaquePointer?, COpaquePointer?) -> Int>(GET_ARRAY_LENGTH)(env, array)
        val bytes = ByteArray(size)
        if (size > 0) bytes.usePinned {
            fn<(COpaquePointer?, COpaquePointer?, Int, Int, CPointer<ByteVar>?) -> Unit>(GET_BYTE_ARRAY_REGION)(env, array, 0, size, it.addressOf(0))
        }
        return bytes
    }

    private fun method(type: COpaquePointer, name: String, signature: String): COpaquePointer = memScoped {
        fn<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> COpaquePointer?>(GET_STATIC_METHOD_ID)(env, type, name.cstr.ptr, signature.cstr.ptr)
            ?: throw ServiceFailure("the bridge's JVM has no $SERVER.$name$signature", thrown().orEmpty())
    }

    private fun deleteLocal(reference: COpaquePointer) = fn<(COpaquePointer?, COpaquePointer?) -> Unit>(DELETE_LOCAL_REF)(env, reference)

    /** The exception pending in the JVM, as its toString, cleared; null where none is. */
    private fun thrown(): String? = describeThrown(env, table)

    private fun <F : Function<*>> fn(index: Int) = table[index]!!.reinterpret<CFunction<F>>()

    companion object {
        /** The one thread the JVM is made and called on. */
        val thread = newSingleThreadContext("module bridge")

        private var made: JvmInProcess? = null

        /** The process's JVM, started on the first call with [classPath] (the server's classes among it); on [thread] only. */
        fun started(javaHome: String?, classPath: List<String>): JvmInProcess = made ?: start(javaHome, classPath).also { made = it }

        private fun start(javaHome: String?, classPath: List<String>): JvmInProcess = memScoped {
            val home = javaHome ?: JvmLibrary.homeAsTerminal()
                ?: throw ServiceFailure("No Java found to run a module's part in: set JAVA_HOME, or put java on the path", "")
            val library = JvmLibrary.libraryIn(home)
            val create = JvmLibrary.load(library, "JNI_CreateJavaVM")
                .reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?) -> Int>>()
            val options = listOf("-Djava.class.path=${classPath.joinToString(JvmLibrary.PATH_SEPARATOR)}", "-Xss4m")
            // JavaVMOption { char* optionString; void* extraInfo }[]; JavaVMInitArgs { jint version; jint nOptions; JavaVMOption* options; jboolean ignoreUnrecognized }.
            val optionArray = allocArray<LongVar>(options.size * 2)
            options.forEachIndexed { i, text -> optionArray[i * 2] = text.cstr.ptr.toLong(); optionArray[i * 2 + 1] = 0 }
            val initArgs = allocArray<LongVar>(3)
            initArgs.reinterpret<IntVar>()[0] = JNI_VERSION_21
            initArgs.reinterpret<IntVar>()[1] = options.size
            initArgs[1] = optionArray.toLong()
            initArgs[2] = 0
            val vm = alloc<COpaquePointerVar>()
            val env = alloc<COpaquePointerVar>()
            when (val result = create(vm.ptr, env.ptr, initArgs)) {
                0 -> Unit
                JNI_EVERSION -> throw ServiceFailure("The Java at $home is older than 21, which a module's part needs", "")
                else -> throw ServiceFailure("The Java at $home did not start (JNI_CreateJavaVM: $result)", library)
            }
            val e = env.value!!
            val table = e.reinterpret<COpaquePointerVar>()[0]!!.reinterpret<COpaquePointerVar>()
            val findClass = table[FIND_CLASS]!!.reinterpret<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>>()
            val newGlobal = table[NEW_GLOBAL_REF]!!.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?) -> COpaquePointer?>>()
            val local = findClass(e, SERVER.cstr.ptr)
                ?: throw ServiceFailure("The module's part has no $SERVER on its class path (com.isycat:editor-module-bridge's JVM jar)", describeThrown(e, table).orEmpty())
            JvmInProcess(e, newGlobal(e, local)!!)
        }

        private fun describeThrown(env: COpaquePointer, table: CPointer<COpaquePointerVar>): String? = memScoped {
            fun <F : Function<*>> fn(index: Int) = table[index]!!.reinterpret<CFunction<F>>()
            val thrown = fn<(COpaquePointer?) -> COpaquePointer?>(EXCEPTION_OCCURRED)(env) ?: return null
            fn<(COpaquePointer?) -> Unit>(EXCEPTION_CLEAR)(env)
            val type = fn<(COpaquePointer?, COpaquePointer?) -> COpaquePointer?>(GET_OBJECT_CLASS)(env, thrown)
            val toString = fn<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> COpaquePointer?>(GET_METHOD_ID)(env, type, "toString".cstr.ptr, "()Ljava/lang/String;".cstr.ptr)
            val text = fn<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<LongVar>?) -> COpaquePointer?>(CALL_OBJECT_A)(env, thrown, toString, null)
            if (text == null) return "an exception that could not say what it is"
            val chars = fn<(COpaquePointer?, COpaquePointer?, COpaquePointer?) -> CPointer<ByteVar>?>(GET_STRING_UTF_CHARS)(env, text, null)
            val said = chars?.toKString() ?: ""
            fn<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?) -> Unit>(RELEASE_STRING_UTF_CHARS)(env, text, chars)
            said
        }

        private const val SERVER = "com/isycat/editormodule/bridge/BridgeServer"
        private const val JNI_VERSION_21 = 0x00150000
        private const val JNI_EVERSION = -3

        // Indices in JNI's function table (jni.h, struct JNINativeInterface_).
        private const val FIND_CLASS = 6
        private const val EXCEPTION_OCCURRED = 15
        private const val EXCEPTION_CLEAR = 17
        private const val NEW_GLOBAL_REF = 21
        private const val DELETE_LOCAL_REF = 23
        private const val GET_OBJECT_CLASS = 31
        private const val GET_METHOD_ID = 33
        private const val CALL_OBJECT_A = 36
        private const val GET_STATIC_METHOD_ID = 113
        private const val CALL_STATIC_OBJECT_A = 116
        private const val GET_STRING_UTF_CHARS = 169
        private const val RELEASE_STRING_UTF_CHARS = 170
        private const val GET_ARRAY_LENGTH = 171
        private const val NEW_BYTE_ARRAY = 176
        private const val GET_BYTE_ARRAY_REGION = 200
        private const val SET_BYTE_ARRAY_REGION = 208
    }
}
