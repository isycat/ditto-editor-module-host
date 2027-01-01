package com.isycat.ditto.github

/**
 * The name git gives a file's [content], its blob: what holds the same has the same name, here and on GitHub, so what
 * was read or written once is told apart, compared and kept by it.
 */
fun blobOf(content: ByteArray): String = sha1("blob ${content.size}\u0000".encodeToByteArray() + content).toHexString()

/** [content] as text; null where it is none, as a picture or a mesh. */
internal fun textIn(content: ByteArray): String? =
    if (content.any { it == 0.toByte() }) null else runCatching { content.decodeToString(throwOnInvalidSequence = true) }.getOrNull()

/** SHA-1 as FIPS 180-4 writes it: git's names are no secret and guard nothing, and it is needed wherever the app runs. */
@Suppress("MagicNumber") // Every one of them is the standard's own.
private fun sha1(message: ByteArray): ByteArray {
    val padded = ByteArray((message.size + LENGTH + BLOCK) / BLOCK * BLOCK)
    message.copyInto(padded)
    padded[message.size] = 0x80.toByte()
    val bits = message.size * 8L
    repeat(8) { padded[padded.size - 1 - it] = (bits ushr (8 * it)).toByte() }
    val hash = intArrayOf(0x67452301, 0xEFCDAB89.toInt(), 0x98BADCFE.toInt(), 0x10325476, 0xC3D2E1F0.toInt())
    val words = IntArray(80)
    for (block in padded.indices step BLOCK) {
        for (i in 0 until 16) words[i] = (0 until 4).fold(0) { word, at -> (word shl 8) or (padded[block + 4 * i + at].toInt() and 0xff) }
        for (i in 16 until 80) words[i] = (words[i - 3] xor words[i - 8] xor words[i - 14] xor words[i - 16]).rotateLeft(1)
        var (a, b, c, d) = hash
        var e = hash[4]
        for (i in 0 until 80) {
            val mixed = when (i / 20) {
                0 -> ((b and c) or (b.inv() and d)) + 0x5A827999
                1 -> (b xor c xor d) + 0x6ED9EBA1
                2 -> ((b and c) or (b and d) or (c and d)) + 0x8F1BBCDC.toInt()
                else -> (b xor c xor d) + 0xCA62C1D6.toInt()
            }
            val next = a.rotateLeft(5) + mixed + e + words[i]
            e = d
            d = c
            c = b.rotateLeft(30)
            b = a
            a = next
        }
        hash[0] += a
        hash[1] += b
        hash[2] += c
        hash[3] += d
        hash[4] += e
    }
    return ByteArray(20) { (hash[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
}

private const val BLOCK = 64

/** The bytes the end of a message takes in its last block: the mark after it and its length. */
private const val LENGTH = 8
