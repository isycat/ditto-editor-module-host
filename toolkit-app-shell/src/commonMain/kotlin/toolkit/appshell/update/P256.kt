package toolkit.appshell.update

import toolkit.files.Sha256

/** ECDSA signatures on NIST's P-256 with SHA-256, checked in Kotlin, the same on every system. It only checks: what it works with is public. */
internal object P256 {
    // NIST P-256 / secp256r1 domain parameters
    private val P = fromHex("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF")
    private val B = fromHex("5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B")
    private val N = fromHex("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551")
    private val GX = fromHex("6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296")
    private val GY = fromHex("4FE342E2FE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5")

    private val TWO = UnsignedBigInt.fromBytes(byteArrayOf(2))
    private val THREE = UnsignedBigInt.fromBytes(byteArrayOf(3))
    private val FOUR = UnsignedBigInt.fromBytes(byteArrayOf(4))
    private val EIGHT = UnsignedBigInt.fromBytes(byteArrayOf(8))

    private val P_MINUS_2 = P - TWO
    private val N_MINUS_2 = N - TWO

    // Jacobian projective point (X, Y, Z); infinity is represented by Z == ZERO.
    private data class JPoint(val x: UnsignedBigInt, val y: UnsignedBigInt, val z: UnsignedBigInt) {
        val isInfinity: Boolean get() = z == UnsignedBigInt.ZERO
    }

    private val INFINITY = JPoint(UnsignedBigInt.ZERO, UnsignedBigInt.ZERO, UnsignedBigInt.ZERO)
    private val G = JPoint(GX, GY, UnsignedBigInt.ONE)

    private fun modAdd(a: UnsignedBigInt, b: UnsignedBigInt, m: UnsignedBigInt): UnsignedBigInt =
        (a + b) % m

    private fun modSub(a: UnsignedBigInt, b: UnsignedBigInt, m: UnsignedBigInt): UnsignedBigInt {
        val aa = if (a >= m) a % m else a
        val bb = if (b >= m) b % m else b
        return if (aa >= bb) aa - bb else (aa + m) - bb
    }

    private fun modMul(a: UnsignedBigInt, b: UnsignedBigInt, m: UnsignedBigInt): UnsignedBigInt =
        (a * b) % m

    private fun modInvP(a: UnsignedBigInt): UnsignedBigInt = a.modPow(P_MINUS_2, P)
    private fun modInvN(a: UnsignedBigInt): UnsignedBigInt = a.modPow(N_MINUS_2, N)

    private fun isOnCurve(x: UnsignedBigInt, y: UnsignedBigInt): Boolean {
        if (x >= P || y >= P) return false
        // y^2 == x^3 - 3x + b (mod p)
        val lhs = modMul(y, y, P)
        val x2 = modMul(x, x, P)
        val x3 = modMul(x2, x, P)
        val threeX = modMul(THREE, x, P)
        val rhs = modAdd(modSub(x3, threeX, P), B, P)
        return lhs == rhs
    }

    private fun pointDouble(p: JPoint): JPoint {
        if (p.isInfinity || p.y == UnsignedBigInt.ZERO) return INFINITY
        val delta = modMul(p.z, p.z, P)
        val gamma = modMul(p.y, p.y, P)
        val beta = modMul(p.x, gamma, P)
        // alpha = 3 * (X - delta) * (X + delta) mod P (for a = -3)
        val alpha = modMul(THREE, modMul(modSub(p.x, delta, P), modAdd(p.x, delta, P), P), P)
        val x3 = modSub(modMul(alpha, alpha, P), modMul(EIGHT, beta, P), P)
        val yPlusZ = modAdd(p.y, p.z, P)
        val z3 = modSub(modSub(modMul(yPlusZ, yPlusZ, P), gamma, P), delta, P)
        val fourBeta = modMul(FOUR, beta, P)
        val gammaSq = modMul(gamma, gamma, P)
        val y3 = modSub(modMul(alpha, modSub(fourBeta, x3, P), P), modMul(EIGHT, gammaSq, P), P)
        return JPoint(x3, y3, z3)
    }

    private fun pointAdd(p1: JPoint, p2: JPoint): JPoint {
        if (p1.isInfinity) return p2
        if (p2.isInfinity) return p1
        val z1z1 = modMul(p1.z, p1.z, P)
        val z2z2 = modMul(p2.z, p2.z, P)
        val u1 = modMul(p1.x, z2z2, P)
        val u2 = modMul(p2.x, z1z1, P)
        val s1 = modMul(p1.y, modMul(p2.z, z2z2, P), P)
        val s2 = modMul(p2.y, modMul(p1.z, z1z1, P), P)
        if (u1 == u2) {
            return if (s1 == s2) pointDouble(p1) else INFINITY
        }
        val h = modSub(u2, u1, P)
        val r = modSub(s2, s1, P)
        val hh = modMul(h, h, P)
        val hhh = modMul(h, hh, P)
        val u1hh = modMul(u1, hh, P)
        val x3 = modSub(modSub(modMul(r, r, P), hhh, P), modAdd(u1hh, u1hh, P), P)
        val y3 = modSub(modMul(r, modSub(u1hh, x3, P), P), modMul(s1, hhh, P), P)
        val z3 = modMul(h, modMul(p1.z, p2.z, P), P)
        return JPoint(x3, y3, z3)
    }

    private fun scalarMul(k: UnsignedBigInt, base: JPoint): JPoint {
        if (k == UnsignedBigInt.ZERO || base.isInfinity) return INFINITY
        var acc = INFINITY
        for (bit in (k.bitLength - 1) downTo 0) {
            acc = pointDouble(acc)
            if (k.testBit(bit)) {
                acc = pointAdd(acc, base)
            }
        }
        return acc
    }

    private fun toAffine(p: JPoint): Pair<UnsignedBigInt, UnsignedBigInt>? {
        if (p.isInfinity) return null
        val zInv = modInvP(p.z)
        val zInv2 = modMul(zInv, zInv, P)
        val zInv3 = modMul(zInv2, zInv, P)
        val x = modMul(p.x, zInv2, P)
        val y = modMul(p.y, zInv3, P)
        return x to y
    }

    /** Whether [signature] (`r` and `s`, 32 bytes each) is that of [signed] by the key whose public half is [publicKey] (`x` and `y`, in hex). */
    fun verify(signed: ByteArray, signature: ByteArray, publicKey: String): Boolean {
        if (signature.size != 64 || publicKey.length != 128) return false
        val key = runCatching { publicKey.hexToByteArray() }.getOrNull() ?: return false
        val qx = UnsignedBigInt.fromBytes(key.copyOfRange(0, 32))
        val qy = UnsignedBigInt.fromBytes(key.copyOfRange(32, 64))
        if (!isOnCurve(qx, qy)) return false

        val r = UnsignedBigInt.fromBytes(signature.copyOfRange(0, 32))
        val s = UnsignedBigInt.fromBytes(signature.copyOfRange(32, 64))
        if (r == UnsignedBigInt.ZERO || r >= N || s == UnsignedBigInt.ZERO || s >= N) return false

        val z = UnsignedBigInt.fromBytes(Sha256().also { it.update(signed) }.digest())
        val w = modInvN(s)
        val u1 = modMul(z, w, N)
        val u2 = modMul(r, w, N)

        val q = JPoint(qx, qy, UnsignedBigInt.ONE)
        val sum = pointAdd(scalarMul(u1, G), scalarMul(u2, q))
        val (px, _) = toAffine(sum) ?: return false
        return (px % N) == r
    }

    private fun fromHex(hex: String): UnsignedBigInt {
        val clean = hex.trim()
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return UnsignedBigInt.fromBytes(out)
    }
}

/**
 * Compact unsigned big-integer (base 2^32, little-endian limbs) supporting
 * modular exponentiation `base^exp mod modulus`.
 */
private class UnsignedBigInt private constructor(private val limbs: UIntArray) : Comparable<UnsignedBigInt> {
    val bitLength: Int
        get() {
            if (limbs.isEmpty()) return 0
            val top = limbs.last()
            return (limbs.size - 1) * 32 + (32 - top.countLeadingZeroBits())
        }

    fun testBit(bit: Int): Boolean {
        val word = bit / 32
        if (word >= limbs.size) return false
        return ((limbs[word] shr (bit % 32)) and 1u) != 0u
    }

    override fun compareTo(other: UnsignedBigInt): Int {
        if (limbs.size != other.limbs.size) return limbs.size.compareTo(other.limbs.size)
        for (i in limbs.indices.reversed()) {
            if (limbs[i] != other.limbs[i]) return limbs[i].compareTo(other.limbs[i])
        }
        return 0
    }

    override fun equals(other: Any?): Boolean =
        other is UnsignedBigInt && compareTo(other) == 0

    override fun hashCode(): Int = limbs.contentHashCode()

    operator fun times(other: UnsignedBigInt): UnsignedBigInt {
        if (limbs.isEmpty() || other.limbs.isEmpty()) return ZERO
        val out = UIntArray(limbs.size + other.limbs.size)
        for (i in limbs.indices) {
            var carry = 0uL
            val a = limbs[i].toULong()
            for (j in other.limbs.indices) {
                val prod = a * other.limbs[j].toULong() + out[i + j].toULong() + carry
                out[i + j] = prod.toUInt()
                carry = prod shr 32
            }
            out[i + other.limbs.size] = (out[i + other.limbs.size].toULong() + carry).toUInt()
        }
        return normalized(out)
    }

    operator fun plus(other: UnsignedBigInt): UnsignedBigInt {
        val maxLen = maxOf(limbs.size, other.limbs.size)
        val out = UIntArray(maxLen + 1)
        var carry = 0uL
        for (i in 0 until maxLen) {
            val a = if (i < limbs.size) limbs[i].toULong() else 0uL
            val b = if (i < other.limbs.size) other.limbs[i].toULong() else 0uL
            val sum = a + b + carry
            out[i] = sum.toUInt()
            carry = sum shr 32
        }
        out[maxLen] = carry.toUInt()
        return normalized(out)
    }

    operator fun minus(other: UnsignedBigInt): UnsignedBigInt {
        val out = UIntArray(limbs.size)
        var borrow = 0L
        for (i in limbs.indices) {
            val a = limbs[i].toLong() and 0xffffffffL
            val b = if (i < other.limbs.size) (other.limbs[i].toLong() and 0xffffffffL) else 0L
            val diff = a - b - borrow
            if (diff < 0) {
                out[i] = (diff + (1L shl 32)).toUInt()
                borrow = 1L
            } else {
                out[i] = diff.toUInt()
                borrow = 0L
            }
        }
        return normalized(out)
    }

    fun shl(bits: Int): UnsignedBigInt {
        if (limbs.isEmpty() || bits <= 0) return this
        val wordShift = bits / 32
        val bitShift = bits % 32
        val out = UIntArray(limbs.size + wordShift + 1)
        if (bitShift == 0) {
            for (i in limbs.indices) out[i + wordShift] = limbs[i]
        } else {
            var carry = 0u
            for (i in limbs.indices) {
                val v = limbs[i]
                out[i + wordShift] = (v shl bitShift) or carry
                carry = v shr (32 - bitShift)
            }
            out[limbs.size + wordShift] = carry
        }
        return normalized(out)
    }

    operator fun rem(mod: UnsignedBigInt): UnsignedBigInt {
        require(mod.limbs.isNotEmpty()) { "division by zero" }
        if (this < mod) return this
        if (mod.limbs.size == 1) {
            val d = mod.limbs[0].toULong()
            var r = 0uL
            for (i in limbs.indices.reversed()) r = ((r shl 32) or limbs[i].toULong()) % d
            return normalized(uintArrayOf(r.toUInt()))
        }
        // Knuth, The Art of Computer Programming vol. 2, 4.3.1, algorithm D: one step per 32-bit word.
        val shift = mod.limbs.last().countLeadingZeroBits()
        val v = mod.shl(shift).limbs
        val n = v.size
        val u = shl(shift).limbs.copyOf(limbs.size + 1)
        val top = v[n - 1].toULong()
        val second = v[n - 2].toULong()
        for (j in limbs.size - n downTo 0) {
            val head = (u[j + n].toULong() shl 32) or u[j + n - 1].toULong()
            var q = head / top
            var rest = head % top
            while (q > WORD_MASK || q * second > ((rest shl 32) or u[j + n - 2].toULong())) {
                q--
                rest += top
                if (rest > WORD_MASK) break
            }
            var carry = 0uL
            var borrow = 0L
            for (i in 0 until n) {
                val product = q * v[i].toULong() + carry
                carry = product shr 32
                val diff = u[i + j].toLong() - (product and WORD_MASK).toLong() - borrow
                u[i + j] = diff.toUInt()
                borrow = if (diff < 0L) 1L else 0L
            }
            val last = u[j + n].toLong() - carry.toLong() - borrow
            u[j + n] = last.toUInt()
            if (last < 0L) {
                // q was one too large: add the divisor back.
                var c = 0uL
                for (i in 0 until n) {
                    val sum = u[i + j].toULong() + v[i].toULong() + c
                    u[i + j] = sum.toUInt()
                    c = sum shr 32
                }
                u[j + n] = (u[j + n].toULong() + c).toUInt()
            }
        }
        if (shift > 0) {
            for (i in 0 until n - 1) u[i] = (u[i] shr shift) or (u[i + 1] shl (32 - shift))
            u[n - 1] = u[n - 1] shr shift
        }
        return normalized(u.copyOf(n))
    }

    fun modPow(exp: UnsignedBigInt, mod: UnsignedBigInt): UnsignedBigInt {
        var result = ONE % mod
        var base = this % mod
        for (bit in 0 until exp.bitLength) {
            if (exp.testBit(bit)) {
                result = (result * base) % mod
            }
            base = (base * base) % mod
        }
        return result
    }

    companion object {
        val ZERO = UnsignedBigInt(UIntArray(0))
        val ONE = UnsignedBigInt(uintArrayOf(1u))
        private const val WORD_MASK = 0xffffffffuL

        private fun normalized(raw: UIntArray): UnsignedBigInt {
            var n = raw.size
            while (n > 0 && raw[n - 1] == 0u) n--
            return UnsignedBigInt(if (n == raw.size) raw else raw.copyOf(n))
        }

        fun fromBytes(bytes: ByteArray): UnsignedBigInt {
            var start = 0
            while (start < bytes.size && bytes[start] == 0.toByte()) start++
            val len = bytes.size - start
            if (len == 0) return ZERO
            val limbCount = (len + 3) / 4
            val limbs = UIntArray(limbCount)
            for (i in 0 until len) {
                val b = (bytes[bytes.size - 1 - i].toInt() and 0xff).toUInt()
                limbs[i / 4] = limbs[i / 4] or (b shl ((i % 4) * 8))
            }
            return normalized(limbs)
        }
    }
}
