package toolkit.ui

import androidx.compose.runtime.Composable

/** Puts what the page tells screen readers of where it is drawn, in a window whose content is drawn at [interfaceSize]: on the web alone, as the systems' own readers are told right. */
@Composable
internal expect fun ReadersPlaces(interfaceSize: Float)
