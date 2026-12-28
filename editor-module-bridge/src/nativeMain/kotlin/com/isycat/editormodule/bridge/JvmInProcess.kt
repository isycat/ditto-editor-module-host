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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.newFixedThreadPoolContext
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import toolkit.shell.ProgramEnd
import kotlin.concurrent.AtomicLong

// In a native host a JVM part runs in the JVM started inside the process (JvmInProcess), its calls carried as bytes.
internal actual fun <S : Any> jvmPart(codec: ServiceCodec<S>, part: ServicePart.Jvm, javaHome: String?, options: List<String>, added: List<String>): S {
    val codecClass = checkNotNull(codec::class.qualifiedName) { "${codec.id}'s codec has no class name" }
    val opening = BridgeMessages.Opening(codecClass, codec.id, codec.version, part.implementation, part.classPath)
    val opened = Mutex()
    var handle = -1
    return codec.client(
        ServiceCalls { method, request ->
            val jvm = withContext(JvmInProcess.calls) { JvmInProcess.started(javaHome, part.classPath, options, added) }
            val at = opened.withLock {
                if (handle < 0) handle = withContext(JvmInProcess.calls) { BridgeMessages.handle(BridgeMessages.result(jvm.open(BridgeMessages.opening(opening)))) }
                handle
            }
            BridgeMessages.result(jvm.call(at, method, request))
        },
    )
}

/**
 * A JVM inside this process, through JNI's invocation interface: its library loaded from a Java home ([JvmLibrary]),
 * `JNI_CreateJavaVM` called with the first part's class path, and [BridgeServer]'s methods called through the JNI
 * function table, which needs no headers. A process holds one JVM. Its calls run on the bridge's threads ([calls]), each
 * attached to the JVM, several at once; a call whose caller is cancelled is cancelled in the JVM too, and its caller
 * waits for it no longer.
 */
internal class JvmInProcess private constructor(private val vm: COpaquePointer, private val server: COpaquePointer) {
    private val openMethod = method(env(), server, "open", "([B)[B")
    private val callMethod = method(env(), server, "call", "(IIJ[B)[B")
    private val cancelMethod = method(env(), server, "cancel", "(J)V")

    fun open(request: ByteArray): ByteArray = callServer(env(), openMethod, 1, request) { }

    /** Call [method] of service [handle]: run on [calls]; cancelled, the JVM is told and its reply is not waited for. */
    suspend fun call(handle: Int, method: Int, request: ByteArray): ByteArray {
        val id = ids.incrementAndGet()
        val running = GlobalScope.async(calls) {
            callServer(env(), callMethod, 4, request) { arguments ->
                arguments[0] = handle.toLong()
                arguments[1] = method.toLong()
                arguments[2] = id
            }
        }
        try {
            return running.await()
        } catch (cancelled: CancellationException) {
            if (!running.isCompleted) withContext(NonCancellable + cancels) { cancel(id) }
            throw cancelled
        }
    }

    private fun cancel(id: Long) = memScoped {
        val env = env()
        val arguments = allocArray<LongVar>(1)
        arguments[0] = id
        fn<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<LongVar>?) -> Unit>(env, CALL_STATIC_VOID_A)(env, server, cancelMethod, arguments)
        describeThrown(env)
        Unit
    }

    /** This thread's JNI environment: the thread attached to the JVM, as a daemon, the first time it calls. */
    private fun env(): COpaquePointer = memScoped {
        val invoke = vm.reinterpret<COpaquePointerVar>()[0]!!.reinterpret<COpaquePointerVar>()
        val attach = invoke[ATTACH_CURRENT_THREAD_AS_DAEMON]!!.reinterpret<CFunction<(COpaquePointer?, CPointer<COpaquePointerVar>?, COpaquePointer?) -> Int>>()
        val env = alloc<COpaquePointerVar>()
        val result = attach(vm, env.ptr, null)
        if (result != 0) throw ServiceFailure("The bridge's thread could not join its JVM (AttachCurrentThreadAsDaemon: $result)", "")
        env.value!!
    }

    /** Calls static [method] of the server, of [count] arguments, [request] the last, after those [before] sets. */
    private fun callServer(env: COpaquePointer, method: COpaquePointer, count: Int, request: ByteArray, before: (CPointer<LongVar>) -> Unit): ByteArray = memScoped {
        val array = bytesToJava(env, request)
        // jvalue[]: eight bytes each; an int is the low four, which a little-endian long write puts there.
        val arguments = allocArray<LongVar>(count)
        before(arguments)
        arguments[count - 1] = array.toLong()
        val reply = fn<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<LongVar>?) -> COpaquePointer?>(env, CALL_STATIC_OBJECT_A)(env, server, method, arguments)
        deleteLocal(env, array)
        describeThrown(env)?.let { throw ServiceFailure("the bridge's JVM threw as it was called", it) }
        val bytes = bytesFromJava(env, checkNotNull(reply))
        deleteLocal(env, reply)
        bytes
    }

    private fun bytesToJava(env: COpaquePointer, bytes: ByteArray): COpaquePointer {
        val array = checkNotNull(fn<(COpaquePointer?, Int) -> COpaquePointer?>(env, NEW_BYTE_ARRAY)(env, bytes.size)) { "the bridge's JVM has no memory" }
        if (bytes.isNotEmpty()) bytes.usePinned {
            fn<(COpaquePointer?, COpaquePointer?, Int, Int, CPointer<ByteVar>?) -> Unit>(env, SET_BYTE_ARRAY_REGION)(env, array, 0, bytes.size, it.addressOf(0))
        }
        return array
    }

    private fun bytesFromJava(env: COpaquePointer, array: COpaquePointer): ByteArray {
        val size = fn<(COpaquePointer?, COpaquePointer?) -> Int>(env, GET_ARRAY_LENGTH)(env, array)
        val bytes = ByteArray(size)
        if (size > 0) bytes.usePinned {
            fn<(COpaquePointer?, COpaquePointer?, Int, Int, CPointer<ByteVar>?) -> Unit>(env, GET_BYTE_ARRAY_REGION)(env, array, 0, size, it.addressOf(0))
        }
        return bytes
    }

    private fun method(env: COpaquePointer, type: COpaquePointer, name: String, signature: String): COpaquePointer = memScoped {
        fn<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> COpaquePointer?>(env, GET_STATIC_METHOD_ID)(env, type, name.cstr.ptr, signature.cstr.ptr)
            ?: throw ServiceFailure("the bridge's JVM has no $SERVER.$name$signature", describeThrown(env).orEmpty())
    }

    private fun deleteLocal(env: COpaquePointer, reference: COpaquePointer) = fn<(COpaquePointer?, COpaquePointer?) -> Unit>(env, DELETE_LOCAL_REF)(env, reference)

    companion object {
        /**
         * The threads calls run on, each made as a call finds none free and attached to the JVM as it first calls: as many
         * calls at once. Some calls end only as what they wait for happens (the next read of a build), and each holds its
         * thread till then, so there are many: with 4, two such calls and two analyses held every quick call back.
         */
        val calls = newFixedThreadPoolContext(CALLS, "module bridge")

        /** The thread cancels are sent on, so one reaches the JVM while every thread of [calls] waits on a call. */
        private val cancels = newSingleThreadContext("module bridge cancels")

        private const val CALLS = 64

        private val ids = AtomicLong(0)

        private val starting = Mutex()

        // Guarded by [starting].
        private var made: JvmInProcess? = null

        /**
         * The process's JVM, started on the first call with [classPath] (the server's classes among it) and [options], the
         * jars [added] then put at the end of its class path; on [calls]. A later call's are those it was started with.
         */
        suspend fun started(javaHome: String?, classPath: List<String>, options: List<String>, added: List<String>): JvmInProcess = starting.withLock {
            made ?: start(javaHome, classPath, options, added).also { made = it }
        }

        private fun start(javaHome: String?, classPath: List<String>, given: List<String>, added: List<String>): JvmInProcess = memScoped {
            val home = javaHome ?: JvmLibrary.homeAsTerminal()
                ?: throw ServiceFailure("No Java found to run a module's part in: set JAVA_HOME, or put java on the path", "")
            val library = JvmLibrary.libraryIn(home)
            val create = JvmLibrary.load(library, "JNI_CreateJavaVM")
                .reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?) -> Int>>()
            val options = listOf("-Djava.class.path=${classPath.joinToString(JvmLibrary.PATH_SEPARATOR)}", "-Xss4m") + given
            // JavaVMOption { char* optionString; void* extraInfo }[]; JavaVMInitArgs { jint version; jint nOptions; JavaVMOption* options; jboolean ignoreUnrecognized }.
            val optionArray = allocArray<LongVar>(options.size * 2)
            options.forEachIndexed { i, text -> optionArray[i * 2] = text.cstr.ptr.toLong(); optionArray[i * 2 + 1] = 0 }
            val initArgs = allocArray<LongVar>(3)
            initArgs.reinterpret<IntVar>()[0] = JNI_VERSION_21
            initArgs.reinterpret<IntVar>()[1] = options.size
            initArgs[1] = optionArray.toLong()
            initArgs[2] = 0
            // Its threads run until the process ends, those of a Java window among them, which draws.
            ProgramEnd.threadsRunOn()
            val vm = alloc<COpaquePointerVar>()
            val env = alloc<COpaquePointerVar>()
            when (val result = create(vm.ptr, env.ptr, initArgs)) {
                0 -> Unit
                JNI_EVERSION -> throw ServiceFailure("The Java at $home is older than 21, which a module's part needs", "")
                else -> throw ServiceFailure("The Java at $home did not start (JNI_CreateJavaVM: $result)", library)
            }
            val e = env.value!!
            if (added.isNotEmpty()) addToClassPath(vm.value!!, e, classPath, added)
            val findClass = fn<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>(e, FIND_CLASS)
            val newGlobal = fn<(COpaquePointer?, COpaquePointer?) -> COpaquePointer?>(e, NEW_GLOBAL_REF)
            val local = findClass(e, SERVER.cstr.ptr)
                ?: throw ServiceFailure("The module's part has no $SERVER on its class path (com.isycat:editor-module-bridge's JVM jar)", describeThrown(e).orEmpty())
            JvmInProcess(vm.value!!, newGlobal(e, local)!!)
        }

        /**
         * Puts the jars [added] at the end of the class path of the JVM just started with [classPath], through the JVM's
         * tool interface (JVMTI's AddToSystemClassLoaderSearch), and says so in `java.class.path`, which that leaves as
         * it was and what runs there reads its class path from.
         */
        private fun addToClassPath(vm: COpaquePointer, env: COpaquePointer, classPath: List<String>, added: List<String>) = memScoped {
            val tools = alloc<COpaquePointerVar>()
            val getEnv = vm.reinterpret<COpaquePointerVar>()[0]!!.reinterpret<COpaquePointerVar>()[GET_ENV]!!
                .reinterpret<CFunction<(COpaquePointer?, CPointer<COpaquePointerVar>?, Int) -> Int>>()
            val got = getEnv(vm, tools.ptr, JVMTI_VERSION_1_2)
            if (got != 0) throw ServiceFailure("The module's JVM has no tool interface to add jars to its class path (GetEnv: $got)", "")
            for (jar in added) {
                val result = fn<(COpaquePointer?, CPointer<ByteVar>?) -> Int>(tools.value!!, ADD_TO_SYSTEM_CLASS_LOADER_SEARCH)(tools.value, jar.cstr.ptr)
                if (result != 0) throw ServiceFailure("The module's JVM did not take $jar on its class path (AddToSystemClassLoaderSearch: $result)", "")
            }
            fun string(text: String) = fn<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>(env, NEW_STRING_UTF)(env, text.cstr.ptr)
            val system = fn<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>(env, FIND_CLASS)(env, "java/lang/System".cstr.ptr)
            val setProperty = fn<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> COpaquePointer?>(env, GET_STATIC_METHOD_ID)(
                env, system, "setProperty".cstr.ptr, "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;".cstr.ptr,
            )
            val arguments = allocArray<LongVar>(2)
            arguments[0] = string("java.class.path").toLong()
            arguments[1] = string((classPath + added).joinToString(JvmLibrary.PATH_SEPARATOR)).toLong()
            fn<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<LongVar>?) -> COpaquePointer?>(env, CALL_STATIC_OBJECT_A)(env, system, setProperty, arguments)
            describeThrown(env)?.let { throw ServiceFailure("The module's JVM did not take its class path", it) }
        }

        /** Function [index] of [env]'s JNI function table. */
        private fun <F : Function<*>> fn(env: COpaquePointer, index: Int) =
            env.reinterpret<COpaquePointerVar>()[0]!!.reinterpret<COpaquePointerVar>()[index]!!.reinterpret<CFunction<F>>()

        /** The exception pending in [env]'s thread, as its toString, cleared; null where none is. */
        private fun describeThrown(env: COpaquePointer): String? = memScoped {
            fun <F : Function<*>> fn(index: Int) = fn<F>(env, index)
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

        // Index in the JavaVM's invocation table (jni.h, struct JNIInvokeInterface_).
        private const val GET_ENV = 6
        private const val ATTACH_CURRENT_THREAD_AS_DAEMON = 7

        // The tool interface (jvmti.h): its version, and the index in its function table (struct jvmtiInterface_1_).
        private const val JVMTI_VERSION_1_2 = 0x30010200
        private const val ADD_TO_SYSTEM_CLASS_LOADER_SEARCH = 150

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
        private const val CALL_STATIC_VOID_A = 143
        private const val NEW_STRING_UTF = 167
        private const val GET_STRING_UTF_CHARS = 169
        private const val RELEASE_STRING_UTF_CHARS = 170
        private const val GET_ARRAY_LENGTH = 171
        private const val NEW_BYTE_ARRAY = 176
        private const val GET_BYTE_ARRAY_REGION = 200
        private const val SET_BYTE_ARRAY_REGION = 208
    }
}
