package com.isycat.editormodule.host

import java.awt.Rectangle

/**
 * Where the program's window was, kept across sessions: whether it was maximised, and its bounds when last it was not,
 * in window units. It opens where it was left, and un-maximising it gives back the size it had.
 */
data class WindowBounds(val maximized: Boolean, val x: Int, val y: Int, val width: Int, val height: Int) {
    /** The bounds as the preferences keep them: "maximized 120 80 1600 960". */
    fun write(): String = "${if (maximized) MAXIMIZED else FLOATING} $x $y $width $height"

    /**
     * These bounds when their title bar lies on one of [screens], so the window can be grabbed; otherwise, as when the
     * monitor it was on is gone, the same size, made to fit, centred on the first screen.
     */
    fun onScreen(screens: List<Rectangle>): WindowBounds {
        val title = Rectangle(x, y, width, TITLE)
        if (screens.any { screen -> screen.intersection(title).let { it.width >= GRIP && it.height > 0 } }) return this
        val screen = screens.firstOrNull() ?: return this
        val fitWidth = minOf(width, screen.width)
        val fitHeight = minOf(height, screen.height)
        return copy(x = screen.x + (screen.width - fitWidth) / 2, y = screen.y + (screen.height - fitHeight) / 2, width = fitWidth, height = fitHeight)
    }

    companion object {
        private const val MAXIMIZED = "maximized"
        private const val FLOATING = "floating"

        /** How tall a title bar is, and how much of it must show for the window to be grabbed, in window units. */
        private const val TITLE = 32
        private const val GRIP = 100

        /** The smallest window a program is laid out for. */
        const val MIN_WIDTH = 640
        const val MIN_HEIGHT = 400

        /** Bounds as [write] wrote them, or null for anything else. */
        fun read(text: String?): WindowBounds? {
            val parts = text?.trim()?.split(Regex("\\s+")) ?: return null
            if (parts.size != 5) return null
            val maximized = when (parts[0]) {
                MAXIMIZED -> true
                FLOATING -> false
                else -> return null
            }
            val (x, y, width, height) = parts.drop(1).map { it.toIntOrNull() ?: return null }
            if (width < MIN_WIDTH || height < MIN_HEIGHT) return null
            return WindowBounds(maximized, x, y, width, height)
        }
    }
}
