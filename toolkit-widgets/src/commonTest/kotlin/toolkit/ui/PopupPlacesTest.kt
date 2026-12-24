package toolkit.ui

import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

class PopupPlacesTest {
    /** What the system draws over the interface gives a notice its strip, not its whole place. */
    @Test
    fun aViewKeepsWhatIsLeftUnderTheNoticesOverIt() {
        val places = PopupPlaces()
        val view = Rect(0f, 40f, 800f, 600f)
        assertEquals(view, places.underNotices(view))
        places.putNotice("a", Rect(200f, 48f, 600f, 100f))
        assertEquals(Rect(0f, 100f, 800f, 600f), places.underNotices(view))
        assertEquals(Rect(0f, 200f, 100f, 600f), places.underNotices(Rect(0f, 200f, 100f, 600f)), "one it is not over keeps all")
        places.removeNotice("a")
        assertEquals(view, places.underNotices(view))
    }
}
