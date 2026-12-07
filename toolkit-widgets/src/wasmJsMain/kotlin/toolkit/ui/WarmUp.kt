package toolkit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * What the app's first frames would otherwise stop to make, made while the page still shows its loading note: the
 * browser compiles a drawing program the first time a kind of drawing is drawn, and lays out a typeface's letters the
 * first time each size and weight of it is drawn, each a stall of a frame or more where the app first draws it (its
 * first frame, a document's first). So this draws the interface's every type style in each weight, its icons, its
 * widgets, and each kind of drawing the apps draw within each kind of clip and layer ([Kinds]), for [FRAMES]
 * frames, then [done].
 */
@Composable
internal fun WarmUp(done: () -> Unit) {
    val type = Theme.type
    val colors = Theme.colors
    val styles = listOf(type.body, type.label, type.small, type.heading, type.title, type.display, type.mono)
    val weights = listOf(FontWeight.Light, FontWeight(350), FontWeight.Normal, FontWeight.SemiBold, FontWeight.Bold)
    val picture = remember { ImageBitmap(64, 64) }
    // All of it drawn over itself in the page's corner: what falls outside the page is never drawn, so never warmed.
    Box(Modifier.fillMaxSize().background(colors.window)) {
        for (style in styles) for (weight in weights) {
            BasicText(LETTERS, style = style.copy(fontWeight = weight, color = colors.text), maxLines = 1, softWrap = false)
        }
        Box {
            for (icon in ICONS) Icon(icon)
            Icon(Icons.Plus, tint = colors.accent, size = 24.dp)
        }
        Box {
            Button("Warm", icon = Icons.Plus) {}
            Button("Warm", primary = true) {}
            Button("Warm", enabled = false) {}
            Checkbox(true, {})
            Checkbox(false, {})
            Label("Warm", color = colors.textSecondary)
        }
        Separator()
        // Each kind of drawing as drawn plain, and as drawn within each kind of clip and layer the interface draws in:
        // the browser compiles a program for each pairing, as for each kind alone.
        Box {
            Kinds(picture)
            Box(Modifier.clip(RoundedCornerShape(6.dp))) { Kinds(picture) }
            Box(Modifier.clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))) { Kinds(picture) }
            Box(Modifier.clip(RoundedCornerShape(topStart = 4.dp, bottomEnd = 12.dp))) { Kinds(picture) }
            Box(Modifier.clip(CircleShape)) { Kinds(picture) }
            Box(Modifier.clip(RectangleShape)) { Kinds(picture) }
        }
        Box {
            Box(Modifier.graphicsLayer { alpha = 0.5f }) { Kinds(picture) }
            Box(Modifier.graphicsLayer { clip = true; shape = RoundedCornerShape(8.dp); rotationZ = 10f }) { Kinds(picture) }
            Box(
                Modifier.size(40.dp).background(Brush.horizontalGradient(listOf(colors.panelRaised, colors.selection)), RoundedCornerShape(8.dp))
                    .border(1.dp, colors.focus, RoundedCornerShape(8.dp)).border(1.dp, colors.border, CircleShape),
            )
            Box(Modifier.size(40.dp).background(colors.accent, RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)))
            Box(Modifier.size(40.dp).background(colors.field, CircleShape))
        }
    }
    LaunchedEffect(Unit) {
        repeat(FRAMES) { withFrameNanos {} }
        done()
    }
}

/**
 * One of each kind of drawing the interface draws: fills, strokes and hairlines, curves, circles and arcs, gradients,
 * letters, pictures plain and tinted (as icons are), and rounded rectangles.
 */
@Composable
private fun Kinds(picture: ImageBitmap) {
    val colors = Theme.colors
    Box(Modifier.size(150.dp, 64.dp)) {
        Canvas(Modifier.size(150.dp, 64.dp)) {
            drawRect(colors.panel)
            val wave = Path().apply {
                moveTo(0f, size.height / 2)
                for (x in 0..size.width.toInt() step 3) lineTo(x.toFloat(), size.height / 2 + (x % 17 - 8) * 2f)
            }
            val wire = Path().apply {
                moveTo(4f, 4f)
                cubicTo(size.width / 2, 4f, size.width / 2, size.height - 4f, size.width - 4f, size.height - 4f)
                quadraticTo(size.width / 3, size.height, 4f, size.height / 2)
            }
            drawPath(wave, colors.accent, style = Stroke(1.5f))
            drawPath(wave, colors.accent.copy(alpha = 0.3f))
            drawPath(wave, colors.text, style = Stroke(4f, cap = StrokeCap.Round))
            drawPath(wire, colors.text, style = Stroke(0f))
            drawPath(wire, colors.text, style = Stroke(1f))
            drawPath(wire, colors.warning, style = Stroke(2.5f, cap = StrokeCap.Round))
            drawLine(colors.border, Offset.Zero, Offset(size.width, size.height), 1f)
            drawLine(colors.text, Offset(0f, size.height), Offset(size.width, 0f), 3f, StrokeCap.Round)
            drawCircle(colors.success, 6f, Offset(20f, 20f))
            drawCircle(colors.warning, 8f, Offset(40f, 20f), style = Stroke(2f))
            drawCircle(colors.text, 3f, Offset(52f, 20f), style = Stroke(1f))
            drawOval(colors.error, Offset(56f, 12f), Size(16f, 8f))
            drawRect(Brush.linearGradient(listOf(colors.accent, colors.error)), Offset(60f, 4f), Size(30f, 20f))
            drawRect(Brush.verticalGradient(listOf(colors.panel, colors.window, colors.text)), Offset(94f, 4f), Size(30f, 20f))
            drawRect(Brush.radialGradient(listOf(colors.text, Color.Transparent)), Offset(120f, 4f), Size(30f, 20f))
            drawRect(colors.border, Offset(2f, 30f), Size(40f, 20f), style = Stroke(1f))
            drawRoundRect(colors.field, Offset(44f, 30f), Size(40f, 20f), CornerRadius(4f))
            drawRoundRect(colors.borderStrong, Offset(88f, 30f), Size(40f, 20f), CornerRadius(4f), style = Stroke(1f))
            drawRoundRect(colors.accent, Offset(88f, 52f), Size(40f, 10f), CornerRadius(5f, 2f))
            drawArc(colors.accent, 0f, 270f, false, Offset(130f, 30f), Size(18f, 18f), style = Stroke(2f))
            drawArc(colors.accent, 0f, 120f, true, Offset(130f, 44f), Size(18f, 18f))
            drawImage(picture, dstSize = IntSize(24, 24), dstOffset = IntOffset(2, 36), filterQuality = FilterQuality.Low)
            drawImage(picture, dstSize = IntSize(90, 90), dstOffset = IntOffset(0, 0), alpha = 0.5f, filterQuality = FilterQuality.Medium)
            drawImage(picture, Offset(30f, 40f), colorFilter = ColorFilter.tint(colors.accent))
        }
        Row {
            BasicText("Warm 0.5", style = Theme.type.small.copy(color = colors.text))
            Icon(Icons.Plus, tint = colors.accent)
            Icon(Icons.Play)
        }
    }
}

/** The frames the warm-up draws: one to draw it all, one more for what its first frame drew late. */
private const val FRAMES = 2

/** The letters and signs the interface writes in (its signs from Toolkit Symbols), each in every style and weight. */
private const val LETTERS =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZ abcdefghijklmnopqrstuvwxyz 0123456789 .,:;!?'\"()[]{}<>/\\|-_+=*&%$#@^~` …·×÷±°–—’“”• ←↑→↓↵⇥⇧⇪⌘⌥⌃⌫⌦⏎−▸▾▴◂▲▼◀▶●○✓✕"

private val ICONS = listOf(
    Icons.Menu, Icons.Home, Icons.Search, Icons.Plus, Icons.Close, Icons.ChevronRight, Icons.ChevronDown, Icons.More,
    Icons.Directory, Icons.File, Icons.Save, Icons.Undo, Icons.Redo, Icons.Play, Icons.Pause, Icons.Stop, Icons.Eye,
    Icons.EyeOff, Icons.Trash, Icons.Warning, Icons.Check, Icons.Settings, Icons.Material, Icons.Model, Icons.Sound,
    Icons.Music, Icons.Export, Icons.Import, Icons.Duplicate, Icons.Refresh,
)
