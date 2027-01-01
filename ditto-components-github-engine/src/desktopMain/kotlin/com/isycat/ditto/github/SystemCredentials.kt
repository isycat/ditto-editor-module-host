package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/**
 * Keeps who is signed in in the system's own store of credentials, under [name] for [account]: the Credential Manager of
 * Windows, a Mac's keychain, the Secret Service of a Linux desktop, whose entries are of the kind [schema]. Where the
 * system has none, or it is locked and stays so, it is kept for as long as the app runs and in no file.
 */
class SystemCredentials(name: String, account: String, schema: String) : SignedIn {
    private val store: CredentialStore? = credentialStore(name, account, schema)
    private var read = false
    private var value: String? = null

    /** Whether the system keeps it for the next start. */
    @Volatile
    var lasts = store != null
        private set

    override suspend fun kept(): String? {
        if (!read) {
            value = withContext(Dispatchers.IO) { store?.read() }
            read = true
        }
        return value
    }

    override suspend fun keep(value: String?) {
        this.value = value
        read = true
        withContext(Dispatchers.IO) { lasts = store?.write(value) == true }
    }
}

/** One secret text in the system's store. */
internal interface CredentialStore {
    /** What is kept; null where nothing is, or the system does not give it. */
    fun read(): String?

    /** Keeps [value] in place of what was, null for nothing; whether that was done. */
    fun write(value: String?): Boolean
}

/** This system's store; null where it has none. */
internal expect fun credentialStore(name: String, account: String, schema: String): CredentialStore?
