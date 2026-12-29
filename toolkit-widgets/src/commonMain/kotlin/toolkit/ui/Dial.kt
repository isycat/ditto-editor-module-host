package toolkit.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.LocalMaths
import com.isycat.compose.ditto.LocalParameters
import com.isycat.compose.ditto.Maths
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Worked
import toolkit.text.Languages
import toolkit.text.loc

/**
 * A number that is felt as much as typed: a field filled as far as [fraction], its [reading] in words on it, dragged
 * anywhere along it to set it; and where it has a number to type ([typed], in [unit]), clicked without dragging, that
 * number in its place to type over or work out as a sum, Enter or leaving it setting it, Escape leaving it as it was. Where it may be worked
 * out ([onMaths]), what is typed that is no number is given as maths, and stays to mend, saying why, while it does not read.
 */
@Composable
fun DialField(
    fraction: Double,
    reading: String,
    typed: Double?,
    unit: String?,
    onStart: () -> Unit,
    onMove: (Double) -> Unit,
    onEnd: () -> Unit,
    onType: (Double) -> Unit,
    modifier: Modifier = Modifier,
    /** What it sets, said with its reading to what reads the interface aloud, as its label shows beside it. */
    name: String = LocalFieldName.current,
    /** Whether it reads as a percentage of what it sets, so 8 typed is 0.08: see [typedValue]. */
    percent: Boolean = false,
    /**
     * Where it may be worked out rather than set: takes typed text that is no number, as maths or one of [names],
     * returning why that does not read, or null once set.
     */
    onMaths: ((String) -> String?)? = null,
    /** The names typed maths may say, each shown as a link to it; [isName] says what reads as a name at all. */
    names: List<String> = emptyList(),
    isName: (String) -> Boolean = { false },
    /** Hears why typed maths does not read while it is mended, and null once it reads or typing ends. */
    onProblem: (String?) -> Unit = {},
    /** Goes to one of [names], as a link to it in typed maths asks. */
    goTo: (String) -> Boolean = { false },
    /** Hears a space typed into its number, which takes none ([TextInput]'s onSpace); null where it may be worked out, as maths has spaces. */
    onSpace: (() -> Unit)? = null,
    /** A control inside it at its right end, as a seed's die: its presses are its own, never the dial's. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val scrub = rememberScrub(onStart, onEnd)
    val sums = LocalMaths.current
    val current by rememberUpdatedState(fraction)
    val keyboard = LocalFocusManager.current
    // Maths that does not read stays to mend, saying why.
    var mended by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(mended?.second) { onProblem(mended?.second) }
    fun move(to: Double) {
        scrub.start()
        onMove(to)
    }
    val links = if (onMaths != null && names.isNotEmpty()) remember(names) { TextLinks.toNames(names, isName, goTo).inDitto() } else null
    CompositionLocalProvider(LocalParameters provides links) {
        NumberField(
            fraction, {
                if (!scrub.read) move(it)
                scrub.end()
            },
            name, modifier.fillMaxWidth().typedIn(leaves = true) {
                scrub.typing = it
                if (!it) mended = null
            },
            unit = unit?.takeIf { it.isNotBlank() }?.let { remember(it) { measured(it) } },
            onLive = { if (!scrub.typing) move(it) }, onBack = scrub::end,
            limits = DIAL, step = 0.01, decimals = 9, say = { reading }, typed = mended?.first ?: typed?.let(::numberText).orEmpty(), types = typed != null, error = mended?.second,
            // What is typed is the program's number, not how far along that is: it is told, and says where the dial then stands.
            maths = remember(unit, percent, onMaths != null, sums) { Maths { text, _ -> if (onMaths != null || text.isBlank() || typedNumber(text, unit, percent, sums) != null) Worked.Value(current, false) else Worked.Wrong("That is no number".loc, true) } },
            onSum = { text ->
                scrub.read = true
                val number = text?.let { if (onMaths != null) typedValue(it, unit, percent) else typedNumber(it, unit, percent, sums) }
                val wrong = if (number != null) null.also { onType(number) } else text?.takeIf { it.isNotBlank() }?.let { onMaths?.invoke(it) }
                mended = wrong?.let { text.orEmpty() to it }
            },
            onSpace = onSpace.takeIf { onMaths == null },
            onEnter = {
                if (mended == null) keyboard.clearFocus()
                true
            },
            trail = trailing?.let { end -> { end() } },
        )
    }
}

private val DIAL = Limits(0.0, 1.0)

/**
 * What [written] into a dial means, in its [unit]: where the dial reads as a [percent], a number from 2 to 100, or any
 * written with a %, is that many hundredths (8 is 0.08); a number below 2 is the share itself (0.5). Null where it is
 * no number a dial can hold: words, or "NaN" and "Infinity", which read as numbers yet are none.
 */
fun typedValue(written: String, unit: String?, percent: Boolean): Double? {
    val text = written.trim().removeSuffix(unit.orEmpty()).trim().replace(Languages.current.decimal, '.').replace(',', '.')
    if (percent && text.endsWith("%")) return text.removeSuffix("%").trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.div(100)
    val number = text.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return if (percent && number in 2.0..100.0) number / 100 else number
}

/** [typedValue], or what a sum comes to, as "5+1", read as if that had been typed. */
internal fun typedNumber(written: String, unit: String?, percent: Boolean, sums: Maths): Double? = typedValue(written, unit, percent)
    ?: (sums.work(written, unit?.takeIf { it.isNotBlank() }?.let(::measured)) as? Worked.Value)?.value?.takeIf { it.isFinite() }
        ?.let { if (percent && it in 2.0..100.0) it / 100 else it }

/** [value] written as it is typed: as a whole number where it is one, else to at most three places, with the language's decimal mark. */
private fun numberText(value: Double): String =
    if (value == kotlin.math.round(value) && kotlin.math.abs(value) < 1e12) value.toLong().toString()
    else threePlaces(value).trimEnd('0').trimEnd('.').replace('.', Languages.current.decimal)

