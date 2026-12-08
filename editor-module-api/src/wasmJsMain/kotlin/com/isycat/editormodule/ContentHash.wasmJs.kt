package com.isycat.editormodule

/** A browser's own SHA-256 (crypto.subtle) only answers later, and a hash is asked for at once. */
actual fun contentHash(bytes: ByteArray): String = sha256Hex(bytes)
