package com.isycat.ditto.github.ui

import toolkit.ui.Icons

/** What the host's own set has no icon for, drawn as it draws its own. */
internal object GitIcons {
    private const val CLOUD = "M7.5 18a4.5 4.5 0 0 1-.5-9a5.5 5.5 0 0 1 10.6 1.3a3.9 3.9 0 0 1-.6 7.7z"
    private const val OPEN_CLOUD = "M8 15.5h-.5a4 4 0 0 1-.5-8a5.5 5.5 0 0 1 10.6 1.3a3.4 3.4 0 0 1-.6 6.7h-1"

    val Branches = Icons.line("M7 7.5v9", "M7 3.5a2 2 0 1 0 0 4a2 2 0 1 0 0-4", "M7 16.5a2 2 0 1 0 0 4a2 2 0 1 0 0-4", "M17 5.5a2 2 0 1 0 0 4a2 2 0 1 0 0-4", "M17 9.5c0 4-10 2-10 7")
    val Cloud = Icons.line(CLOUD)
    val FromCloud = Icons.line(OPEN_CLOUD, "M12 11.5v9", "M9 17.5l3 3 3-3")
    val ToCloud = Icons.line(OPEN_CLOUD, "M12 20.5v-9", "M9 14.5l3-3 3 3")
    val NoCloud = Icons.line(CLOUD, "M4 4l16 16")
    val Fetch = Icons.line("M19.5 10a8 8 0 0 0-14-3.5L4 8.5", "M4 4v4.5h4.5", "M4.5 14a8 8 0 0 0 14 3.5l1.5-2", "M20 20v-4.5h-4.5")
    val Down = Icons.line("M12 5v14", "M6 13l6 6 6-6")
    val Minus = Icons.line("M5 12h14")
    val Done = Icons.line("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18", "M8 12.5l2.8 2.8L16 9.5")
    val Tag = Icons.line("M4 4h7.5l8.5 8.5-7.5 7.5L4 11.5z", "M8 8h.01")
    val AddLink = Icons.line("M8.5 8H7a4 4 0 0 0 0 8h3", "M13.5 8H15a4 4 0 0 1 4 4", "M8.5 12h6", "M18 15v6M15 18h6")
    val Project = Icons.line("M3.5 4h17v5h-17z", "M5 9v11h14V9", "M9.5 13h5")
}
