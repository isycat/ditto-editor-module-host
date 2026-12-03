package toolkit.ui

internal actual fun fourFigures(value: Double): String = "%.4g".format(value)

internal actual fun roundedPlain(value: Double, decimals: Int): String {
    val scale = Math.pow(10.0, decimals.toDouble())
    val rounded = Math.round(value * scale) / scale
    return rounded.toBigDecimal().stripTrailingZeros().toPlainString()
}

internal actual fun threePlaces(value: Double): String = "%.3f".format(java.util.Locale.ROOT, value)
