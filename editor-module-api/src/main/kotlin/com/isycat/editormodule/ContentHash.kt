package com.isycat.editormodule

/** The SHA-256 of [bytes] in lowercase hex, as the project's database hashes files' content. */
fun contentHash(bytes: ByteArray): String =
    java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
