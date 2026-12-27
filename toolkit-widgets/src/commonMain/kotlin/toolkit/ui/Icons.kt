package toolkit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.times
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoIcons
import kotlin.math.roundToInt

/**
 * The icon set: line icons on a 24-unit grid with round ends, drawn as vectors so they stay crisp at every
 * scale and take any tint.
 */
object Icons {
    private val JOB_BARS = listOf("M4 5h8v3H4z", "M4 10.5h12v3H4z", "M4 16h5v3H4z")
    private val PIXEL_SQUARES = listOf("M4 4h5.3v5.3H4z", "M14.7 4H20v5.3h-5.3z", "M9.3 9.3h5.4v5.4H9.3z", "M4 14.7h5.3V20H4z", "M14.7 14.7H20V20h-5.3z")

    private fun icon(vararg paths: String, filled: Boolean = false): ImageVector =
        icon(paths.toList(), if (filled) paths.toList() else emptyList())

    /** Lines along [paths], with those also in [solid] filled, as a half-filled disc is. */
    private fun icon(vararg paths: String, solid: List<String>): ImageVector = icon(paths.toList(), solid)

    private fun icon(paths: List<String>, solid: List<String>): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            for (d in paths) {
                addPath(
                    pathData = addPathNodes(d),
                    fill = if (d in solid) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    /** A line icon drawn as the set's are, from [paths] on its 24-unit grid: for icons a module keeps beside what they are of. */
    fun line(vararg paths: String, filled: Boolean = false): ImageVector = icon(*paths, filled = filled)

    private const val CIRCLE = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18"

    val Select = icon("M5 3.5l12.5 7-5.5 1.6-2.6 5.4z")

    /** A pointer that clicks: trying a thing as its player would, where [Select] chooses it. */
    val Interact = icon("M9.5 9.5l10.5 4.4-4.5 1.6-1.6 4.5z", "M9.5 3.5v2.5", "M3.5 9.5h2.5", "M5.2 5.2l1.8 1.8")
    val Move = icon("M12 3v18M3 12h18", "M9 5.5l3-3 3 3M9 18.5l3 3 3-3M5.5 9l-3 3 3 3M18.5 9l3 3-3 3")
    val Rotate = icon("M20 12a8 8 0 1 1-2.6-5.9", "M20 3.5v5h-5")
    val Scale = icon("M3.5 13.5v7h7", "M13.5 3.5h7v7", "M20.5 3.5l-7.5 7.5M3.5 20.5l7.5-7.5")
    val World = icon(CIRCLE, "M3 12h18", "M12 3c3.2 3.2 3.2 14.8 0 18", "M12 3c-3.2 3.2-3.2 14.8 0 18")
    val Local = icon("M12 2.5l8.5 4.75v9.5L12 21.5l-8.5-4.75v-9.5z", "M12 21.5V12", "M20.5 7.25L12 12 3.5 7.25")
    val Snap = icon("M5 3.5v7.5a7 7 0 0 0 14 0V3.5h-4.2V11a2.8 2.8 0 0 1-5.6 0V3.5z", "M5 7.5h4.2M14.8 7.5H19")
    val Grid = icon(
        "M2.5 19.5h19", "M5.2 14.5h13.6", "M7 11h10", "M2.5 19.5L7 11", "M21.5 19.5L17 11", "M12 19.5V11",
        "M7.2 19.5l2.4-8.5", "M16.8 19.5l-2.4-8.5",
    )
    val Play = icon("M7 4.5l12 7.5-12 7.5z", filled = true)
    val Pause = icon("M8.5 5v14", "M15.5 5v14")
    val Step = icon("M6 5.5l8.5 6.5L6 18.5z", "M18 5.5v13", filled = false)
    val Stop = icon("M6.5 6.5h11v11h-11z", filled = true)
    val Directory = icon("M3 7.5A2 2 0 0 1 5 5.5h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val File = icon("M14 3H6.5a1 1 0 0 0-1 1v16a1 1 0 0 0 1 1h11a1 1 0 0 0 1-1V7.5z", "M14 3v4.5h4.5")
    /** An environment file, as a folded map: a place made of other things, apart from the ground and its settings. */
    val Scene = icon("M3.5 6.5l5.5-2.5 6 2.5 5.5-2.5v13.5l-5.5 2.5-6-2.5-5.5 2.5z", "M9 4v13.5", "M15 6.5V20")
    val Texture = icon("M4 4h16v16H4z", "M4 16.5l5-5 4 4 3-3 4 4", "M15 7a1.5 1.5 0 1 0 0.01 0")
    val Model = Local
    val Sphere = icon(CIRCLE, "M3 12c0 1.8 4 3.2 9 3.2s9-1.4 9-3.2")
    val Plane = icon("M3.5 16l4.5-7.5h12.5L16 16z")
    /** A prefab: a model's box with its lid filled in, so an instance tells from a model at a glance. */
    val Prefab = icon(
        listOf("M12 2.5l8.5 4.75v9.5L12 21.5l-8.5-4.75v-9.5z", "M12 21.5V12", "M12 2.5l8.5 4.75L12 12 3.5 7.25z"),
        solid = listOf("M12 2.5l8.5 4.75L12 12 3.5 7.25z"),
    )
    /** A component of no more telling kind: a module with its pins. */
    val Component = icon(
        "M6.5 6.5h11v11h-11z", "M10 10h4v4h-4z", "M10 3.5v3M14 3.5v3M10 17.5v3M14 17.5v3M3.5 10h3M3.5 14h3M17.5 10h3M17.5 14h3",
    )
    /** Game code, as behaviours are. */
    /** An interface of the game's: a screen with what it shows over the frame. */
    val Interface = icon("M3.5 5.5h17v13h-17z", "M6.5 9h5", "M6.5 15h3", "M14.5 15h3")
    val Code = icon("M8.5 6.5L3 12l5.5 5.5", "M15.5 6.5L21 12l-5.5 5.5", "M13.5 4.5l-3 15")
    /** What works a value out, as maths among a graph's nodes: "fx" (Material Symbols' "function"). */
    val Function = DittoIcons.symbol("M215-120q-41 0-68.5-24T119-204q0-27 15-43.5t39-16.5q21 0 34.5 12t13.5 32q0 11-4.5 20.5T204-184q4 2 8.5 3t9.5 1q13 0 22-12.5t13-32.5l69-355h-96q-13 0-21.5-8.5T200-610q0-13 8.5-21.5T230-640h107l21-106q9-45 36-69.5t67-24.5q41 0 67.5 24t26.5 60q0 27-15 43.5T501-696q-20 0-34-11.5T453-738q0-10 4-19.5t10-15.5q-2-2-6-3.5t-8-1.5q-13 0-22.5 12T417-735l-18 95h159q13 0 21.5 8.5T588-610q0 13-8.5 21.5T558-580h-17l83 96 78-96h-18q-13 0-21.5-8.5T654-610q0-13 8.5-21.5T684-640h126q13 0 21.5 8.5T840-610q0 13-8.5 21.5T810-580h-28L662-439l120 139h28q13 0 21.5 8.5T840-270q0 13-8.5 21.5T810-240H684q-13 0-21.5-8.5T654-270q0-13 8.5-21.5T684-300h18l-80-93-82 93h18q13 0 21.5 8.5T588-270q0 13-8.5 21.5T558-240H432q-13 0-21.5-8.5T402-270q0-13 8.5-21.5T432-300h29l121-139-121-141h-74l-71 366q-8 45-34 69.5T215-120Z")
    val Sun = icon(
        "M12 8.2a3.8 3.8 0 1 0 0 7.6a3.8 3.8 0 1 0 0-7.6",
        "M12 2.5v2.2M12 19.3v2.2M2.5 12h2.2M19.3 12h2.2M5.3 5.3l1.55 1.55M17.15 17.15l1.55 1.55M5.3 18.7l1.55-1.55M17.15 6.85l1.55-1.55",
    )
    /** A point light: a bulb on its cap. */
    val PointLight = icon(
        "M12 3a6 6 0 0 0-3.5 10.9c0.6 0.5 1 1.2 1 2.1h5c0-0.9 0.4-1.6 1-2.1A6 6 0 0 0 12 3z",
        "M9.5 18.5h5M10.5 21h3",
    )
    /** A distant light: lamps glowing across the land, smaller and dimmer the further off, above the horizon. */
    val DistantLight = icon(
        "M2.5 19.5h19",
        "M6.5 11.2a0.8 0.8 0 1 0 0.01 0M6.5 8.5a3.5 3.5 0 1 0 0.01 0",
        "M14 12.2a0.6 0.6 0 1 0 0.01 0M14 10.3a2.5 2.5 0 1 0 0.01 0",
        "M19.5 13.1a0.4 0.4 0 1 0 0.01 0",
    )
    /** A spot light: its lamp and the cone of light it throws onto the ground. */
    val SpotLight = icon("M9 3h6l-1 5h-4z", "M10 8L5 19M14 8l5 11", "M3.5 21h17")
    /** The sky's dome over the horizon, with a star in it. */
    val Sky = icon("M2.5 19h19", "M4.5 19a7.5 7.5 0 0 1 15 0", "M17.5 3.5v3.5M15.75 5.25h3.5")
    /** Light bouncing: the sun's ray off the floor of a room's corner, on to its wall. */
    val GlobalIllumination = icon("M3.5 3.5v17h17", "M17 4.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z", "M15.2 10.8L12.5 16.5L7.5 12", "M7.5 15v-3h3")
    /** Fog lying low: three drifts, the lowest widest. */
    val Fog = icon("M3 18.5c3-1.6 6-1.6 9 0s6 1.6 9 0", "M5 13.5c2.33-1.3 4.67-1.3 7 0s4.67 1.3 7 0", "M8 8.5c1.33-1 2.67-1 4 0s2.67 1 4 0")
    /** Post-processing: the picture's tones, half lit and half dark. */
    val PostProcess = icon(listOf(CIRCLE, "M12 3a9 9 0 0 1 0 18z"), solid = listOf("M12 3a9 9 0 0 1 0 18z"))
    /** Attached to another: a link of a chain, as a socket holds what it carries. */
    val Link = icon("M10 14l4-4", "M8.6 11.4l-2.3 2.3a3.3 3.3 0 0 0 4.7 4.7l2.3-2.3", "M15.4 12.6l2.3-2.3a3.3 3.3 0 0 0-4.7-4.7l-2.3 2.3")
    /** Feet kept on the ground: a boot standing on it. */
    val Ground = icon("M3 21h18", "M7 3.5h4.5v8.7l5.6 2.3a2.6 2.6 0 0 1 1.7 2.4v1.6H7z")
    /** A body physics moves: a ball with the streaks of its fall. */
    val RigidBody = icon("M14.5 9.5a4.5 4.5 0 1 0 0 9a4.5 4.5 0 1 0 0-9", "M4 4.5l5 5M8 3.5l2.5 2.5M3.5 8.5l2.5 2.5")
    /** Colliders: their shape within the brackets of the space they take. */
    val BoxCollider = icon("M4 8.5V4h4.5M15.5 4H20v4.5M20 15.5V20h-4.5M8.5 20H4v-4.5", "M8.5 8.5h7v7h-7z")
    val SphereCollider = icon("M4 8.5V4h4.5M15.5 4H20v4.5M20 15.5V20h-4.5M8.5 20H4v-4.5", "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8")
    val CapsuleCollider = icon("M4 8.5V4h4.5M15.5 4H20v4.5M20 15.5V20h-4.5M8.5 20H4v-4.5", "M10 9.5a2 2 0 0 1 4 0v5a2 2 0 0 1-4 0z")
    val ConvexCollider = icon("M4 8.5V4h4.5M15.5 4H20v4.5M20 15.5V20h-4.5M8.5 20H4v-4.5", "M9 10l3.5-2.5 3.5 2-.5 5-4 1.5-3-2.5z")
    /** A collider of a model's triangles: a strip of them over sculpted ground, in the colliders' corners. */
    val MeshCollider = icon("M4 8.5V4h4.5M15.5 4H20v4.5M20 15.5V20h-4.5M8.5 20H4v-4.5", "M7 16l2.5-5 2.5 4 2.5-5.5 2.5 6.5z", "M9.5 11l2.5 4 2.5-5.5")
    /** Joints: two bodies held together. A weld: two blocks joined by a seam. */
    val FixedJoint = icon("M3.5 8h7v8h-7z", "M13.5 8h7v8h-7z", "M10.5 10.5h3M10.5 13.5h3")
    /** A hinge: two leaves turning about the pin between them. */
    val HingeJoint = icon("M12 4v16", "M10 6.5H4.5v11H10", "M14 6.5l5.5-2v15l-5.5-2")
    /** A ball and socket: a ball in a cup, a limb leaving it at an angle. */
    val BallJoint = icon("M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5", "M8 7a6 6 0 0 0 0 10", "M13.8 13.8l5.2 5.2")
    /** A ragdoll: a figure lying limp on the ground, an arm flung up, its legs apart. */
    val Ragdoll = icon(
        "M3 15a2 2 0 1 0 4 0a2 2 0 1 0-4 0", "M7 15.5h7", "M14 15.5l4 3h2.5", "M14 15.5l5-1.5 1.5-3", "M9.5 15.5l1.5-4 3-1", "M2.5 20.5h19",
    )
    /** A collider of a model's convex parts, as a blockout's: two such parts side by side, in the colliders' corners. */
    val ModelCollider = icon("M4 8.5V4h4.5M15.5 4H20v4.5M20 15.5V20h-4.5M8.5 20H4v-4.5", "M7.5 10.5l2.5-2 2 1.5v6h-4.5z", "M14 11.5l2-1.5 1.5 2-.5 4h-3z")
    /** A body of water: waves on its surface. */
    val Water = icon("M3 10c2-1.6 4-1.6 6 0s4 1.6 6 0 4-1.6 6 0", "M3 15c2-1.6 4-1.6 6 0s4 1.6 6 0 4-1.6 6 0")
    val Material = icon(CIRCLE, "M7.5 9.5a5 5 0 0 1 4.5-3")
    val Sound = icon("M4 9.5h3.5L13 5v14l-5.5-4.5H4z", "M16.5 8.8a4.5 4.5 0 0 1 0 6.4", "M19 6.3a8 8 0 0 1 0 11.4")
    /** Where the game hears from: an ear. */
    /** A place that changes how the game sounds: a speaker in a room's outline. */
    val SoundZone = icon("M4 4h16v16H4z", "M7.5 10.5h2l3-2.5v8l-3-2.5h-2z", "M15 10a3 3 0 0 1 0 4")
    val Ear = icon("M7 9.5a5 5 0 0 1 10 0c0 2.6-1.6 3.6-2.8 4.7-1 .9-1.4 2-1.4 3.2a3 3 0 0 1-5.6 1.4", "M9.8 9.6a2.2 2.2 0 0 1 4.4 0c0 1.1-.9 1.5-1.5 2")
    /** Sounds an animation's events play: a speaker beside a footprint. */
    val StepSound = icon("M3 13h2.5l3.5-3v9l-3.5-3H3z", "M16 3.5c1.6 0 2.4 1.5 2.2 3.4l-.4 2.6c-.2 1.3-1.7 1.8-2.6.9s-1-2.2-.9-3.6c.2-1.8.5-3.3 1.7-3.3z", "M15 13.5l3 .4", "M15.6 16.5c.8.1 1.5.8 1.3 1.8l-.2 1c-.2.9-1.1 1.2-1.8.6-.5-.4-.6-1.2-.5-2 .1-.9.4-1.5 1.2-1.4z")
    /** Music: two quavers beamed. */
    val Music = icon("M9 17.5V6l10-2.5v11.5", "M9 9.5l10-2.5", "M6.5 15.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5", "M16.5 13a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5")
    val Font = icon("M6 20L12 4l6 16", "M8.3 14h7.4")
    val Shader = icon("M8.5 6.5L3 12l5.5 5.5", "M15.5 6.5L21 12l-5.5 5.5")
    val Data = icon("M5 6.5h14M5 12h14M5 17.5h9")
    val Entity = icon("M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16", "M12 10.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3")
    val Light = icon("M9.5 18h5M10.5 21h3", "M12 3a6 6 0 0 0-4 10.4c.8.8 1.2 1.6 1.2 2.6h5.6c0-1 .4-1.8 1.2-2.6A6 6 0 0 0 12 3z")
    val Camera = icon("M3 7h12.5v10H3z", "M15.5 10.5L21 7.5v9l-5.5-3")
    val Eye = icon("M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z", "M12 9.2a2.8 2.8 0 1 0 0 5.6a2.8 2.8 0 1 0 0-5.6")
    val EyeOff = icon("M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z", "M3.5 3.5l17 17")
    val Speaker = icon("M4 9.5v5h3.5l5 4v-13l-5 4z", "M16 9a4.2 4.2 0 0 1 0 6", "M18.6 6.4a8 8 0 0 1 0 11.2")
    val SpeakerOff = icon("M4 9.5v5h3.5l5 4v-13l-5 4z", "M16.5 9.5l5 5M21.5 9.5l-5 5")
    val Search = icon("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13", "M20.5 20.5l-5.4-5.4")
    /** A funnel: shows only some kinds of thing. */
    val Filter = icon("M4 5h16l-6.2 7.4V19l-3.6-1.8v-4.8z")
    val Plus = icon("M12 5v14M5 12h14")
    val Close = icon("M6.5 6.5l11 11M17.5 6.5l-11 11")
    val ChevronRight = icon("M9.5 6l6 6-6 6")
    val Back = icon("M14.5 6l-6 6 6 6")
    val Forward = icon("M9.5 6l6 6-6 6")
    /** To the directory holding this one. */
    val Up = icon("M12 19V5", "M6 11l6-6 6 6")
    /** A disk drive. */
    val Drive = icon("M3.5 13.5l2.5-8h12l2.5 8", "M3.5 13.5h17v5a1.5 1.5 0 0 1-1.5 1.5H5a1.5 1.5 0 0 1-1.5-1.5z", "M16.5 17h.01")
    /** A person's home directory. */
    val Home = icon("M4 11l8-7 8 7", "M6 9.5V20h12V9.5", "M10 20v-5h4v5")
    val ChevronDown = icon("M6 9.5l6 6 6-6")
    val More = icon("M5 12h.01M12 12h.01M19 12h.01")
    /** A grip: what a row is dragged by. */
    val Grip = icon("M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01")
    val Settings = icon(
        "M10.37 5.19L10.57 2.51L13.43 2.51L13.63 5.19A7 7 0 0 1 15.66 6.03L17.7 4.28L19.72 6.3L17.97 8.34A7 7 0 0 1 " +
            "18.81 10.37L21.49 10.57L21.49 13.43L18.81 13.63A7 7 0 0 1 17.97 15.66L19.72 17.7L17.7 19.72L15.66 17.97A7 7 0 " +
            "0 1 13.63 18.81L13.43 21.49L10.57 21.49L10.37 18.81A7 7 0 0 1 8.34 17.97L6.3 19.72L4.28 17.7L6.03 15.66A7 7 0 " +
            "0 1 5.19 13.63L2.51 13.43L2.51 10.57L5.19 10.37A7 7 0 0 1 6.03 8.34L4.28 6.3L6.3 4.28L8.34 6.03A7 7 0 0 1 " +
            "10.37 5.19Z",
        "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6",
    )
    val Save = icon("M5 3.5h11l3.5 3.5v12.5a1.5 1.5 0 0 1-1.5 1.5H5a1.5 1.5 0 0 1-1.5-1.5V5A1.5 1.5 0 0 1 5 3.5z", "M7.5 3.5v5h8v-5", "M7.5 21v-7h9v7")
    val Undo = icon("M9 14.5L4 9.5l5-5", "M4 9.5h11a5 5 0 0 1 0 10h-3")
    val Redo = icon("M15 14.5l5-5-5-5", "M20 9.5H9a5 5 0 0 0 0 10h3")
    val Trash = icon("M4 7h16", "M10 11v6M14 11v6", "M6 7l1 13h10l1-13", "M9 7V4h6v3")
    val Detach = icon("M14 4h6v6", "M20 4l-8.5 8.5", "M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5")
    val Export = icon("M12 15V3.5", "M7.5 8L12 3.5 16.5 8", "M4 13.5v5.5a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-5.5")
    /** Export's arrow turned in: what comes into the document from outside. */
    val Import = icon("M12 3.5V15", "M7.5 10.5L12 15 16.5 10.5", "M4 13.5v5.5a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-5.5")
    val Help = icon(CIRCLE, "M9.6 9.4a2.5 2.5 0 1 1 3.4 2.4c-.6.3-1 .8-1 1.5v.5", "M12 17v.01")
    /** A keyboard: a row of keys over its space bar. */
    val Keyboard = icon(
        "M3.5 6.5h17a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-17a1 1 0 0 1-1-1v-9a1 1 0 0 1 1-1z",
        "M6.5 10h.01M9.5 10h.01M12.5 10h.01M15.5 10h.01M18.5 10h.01",
        "M8 14h8",
    )
    /** How fast the environment view's camera flies: a gauge. */
    val Speed = icon("M4.2 16.5a8.5 8.5 0 1 1 15.6 0", "M12 14l4-4.5", "M12 12.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8")
    val Attach = icon("M10 14l-6 6", "M4 14v6h6", "M9.5 4H19a1 1 0 0 1 1 1v9.5a1 1 0 0 1-1 1h-4.5")
    /** The room inside a box, each side: a square with a mark in from each edge. */
    val Padding = icon("M3.5 3.5h17v17h-17z", "M12 7v2.5M12 14.5V17M7 12h2.5M14.5 12H17")
    val Layout = icon("M3.5 3.5h17v17h-17z", "M3.5 9h17", "M9 9v11.5")
    /** Four views, as an editor's split viewport: a square in quarters. */
    val Split = icon("M3.5 3.5h17v17h-17z", "M3.5 12h17", "M12 3.5v17")
    /** X-ray: two squares, the one behind seen through the one in front, as Blender's x-ray button draws it. */
    val XRay = icon("M3.5 9.5h11v11h-11z", "M9.5 3.5h11v11h-11z")
    val Console = icon("M4.5 17l5.5-5-5.5-5", "M12.5 18.5h7")
    val Warning = icon("M12 3.5l9.5 17h-19z", "M12 10v4.5", "M12 17.6v.01")
    val Error = icon(CIRCLE, "M9 9l6 6M15 9l-6 6")
    val Info = icon(CIRCLE, "M12 11v5.5", "M12 7.6v.01")
    /** The logo's crescent and sparkles as a line glyph, for menus. */
    val Moon = icon(
        "M9.27 6.01A7.41 7.41 0 1 0 18.14 15.09A6.56 6.56 0 0 1 9.27 6.01Z",
        "M17.8 7.7Q18.27 10.13 20.7 10.6Q18.27 11.07 17.8 13.5Q17.33 11.07 14.9 10.6Q17.33 10.13 17.8 7.7Z",
        "M15.47 3.38Q15.69 4.56 16.87 4.78Q15.69 5 15.47 6.18Q15.25 5 14.07 4.78Q15.25 4.56 15.47 3.38Z",
    )
    val Hierarchy = icon("M4 4h6v4H4z", "M14 9.5h6v4h-6z", "M14 16h6v4h-6z", "M7 8v10h7", "M7 11.5h7")
    val Inspector = icon("M4 6.5h9M17 6.5h3M15 4.5v4", "M4 12h3M11 12h9M9 10v4", "M4 17.5h11M19 17.5h1M17 15.5v4")
    /** Framing: a target in the view's corners, apart from the corners alone that read as making a window larger. */
    val Focus = icon("M4 9V4h5", "M15 4h5v5", "M20 15v5h-5", "M9 20H4v-5", "M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5")
    val Lock = icon("M6 11h12v9.5H6z", "M8.5 11V7.5a3.5 3.5 0 0 1 7 0V11")
    /** Duplicating: a second sheet with a plus, apart from copying's two sheets. */
    val Duplicate = icon("M8.5 8.5h11.5V20H8.5z", "M4 15.5V4h11.5", "M14.25 11.5v5.5M11.5 14.25h5.5")
    /** Copying: two sheets. */
    val Copy = icon("M8.5 8.5h11.5V20H8.5z", "M4 15.5V4h11.5")
    /** Cutting: scissors. */
    val Cut = icon(
        "M6.5 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5", "M17.5 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5",
        "M8.3 15.3L18 3.5", "M15.7 15.3L6 3.5",
    )
    /** Pasting: a clipboard. */
    val Paste = icon("M8 5H6a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1h-2", "M9 3.5h6v3H9z")
    /** Renaming: a pencil. */
    val Rename = icon("M4 20h4L18.5 9.5a2.8 2.8 0 0 0-4-4L4 16z", "M13.5 6.5l4 4")
    /** Setting down on the ground: an arrow down onto it. */
    val Drop = icon("M12 3.5v11", "M7.5 10L12 14.5 16.5 10", "M4 19.5h16")
    /** Seeing only this: an eye whose pupil is filled. */
    val Solo = icon(
        listOf("M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z", "M12 9.2a2.8 2.8 0 1 0 0 5.6a2.8 2.8 0 1 0 0-5.6"),
        listOf("M12 9.2a2.8 2.8 0 1 0 0 5.6a2.8 2.8 0 1 0 0-5.6"),
    )
    /** Showing one layer alone, without the others: a stack of layers whose top one is filled. */
    val LayerAlone = icon(
        listOf("M12 3.5l8.5 4.5-8.5 4.5-8.5-4.5z", "M3.5 12l8.5 4.5 8.5-4.5", "M3.5 16l8.5 4.5 8.5-4.5"),
        listOf("M12 3.5l8.5 4.5-8.5 4.5-8.5-4.5z"),
    )
    /** Looking from something as a camera there would: a camera with its lens. */
    val LookFrom = icon("M3 7h12.5v10H3z", "M15.5 10.5L21 7.5v9l-5.5-3", "M9.25 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4")
    /** Making a child: a branch stepping down to a new entry. */
    val AddChild = icon("M5 4v9.5h6", "M17 10v7M13.5 13.5h7")
    /** The environment, all a level stands in: mountains under a sun, as the design draws it. */
    val Environment = icon("M2.5 19.5l6-9.5 4.2 6.2 2.6-3.6 6.2 6.9z", "M17 4a2.4 2.4 0 1 0 0 4.8a2.4 2.4 0 1 0 0-4.8")
    /** A skinned mesh: a bone lying flat, its two knobbed ends, which the mesh follows; apart from scaling's diagonal. */
    val Bone = icon(
        "M7 12h10",
        "M3.6 10a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0-3.8 0", "M3.6 14a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0-3.8 0",
        "M16.6 10a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0-3.8 0", "M16.6 14a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0-3.8 0",
    )
    /** Where the environment centres: a pin over a ring of ground. */
    val Pin = icon("M12 3.5a3.5 3.5 0 0 1 3.5 3.5c0 2.6-3.5 6.5-3.5 6.5S8.5 9.6 8.5 7A3.5 3.5 0 0 1 12 3.5z", "M5 16.5c0 1.4 3.1 2.5 7 2.5s7-1.1 7-2.5S15.9 14 12 14s-7 1.1-7 2.5z")
    /** Keeping what the game made of a thing when play stops: a push pin, its head, its collar and its point. */
    val Keep = icon("M9 3.5h6", "M10 3.5v5L7 12h10l-3-3.5v-5", "M12 12v8.5")
    /** Moving something to where the view stands: an arrow into the camera, apart from the camera itself. */
    val ToCamera = icon("M9.5 8h7.5v8H9.5z", "M17 11l4-2.2v6.4L17 13", "M2.5 12h5", "M5.5 9.5l2.5 2.5-2.5 2.5")
    val Refresh = icon("M20 11.5a8 8 0 1 0-2.3 5.6", "M20 4.5v7h-7")
    val Check = icon("M5 12.5l4.5 4.5L19 7.5")
    /** A bug, for reporting one: its body split down the middle, head, legs and feelers. */
    val Bug = icon(
        "M8 11a4 4 0 0 1 8 0v3.5a4 4 0 0 1-8 0z", "M9.5 7.5a2.5 2.5 0 0 1 5 0", "M12 11v7.5",
        "M8 12.5H4.5M16 12.5h3.5M8.3 16.2L5.5 18.5M15.7 16.2l2.8 2.3M8.5 9.5L6 7.5M15.5 9.5L18 7.5", "M10.3 5.3L9 3.5M13.7 5.3L15 3.5",
    )
    /** What someone has to say: a speech bubble. */
    val Feedback = icon("M4 5h16v11.5h-8L7.5 20.5v-4H4z", "M8 9.2h8M8 12.5h5")
    /** A game controller: the `sports_esports` of Google's Material Symbols (rounded, weight 400; Apache License 2.0), as the design draws it. */
    val Game = DittoIcons.symbol("M182-200q-51 0-79-35.5T82-322l42-300q9-60 53.5-99T282-760h396q60 0 104.5 39t53.5 99l42 300q7 51-21 86.5T778-200q-21 0-39-7.5T706-230l-90-90H344l-90 90q-15 15-33 22.5t-39 7.5Zm16-86 114-114h336l114 114q2 2 16 6 11 0 17.5-6.5T800-304l-44-308q-4-29-26-48.5T678-680H282q-30 0-52 19.5T204-612l-44 308q-2 11 4.5 17.5T182-280q2 0 16-6Zm482-154q17 0 28.5-11.5T720-480q0-17-11.5-28.5T680-520q-17 0-28.5 11.5T640-480q0 17 11.5 28.5T680-440Zm-80-120q17 0 28.5-11.5T640-600q0-17-11.5-28.5T600-640q-17 0-28.5 11.5T560-600q0 17 11.5 28.5T600-560Zm-120 80Zm-170-30v40q0 13 8.5 21.5T340-440q13 0 21.5-8.5T370-470v-40h40q13 0 21.5-8.5T440-540q0-13-8.5-21.5T410-570h-40v-40q0-13-8.5-21.5T340-640q-13 0-21.5 8.5T310-610v40h-40q-13 0-21.5 8.5T240-540q0 13 8.5 21.5T270-510h40Z")
    val Players = icon("M9 4a3.5 3.5 0 1 0 0.01 0", "M2.5 20v-1.5a5 5 0 0 1 5-5h3a5 5 0 0 1 5 5V20", "M16 4.3a3.5 3.5 0 0 1 0 6.4", "M18.5 13.8a5 5 0 0 1 3 4.7V20")
    val Animation = icon("M12 4.5a2 2 0 1 0 0.01 0", "M12 6.5v6l-3.5 7M12 12.5l3.5 7", "M7 9.5l5-1 5 1")
    val Profiler = icon("M3.5 20.5h17", "M6 20.5V13", "M10 20.5V8", "M14 20.5V11", "M18 20.5V5")
    val Assets = icon("M4 4h7v7H4z", "M13 4h7v7h-7z", "M4 13h7v7H4z", "M13 13h7v7h-7z")
    /** An open world split into cells: a map's grid. */
    val WorldGrid = icon("M4 4h16v16H4z", "M4 9.33h16M4 14.67h16", "M9.33 4v16M14.67 4v16")
    /** One cell of an open world's grid, its neighbours' corners round it. */
    val GridCell = icon("M9 9h6v6H9z", "M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4")
    /** A region of an open world seen from far off: its square, and a simplified skyline in it. */
    val StandIn = icon("M4 4h16v16H4z", "M4 16l5-6 3 3 3-4 5 6")
    /** What an open world loads around: a point sending out rings. */
    val PlayerView = icon("M7 5.5a2.5 2.5 0 1 0 0.01 0", "M2.5 20v-1.5a4.5 4.5 0 0 1 9 0V20", "M11 7l9.5-3.5M11 9l9.5 3.5", "M20.5 3.5a9.5 9.5 0 0 1 0 9")
    val Streaming = icon("M12 10.5a1.5 1.5 0 1 0 0.01 0", "M8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7", "M5.5 5.5a9.2 9.2 0 0 0 0 13M18.5 5.5a9.2 9.2 0 0 1 0 13")
    val Terrain = icon("M2.5 19.5h19", "M3.5 19.5l5.5-9.5 3.5 5.5 3-4 5 8")
    /** Height as a map draws it: contour lines round a hill. */
    val Contours = icon(
        "M3.5 13c0-4.6 3.8-8.5 9-8.5s8 3.5 8 8-3.7 7-8.2 7S3.5 17.6 3.5 13z",
        "M7.5 12.8c0-2.5 2.1-4.6 4.9-4.6s4.1 1.9 4.1 4.3-2 3.8-4.4 3.8-4.6-1.1-4.6-3.5z",
        "M11 12.6c0-.8.6-1.3 1.4-1.3s1.2.5 1.2 1.2-.6 1.1-1.3 1.1-1.3-.3-1.3-1z",
    )
    /** A view's cross-section: two planes cutting a slice through a block. */
    val Section = icon("M6.5 4.5h11v15h-11z", "M3 10h18", "M3 14h18")
    /** A camera that follows round what it looks at: its orbit about a point. */
    val Orbit = icon("M12 10.5a1.5 1.5 0 1 0 0.01 0", "M3.5 12c0-2.5 3.8-4.5 8.5-4.5s8.5 2 8.5 4.5-3.8 4.5-8.5 4.5c-2 0-3.8-.4-5.2-1", "M8.5 13.3l-1.8 2.3 2.8.6")
    /** The window's own buttons, in the tab bar that is its title bar. */
    val Minimise = icon("M6 12.5h12")
    val Maximise = icon("M6.5 6.5h11v11h-11z")
    val Restore = icon("M6.5 9.5h8v8h-8z", "M9.5 9.5V6.5h8v8h-3")
    /** The menus, behind the hamburger at the start of the tab bar. */
    val Menu = icon("M4 7h16", "M4 12h16", "M4 17h16")
    /** The environment tools: a brush over hills. */
    val Tools = icon(
        "M2.5 20.5h13", "M3.5 20.5l4-6.5 2.5 3.5 2-2.5 2.5 5.5",
        "M20.5 3.5l1 1-6 6-1-1z", "M14 10.5c-1.3 0-2.3.9-2.3 2.2 0 .9-.6 1.7-1.6 2 2.4.7 5-.4 5.1-2.9",
    )
    /** Painted layers, one over another. */
    val Layers = icon("M12 3.5l8.5 4.5-8.5 4.5-8.5-4.5z", "M3.5 12l8.5 4.5 8.5-4.5", "M3.5 16l8.5 4.5 8.5-4.5")
    val Raise = icon("M3 20h18", "M4.5 20c2-5 4.6-7.5 7.5-7.5s5.5 2.5 7.5 7.5", "M12 9.5V3.5", "M9.5 6l2.5-2.5L14.5 6")
    val Flatten = icon("M3 20h18", "M4 20l4-6.5h8l4 6.5", "M5 8.5h14", "M5 6.5v4M19 6.5v4")
    val Smooth = icon("M3 9.5c1.5-3 3-3 4.5 0s3 3 4.5 0 3-3 4.5 0 3 3 4.5 0", "M3 17c3-2 6-2 9 0s6 2 9 0")
    val Clock = icon(CIRCLE, "M12 7.5V12l3 2")
    /** A value over the day: a curve rising to noon and falling again over a baseline. */
    /** A spline: a curve through its points. */
    val Spline = icon("M4 18c3-9 6-12 8-6s5 3 8-6", "M2.5 16.5h3v3h-3z", "M10.5 10.5h3v3h-3z", "M18.5 4.5h3v3h-3z")
    val DayCurve = icon("M3 20h18", "M3 16c3 0 4.5-10 9-10s6 10 9 10")
    val Frost = icon("M12 3v18", "M4.2 7.5l15.6 9", "M4.2 16.5l15.6-9", "M9.5 4.5L12 6.5l2.5-2M9.5 19.5L12 17.5l2.5 2")
    val Thaw = icon("M12 3.5c3 4 5.5 7.2 5.5 10.2a5.5 5.5 0 0 1-11 0c0-3 2.5-6.2 5.5-10.2z")
    /** A heaped cloud over a line of horizon. */
    val Cloud = icon("M7 16.5a4 4 0 0 1-.4-8 5.5 5.5 0 0 1 10.6 1.5 3.3 3.3 0 0 1 .3 6.5z", "M3 20h18")
    val Rain = icon("M7.5 14.5a4 4 0 0 1-.4-8 5.5 5.5 0 0 1 10.6 1.5 3.3 3.3 0 0 1 .3 6.5z", "M8.5 17.5l-1 2.5M12.5 17.5l-1 2.5M16.5 17.5l-1 2.5")
    val Gust = icon("M3 9.5h11a2.5 2.5 0 1 0-2.5-2.5", "M3 14.5h15a2.5 2.5 0 1 1-2.5 2.5", "M3 12h8")
    /** Wind kept out: gusts stopped at a wall. */
    val Shelter = icon("M16 3.5h3v17h-3z", "M3 8h10", "M3 12h7", "M3 16h10")
    /** Air bursting out from a point now and again: a small ring with rays. */
    val Burst = icon("M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5", "M12 3v3.5M12 17.5V21M3 12h3.5M17.5 12H21", "M5.6 5.6l2.5 2.5M15.9 15.9l2.5 2.5M5.6 18.4l2.5-2.5M15.9 8.1l2.5-2.5")
    /** Air blown down where a jump lands: a leap's arc over three gusts. */
    val Leap = icon("M4 15c1.5-7 10.5-7 12-1", "M16 14l.5-3M16 14l-3-.8", "M13 18h7M15 21h4M11 21h1")
    /** Spring brought to a place: a tulip. */
    val Bloom = icon("M12 21v-8", "M7.5 5l2.25 2 2.25-3.5 2.25 3.5L16.5 5c0 5-1.8 8-4.5 8s-4.5-3-4.5-8z", "M12 18.5c-2.6 0-4.4-1.6-5-4 2.6 0 4.4 1.6 5 4z")
    val Trample = icon(
        "M8 4.5c1.7 0 2.5 1.7 2.5 4 0 1.8-.8 3-2.5 3S5.5 10.3 5.5 8.5c0-2.3.8-4 2.5-4z", "M6.2 14h3.6",
        "M16 9.5c1.7 0 2.5 1.7 2.5 4 0 1.8-.8 3-2.5 3s-2.5-1.2-2.5-3c0-2.3.8-4 2.5-4z", "M14.2 19h3.6",
    )
    val Foliage = icon("M12 21v-9", "M12 12c0-4.5 2.5-7.5 7-8.5-.2 4.6-2.8 7.6-7 8.5z", "M12 15c0-3.4-2-5.6-5.5-6.2.2 3.4 2.1 5.6 5.5 6.2z")
    val Walk = icon(
        "M13.5 6.5a2 2 0 1 0 0.01 0", "M13 8.5l-1.5 5", "M11.5 13.5l3 3.5-.5 4", "M11.5 13.5l-2 3.5-3 2.5",
        "M12.8 9.5l2.7 2.3 2.3-.5", "M12.8 9.5l-2.6 1.8-1.7 2.4",
    )
    /** A navigation agent: a winding way from where it stands to a flag where it was sent. */
    val Route = icon("M5.5 19.5a1.5 1.5 0 1 0 0.01 0", "M7 19.5h5.5a3 3 0 0 0 0-6h-3a3 3 0 0 1 0-6H15", "M17.5 9.5v-6", "M17.5 3.5h3.5l-1 1.5 1 1.5h-3.5")
    /** A navigation area: a hatched patch of ground paths weigh or keep off. */
    val Zone = icon("M4 4h16v16H4z", "M4 12l8-8", "M4 20L20 4", "M12 20l8-8")
    /** A navigation link: a vault in an arc from one ledge to another. */
    val Vault = icon("M3 20h4", "M17 20h4", "M5 20c1.5-11 12.5-11 14 0", "M16 17.5l3 2.5 2.2-3.3")
    val Weather = icon("M8 16.5a3.5 3.5 0 0 1 .4-7 5 5 0 0 1 9.5 1.6 3 3 0 0 1-.4 5.4z", "M5 4.5l1.3 1.3M10 2.5v1.8M2.5 9.5h1.8")
    /** A die: rolls a new random seed. */
    val Dice = listOf("M8 7.4a0.6 0.6 0 1 0 0 1.2a0.6 0.6 0 1 0 0-1.2", "M16 7.4a0.6 0.6 0 1 0 0 1.2a0.6 0.6 0 1 0 0-1.2", "M12 11.4a0.6 0.6 0 1 0 0 1.2a0.6 0.6 0 1 0 0-1.2", "M8 15.4a0.6 0.6 0 1 0 0 1.2a0.6 0.6 0 1 0 0-1.2", "M16 15.4a0.6 0.6 0 1 0 0 1.2a0.6 0.6 0 1 0 0-1.2").let { pips -> icon(listOf("M6 3.5h12a2.5 2.5 0 0 1 2.5 2.5v12a2.5 2.5 0 0 1-2.5 2.5H6a2.5 2.5 0 0 1-2.5-2.5V6A2.5 2.5 0 0 1 6 3.5z") + pips, pips) }
    val Reset = icon("M4 12a8 8 0 1 0 2.3-5.6", "M4 4.5v5h5")
    val Erase = icon("M8.5 20l-4.3-4.3a1.6 1.6 0 0 1 0-2.3l9.1-9.1a1.6 1.6 0 0 1 2.3 0l4.3 4.3a1.6 1.6 0 0 1 0 2.3L12 20z", "M8.5 20h11.5", "M9.6 8.4l6 6")
    val Paint = icon("M19 3.5l1.5 1.5-8.5 8.5-1.5-1.5z", "M10 12.5c-2.2 0-3.8 1.4-3.8 3.6 0 1.6-1 2.9-2.7 3.4 3.9 1.1 8.3-.6 8.5-4.9")

    /** Jobs running: three bars of a list, the first part filled, as a progress list. */
    val Jobs = JOB_BARS.let { filled -> icon("M4 5h16v3H4z", "M4 10.5h16v3H4z", "M4 16h16v3H4z", *filled.toTypedArray(), solid = filled) }

    // Marking up a picture (the bug report's markup): its tools and line widths.
    /** Cutting a picture to a part of it: two right angles crossing. */
    val Crop = icon("M7 3v14h14", "M3 7h14v14")
    /** A pen's nib, drawing freehand. */
    val Pen = icon("M4 20l1.2-4.6L16.6 4a2 2 0 0 1 2.9 0l.5.5a2 2 0 0 1 0 2.9L8.6 18.8z", "M14.5 6l3.5 3.5")
    /** A broad marker over a line of text. */
    val Highlighter = icon("M9.5 15.5l-3-3 8.5-8.5 3 3z", "M6.5 12.5l-2.5 4.5 1.5 1.5 4.5-2.5", "M3.5 21h17")
    /** A line ending in a head. */
    val Arrow = icon("M5 19L19 5", "M10 5h9v9")
    val Rectangle = icon("M4 6h16v12H4z")
    val Ellipse = icon("M12 5.5c4.7 0 8.5 2.9 8.5 6.5s-3.8 6.5-8.5 6.5S3.5 15.6 3.5 12 7.3 5.5 12 5.5z")
    /** A capital T: words on the picture. */
    val Text = icon("M5 6V4.5h14V6", "M12 4.5v15", "M9 19.5h6")
    /** Squares of a coarse grid, as pixelated text is. */
    val Pixelate = PIXEL_SQUARES.let { squares -> icon("M4 4h16v16H4z", *squares.toTypedArray(), solid = squares) }
    /** A bar over a line: what is under it hidden. */
    val Redact = icon("M3.5 9h17v6h-17z", "M3.5 19h9", "M3.5 5h13", solid = listOf("M3.5 9h17v6h-17z"))
    /** Line widths: thin, medium and thick. */
    val LineThin = icon("M4 11.25h16v1.5H4z", filled = true)
    val LineMedium = icon("M4 10.5h16v3H4z", filled = true)
    val LineThick = icon("M4 9h16v6H4z", filled = true)
}

/** An icon from [Icons], tinted. */
@Composable
fun Icon(icon: ImageVector, tint: Color = Theme.colors.textSecondary, size: Dp = Metrics.iconSize, modifier: Modifier = Modifier) {
    Image(iconPainter(icon, size), contentDescription = null, modifier = modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

/**
 * The painters of the icons one theme shows, at the density and in the direction it draws in: an icon is made ready
 * once, and drawn to its picture once, for every place that shows it at one size, whatever each tints it. A place
 * that then draws it at another size (its element given less room than it asks) draws it rightly, its picture made
 * again as any painter's is.
 */
internal class IconPainters(val density: Density, val direction: LayoutDirection) {
    private class Kept(val icon: ImageVector, val pixels: Int, val painter: VectorPainter)

    /**
     * The last [KEPT] asked for, the latest first. Icons are told apart by which they are, not by what they hold (an
     * [ImageVector] compares and hashes its whole drawing), so they are looked through, the ones in use first.
     */
    private val kept = ArrayList<Kept>()

    /** The painter kept for [icon] drawn [pixels] across, if one is. */
    fun painter(icon: ImageVector, pixels: Int): VectorPainter? {
        val at = kept.indexOfFirst { it.icon === icon && it.pixels == pixels }
        if (at < 0) return null
        if (at > 0) kept.add(0, kept.removeAt(at))
        return kept[0].painter
    }

    /** Keeps [painter] for [icon] drawn [pixels] across, where none is kept yet. */
    fun keep(icon: ImageVector, pixels: Int, painter: VectorPainter) {
        if (kept.any { it.icon === icon && it.pixels == pixels }) return
        if (kept.size == KEPT) kept.removeAt(kept.lastIndex)
        kept.add(0, Kept(icon, pixels, painter))
    }

    private companion object {
        const val KEPT = 256
    }
}

/** The icon painters of the theme this is in ([EditorTheme] provides them). */
internal val LocalIconPainters = androidx.compose.runtime.staticCompositionLocalOf<IconPainters?> { null }

/**
 * [icon]'s painter for drawing it [size] across: its theme's, shared by every place that shows it so, or its own where
 * it is drawn at another density, in another direction or in no theme.
 */
@Composable
internal fun iconPainter(icon: ImageVector, size: Dp): VectorPainter {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shared = LocalIconPainters.current?.takeIf { it.density == density && it.direction == androidx.compose.ui.platform.LocalLayoutDirection.current }
        ?: return rememberVectorPainter(icon)
    val pixels = with(density) { size.roundToPx() }
    shared.painter(icon, pixels)?.let { return it }
    // Made here the first time it is asked for, as any icon's is, and kept for the next place.
    return rememberVectorPainter(icon).also { shared.keep(icon, pixels, it) }
}

/**
 * Draws [painter]'s icon, tinted, in the [wide] by [tall] pixels [left] from this element's left, at the middle of its
 * height: exactly as an [Icon] given that room in a row draws it, with no element made for it.
 */
internal fun DrawScope.drawIcon(painter: VectorPainter, tint: Color, left: Int, wide: Int, tall: Int) {
    val x = left
    val y = ((this.size.height.toInt() - tall) / 2f).roundToInt()
    // As an image draws its painter: scaled to fit what it is given, at its middle, cut to it.
    val given = Size(wide.toFloat(), tall.toFloat())
    val own = painter.intrinsicSize
    val source = Size(if (own.isSpecified && own.width.isFinite()) own.width else given.width, if (own.isSpecified && own.height.isFinite()) own.height else given.height)
    val scaled = if (wide != 0 && tall != 0) source * ContentScale.Fit.computeScaleFactor(source, given) else Size.Zero
    val within = Alignment.Center.align(IntSize(scaled.width.roundToInt(), scaled.height.roundToInt()), IntSize(wide, tall), layoutDirection)
    clipRect(x.toFloat(), y.toFloat(), (x + wide).toFloat(), (y + tall).toFloat()) {
        translate((x + within.x).toFloat(), (y + within.y).toFloat()) { with(painter) { draw(scaled, colorFilter = ColorFilter.tint(tint)) } }
    }
}
