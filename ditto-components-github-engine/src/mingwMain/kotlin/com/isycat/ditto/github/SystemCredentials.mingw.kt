@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto.github

import com.isycat.ditto.github.wincred.CREDENTIALW
import com.isycat.ditto.github.wincred.CRED_PERSIST_LOCAL_MACHINE
import com.isycat.ditto.github.wincred.CRED_TYPE_GENERIC
import com.isycat.ditto.github.wincred.CredDeleteW
import com.isycat.ditto.github.wincred.CredFree
import com.isycat.ditto.github.wincred.CredReadW
import com.isycat.ditto.github.wincred.CredWriteW
import com.isycat.ditto.github.wincred.PCREDENTIALWVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.posix.memset
import platform.windows.ERROR_NOT_FOUND
import platform.windows.GetLastError

internal actual fun credentialStore(name: String, account: String, schema: String): CredentialStore? = CredentialManager("$name ($account)", account)

/** The Credential Manager, in an entry of this person's on this computer. */
private class CredentialManager(private val target: String, private val account: String) : CredentialStore {
    override fun read(): String? = memScoped {
        val found = alloc<PCREDENTIALWVar>()
        if (CredReadW(target, CRED_TYPE_GENERIC.convert(), 0u, found.ptr) == 0) return@memScoped null
        val credential = found.value ?: return@memScoped null
        try {
            credential.pointed.run { CredentialBlob?.readBytes(CredentialBlobSize.toInt()) }?.decodeToString().orEmpty()
        } finally {
            CredFree(credential)
        }
    }

    override fun write(value: String?): Boolean {
        if (value == null) return CredDeleteW(target, CRED_TYPE_GENERIC.convert(), 0u) != 0 || GetLastError().toInt() == ERROR_NOT_FOUND
        val bytes = value.encodeToByteArray()
        return memScoped {
            val credential = alloc<CREDENTIALW>()
            memset(credential.ptr, 0, sizeOf<CREDENTIALW>().convert())
            credential.Type = CRED_TYPE_GENERIC.convert()
            credential.TargetName = target.wcstr.getPointer(this)
            credential.UserName = account.wcstr.getPointer(this)
            credential.Persist = CRED_PERSIST_LOCAL_MACHINE.convert()
            credential.CredentialBlobSize = bytes.size.convert()
            bytes.usePinned {
                if (bytes.isNotEmpty()) credential.CredentialBlob = it.addressOf(0).reinterpret()
                CredWriteW(credential.ptr, 0u) != 0
            }
        }
    }
}
