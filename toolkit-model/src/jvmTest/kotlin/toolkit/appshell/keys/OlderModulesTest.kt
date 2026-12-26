package toolkit.appshell.keys

import kotlin.jvm.internal.DefaultConstructorMarker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What modules built against 0.44.0 call is still there, by the signatures they were built with: no source can call it any more. */
class OlderModulesTest {
    private val string = String::class.java
    private val list = List::class.java
    private val boolean = Boolean::class.javaPrimitiveType!!
    private val int = Int::class.javaPrimitiveType!!
    private val function = Function0::class.java
    private val marker = DefaultConstructorMarker::class.java
    private val context = KeyContext("test.lines", "Lines")
    private val keys = listOf(KeyChord(KeyCodes.F1))
    private var ran = 0
    private val run: () -> Unit = { ran++ }

    private fun check(action: KeyAction) {
        assertEquals("inspect", action.id)
        assertEquals(keys, action.defaults)
        assertNull(action.hold)
        assertTrue(action.enabled() && action.fromWindow)
        ran = 0
        action.run()
        assertEquals(1, ran)
    }

    @Test
    fun anActionIsMadeWithoutAHold() {
        val enabled = { true }
        check(
            KeyAction::class.java.getConstructor(string, string, string, KeyContext::class.java, list, function, boolean, string, list, function)
                .newInstance("inspect", "Inspect", "", context, keys, enabled, true, null, emptyList<KeyScope>(), run),
        )
        // With those that have a default left out: a bit for each, enabled to scopes.
        check(
            KeyAction::class.java.getConstructor(string, string, string, KeyContext::class.java, list, function, boolean, string, list, function, int, marker)
                .newInstance("inspect", "Inspect", "", context, keys, null, false, null, null, run, 0b111100000, null),
        )
    }

    @Test
    fun aDeclaredActionIsMadeWithoutAHold() {
        val declared = KeyDeclaration("inspect", "Inspect", "", context, keys)
        check(KeyAction::class.java.getConstructor(KeyDeclaration::class.java, function, boolean, function).newInstance(declared, { true }, true, run))
        check(
            KeyAction::class.java.getConstructor(KeyDeclaration::class.java, function, boolean, function, int, marker)
                .newInstance(declared, null, false, run, 0b110, null),
        )
    }
}
