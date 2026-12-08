package com.isycat.editormodule

/** The SHA-256 of [bytes] in lowercase hex, as the project's database hashes files' content. */
expect fun contentHash(bytes: ByteArray): String
