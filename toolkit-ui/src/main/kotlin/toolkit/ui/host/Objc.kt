package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.macosx.MacOSXLibrary
import org.lwjgl.system.macosx.ObjCRuntime
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeCallback
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Objective-C messages on macOS, sent through objc_msgSend called with each message's own C shape (libffi), as Apple
 * requires of it: Metal, Core Animation and AppKit, which LWJGL binds no Java methods for. Arguments are [Arg]s, each its
 * C type and its value as a Long ([NativeFunction]'s); nothing here returns a structure by value, which objc_msgSend's
 * x86-64 shape does not return.
 */
internal object Objc {
    /** An argument of a message: its C type and its value ([NativeFunction]'s Long). */
    class Arg(val type: Type, val value: Long)

    fun id(value: Long) = Arg(Type.POINTER, value)
    fun long(value: Long) = Arg(Type.LONG, value)
    fun bool(value: Boolean) = Arg(Type.BYTE, if (value) 1L else 0L)
    fun double(value: Double) = Arg(Type.DOUBLE, value.toRawBits())

    /** A CGSize or CGPoint by value, from its two doubles where [address] holds them. */
    fun twoDoubles(address: Long) = Arg(Type.TWO_DOUBLES, address)

    /** A CGRect by value, from its four doubles where [address] holds them. */
    fun fourDoubles(address: Long) = Arg(Type.FOUR_DOUBLES, address)

    private val msgSend: Long by lazy {
        LwjglSetup.ensure()
        ObjCRuntime.getLibrary().getFunctionAddress("objc_msgSend").also { check(it != 0L) { "no objc_msgSend" } }
    }

    private val shapes = ConcurrentHashMap<List<Type>, NativeFunction>()

    /** Sends [selector] to [receiver] with [arguments]; its result as [returns] has it (0 for none). */
    fun send(returns: Type, receiver: Long, selector: String, vararg arguments: Arg): Long {
        val shape = listOf(returns, Type.POINTER, Type.POINTER) + arguments.map { it.type }
        val function = shapes.getOrPut(shape) { NativeFunction(msgSend, returns, *shape.drop(1).toTypedArray()) }
        return function.call(receiver, sel(selector), *arguments.map { it.value }.toLongArray())
    }

    /** Sends [selector], whose result is an object (an id) or a pointer. */
    fun obj(receiver: Long, selector: String, vararg arguments: Arg): Long = send(Type.POINTER, receiver, selector, *arguments)

    /** Sends [selector], which returns nothing. */
    fun call(receiver: Long, selector: String, vararg arguments: Arg) {
        send(Type.VOID, receiver, selector, *arguments)
    }

    /** Sends [selector], whose result is an NSUInteger or NSInteger. */
    fun integer(receiver: Long, selector: String, vararg arguments: Arg): Long = send(Type.LONG, receiver, selector, *arguments)

    /** Sends [selector], whose result is a CGFloat (a double on 64-bit macOS). */
    fun double(receiver: Long, selector: String, vararg arguments: Arg): Double =
        java.lang.Double.longBitsToDouble(send(Type.DOUBLE, receiver, selector, *arguments))

    private val selectors = ConcurrentHashMap<String, Long>()

    fun sel(name: String): Long = selectors.getOrPut(name) { ObjCRuntime.sel_registerName(name) }

    /** The class [name], loading [framework] first where its classes are not yet registered. */
    fun cls(name: String, framework: String? = null): Long {
        framework?.let(::load)
        return ObjCRuntime.objc_getClass(name).also { check(it != 0L) { "no Objective-C class $name" } }
    }

    private val frameworks = ConcurrentHashMap<String, MacOSXLibrary>()

    /** [name]'s framework (Metal, QuartzCore, ...), loaded once: its C functions are looked up in it. */
    fun load(name: String): MacOSXLibrary = frameworks.getOrPut(name) {
        LwjglSetup.ensure()
        MacOSXLibrary.create("/System/Library/Frameworks/$name.framework/$name")
    }

    fun retain(obj: Long): Long = if (obj == 0L) 0L else obj(obj, "retain")

    fun release(obj: Long) {
        if (obj != 0L) call(obj, "release")
    }

    private val libobjc by lazy { ObjCRuntime.getLibrary() }
    private val poolPush by lazy { NativeFunction(libobjc.getFunctionAddress("objc_autoreleasePoolPush"), Type.POINTER) }
    private val poolPop by lazy { NativeFunction(libobjc.getFunctionAddress("objc_autoreleasePoolPop"), Type.VOID, Type.POINTER) }

    /** Runs [work] in an autorelease pool of its own, which lets go of the objects it was handed autoreleased as it ends. */
    fun <T> pool(work: () -> T): T {
        val pool = poolPush.call()
        try {
            return work()
        } finally {
            poolPop.call(pool)
        }
    }

    /** An NSString of [text], autoreleased. */
    fun string(text: String): Long = MemoryStack.stackPush().use { stack ->
        obj(cls("NSString"), "stringWithUTF8String:", id(org.lwjgl.system.MemoryUtil.memAddress(stack.UTF8(text))))
    }

    /** libSystem: Grand Central Dispatch and the blocks runtime. */
    private val system by lazy {
        LwjglSetup.ensure()
        MacOSXLibrary.create("/usr/lib/libSystem.B.dylib")
    }

    private val dispatchAsync by lazy { NativeFunction(system.getFunctionAddress("dispatch_async_f"), Type.VOID, Type.POINTER, Type.POINTER, Type.POINTER) }

    /** The main queue, dispatch_get_main_queue() being the address of this. */
    private val mainQueue by lazy { system.getFunctionAddress("_dispatch_main_q").also { check(it != 0L) { "no main dispatch queue" } } }

    private val queued = ConcurrentHashMap<Long, () -> Unit>()
    private val queueCount = AtomicLong()

    /** dispatch_function_t: runs the work queued under its context, in an autorelease pool. Kept as long as the program runs. */
    private val runQueued by lazy {
        NativeCallback(Type.VOID, Type.POINTER) { (context) ->
            queued.remove(context)?.let { work -> pool(work) }
            0L
        }
    }

    /**
     * Runs [work] on the application's main thread (AppKit's, where AWT runs Cocoa's event loop), later, after what was
     * put there before it: AppKit's calls that must be made there.
     */
    fun onMain(work: () -> Unit) {
        val context = queueCount.incrementAndGet()
        queued[context] = work
        dispatchAsync.call(mainQueue, context, runQueued.address)
    }

    /**
     * A block (a closure Objective-C takes as an argument) calling [invoke], a C function whose first argument is the block
     * itself, then the block's own; [signature] its Objective-C type encoding. A global block, which the runtime never
     * copies or frees: its memory is the caller's, freed with [freeBlock] once nothing holds the block.
     */
    fun block(invoke: Long, signature: String): Long = toolkit.lwjgl.ObjcBlock.global(invoke, signature)

    fun freeBlock(block: Long) = toolkit.lwjgl.ObjcBlock.free(block)
}
