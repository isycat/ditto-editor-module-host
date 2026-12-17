package toolkit.appshell

/**
 * The tabs the person turned to, in order, to step back and forward through as a browser's Back and Forward do: only
 * tabs still open, so going back or forward brings a tab forward and never opens one. A tab turned to after going back
 * forgets those ahead; one closed leaves it; at most [LIMIT] are kept.
 */
class TabHistory<D : Any> {
    private val visits = ArrayList<D>()

    /** Where in [visits] the tab in front stands; -1 with none. */
    private var at = -1

    val canGoBack: Boolean get() = at > 0
    val canGoForward: Boolean get() = at in 0 until visits.size - 1

    /** [document] turned to: kept after the one in front, those that were ahead forgotten. The one in front again is no new visit. */
    fun visited(document: D) {
        if (at >= 0 && visits[at] === document) return
        while (visits.size > at + 1) visits.removeAt(visits.size - 1)
        visits += document
        if (visits.size > LIMIT) visits.removeAt(0)
        at = visits.size - 1
    }

    /** [document] closed: it leaves the history, and two visits it stood between, now side by side, are one. */
    fun closed(document: D) {
        var k = 0
        while (k < visits.size) {
            val gone = visits[k] === document || (k > 0 && visits[k] === visits[k - 1])
            if (gone) {
                visits.removeAt(k)
                if (k <= at) at--
            } else {
                k++
            }
        }
        if (at < 0 && visits.isNotEmpty()) at = 0
    }

    /** The tab before the one in front, which is in front from now on; null with none. */
    fun back(): D? = if (canGoBack) visits[--at] else null

    /** The tab going back left, which is in front from now on; null with none. */
    fun forward(): D? = if (canGoForward) visits[++at] else null

    companion object {
        /** How many tabs turned to are kept. */
        const val LIMIT = 50
    }
}
