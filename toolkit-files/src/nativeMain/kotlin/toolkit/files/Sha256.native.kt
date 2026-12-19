package toolkit.files

actual class Sha256 actual constructor() {
    private val kotlin = KotlinSha256()

    actual fun update(bytes: ByteArray, from: Int, length: Int) = kotlin.update(bytes, from, length)

    actual fun digest(): ByteArray = kotlin.digest()

    actual companion object {
        actual fun hex(bytes: ByteArray): String = hexOf(KotlinSha256().apply { update(bytes, 0, bytes.size) }.digest())
    }
}
