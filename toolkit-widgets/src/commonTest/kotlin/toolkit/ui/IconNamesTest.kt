package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

class IconNamesTest {
    @Test
    fun anIconIsFoundByItsNameAndAnUnknownNameFindsNone() {
        assertSame(Icons.Cloud, Icons.named("Cloud"))
        assertSame(Icons.Model, Icons.named("Model"), "a second name for one icon finds it too")
        assertNull(Icons.named("NoSuchIcon"))
        assertNull(Icons.named("line"), "a function of Icons is no icon")
    }
}
