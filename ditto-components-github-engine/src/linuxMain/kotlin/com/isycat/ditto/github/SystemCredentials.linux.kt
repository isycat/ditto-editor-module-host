@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto.github

import com.isycat.ditto.github.secret.ditto_secret_done
import com.isycat.ditto.github.secret.ditto_secret_read
import com.isycat.ditto.github.secret.ditto_secret_there
import com.isycat.ditto.github.secret.ditto_secret_write
import kotlinx.cinterop.toKStringFromUtf8

internal actual fun credentialStore(name: String, account: String, schema: String): CredentialStore? =
    if (ditto_secret_there() != 0) SecretService(name, account, schema) else null

/** The Secret Service through libsecret, which every desktop that has the one has the other of (src/nativeInterop/cinterop/secret.def). */
private class SecretService(private val name: String, private val account: String, private val schema: String) : CredentialStore {
    override fun read(): String? = ditto_secret_read(schema, account)?.let { found ->
        try {
            found.toKStringFromUtf8()
        } finally {
            ditto_secret_done(found)
        }
    }

    override fun write(value: String?): Boolean = ditto_secret_write(schema, name, account, value) != 0
}
