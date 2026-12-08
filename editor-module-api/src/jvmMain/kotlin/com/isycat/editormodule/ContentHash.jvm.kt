package com.isycat.editormodule

actual fun contentHash(bytes: ByteArray): String =
    java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
