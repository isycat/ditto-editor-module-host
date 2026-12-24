package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.ProgressBar as DittoProgressBar

/** A thin bar filled to [fraction], or, where how far is not known (null), one that runs. */
@Composable
fun ProgressBar(fraction: Float?, modifier: Modifier = Modifier) = DittoProgressBar(fraction, modifier)
