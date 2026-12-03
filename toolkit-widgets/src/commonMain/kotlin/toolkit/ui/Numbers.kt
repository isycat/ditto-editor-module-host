package toolkit.ui

/*
 * Numbers written as the widgets show them, the same on every platform: each platform's own formatting, as Java's
 * Formatter and BigDecimal give them on the desktop and the browser's Number methods there, rounding as they do.
 */

/** [value] to four significant figures in scientific notation, as `%.4g` writes a very large or very small one. */
internal expect fun fourFigures(value: Double): String

/** [value] rounded half up to [decimals] places, then written plainly with no trailing zeros: "0.25", "1200". */
internal expect fun roundedPlain(value: Double, decimals: Int): String

/** [value] to exactly three places, a dot between, as `%.3f` writes it in the root locale. */
internal expect fun threePlaces(value: Double): String
