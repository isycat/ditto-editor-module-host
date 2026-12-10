package toolkit.appshell.keys

import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.text.SourceText

/** A [KeyScope] with an [icon] that stands for it on the keys page, where its keys' scopes are toggled. */
class ShownKeyScope(id: String, named: SourceText, following: SourceText, val icon: ImageVector) : KeyScope(id, named, following)
