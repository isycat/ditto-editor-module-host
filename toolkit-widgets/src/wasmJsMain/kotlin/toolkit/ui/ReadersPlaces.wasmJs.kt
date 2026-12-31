@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Compose lays an element of the page over each control for screen readers, its place in the page's units: the control's pixels
 * by its own density, which has the interface size in it as the page's has not, so they lay too far left and too small, over
 * other controls. A window's own element, at the page's density, is right: what is straight in it is made larger by the
 * interface size, and all it holds with it.
 */
@Composable
internal actual fun ReadersPlaces(interfaceSize: Float) {
    DisposableEffect(interfaceSize) {
        placeForReaders(interfaceSize.toDouble())
        onDispose { }
    }
}

/** In each of the page's Compose views: a page's views are drawn at one interface size, the person's. */
private fun placeForReaders(size: Double): Unit = js(
    """{
    for (const view of document.querySelectorAll('compose-component, compose-component > div')) {
        const within = view.shadowRoot;
        if (!within || !within.getElementById('cmp_a11y_root')) continue;
        let style = within.getElementById('toolkit-readers-places');
        if (!style) {
            style = document.createElement('style');
            style.id = 'toolkit-readers-places';
            within.appendChild(style);
        }
        style.textContent = size === 1 ? '' : '#cmp_a11y_root > * > * { zoom: ' + size + '; }';
    }
}""",
)
