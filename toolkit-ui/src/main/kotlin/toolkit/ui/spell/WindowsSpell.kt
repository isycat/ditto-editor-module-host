package toolkit.ui.spell

import org.lwjgl.system.Library
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID
import java.util.concurrent.ConcurrentHashMap

/**
 * The Windows Spell Checking API (spellcheck.h, Windows 8 and later): the checker the system's own programs use, in the
 * person's language, whose user dictionary every program of theirs shares, so a word added here is right in them too.
 * COM objects called through their tables: `ISpellCheckerFactory` made by `CoCreateInstance`, its `ISpellChecker` made
 * for the user's locale. Every thread that calls joins COM's multithreaded apartment first.
 */
internal class WindowsChecker private constructor(private val ole: Calls, internal val checker: Long) : SpellChecker {
    override val name = "Windows Spell Checking"

    @Synchronized
    override fun misspelled(word: String): Boolean {
        ole.join()
        return MemoryStack.stackPush().use { stack ->
            val errors = stack.mallocPointer(1)
            if (ole.call(checker, ComMethod.CHECK, MemoryUtil.memAddress(stack.UTF16(word)), MemoryUtil.memAddress(errors)) < 0L) return false
            val enumerator = errors.get(0)
            if (enumerator == MemoryUtil.NULL) return false
            val error = stack.mallocPointer(1)
            // S_OK (0): there is an error in it; S_FALSE (1): none.
            val found = ole.call(enumerator, ComMethod.NEXT_ERROR, MemoryUtil.memAddress(error)).toInt() == 0
            if (found) ole.release(error.get(0))
            ole.release(enumerator)
            found
        }
    }

    @Synchronized
    override fun suggestions(word: String, limit: Int): List<String> {
        ole.join()
        return MemoryStack.stackPush().use { stack ->
            val strings = stack.mallocPointer(1)
            if (ole.call(checker, ComMethod.SUGGEST, MemoryUtil.memAddress(stack.UTF16(word)), MemoryUtil.memAddress(strings)) < 0L) return emptyList()
            val enumerator = strings.get(0)
            if (enumerator == MemoryUtil.NULL) return emptyList()
            val found = ArrayList<String>()
            val one = stack.mallocPointer(1)
            val fetched = stack.mallocInt(1)
            while (found.size < limit && ole.call(enumerator, ComMethod.NEXT_STRING, 1L, MemoryUtil.memAddress(one), MemoryUtil.memAddress(fetched)).toInt() == 0 && fetched.get(0) == 1) {
                val text = one.get(0)
                if (text != MemoryUtil.NULL) {
                    found += MemoryUtil.memUTF16(text)
                    ole.free(text)
                }
            }
            ole.release(enumerator)
            found
        }
    }

    @Synchronized
    override fun addToDictionary(word: String) {
        ole.join()
        MemoryStack.stackPush().use { stack -> ole.call(checker, ComMethod.ADD, MemoryUtil.memAddress(stack.UTF16(word))) }
    }

    /** The COM calls, by the system libraries' functions and by an object's table. */
    internal class Calls {
        private val ole32 = Library.loadNative(WindowsChecker::class.java, "org.lwjgl", "ole32")
        private val kernel = Library.loadNative(WindowsChecker::class.java, "org.lwjgl", "kernel32")
        private val coInitialize = function(ole32, "CoInitializeEx", INT, POINTER, UINT)
        private val create = function(ole32, "CoCreateInstance", INT, POINTER, POINTER, UINT, POINTER, POINTER)
        private val taskFree = function(ole32, "CoTaskMemFree", VOID, POINTER)
        val localeName = function(kernel, "GetUserDefaultLocaleName", INT, POINTER, INT)
        private val joined = ThreadLocal<Boolean>()
        private val methods = ConcurrentHashMap<Pair<Long, List<NativeFunction.Type>>, NativeFunction>()

        private fun function(library: org.lwjgl.system.SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) =
            NativeFunction(library.getFunctionAddress(name).also { check(it != MemoryUtil.NULL) { "no $name" } }, returns, *arguments)

        /** Joins COM's multithreaded apartment, once for the calling thread. */
        fun join() {
            if (joined.get() == true) return
            // S_OK, S_FALSE (already joined) and RPC_E_CHANGED_MODE (joined as another kind) all leave COM usable here.
            coInitialize.call(MemoryUtil.NULL, COINIT_MULTITHREADED)
            joined.set(true)
        }

        /** [method] of the COM object at [objectAddress], called with the object first and then [arguments]: its HRESULT. */
        fun call(objectAddress: Long, method: ComMethod, vararg arguments: Long): Long {
            val values = method.arguments(objectAddress, arguments)
            val address = MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(objectAddress) + method.slot * 8L)
            return methods.getOrPut(address to method.shape) { NativeFunction(address, INT, *method.shape.toTypedArray()) }.call(*values)
        }

        fun release(objectAddress: Long) {
            if (objectAddress != MemoryUtil.NULL) NativeFunction(MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(objectAddress) + RELEASE * 8L), ULONG, POINTER).call(objectAddress)
        }

        fun free(address: Long) {
            taskFree.call(address)
        }

        /** A new object of class [clsid] as interface [iid], or 0. */
        fun make(clsid: ByteArray, iid: ByteArray): Long = MemoryStack.stackPush().use { stack ->
            val clsidBytes = stack.malloc(16).put(clsid).flip()
            val iidBytes = stack.malloc(16).put(iid).flip()
            val made = stack.mallocPointer(1)
            val result = create.call(MemoryUtil.memAddress(clsidBytes), MemoryUtil.NULL, CLSCTX_INPROC_SERVER, MemoryUtil.memAddress(iidBytes), MemoryUtil.memAddress(made)).toInt()
            if (result < 0) MemoryUtil.NULL else made.get(0)
        }
    }

    companion object {
        private const val COINIT_MULTITHREADED = 0L
        private const val CLSCTX_INPROC_SERVER = 1L

        // IUnknown's table: QueryInterface, AddRef, Release; each interface's own methods follow.
        private const val RELEASE = 2

        /** SpellCheckerFactory {7AB36653-1796-484B-BDFA-E74F1DB7C1DC}, as a GUID lies in memory. */
        internal val CLSID_SPELL_CHECKER_FACTORY = guid(0x7AB36653, 0x1796, 0x484B, 0xBD, 0xFA, 0xE7, 0x4F, 0x1D, 0xB7, 0xC1, 0xDC)

        /** ISpellCheckerFactory {8E018A9D-2415-4677-BF08-794EA61F94BB}. */
        internal val IID_SPELL_CHECKER_FACTORY = guid(0x8E018A9DL.toInt(), 0x2415, 0x4677, 0xBF, 0x08, 0x79, 0x4E, 0xA6, 0x1F, 0x94, 0xBB)

        internal fun guid(a: Int, b: Int, c: Int, vararg d: Int): ByteArray {
            val bytes = ByteArray(16)
            for (i in 0 until 4) bytes[i] = (a ushr (8 * i)).toByte()
            for (i in 0 until 2) bytes[4 + i] = (b ushr (8 * i)).toByte()
            for (i in 0 until 2) bytes[6 + i] = (c ushr (8 * i)).toByte()
            for (i in 0 until 8) bytes[8 + i] = d[i].toByte()
            return bytes
        }

        /**
         * The checker for the user's locale (`en-US` where theirs has none), or null where the API is not there (before
         * Windows 8) or no language has a checker.
         */
        fun open(): WindowsChecker? {
            val calls = Calls()
            calls.join()
            val factory = calls.make(CLSID_SPELL_CHECKER_FACTORY, IID_SPELL_CHECKER_FACTORY)
            if (factory == MemoryUtil.NULL) return null
            val locale = MemoryStack.stackPush().use { stack ->
                val buffer = stack.malloc(2 * 85)
                if (calls.localeName.call(MemoryUtil.memAddress(buffer), 85L) > 0L) MemoryUtil.memUTF16(MemoryUtil.memAddress(buffer)) else "en-US"
            }
            for (language in listOf(locale, locale.substringBefore('-'), "en-US").distinct()) {
                val checker = MemoryStack.stackPush().use { stack ->
                    val supported = stack.mallocInt(1)
                    val text = MemoryUtil.memAddress(stack.UTF16(language))
                    if (calls.call(factory, ComMethod.IS_SUPPORTED, text, MemoryUtil.memAddress(supported)) < 0L || supported.get(0) == 0) return@use MemoryUtil.NULL
                    val made = stack.mallocPointer(1)
                    if (calls.call(factory, ComMethod.CREATE_SPELL_CHECKER, text, MemoryUtil.memAddress(made)) < 0L) MemoryUtil.NULL else made.get(0)
                }
                if (checker != MemoryUtil.NULL) return WindowsChecker(calls, checker)
            }
            return null
        }
    }
}

/**
 * The COM methods called, as spellcheck.h declares them: the slot in the object's table (IUnknown's three first) and the
 * parameters after the object itself, so a call with another count of arguments fails at once, on every system, not in
 * the native call.
 */
internal enum class ComMethod(val slot: Int, vararg val parameters: NativeFunction.Type) {
    /** ISpellCheckerFactory::IsSupported(languageTag, BOOL*) */
    IS_SUPPORTED(4, POINTER, POINTER),
    /** ISpellCheckerFactory::CreateSpellChecker(languageTag, ISpellChecker**) */
    CREATE_SPELL_CHECKER(5, POINTER, POINTER),
    /** ISpellChecker::Check(text, IEnumSpellingError**) */
    CHECK(4, POINTER, POINTER),
    /** ISpellChecker::Suggest(word, IEnumString**) */
    SUGGEST(5, POINTER, POINTER),
    /** ISpellChecker::Add(word) */
    ADD(6, POINTER),
    /** IEnumSpellingError::Next(ISpellingError**) */
    NEXT_ERROR(3, POINTER),
    /** IEnumString::Next(celt, LPOLESTR*, ULONG* fetched) */
    NEXT_STRING(3, UINT, POINTER, POINTER);

    /** The parameters the native call takes: the object, then [parameters]. */
    val shape: List<NativeFunction.Type> = listOf(POINTER) + parameters

    /** The arguments of a call on [objectAddress]: it first, then [given], which must be one for each parameter. */
    fun arguments(objectAddress: Long, given: LongArray): LongArray {
        require(given.size == parameters.size) { "$name takes ${parameters.size} arguments after the object, not ${given.size}" }
        return LongArray(given.size + 1) { if (it == 0) objectAddress else given[it - 1] }
    }
}
