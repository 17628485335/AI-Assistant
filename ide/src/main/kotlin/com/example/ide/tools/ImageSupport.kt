package com.example.ide.tools

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * 图片 → data URL 的唯一实现。
 *
 * 两个入口（`read_image` 工具、聊天框粘贴/选择图片）都必须走同一套缩放与编码，
 * 否则会出现「拖进来的图能发、read_image 的图太大被网关拒绝」这类不一致。
 */
object ImageSupport {

    /** 长边上限：视觉模型认 UI 细节到这个分辨率就够，再大只是多花 token。 */
    const val MAX_DIMENSION = 1568

    /** base64 之前的字节上限（约 1.4MB base64）。 */
    const val MAX_BYTES = 1_000_000

    /** 原文件上限：超过就要求用户先压缩，避免把几百 MB 的图读进内存。 */
    const val MAX_SOURCE_BYTES = 20L * 1024 * 1024

    private val SUPPORTED = setOf("png", "jpg", "jpeg", "gif", "webp")

    fun isSupported(extension: String): Boolean = extension.lowercase() in SUPPORTED

    fun supportedLabel(): String = SUPPORTED.joinToString("/")

    /** 从字节解码；解码失败（坏文件、svg、未压缩 webp）返回 null。 */
    fun decode(bytes: ByteArray): BufferedImage? =
        runCatching { ByteArrayInputStream(bytes).use { ImageIO.read(it) } }.getOrNull()

    fun fromAwtImage(image: java.awt.Image): BufferedImage? = runCatching {
        val width = image.getWidth(null)
        val height = image.getHeight(null)
        if (width <= 0 || height <= 0) return@runCatching null
        BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { out ->
            val g = out.createGraphics()
            try {
                g.color = Color.WHITE
                g.fillRect(0, 0, width, height)
                g.drawImage(image, 0, 0, null)
            } finally {
                g.dispose()
            }
        }
    }.getOrNull()

    /** 解码 + 缩放 + 编码为 data URL；无法解码时返回 null。 */
    fun toDataUrl(bytes: ByteArray): String? {
        val source = decode(bytes) ?: return null
        val (encoded, mime) = shrink(source)
        return "data:$mime;base64," + Base64.getEncoder().encodeToString(encoded)
    }

    fun toDataUrl(image: BufferedImage): String {
        val (encoded, mime) = shrink(image)
        return "data:$mime;base64," + Base64.getEncoder().encodeToString(encoded)
    }

    /** 长边收敛到 [MAX_DIMENSION] 以内，再按体积上限在 PNG / JPEG 之间取舍。 */
    fun shrink(source: BufferedImage): Pair<ByteArray, String> {
        var current = fit(source)
        repeat(MAX_ATTEMPTS) {
            val png = pngBytes(current)
            if (png.size <= MAX_BYTES) return png to "image/png"
            // 截图类 PNG 通常第一轮就达标；照片类继续走 JPEG（白底，透明不会变黑）。
            val jpeg = jpegBytes(current)
            if (jpeg.size <= MAX_BYTES) return jpeg to "image/jpeg"
            current = scale(current, SCALE_STEP)
        }
        return jpegBytes(current) to "image/jpeg"
    }

    private fun fit(image: BufferedImage): BufferedImage {
        val limit = MAX_DIMENSION.toDouble()
        val factor = minOf(1.0, limit / maxOf(image.width, image.height))
        return if (factor >= 1.0) image else scale(image, factor)
    }

    private fun scale(image: BufferedImage, factor: Double): BufferedImage {
        val width = (image.width * factor).roundToInt().coerceAtLeast(1)
        val height = (image.height * factor).roundToInt().coerceAtLeast(1)
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.color = Color.WHITE
            g.fillRect(0, 0, width, height)
            g.drawImage(image, 0, 0, width, height, null)
        } finally {
            g.dispose()
        }
        return out
    }

    private fun pngBytes(image: BufferedImage): ByteArray = ByteArrayOutputStream().use { out ->
        ImageIO.write(image, "png", out)
        out.toByteArray()
    }

    private fun jpegBytes(image: BufferedImage): ByteArray {
        val rgb = if (image.type == BufferedImage.TYPE_INT_RGB) image else scale(image, 1.0)
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(rgb, "jpg", out)
            out.toByteArray()
        }
    }

    private const val MAX_ATTEMPTS = 4
    private const val SCALE_STEP = 0.7
}
