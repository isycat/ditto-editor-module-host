package toolkit.ui

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/*
 * As Java's Formatter writes numbers, for the platforms that have no Formatter (the browser, native): from the double's
 * shortest decimal digits, as each platform writes them ([shortest]: "1.5e+21" or "1.5E21"), rounded half up. The
 * browser's own toFixed and toExponential round the double's exact binary value instead, so 1.0005 would come out 1.000
 * there and 1.001 here and on the desktop.
 */

/** A finite non-zero number as 0.[digits] × 10^[point]: its digits with no leading or trailing zeros. */
private class Decimal(val negative: Boolean, val digits: String, val point: Int) {
    /** Rounded half up to [count] digits (count may be 0 or less, which rounds to nothing or to one unit there). */
    fun rounded(count: Int): Decimal {
        if (count >= digits.length) return this
        if (count < 0) return Decimal(negative, "", point)
        val up = digits[count] >= '5'
        var kept = digits.substring(0, count)
        if (!up) return Decimal(negative, kept.trimEnd('0'), point)
        val carried = StringBuilder(kept)
        var at = carried.length - 1
        while (at >= 0 && carried[at] == '9') carried[at--] = '0'
        return if (at < 0) Decimal(negative, ("1$carried").trimEnd('0'), point + 1)
        else { carried[at] = carried[at] + 1; Decimal(negative, carried.toString().trimEnd('0'), point) }
    }

    /** Written with [decimals] places after the point, as "%.nf". */
    fun fixed(decimals: Int): String {
        val r = rounded(point + decimals)
        val whole = if (r.digits.isEmpty() || r.point <= 0) "0" else r.digits.take(r.point).padEnd(r.point, '0')
        val fraction = (if (r.point < 0) "0".repeat(-r.point) + r.digits else r.digits.drop(r.point.coerceAtLeast(0)))
            .take(decimals).padEnd(decimals, '0')
        val sign = if (negative) "-" else ""
        return if (decimals == 0) sign + whole else "$sign$whole.$fraction"
    }

    companion object {
        fun of(value: Double, shortest: (Double) -> String): Decimal {
            val written = shortest(abs(value))
            val e = written.indexOfFirst { it == 'e' || it == 'E' }
            val mantissa = if (e < 0) written else written.substring(0, e)
            val exponent = if (e < 0) 0 else written.substring(e + 1).toInt()
            val dot = mantissa.indexOf('.')
            val all = mantissa.replace(".", "")
            val lead = all.indexOfFirst { it != '0' }
            val point = (if (dot < 0) mantissa.length else dot) + exponent - lead
            return Decimal(value < 0, all.substring(lead).trimEnd('0'), point)
        }
    }
}

private fun special(value: Double): String? = when {
    value.isNaN() -> "NaN"
    value.isInfinite() -> if (value > 0) "Infinity" else "-Infinity"
    else -> null
}

internal fun fourFiguresOf(value: Double, shortest: (Double) -> String): String {
    special(value)?.let { return it }
    if (value == 0.0) return if (1.0 / value < 0) "-0.000" else "0.000"
    // As "%.4g": four significant figures, plain from 10^-4 up to 10^4, else as "1.235e+06".
    val r = Decimal.of(value, shortest).rounded(4)
    val exponent = r.point - 1
    if (exponent >= -4 && exponent < 4) return r.fixed(3 - exponent)
    val digits = r.digits.padEnd(4, '0')
    val sign = if (value < 0) "-" else ""
    val power = abs(exponent).toString().padStart(2, '0')
    return "$sign${digits[0]}.${digits.substring(1)}e${if (exponent < 0) '-' else '+'}$power"
}

internal fun roundedPlainOf(value: Double, decimals: Int, shortest: (Double) -> String): String {
    special(value)?.let { return it }
    // As Math.round: the nearest whole number of steps, a half rounding up, then that many steps as the double between.
    val scale = 10.0.pow(decimals)
    val steps = floor(value * scale + 0.5)
    val rounded = steps / scale
    // The double written shortest, as Java's BigDecimal reads it from its string, without trailing zeros or exponent.
    return plain(shortest(rounded))
}

internal fun threePlacesOf(value: Double, shortest: (Double) -> String): String {
    special(value)?.let { return it }
    if (value == 0.0) return if (1.0 / value < 0) "-0.000" else "0.000"
    return Decimal.of(value, shortest).fixed(3)
}

/** [written], a number as JavaScript writes it (perhaps "1e-7" or "1.5e+21"), in plain digits with no trailing zeros. */
private fun plain(written: String): String {
    val negative = written.startsWith("-")
    val body = if (negative) written.substring(1) else written
    val e = body.indexOfFirst { it == 'e' || it == 'E' }
    val mantissa = if (e < 0) body else body.substring(0, e)
    val exponent = if (e < 0) 0 else body.substring(e + 1).toInt()
    val point = mantissa.indexOf('.')
    val digits = mantissa.replace(".", "")
    var pointAt = (if (point < 0) mantissa.length else point) + exponent
    var text = when {
        pointAt <= 0 -> "0." + "0".repeat(-pointAt) + digits
        pointAt >= digits.length -> digits + "0".repeat(pointAt - digits.length)
        else -> digits.substring(0, pointAt) + "." + digits.substring(pointAt)
    }
    if ('.' in text) text = text.trimEnd('0').trimEnd('.')
    text = text.trimStart('0').let { if (it.isEmpty() || it.startsWith(".")) "0$it" else it }
    if (text == "0") return "0"
    return if (negative && abs(written.toDouble()) > 0.0) "-$text" else text
}
