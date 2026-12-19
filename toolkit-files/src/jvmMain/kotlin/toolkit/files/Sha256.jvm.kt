package toolkit.files

import java.security.MessageDigest

actual class Sha256 actual constructor() {
    private val digest = MessageDigest.getInstance("SHA-256")

    actual fun update(bytes: ByteArray, from: Int, length: Int) = digest.update(bytes, from, length)

    actual fun digest(): ByteArray = digest.digest()

    actual companion object {
        actual fun hex(bytes: ByteArray): String = hexOf(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}
