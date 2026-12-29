package toolkit.packaging

import java.io.InputStream
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.HexFormat

/**
 * Signs a program's releases, for the program's own updates to know them by (toolkit.appshell.update.UpdaterConfig,
 * docs/updates.md): each file's manifest entry is signed over the program's id, the version, the system, and the file's
 * name, size and SHA-256, with ECDSA on P-256.
 *
 * A key is one line, its private half (PKCS#8, base64), a dot and its public half (x and y, hex). It is only ever read
 * from a stream, so that it is in no file and on no command line, and what goes wrong never quotes it.
 */
class ReleaseSigning private constructor(private val key: PrivateKey, /** The half programs carry: 128 hex digits. */ val publicKey: String) {
    /** A release's manifest, as the updates read it: [files], each by the system it is for (`windows-x64`, `linux-x64`, `macos-arm64`). */
    fun manifest(program: String, version: String, files: Map<String, Path>): String {
        require(PROGRAM.matches(program)) { "a program's id is lowercase letters, digits and hyphens: \"$program\"" }
        require(VERSION.matches(version)) { "a version is numbers with dots between: \"$version\"" }
        require(files.isNotEmpty()) { "a release has a file for one system at least" }
        val entries = files.map { (system, file) ->
            require(SYSTEM.matches(system)) { "a system is named as windows-x64, linux-x64 or macos-arm64: \"$system\"" }
            val name = file.fileName.toString()
            // GitHub gives a file with other characters another name.
            require(NAME.matches(name)) { "a release's file is named in letters, digits, dots, hyphens and underscores: \"$name\"" }
            val size = Files.size(file)
            require(size > 0) { "$name is empty" }
            val sha256 = sha256(file)
            val signature = Base64.getEncoder().encodeToString(sign(listOf("toolkit-release", program, version, system, name, size, sha256).joinToString("\n").encodeToByteArray()))
            """    "$system": {"name": "$name", "size": $size, "sha256": "$sha256", "signature": "$signature"}"""
        }
        return "{\n  \"program\": \"$program\",\n  \"version\": \"$version\",\n  \"files\": {\n${entries.joinToString(",\n")}\n  }\n}\n"
    }

    /** Signs [data], and checks it against the public half, so that a damaged key never signs a release. */
    private fun sign(data: ByteArray): ByteArray {
        val signer = Signature.getInstance(ALGORITHM)
        signer.initSign(key)
        signer.update(data)
        val signature = signer.sign()
        val point = ECPoint(BigInteger(publicKey.substring(0, 64), 16), BigInteger(publicKey.substring(64), 16))
        signer.initVerify(KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, (key as ECPrivateKey).params)))
        signer.update(data)
        check(signer.verify(signature)) { "the two halves of the key do not match" }
        return signature
    }

    private fun sha256(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { from ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = from.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }

    companion object {
        private const val ALGORITHM = "SHA256withECDSAinP1363Format"
        private val PROGRAM = Regex("[a-z0-9-]+")
        private val VERSION = Regex("[0-9]+(\\.[0-9]+)*")
        private val SYSTEM = Regex("(windows|linux|macos)-(x64|arm64)")
        private val NAME = Regex("[A-Za-z0-9._-]+")

        /** A new key, as one line. */
        fun newKey(): String {
            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            val point = (pair.public as ECPublicKey).w
            return Base64.getEncoder().encodeToString(pair.private.encoded) + "." + "%064x%064x".format(point.affineX, point.affineY)
        }

        /** The key on [from]; null where there is none, or it is damaged. */
        fun read(from: InputStream): ReleaseSigning? = runCatching {
            val (private, public) = from.readAllBytes().decodeToString().filterNot { it.isWhitespace() || it == '\uFEFF' }.split('.')
            require(Regex("[0-9a-fA-F]{128}").matches(public))
            val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(private)))
            ReleaseSigning(key, public.lowercase()).also { it.sign(byteArrayOf(1)) }
        }.getOrNull()
    }
}
