package toolkit.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.ui.Icon
import toolkit.ui.Label
import toolkit.ui.Separator
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.rememberHover

/** The page of [pages] that [name] names, by id or title; the first where it names none. */
fun preferencesPageNamed(pages: List<PreferencesPage>, name: String?): PreferencesPage =
    name?.let { pages.firstOrNull { page -> page.id.equals(it, ignoreCase = true) || page.title.equals(it, ignoreCase = true) } } ?: pages.first()

/**
 * What Preferences shows under its title: its [pages] down a rail at the left, as an IDE's settings list their sections,
 * each its icon and its whole title, the one [shown] lit in the accent; [shown] beside them, and where they are kept at
 * the foot. A click on a page in the rail shows it ([onShow]).
 */
@Composable
fun PreferencesContent(pages: List<PreferencesPage>, shown: PreferencesPage, modifier: Modifier, onShow: (PreferencesPage) -> Unit) {
    Row(modifier.background(Theme.colors.panel)) {
        Column(
            Modifier.width(IntrinsicSize.Max).widthIn(min = RAIL_LEAST).fillMaxHeight().background(Theme.colors.header)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (page in pages) RailPage(page, selected = shown === page) { onShow(page) }
        }
        Separator(vertical = true)
        // The page starts with what it holds; the window's own title names it.
        Column(Modifier.weight(1f).fillMaxHeight()) {
            shown.content(Modifier.weight(1f))
            Separator()
            Label(
                "Saved for you on this computer, not in any project.".loc,
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = Theme.type.small, color = Theme.colors.textMuted, maxLines = 2,
            )
        }
    }
}

/** A page in Preferences' rail: its icon and its whole title, lit while [selected] and under the pointer; its description its tip. */
@Composable
private fun RailPage(page: PreferencesPage, selected: Boolean, onClick: () -> Unit) {
    val hover = rememberHover()
    val colors = Theme.colors
    val tint = when {
        selected -> colors.accent
        hover.hovered -> colors.text
        else -> colors.textSecondary
    }
    Tip(page.description.loc, Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(RAIL_ROW).clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.selection else if (hover.hovered) colors.hover else Color.Transparent)
                .hoverable(hover.source)
                .clickable(hover.source, indication = null, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .semantics { contentDescription = page.title.loc }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(page.icon, tint = tint)
            Label(page.title.loc, color = if (selected) colors.accent else colors.text, maxLines = 1)
        }
    }
}

/** The least width of Preferences' rail, and the height of a page's place in it. */
private val RAIL_LEAST = 168.dp
private val RAIL_ROW = 32.dp
