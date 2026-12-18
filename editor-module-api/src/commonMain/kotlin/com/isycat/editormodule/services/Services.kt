package com.isycat.editormodule.services

/**
 * A service whose implementation lives in another runtime than the module's interface: a JVM-only compiler used by a
 * native host, a native solver used by a JVM host (docs/module-bridge.md). The module writes the interface in common
 * code, with `suspend` calls whose arguments and results are data, and this codec beside it: the client stub that turns
 * each call into a message and the dispatcher that turns a message back into the call. Plain code, no reflection, as
 * Kotlin/Native has no proxies. A codec is an `object`, so the other runtime finds it by its class name.
 */
interface ServiceCodec<S : Any> {
    /** What the service is, the same in every runtime: its interface's qualified name, by convention. */
    val id: String

    /** Raised whenever a call's message changes, so a part built against another version says so instead of misreading it. */
    val version: Int

    /** The service as the interface sees it, every call sent through [calls]. */
    fun client(calls: ServiceCalls): S

    /** Makes call [method] on [service] with [request]'s arguments, and writes its result. */
    suspend fun dispatch(service: S, method: Int, request: MessageReader, reply: MessageWriter)
}

/** Carries one call to the service's part and brings back its result, as the codec wrote and reads them. */
fun interface ServiceCalls {
    /** Throws [ServiceFailure] where the part failed. */
    suspend fun call(method: Int, request: ByteArray): ByteArray
}

/** Writes a call's arguments with [write] and reads its result with [read]: what a client stub's members call. */
suspend inline fun <T> ServiceCalls.call(method: Int, write: MessageWriter.() -> Unit, read: MessageReader.() -> T): T =
    MessageReader(call(method, MessageWriter().apply(write).toBytes())).read()

/** Where a service's implementation lives. */
sealed interface ServicePart {
    /** A trusted native library and the exported service entry point it provides to a JVM host. */
    data class Native(val library: String, val entry: String) : ServicePart

    /**
     * In a JVM: the module's jars ([classPath], with Kotlin's standard library and the host's editor-module-api) and the
     * class that implements the service, made by its constructor with no arguments. A JVM host loads it beside the
     * module; a native host starts a JVM inside itself on first use (`com.isycat:editor-module-bridge`).
     */
    data class Jvm(val classPath: List<String>, val implementation: String) : ServicePart
}

/** A call the service's part failed: its message, and the part's own stack trace in [detail]. */
class ServiceFailure(message: String, val detail: String) : Exception(message)
