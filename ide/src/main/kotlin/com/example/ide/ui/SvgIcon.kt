package com.example.ide.ui

import com.intellij.openapi.util.ScalableIcon
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.util.concurrent.ConcurrentHashMap
import javax.swing.Icon
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 把 SVG 源码渲染成 Swing 图标。
 *
 * 支持 `path`、`circle`、`ellipse`、`rect`、`line`、`polyline`、`polygon` 以及 `g`/`svg` 分组，
 * 支持 `fill`、`stroke`、`stroke-width`、`stroke-linecap`、`stroke-linejoin`、`transform`。
 * 颜色写成 `currentColor` 时跟随组件前景色，便于适配浅色/深色主题。
 */
class SvgIcon private constructor(
    private val markup: String,
    private val size: Int,
) : ScalableIcon {

    private val viewBox: Rectangle2D.Double
    private val shapes: List<ShapeNode>

    init {
        val root = runCatching { parseDocument(markup) }.getOrNull()
        val box = root?.let { readViewBox(it) } ?: Rectangle2D.Double(0.0, 0.0, 24.0, 24.0)
        viewBox = if (box.width > 0 && box.height > 0) box else Rectangle2D.Double(0.0, 0.0, 24.0, 24.0)
        shapes = buildList { if (root != null) collect(root, Style(), this) }
    }

    override fun getIconWidth(): Int = size

    override fun getIconHeight(): Int = size

    /** 当前实例对应的缩放比例（1x，即 [size] 就是逻辑像素尺寸）。 */
    override fun getScale(): Float = 1f

    /**
     * 供 HiDPI 与工具窗口侧边条使用：按比例重新生成一份位图尺寸更大的矢量图标。
     *
     * 工具窗口侧边条（`SquareStripeButton`）会把图标强制转成 [ScalableIcon] 再缩放，
     * 只实现 [Icon] 会在注册工具窗口时抛 ClassCastException，导致侧边条显示占位图标且点不开。
     */
    override fun scale(scaleFactor: Float): Icon {
        if (scaleFactor <= 0f || scaleFactor == 1f) return this
        return of(markup, max(1, (size * scaleFactor).roundToInt()))
    }

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        if (shapes.isEmpty()) return
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g2.translate(x, y)
            g2.scale(size / viewBox.width, size / viewBox.height)
            g2.translate(-viewBox.x, -viewBox.y)
            val tint = c?.foreground ?: Color.GRAY
            shapes.forEach { node ->
                paintOf(node.style.fill, tint)?.let { color ->
                    g2.color = color
                    g2.fill(node.shape)
                }
                paintOf(node.style.stroke, tint)?.let { color ->
                    g2.color = color
                    g2.stroke = BasicStroke(node.style.strokeWidth.toFloat(), node.style.cap, node.style.join)
                    g2.draw(node.shape)
                }
            }
        } finally {
            g2.dispose()
        }
    }

    private fun paintOf(paint: PaintSpec, tint: Color): Color? = when (paint) {
        PaintSpec.None -> null
        PaintSpec.Tint -> tint
        is PaintSpec.Fixed -> paint.color
    }

    private fun collect(element: Element, inherited: Style, out: MutableList<ShapeNode>) {
        val style = styleOf(element, inherited)
        shapeOf(element)?.let { out += ShapeNode(it, style) }
        val children = element.childNodes
        for (index in 0 until children.length) {
            (children.item(index) as? Element)?.let { collect(it, style, out) }
        }
    }

    private fun shapeOf(element: Element): Shape? {
        val shape = when (val tag = element.tagName.lowercase()) {
            "path" -> element.attr("d")?.let { SvgPath(it).parse() }
            "circle" -> {
                val radius = element.number("r") ?: return null
                val cx = element.number("cx") ?: 0.0
                val cy = element.number("cy") ?: 0.0
                Ellipse2D.Double(cx - radius, cy - radius, radius * 2, radius * 2)
            }
            "ellipse" -> {
                val rx = element.number("rx") ?: return null
                val ry = element.number("ry") ?: return null
                val cx = element.number("cx") ?: 0.0
                val cy = element.number("cy") ?: 0.0
                Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2)
            }
            "rect" -> {
                val width = element.number("width") ?: return null
                val height = element.number("height") ?: return null
                val x = element.number("x") ?: 0.0
                val y = element.number("y") ?: 0.0
                val rx = element.number("rx") ?: 0.0
                val ry = element.number("ry") ?: rx
                if (rx > 0 || ry > 0) {
                    RoundRectangle2D.Double(x, y, width, height, rx * 2, ry * 2)
                } else {
                    Rectangle2D.Double(x, y, width, height)
                }
            }
            "line" -> Line2D.Double(
                element.number("x1") ?: 0.0,
                element.number("y1") ?: 0.0,
                element.number("x2") ?: 0.0,
                element.number("y2") ?: 0.0,
            )
            "polyline", "polygon" -> {
                val points = element.attr("points")
                    ?.split(Regex("[\\s,]+"))
                    ?.mapNotNull { it.toDoubleOrNull() }
                    .orEmpty()
                if (points.size < 4) return null
                Path2D.Double().apply {
                    moveTo(points[0], points[1])
                    var index = 2
                    while (index + 1 < points.size) {
                        lineTo(points[index], points[index + 1])
                        index += 2
                    }
                    if (tag == "polygon") closePath()
                }
            }
            else -> null
        } ?: return null
        val transform = transformOf(element) ?: return shape
        return transform.createTransformedShape(shape)
    }

    private fun styleOf(element: Element, inherited: Style): Style = Style(
        fill = element.attr("fill")?.let(::parsePaint) ?: inherited.fill,
        stroke = element.attr("stroke")?.let(::parsePaint) ?: inherited.stroke,
        strokeWidth = element.number("stroke-width") ?: inherited.strokeWidth,
        cap = element.attr("stroke-linecap")?.let(::lineCap) ?: inherited.cap,
        join = element.attr("stroke-linejoin")?.let(::lineJoin) ?: inherited.join,
    )

    private fun parsePaint(value: String): PaintSpec = when {
        value.equals("none", true) -> PaintSpec.None
        value.equals("currentColor", true) || value.equals("inherit", true) -> PaintSpec.Tint
        value.equals("black", true) -> PaintSpec.Tint
        value.equals("white", true) -> PaintSpec.Fixed(Color.WHITE)
        value.startsWith("#") -> paintOfHex(value)
        value.startsWith("rgb", true) -> paintOfRgb(value)
        else -> PaintSpec.Tint
    }

    private fun paintOfHex(value: String): PaintSpec {
        val hex = value.removePrefix("#")
        fun part(from: Int, length: Int): Int = hex.substring(from, from + length).toInt(16)
        fun shortPart(index: Int): Int = hex[index].digitToInt(16) * 17
        val color = when (hex.length) {
            3, 4 -> Color(shortPart(0), shortPart(1), shortPart(2))
            6, 8 -> Color(part(0, 2), part(2, 2), part(4, 2))
            else -> return PaintSpec.Tint
        }
        return PaintSpec.Fixed(color)
    }

    private fun paintOfRgb(value: String): PaintSpec {
        val numbers = value.substringAfter('(').substringBefore(')')
            .split(Regex("[\\s,/%]+"))
            .mapNotNull { it.toDoubleOrNull() }
        if (numbers.size < 3) return PaintSpec.Tint
        val color = Color(
            numbers[0].toInt().coerceIn(0, 255),
            numbers[1].toInt().coerceIn(0, 255),
            numbers[2].toInt().coerceIn(0, 255),
        )
        return PaintSpec.Fixed(color)
    }

    private fun lineCap(value: String): Int = when (value.lowercase()) {
        "round" -> BasicStroke.CAP_ROUND
        "square" -> BasicStroke.CAP_SQUARE
        else -> BasicStroke.CAP_BUTT
    }

    private fun lineJoin(value: String): Int = when (value.lowercase()) {
        "round" -> BasicStroke.JOIN_ROUND
        "bevel" -> BasicStroke.JOIN_BEVEL
        else -> BasicStroke.JOIN_MITER
    }

    private fun transformOf(element: Element): AffineTransform? {
        val raw = element.attr("transform") ?: return null
        var result: AffineTransform? = null
        for (match in TRANSFORM_PATTERN.findAll(raw)) {
            val values = match.groupValues[2].split(Regex("[\\s,]+")).mapNotNull { it.toDoubleOrNull() }
            val transform = when (match.groupValues[1]) {
                "translate" -> AffineTransform.getTranslateInstance(
                    values.getOrElse(0) { 0.0 },
                    values.getOrElse(1) { 0.0 },
                )
                "scale" -> {
                    val scaleX = values.getOrElse(0) { 1.0 }
                    AffineTransform.getScaleInstance(scaleX, values.getOrElse(1) { scaleX })
                }
                "matrix" -> if (values.size >= 6) {
                    AffineTransform(values[0], values[1], values[2], values[3], values[4], values[5])
                } else {
                    null
                }
                else -> null
            } ?: continue
            result = result?.apply { concatenate(transform) } ?: transform
        }
        return result
    }

    private fun readViewBox(root: Element): Rectangle2D.Double? {
        val box = root.attr("viewBox")
            ?.split(Regex("[\\s,]+"))
            ?.mapNotNull { it.toDoubleOrNull() }
        if (box != null && box.size == 4) {
            return Rectangle2D.Double(box[0], box[1], box[2], box[3])
        }
        val width = root.number("width") ?: return null
        val height = root.number("height") ?: return null
        return Rectangle2D.Double(0.0, 0.0, width, height)
    }

    private fun parseDocument(markup: String): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
        }
        return builder.parse(markup.byteInputStream()).documentElement
    }

    private data class ShapeNode(val shape: Shape, val style: Style)

    private data class Style(
        val fill: PaintSpec = PaintSpec.Tint,
        val stroke: PaintSpec = PaintSpec.None,
        val strokeWidth: Double = 1.0,
        val cap: Int = BasicStroke.CAP_BUTT,
        val join: Int = BasicStroke.JOIN_MITER,
    )

    private sealed interface PaintSpec {
        data object None : PaintSpec
        data object Tint : PaintSpec
        data class Fixed(val color: Color) : PaintSpec
    }

    companion object {
        private val TRANSFORM_PATTERN = Regex("""(translate|scale|matrix)\s*\(([^)]*)\)""")
        private val cache = ConcurrentHashMap<String, SvgIcon>()

        fun of(markup: String, size: Int = 16): Icon =
            cache.getOrPut("$size|$markup") { SvgIcon(markup, size) }
    }
}

private fun Element.attr(name: String): String? = getAttribute(name).takeIf { it.isNotBlank() }

private fun Element.number(name: String): Double? = attr(name)?.toDoubleOrNull()

/**
 * 极简 SVG path 解析器，覆盖 M/L/H/V/C/S/Q/T/A/Z 及其相对形式。
 */
private class SvgPath(private val data: String) {

    fun parse(): Path2D {
        val path = Path2D.Double()
        val tokens = tokenize()
        var index = 0
        var command = ' '
        var previous = ' '
        var currentX = 0.0
        var currentY = 0.0
        var startX = 0.0
        var startY = 0.0
        var cubicX = 0.0
        var cubicY = 0.0
        var quadX = 0.0
        var quadY = 0.0

        while (index < tokens.size) {
            (tokens[index] as? Char)?.let {
                command = it
                index++
            }
            if (command == 'z' || command == 'Z') {
                path.closePath()
                currentX = startX
                currentY = startY
                previous = command
                command = ' '
                continue
            }
            val count = argumentCount(command)
            if (count == 0 || index + count > tokens.size) break
            val args = DoubleArray(count) { tokens[index + it] as? Double ?: return path }
            index += count
            val relative = command.isLowerCase()
            val originX = if (relative) currentX else 0.0
            val originY = if (relative) currentY else 0.0

            when (command.uppercaseChar()) {
                'M' -> {
                    currentX = args[0] + originX
                    currentY = args[1] + originY
                    startX = currentX
                    startY = currentY
                    path.moveTo(currentX, currentY)
                    command = if (relative) 'l' else 'L'
                }
                'L' -> {
                    currentX = args[0] + originX
                    currentY = args[1] + originY
                    path.lineTo(currentX, currentY)
                }
                'H' -> {
                    currentX = args[0] + (if (relative) currentX else 0.0)
                    path.lineTo(currentX, currentY)
                }
                'V' -> {
                    currentY = args[0] + (if (relative) currentY else 0.0)
                    path.lineTo(currentX, currentY)
                }
                'C' -> {
                    val c2x = args[2] + originX
                    val c2y = args[3] + originY
                    currentX = args[4] + originX
                    currentY = args[5] + originY
                    path.curveTo(args[0] + originX, args[1] + originY, c2x, c2y, currentX, currentY)
                    cubicX = c2x
                    cubicY = c2y
                }
                'S' -> {
                    val reflect = previous.uppercaseChar() == 'C' || previous.uppercaseChar() == 'S'
                    val c1x = if (reflect) currentX * 2 - cubicX else currentX
                    val c1y = if (reflect) currentY * 2 - cubicY else currentY
                    val c2x = args[0] + originX
                    val c2y = args[1] + originY
                    currentX = args[2] + originX
                    currentY = args[3] + originY
                    path.curveTo(c1x, c1y, c2x, c2y, currentX, currentY)
                    cubicX = c2x
                    cubicY = c2y
                }
                'Q' -> {
                    quadX = args[0] + originX
                    quadY = args[1] + originY
                    currentX = args[2] + originX
                    currentY = args[3] + originY
                    path.quadTo(quadX, quadY, currentX, currentY)
                }
                'T' -> {
                    val reflect = previous.uppercaseChar() == 'Q' || previous.uppercaseChar() == 'T'
                    quadX = if (reflect) currentX * 2 - quadX else currentX
                    quadY = if (reflect) currentY * 2 - quadY else currentY
                    currentX = args[0] + originX
                    currentY = args[1] + originY
                    path.quadTo(quadX, quadY, currentX, currentY)
                }
                'A' -> {
                    val endX = args[5] + originX
                    val endY = args[6] + originY
                    arcTo(path, currentX, currentY, args[0], args[1], args[2], args[3] != 0.0, args[4] != 0.0, endX, endY)
                    currentX = endX
                    currentY = endY
                }
            }
            previous = command
        }
        return path
    }

    private fun tokenize(): List<Any> {
        val result = ArrayList<Any>()
        var index = 0
        while (index < data.length) {
            val char = data[index]
            when {
                char.isWhitespace() || char == ',' -> index++
                char in COMMANDS -> {
                    result += char
                    index++
                }
                else -> {
                    val start = index
                    if (data[index] == '+' || data[index] == '-') index++
                    var hasDigits = false
                    while (index < data.length && data[index].isDigit()) {
                        index++
                        hasDigits = true
                    }
                    if (index < data.length && data[index] == '.') {
                        index++
                        while (index < data.length && data[index].isDigit()) {
                            index++
                            hasDigits = true
                        }
                    }
                    if (hasDigits && index < data.length && (data[index] == 'e' || data[index] == 'E')) {
                        val saved = index
                        index++
                        if (index < data.length && (data[index] == '+' || data[index] == '-')) index++
                        var hasExponent = false
                        while (index < data.length && data[index].isDigit()) {
                            index++
                            hasExponent = true
                        }
                        if (!hasExponent) index = saved
                    }
                    if (!hasDigits) {
                        index++
                        continue
                    }
                    data.substring(start, index).toDoubleOrNull()?.let { result += it }
                }
            }
        }
        return result
    }

    private fun argumentCount(command: Char): Int = when (command.uppercaseChar()) {
        'M', 'L', 'T' -> 2
        'H', 'V' -> 1
        'C' -> 6
        'S', 'Q' -> 4
        'A' -> 7
        else -> 0
    }

    private fun arcTo(
        path: Path2D,
        fromX: Double,
        fromY: Double,
        radiusX: Double,
        radiusY: Double,
        rotationDegrees: Double,
        largeArc: Boolean,
        sweep: Boolean,
        toX: Double,
        toY: Double,
    ) {
        var rx = abs(radiusX)
        var ry = abs(radiusY)
        if (rx == 0.0 || ry == 0.0) {
            path.lineTo(toX, toY)
            return
        }
        val phi = rotationDegrees * PI / 180.0
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val dx = (fromX - toX) / 2.0
        val dy = (fromY - toY) / 2.0
        val x1 = cosPhi * dx + sinPhi * dy
        val y1 = -sinPhi * dx + cosPhi * dy

        val lambda = x1 * x1 / (rx * rx) + y1 * y1 / (ry * ry)
        if (lambda > 1) {
            val scale = sqrt(lambda)
            rx *= scale
            ry *= scale
        }

        val numerator = max(0.0, rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1)
        val denominator = rx * rx * y1 * y1 + ry * ry * x1 * x1
        val factor = if (largeArc == sweep) -1.0 else 1.0
        val coefficient = if (denominator == 0.0) 0.0 else factor * sqrt(numerator / denominator)
        val centerX = cosPhi * coefficient * rx * y1 / ry - sinPhi * coefficient * ry * x1 / rx + (fromX + toX) / 2
        val centerY = sinPhi * coefficient * rx * y1 / ry + cosPhi * coefficient * ry * x1 / rx + (fromY + toY) / 2

        val startVectorX = (x1 - coefficient * rx * y1 / ry) / rx
        val startVectorY = (y1 + coefficient * ry * x1 / rx) / ry
        val endVectorX = (-x1 - coefficient * rx * y1 / ry) / rx
        val endVectorY = (-y1 + coefficient * ry * x1 / rx) / ry

        val startAngle = angle(1.0, 0.0, startVectorX, startVectorY)
        var delta = angle(startVectorX, startVectorY, endVectorX, endVectorY)
        if (!sweep && delta > 0) delta -= 2 * PI
        if (sweep && delta < 0) delta += 2 * PI

        val segments = max(1, ceil(abs(delta) / (PI / 2)).toInt())
        val step = delta / segments
        val handle = 4.0 / 3.0 * tan(step / 4)
        var theta = startAngle
        for (ignored in 0 until segments) {
            val cos1 = cos(theta)
            val sin1 = sin(theta)
            val theta2 = theta + step
            val cos2 = cos(theta2)
            val sin2 = sin(theta2)
            val p1x = centerX + rx * cosPhi * cos1 - ry * sinPhi * sin1
            val p1y = centerY + rx * sinPhi * cos1 + ry * cosPhi * sin1
            val p2x = centerX + rx * cosPhi * cos2 - ry * sinPhi * sin2
            val p2y = centerY + rx * sinPhi * cos2 + ry * cosPhi * sin2
            val c1x = p1x + handle * (-rx * cosPhi * sin1 - ry * sinPhi * cos1)
            val c1y = p1y + handle * (-rx * sinPhi * sin1 + ry * cosPhi * cos1)
            val c2x = p2x - handle * (-rx * cosPhi * sin2 - ry * sinPhi * cos2)
            val c2y = p2y - handle * (-rx * sinPhi * sin2 + ry * cosPhi * cos2)
            path.curveTo(c1x, c1y, c2x, c2y, p2x, p2y)
            theta = theta2
        }
    }

    private fun angle(ux: Double, uy: Double, vx: Double, vy: Double): Double {
        val dot = ux * vx + uy * vy
        val length = sqrt(ux * ux + uy * uy) * sqrt(vx * vx + vy * vy)
        if (length == 0.0) return 0.0
        val value = (dot / length).coerceIn(-1.0, 1.0)
        val radians = acos(value)
        return if (ux * vy - uy * vx < 0) -radians else radians
    }

    private companion object {
        const val COMMANDS = "MmLlHhVvCcSsQqTtAaZz"
    }
}
