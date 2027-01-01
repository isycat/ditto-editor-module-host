@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto.github

import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toCValues
import kotlinx.cinterop.value
import platform.CoreFoundation.CFRelease
import platform.Security.SecKeychainAddGenericPassword
import platform.Security.SecKeychainFindGenericPassword
import platform.Security.SecKeychainItemDelete
import platform.Security.SecKeychainItemFreeContent
import platform.Security.SecKeychainItemModifyAttributesAndData
import platform.Security.SecKeychainItemRefVar
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess

internal actual fun credentialStore(name: String, account: String, schema: String): CredentialStore? = Keychain(name, account)

/** The person's login keychain, whose calls take texts by their length in bytes. */
private class Keychain(name: String, account: String) : CredentialStore {
    private val service = name.encodeToByteArray()
    private val account = account.encodeToByteArray()

    override fun read(): String? = memScoped {
        val length = alloc<UIntVar>()
        val data = alloc<COpaquePointerVar>()
        val answer = SecKeychainFindGenericPassword(
            null, service.size.convert(), service.toCValues(), account.size.convert(), account.toCValues(), length.ptr, data.ptr, null,
        )
        if (answer != errSecSuccess) return@memScoped null
        try {
            data.value?.readBytes(length.value.toInt())?.decodeToString()
        } finally {
            SecKeychainItemFreeContent(null, data.value)
        }
    }

    override fun write(value: String?): Boolean = memScoped {
        val found = alloc<SecKeychainItemRefVar>()
        val bytes = value?.encodeToByteArray()
        when (SecKeychainFindGenericPassword(null, service.size.convert(), service.toCValues(), account.size.convert(), account.toCValues(), null, null, found.ptr)) {
            errSecSuccess -> try {
                errSecSuccess == if (bytes == null) {
                    SecKeychainItemDelete(found.value)
                } else {
                    SecKeychainItemModifyAttributesAndData(found.value, null, bytes.size.convert(), bytes.toCValues())
                }
            } finally {
                CFRelease(found.value)
            }
            errSecItemNotFound -> bytes == null || errSecSuccess == SecKeychainAddGenericPassword(
                null, service.size.convert(), service.toCValues(), account.size.convert(), account.toCValues(), bytes.size.convert(), bytes.toCValues(), null,
            )
            else -> false
        }
    }
}
