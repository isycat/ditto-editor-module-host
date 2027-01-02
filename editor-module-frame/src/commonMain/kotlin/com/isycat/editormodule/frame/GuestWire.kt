package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.Dp
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

// What two programs in one page say to each other: each has its own memory and its own Compose, so all that crosses is bytes.

/** What the other program answered to a call it could not do, in its words. */
internal class GuestFailure(message: String) : Exception(message)

/**
 * The calls between a program and its guest, the same at both ends: [send] hands the other end a message and gives its
 * answer, before it returns. What takes its time is asked ([ask]) and answered by a call back.
 */
internal class GuestWire(private val scope: CoroutineScope, private val send: (ByteArray) -> ByteArray) {
    /** Does the call its number names, writing what it answers; what it throws, the caller hears. */
    var answers: (call: Int, MessageReader, MessageWriter) -> Unit = { call, _, _ -> error("nothing answers call $call") }

    /** As [answers], for what was asked. */
    var answersLater: suspend (call: Int, MessageReader, MessageWriter) -> Unit = { call, _, _ -> error("nothing answers call $call") }

    private val waiting = HashMap<Int, CompletableDeferred<MessageReader>>()
    private var asked = 0

    fun <T> call(call: Int, write: MessageWriter.() -> Unit = {}, read: MessageReader.() -> T): T {
        val answer = MessageReader(send(message { int(call); write() }))
        if (!answer.boolean()) throw GuestFailure(answer.string())
        return answer.read()
    }

    fun call(call: Int, write: MessageWriter.() -> Unit = {}) = call(call, write) {}

    suspend fun <T> ask(call: Int, write: MessageWriter.() -> Unit = {}, read: MessageReader.() -> T): T {
        val id = asked++
        val answer = CompletableDeferred<MessageReader>()
        waiting[id] = answer
        try {
            call(ASKED, { int(id); int(call); write() })
            return answer.await().read()
        } finally {
            waiting.remove(id)
        }
    }

    /** A message of the other end's, and its answer. Nothing is ever thrown through the page. */
    fun received(bytes: ByteArray): ByteArray = try {
        val reader = MessageReader(bytes)
        message {
            boolean(true)
            when (val call = reader.int()) {
                ASKED -> begin(reader)
                ANSWERED -> waiting[reader.int()]?.let { asked ->
                    val answer = MessageReader(reader.bytes())
                    if (answer.boolean()) asked.complete(answer) else asked.completeExceptionally(GuestFailure(answer.string()))
                }
                else -> answers(call, reader, this)
            }
        }
    } catch (failure: Throwable) {
        message { boolean(false); string(wordsOf(failure)) }
    }

    /** Begun in the call itself, as a browser lets a page ask the person for a directory only within their click. */
    private fun begin(reader: MessageReader) {
        val id = reader.int()
        val call = reader.int()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val answer = try {
                message { boolean(true); answersLater(call, reader, this) }
            } catch (failure: Throwable) {
                message { boolean(false); string(wordsOf(failure)) }
            }
            told(id, answer)
        }
    }

    private fun told(id: Int, answer: ByteArray) {
        send(message { int(ANSWERED); int(id); bytes(answer) })
    }

    private fun wordsOf(failure: Throwable) = failure.message ?: failure::class.simpleName ?: "it failed"

    private inline fun message(write: MessageWriter.() -> Unit): ByteArray = MessageWriter().apply(write).toBytes()

    private companion object {
        const val ASKED = -1
        const val ANSWERED = -2
    }
}

internal fun MessageWriter.text(value: String?) {
    boolean(value != null)
    if (value != null) string(value)
}

internal fun MessageReader.text(): String? = if (boolean()) string() else null

internal fun MessageWriter.strings(values: List<String>) = list(values) { string(it) }

internal fun MessageReader.strings(): List<String> = list { string() }

private fun MessageWriter.float(value: Float) = int(value.toRawBits())

private fun MessageReader.float(): Float = Float.fromBits(int())

/** The pictures written to one end, each whole the first time and by its number after ([IconsRead]). */
internal class IconsWritten {
    private val sent = HashMap<ImageVector, Int>()
    private var last: Pair<ImageVector, Int>? = null

    fun write(icon: ImageVector?, to: MessageWriter) {
        if (icon == null) return to.int(NONE)
        last?.let { (image, id) -> if (image === icon) { to.int(id); return to.boolean(false) } }
        val known = sent[icon]
        val id = known ?: sent.size
        last = icon to id
        to.int(id)
        to.boolean(known == null)
        if (known != null) return
        sent[icon] = id
        to.string(icon.name)
        for (size in listOf(icon.defaultWidth.value, icon.defaultHeight.value, icon.viewportWidth, icon.viewportHeight)) to.float(size)
        to.int(icon.tintColor.toArgb())
        to.boolean(icon.autoMirror)
        group(icon.root, to)
    }

    private fun group(group: VectorGroup, to: MessageWriter) {
        for (at in listOf(group.rotation, group.pivotX, group.pivotY, group.scaleX, group.scaleY, group.translationX, group.translationY)) to.float(at)
        path(group.clipPathData, to)
        to.list(group.toList()) { node ->
            boolean(node is VectorGroup)
            if (node is VectorGroup) group(node, this) else drawn(node as VectorPath, this)
        }
    }

    private fun drawn(path: VectorPath, to: MessageWriter) {
        path(path.pathData, to)
        to.boolean(path.pathFillType == PathFillType.EvenOdd)
        for ((brush, alpha) in listOf(path.fill to path.fillAlpha, path.stroke to path.strokeAlpha)) {
            to.boolean(brush != null)
            // A gradient shows in one colour: no icon of a program has one.
            if (brush != null) to.int(((brush as? SolidColor)?.value ?: Color.Black).toArgb())
            to.float(alpha)
        }
        to.float(path.strokeLineWidth)
        to.int(CAPS.indexOf(path.strokeLineCap))
        to.int(JOINS.indexOf(path.strokeLineJoin))
        to.float(path.strokeLineMiter)
    }

    private fun path(nodes: List<PathNode>, to: MessageWriter) = to.list(nodes) { node ->
        fun put(kind: Int, vararg at: Float) {
            int(kind)
            for (number in at) float(number)
        }
        fun of(flag: Boolean) = if (flag) 1f else 0f
        when (node) {
            PathNode.Close -> put(0)
            is PathNode.MoveTo -> put(1, node.x, node.y)
            is PathNode.RelativeMoveTo -> put(2, node.dx, node.dy)
            is PathNode.LineTo -> put(3, node.x, node.y)
            is PathNode.RelativeLineTo -> put(4, node.dx, node.dy)
            is PathNode.HorizontalTo -> put(5, node.x)
            is PathNode.RelativeHorizontalTo -> put(6, node.dx)
            is PathNode.VerticalTo -> put(7, node.y)
            is PathNode.RelativeVerticalTo -> put(8, node.dy)
            is PathNode.CurveTo -> put(9, node.x1, node.y1, node.x2, node.y2, node.x3, node.y3)
            is PathNode.RelativeCurveTo -> put(10, node.dx1, node.dy1, node.dx2, node.dy2, node.dx3, node.dy3)
            is PathNode.ReflectiveCurveTo -> put(11, node.x1, node.y1, node.x2, node.y2)
            is PathNode.RelativeReflectiveCurveTo -> put(12, node.dx1, node.dy1, node.dx2, node.dy2)
            is PathNode.QuadTo -> put(13, node.x1, node.y1, node.x2, node.y2)
            is PathNode.RelativeQuadTo -> put(14, node.dx1, node.dy1, node.dx2, node.dy2)
            is PathNode.ReflectiveQuadTo -> put(15, node.x, node.y)
            is PathNode.RelativeReflectiveQuadTo -> put(16, node.dx, node.dy)
            is PathNode.ArcTo -> put(17, node.horizontalEllipseRadius, node.verticalEllipseRadius, node.theta, of(node.isMoreThanHalf), of(node.isPositiveArc), node.arcStartX, node.arcStartY)
            is PathNode.RelativeArcTo -> put(18, node.horizontalEllipseRadius, node.verticalEllipseRadius, node.theta, of(node.isMoreThanHalf), of(node.isPositiveArc), node.arcStartDx, node.arcStartDy)
        }
    }
}

/** The pictures the other end wrote ([IconsWritten]). */
internal class IconsRead {
    private val known = HashMap<Int, ImageVector>()

    fun read(from: MessageReader): ImageVector? {
        val id = from.int()
        if (id == NONE) return null
        if (!from.boolean()) return known[id]
        val icon = ImageVector.Builder(
            from.string(), Dp(from.float()), Dp(from.float()), from.float(), from.float(), Color(from.int()).takeIf { it.alpha > 0f } ?: Color.Unspecified, autoMirror = from.boolean(),
        ).apply { group(from) }.build()
        known[id] = icon
        return icon
    }

    private fun ImageVector.Builder.group(from: MessageReader) {
        addGroup("", from.float(), from.float(), from.float(), from.float(), from.float(), from.float(), from.float(), path(from))
        repeat(from.int()) { if (from.boolean()) group(from) else drawn(from) }
        clearGroup()
    }

    private fun ImageVector.Builder.drawn(from: MessageReader) {
        val nodes = path(from)
        val fillType = if (from.boolean()) PathFillType.EvenOdd else PathFillType.NonZero
        fun brush() = if (from.boolean()) SolidColor(Color(from.int())) else null
        val fill = brush()
        val fillAlpha = from.float()
        val stroke = brush()
        val strokeAlpha = from.float()
        addPath(
            nodes, fillType, "", fill, fillAlpha, stroke, strokeAlpha, from.float(),
            CAPS.getOrElse(from.int()) { StrokeCap.Butt }, JOINS.getOrElse(from.int()) { StrokeJoin.Miter }, from.float(),
        )
    }

    private fun path(from: MessageReader): List<PathNode> = from.list {
        fun n() = float()
        when (val kind = int()) {
            0 -> PathNode.Close
            1 -> PathNode.MoveTo(n(), n())
            2 -> PathNode.RelativeMoveTo(n(), n())
            3 -> PathNode.LineTo(n(), n())
            4 -> PathNode.RelativeLineTo(n(), n())
            5 -> PathNode.HorizontalTo(n())
            6 -> PathNode.RelativeHorizontalTo(n())
            7 -> PathNode.VerticalTo(n())
            8 -> PathNode.RelativeVerticalTo(n())
            9 -> PathNode.CurveTo(n(), n(), n(), n(), n(), n())
            10 -> PathNode.RelativeCurveTo(n(), n(), n(), n(), n(), n())
            11 -> PathNode.ReflectiveCurveTo(n(), n(), n(), n())
            12 -> PathNode.RelativeReflectiveCurveTo(n(), n(), n(), n())
            13 -> PathNode.QuadTo(n(), n(), n(), n())
            14 -> PathNode.RelativeQuadTo(n(), n(), n(), n())
            15 -> PathNode.ReflectiveQuadTo(n(), n())
            16 -> PathNode.RelativeReflectiveQuadTo(n(), n())
            17 -> PathNode.ArcTo(n(), n(), n(), n() > 0, n() > 0, n(), n())
            18 -> PathNode.RelativeArcTo(n(), n(), n(), n() > 0, n() > 0, n(), n())
            else -> error("no part $kind of a path")
        }
    }
}

private const val NONE = -1
private val CAPS = listOf(StrokeCap.Butt, StrokeCap.Round, StrokeCap.Square)
private val JOINS = listOf(StrokeJoin.Miter, StrokeJoin.Round, StrokeJoin.Bevel)
