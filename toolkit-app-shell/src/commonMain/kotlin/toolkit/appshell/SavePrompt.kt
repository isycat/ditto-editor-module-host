package toolkit.appshell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Text
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.OverWindow
import toolkit.ui.TabWindow

/** A document the save prompt asks about: its name, and the icon its tab has. */
class UnsavedDocument(val name: String, val icon: ImageVector? = null)

/**
 * The question every program asks before work unsaved would be lost, over the window it is composed in: "Save changes to
 * …?", naming the one document, or listing each of several, with Save (Enter; Save all for several), Cancel (Escape),
 * and Don't save aside.
 */
@Composable
fun SavePrompt(documents: List<UnsavedDocument>, onSave: () -> Unit, onDiscard: () -> Unit, onCancel: () -> Unit) = OverWindow {
    val one = documents.singleOrNull()
    val lost = "Your changes are lost if you don't save them.".loc
    Dialog(
        if (one != null) "Save changes to {document}?".loc("document" to one.name) else "Save changes to {count} document?".loc(documents.size, "Save changes to {count} documents?"),
        if (one != null) "Save".loc else "Save all".loc, onSave, onCancel, about = if (one != null) lost else "",
        aside = { Button("Don't save".loc, onDiscard, kind = ButtonKind.Text) },
        content = if (one != null) null else ({
            for (document in documents) Row(Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                com.isycat.compose.ditto.Icon(document.icon ?: Icons.File, null, size = 16.dp, tint = Ditto.colors.onSurfaceVariant)
                Text(document.name, color = Ditto.colors.onSurface)
            }
            Text(lost, color = Ditto.colors.onSurfaceVariant)
        }),
    )
}

/** [open]'s save prompt, over [window] (the main one for null) where what it asks shows there; nothing while it asks nothing. */
@Composable
fun <D : Any> SavePrompt(open: OpenDocuments<D>, window: TabWindow<D>? = null, icon: (D) -> ImageVector? = { null }) {
    val asked = open.asking?.takeIf { it.over === window } ?: return
    SavePrompt(asked.documents.map { UnsavedDocument(open.title(it), icon(it)) }, onSave = open::saveAsked, onDiscard = open::discardAsked, onCancel = open::cancelAsked)
}
