package com.isycat.ditto.github

import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary

internal actual fun credentialStore(name: String, account: String, schema: String): CredentialStore? = try {
    when {
        Platform.isWindows() -> WindowsStore("$name ($account)", account)
        Platform.isMac() -> MacStore(name, account)
        else -> LinuxStore(name, account, schema)
    }
} catch (_: UnsatisfiedLinkError) {
    null
}

private class WindowsStore(target: String, private val account: String) : CredentialStore {
    private interface Advapi : StdCallLibrary {
        fun CredReadW(target: WString, type: Int, flags: Int, credential: PointerByReference): Boolean

        fun CredWriteW(credential: Pointer, flags: Int): Boolean

        fun CredDeleteW(target: WString, type: Int, flags: Int): Boolean

        fun CredFree(credential: Pointer)
    }

    private val system = Native.load("advapi32", Advapi::class.java)
    private val target = WString(target)

    override fun read(): String? {
        val found = PointerByReference()
        if (!system.CredReadW(target, GENERIC, 0, found)) return null
        val credential = found.value
        return try {
            credential.getPointer(BLOB).getByteArray(0, credential.getInt(BLOB_SIZE)).decodeToString()
        } finally {
            system.CredFree(credential)
        }
    }

    override fun write(value: String?): Boolean {
        if (value == null) return system.CredDeleteW(target, GENERIC, 0) || Native.getLastError() == NOT_FOUND
        val bytes = value.encodeToByteArray()
        val blob = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
        val named = wide(target.toString())
        val user = wide(account)
        val credential = Memory(SIZE).apply {
            clear()
            setInt(TYPE, GENERIC)
            setPointer(TARGET, named)
            setInt(BLOB_SIZE, bytes.size)
            setPointer(BLOB, blob)
            setInt(PERSIST, THIS_COMPUTER)
            setPointer(USER, user)
        }
        return system.CredWriteW(credential, 0)
    }

    private fun wide(text: String) = Memory((text.length + 1L) * Native.WCHAR_SIZE).apply { setWideString(0, text) }

    /** Where CREDENTIALW of wincred.h has its fields, on 64-bit Windows. */
    private companion object {
        const val TYPE = 4L
        const val TARGET = 8L
        const val BLOB_SIZE = 32L
        const val BLOB = 40L
        const val PERSIST = 48L
        const val USER = 72L
        const val SIZE = 80L
        const val GENERIC = 1

        /** CRED_PERSIST_LOCAL_MACHINE: for this person, on this computer, past signing out of it. */
        const val THIS_COMPUTER = 2
        const val NOT_FOUND = 1168
    }
}

private class MacStore(name: String, account: String) : CredentialStore {
    // As macOS declares them.
    private interface Security : Library {
        fun SecKeychainFindGenericPassword(
            keychain: Pointer?,
            serviceLength: Int,
            service: ByteArray,
            accountLength: Int,
            account: ByteArray,
            length: IntByReference?,
            data: PointerByReference?,
            item: PointerByReference?,
        ): Int

        fun SecKeychainAddGenericPassword(
            keychain: Pointer?,
            serviceLength: Int,
            service: ByteArray,
            accountLength: Int,
            account: ByteArray,
            length: Int,
            data: ByteArray,
            item: PointerByReference?,
        ): Int

        fun SecKeychainItemModifyAttributesAndData(item: Pointer, attributes: Pointer?, length: Int, data: ByteArray): Int

        fun SecKeychainItemDelete(item: Pointer): Int

        fun SecKeychainItemFreeContent(attributes: Pointer?, data: Pointer): Int
    }

    private interface CoreFoundation : Library {
        fun CFRelease(held: Pointer)
    }

    private val security = Native.load("Security", Security::class.java)
    private val foundation = Native.load("CoreFoundation", CoreFoundation::class.java)
    private val service = name.encodeToByteArray()
    private val account = account.encodeToByteArray()

    override fun read(): String? {
        val length = IntByReference()
        val data = PointerByReference()
        if (security.SecKeychainFindGenericPassword(null, service.size, service, account.size, account, length, data, null) !=
            DONE
        ) {
            return null
        }
        return try {
            data.value.getByteArray(0, length.value).decodeToString()
        } finally {
            security.SecKeychainItemFreeContent(null, data.value)
        }
    }

    override fun write(value: String?): Boolean {
        val found = PointerByReference()
        val bytes = value?.encodeToByteArray()
        return when (security.SecKeychainFindGenericPassword(null, service.size, service, account.size, account, null, null, found)) {
            DONE -> try {
                DONE == if (bytes == null) {
                    security.SecKeychainItemDelete(found.value)
                } else {
                    security.SecKeychainItemModifyAttributesAndData(found.value, null, bytes.size, bytes)
                }
            } finally {
                foundation.CFRelease(found.value)
            }
            NOT_FOUND -> bytes == null || added(bytes)
            else -> false
        }
    }

    private fun added(bytes: ByteArray) =
        DONE == security.SecKeychainAddGenericPassword(null, service.size, service, account.size, account, bytes.size, bytes, null)

    private companion object {
        const val DONE = 0
        const val NOT_FOUND = -25300
    }
}

/** The Secret Service through libsecret, which every desktop that has the one has the other of. */
private class LinuxStore(private val name: String, private val account: String, schema: String) : CredentialStore {
    private val store = function("secret_password_store_sync")
    private val lookup = function("secret_password_lookup_sync")
    private val clear = function("secret_password_clear_sync")
    private val free = function("secret_password_free")
    private val freeError = Function.getFunction("glib-2.0", "g_error_free")

    // SecretSchema of secret-schema.h: its name, flags, 32 attributes of a name and a type, and what it reserves.
    private val attribute = text(ATTRIBUTE)
    private val schemaName = text(schema)
    private val layout = Memory(SCHEMA_SIZE).apply {
        clear()
        setPointer(0, schemaName)
        setPointer(ATTRIBUTES, attribute)
    }

    override fun read(): String? = asked { error ->
        lookup.invokePointer(arrayOf(layout, null, error, ATTRIBUTE, account, null))
    }?.let { found ->
        try {
            found.getString(0, "UTF-8")
        } finally {
            free.invokeVoid(arrayOf(found))
        }
    }

    override fun write(value: String?): Boolean = asked { error ->
        if (value == null) {
            clear.invokeInt(arrayOf(layout, null, error, ATTRIBUTE, account, null))
        } else {
            store.invokeInt(arrayOf(layout, "default", name, value, null, error, ATTRIBUTE, account, null))
        }
        true
    } == true

    /** What [ask] gives; null where the store says an error, as where there is none or it stays locked. */
    private fun <T> asked(ask: (PointerByReference) -> T?): T? {
        val error = PointerByReference()
        val answer = ask(error)
        val failed = error.value ?: return answer
        freeError.invokeVoid(arrayOf(failed))
        return null
    }

    private fun function(called: String) = Function.getFunction("libsecret-1.so.0", called, Function.C_CONVENTION, "UTF-8")

    private fun text(of: String) = Memory(of.length + 1L).apply { setString(0, of) }

    private companion object {
        const val ATTRIBUTE = "account"
        const val ATTRIBUTES = 16L
        const val SCHEMA_SIZE = 16L + 32 * 16 + 8 * 8
    }
}
