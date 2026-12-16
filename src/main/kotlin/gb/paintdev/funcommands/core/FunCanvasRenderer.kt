package gb.paintdev.funcommands.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

internal object FunCanvasRenderer {
    init {
        System.setProperty("java.awt.headless", "true")
    }

    val BG_DARK = Color(18, 20, 28)
    val BG_CARD = Color(28, 31, 44)
    val BG_SURFACE = Color(39, 43, 60)
    val BORDER_SUBTLE = Color(64, 70, 95)
    val TEXT_PRIMARY = Color(243, 245, 250)
    val TEXT_MUTED = Color(165, 173, 198)
    val ACCENT_BLURPLE = Color(88, 101, 242)
    val ACCENT_CYAN = Color(56, 189, 248)
    val ACCENT_GREEN = Color(34, 197, 94)
    val ACCENT_YELLOW = Color(234, 179, 8)
    val ACCENT_ORANGE = Color(249, 115, 22)
    val ACCENT_RED = Color(239, 68, 68)
    val ACCENT_GOLD = Color(250, 204, 21)

    fun createCanvas(width: Int, height: Int, withAlpha: Boolean = false): Pair<BufferedImage, Graphics2D> {
        val type = if (withAlpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        val image = BufferedImage(width, height, type)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        return image to g
    }

    fun fillGradientBackground(
        g: Graphics2D,
        width: Int,
        height: Int,
        topColor: Color = Color(16, 19, 30),
        bottomColor: Color = Color(27, 32, 48)
    ) {
        g.paint = GradientPaint(0f, 0f, topColor, 0f, height.toFloat(), bottomColor)
        g.fillRect(0, 0, width, height)
    }

    fun drawRoundedCard(
        g: Graphics2D,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        arc: Int,
        fill: Color,
        border: Color? = null,
        strokeWidth: Float = 1.5f
    ) {
        val shape = RoundRectangle2D.Float(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), arc.toFloat(), arc.toFloat())
        g.color = fill
        g.fill(shape)
        if (border != null) {
            g.color = border
            g.stroke = BasicStroke(strokeWidth)
            g.draw(shape)
        }
    }

    fun drawCenteredText(g: Graphics2D, text: String, centerX: Int, centerY: Int, font: Font, color: Color) {
        g.font = font
        g.color = color
        val fm = g.fontMetrics
        val x = centerX - fm.stringWidth(text) / 2
        val y = centerY + (fm.ascent - fm.descent) / 2
        g.drawString(text, x, y)
    }

    fun drawFittedText(
        g: Graphics2D,
        text: String,
        x: Int,
        y: Int,
        maxWidth: Int,
        font: Font,
        color: Color,
        centered: Boolean = false
    ) {
        g.font = font
        g.color = color
        val fm = g.fontMetrics
        var fitted = text
        if (fm.stringWidth(fitted) > maxWidth) {
            var end = fitted.length
            while (end > 0) {
                end--
                if (end > 0 && Character.isHighSurrogate(fitted[end - 1])) {
                    end--
                }
                val candidate = fitted.substring(0, end) + "…"
                if (end == 0 || fm.stringWidth(candidate) <= maxWidth) {
                    fitted = candidate
                    break
                }
            }
        }
        val drawX = if (centered) x - fm.stringWidth(fitted) / 2 else x
        g.drawString(fitted, drawX, y)
    }

    fun sansBold(size: Int): Font = Font(Font.SANS_SERIF, Font.BOLD, size)
    fun sansPlain(size: Int): Font = Font(Font.SANS_SERIF, Font.PLAIN, size)
    fun monoBold(size: Int): Font = Font(Font.MONOSPACED, Font.BOLD, size)
    fun monoPlain(size: Int): Font = Font(Font.MONOSPACED, Font.PLAIN, size)

    fun toPngBytes(image: BufferedImage): ByteArray {
        val out = ByteArrayOutputStream(16_384)
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    fun downloadImage(url: String): BufferedImage {
        val bytes = FunHttpClient.getBytes(url)
        return ImageIO.read(ByteArrayInputStream(bytes))
            ?: throw FunApiException(422, "Downloaded data was not a valid image")
    }

    fun scaleImage(source: BufferedImage, targetWidth: Int, targetHeight: Int): BufferedImage {
        val (scaled, g) = createCanvas(targetWidth, targetHeight, withAlpha = true)
        g.drawImage(source, 0, 0, targetWidth, targetHeight, null)
        g.dispose()
        return scaled
    }

    fun contrastTextColor(bg: Color): Color {
        val luminance = (0.299 * bg.red + 0.587 * bg.green + 0.114 * bg.blue) / 255.0
        return if (luminance > 0.58) Color(20, 22, 30) else Color(245, 247, 252)
    }
}
