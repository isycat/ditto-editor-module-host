package com.isycat.editormodule.frame

/**
 * Where a program's own window stands, as [OwnWindow.place] tells it, for the program to keep and to give back to
 * [OwnWindow.become]: the window with its frame, its left top corner at [x], [y] on the desktop, in the system's own
 * units (device pixels on Windows and X11, points on macOS). Where [maximised], the place it goes back to from there.
 */
data class WindowPlace(val x: Int, val y: Int, val width: Int, val height: Int, val maximised: Boolean = false)

/** A rectangle of the desktop's, in a system's own units, down from the top. */
internal data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun place(maximised: Boolean) = WindowPlace(x, y, width, height, maximised)

    /** Whether enough of it is on [area] to see the window and take it by its top. */
    fun reachableOn(area: Bounds): Boolean =
        minOf(x + width, area.x + area.width) - maxOf(x, area.x) >= minOf(REACHABLE, width) &&
            y >= area.y - REACHABLE / 4 && y <= area.y + area.height - REACHABLE / 2

    /** One of [width] by [height] around this one's middle, all of it on [area]: smaller where [area] is. */
    fun resized(width: Int, height: Int, area: Bounds): Bounds {
        val w = minOf(width, area.width)
        val h = minOf(height, area.height)
        return Bounds(
            (x + (this.width - w) / 2).coerceIn(area.x, area.x + area.width - w),
            (y + (this.height - h) / 2).coerceIn(area.y, area.y + area.height - h),
            w, h,
        )
    }

    private companion object {
        /** How much of a window has to be on a screen for the person to reach it, in the system's units. */
        const val REACHABLE = 64
    }
}

/** What a window is to become ([OwnWindow.become]), as its system takes it. */
internal class WindowChange(
    /** The size of its content in device pixels, used where [place] is null or on no screen. */
    val width: Int,
    val height: Int,
    val place: WindowPlace?,
    val ownCaption: Boolean,
    val centred: Boolean,
) {
    val maximised: Boolean get() = place?.maximised == true

    /**
     * Where the window goes, its frame included, as it goes when not maximised: its remembered place where one of
     * [screens] still shows it, else its content's size with [frameWidth] and [frameHeight] for its frame, in the middle
     * of [area] where [centred], or around the middle of where it is [now].
     */
    fun bounds(screens: List<Bounds>, area: Bounds, now: Bounds, frameWidth: Int, frameHeight: Int): Bounds {
        if (place != null) {
            val remembered = Bounds(place.x, place.y, place.width, place.height)
            if (screens.any { remembered.reachableOn(it) }) return remembered
            return area.resized(place.width, place.height, area)
        }
        return (if (centred) area else now).resized(width + frameWidth, height + frameHeight, area)
    }
}
