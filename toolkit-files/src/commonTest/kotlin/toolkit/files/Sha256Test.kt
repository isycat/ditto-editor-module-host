package toolkit.files

import kotlin.test.Test
import kotlin.test.assertEquals

/** FIPS 180-4's examples and a long input fed in uneven pieces, on every runtime. */
class Sha256Test {
    @Test
    fun knownHashes() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(ByteArray(0)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc".encodeToByteArray()))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
        )
    }

    @Test
    fun piecesHashAsTheWhole() {
        val bytes = ByteArray(1_000_003) { (it * 31 + 7).toByte() }
        val sha = Sha256()
        var at = 0
        var step = 1
        while (at < bytes.size) {
            val take = minOf(step, bytes.size - at)
            sha.update(bytes, at, take)
            at += take
            step = step * 3 % 977 + 1
        }
        assertEquals(Sha256.hex(bytes), hexOf(sha.digest()))
        // Digested, it starts again empty.
        assertEquals(Sha256.hex(ByteArray(0)), hexOf(sha.digest()))
    }
}
