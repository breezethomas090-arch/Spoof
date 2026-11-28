package audify

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.BasicStroke
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.net.URL
import javax.imageio.ImageIO

// ============================================================== picked images

/** Copies an image into app storage, centre-cropped to a square and scaled down. */
fun saveImageFile(src: File, name: String, maxSize: Int = 800): String? = runCatching {
    val img = ImageIO.read(src) ?: return null
    val side = minOf(img.width, img.height)
    val crop = img.getSubimage((img.width - side) / 2, (img.height - side) / 2, side, side)
    val size = minOf(side, maxSize)
    val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.drawImage(crop, 0, 0, size, size, null)
    g.dispose()
    val f = File(Paths.images, "${name}_${System.currentTimeMillis()}.jpg")
    ImageIO.write(out, "jpg", f)
    f.absolutePath
}.getOrNull()

// ============================================================== artwork colour

/** A dark colour taken from the artwork, for Spotify-style tinted backgrounds. */
@Composable
fun rememberArtColor(model: Any?, fallback: Color = Color(0xFF2A1D52)): State<Color> =
    produceState(fallback, model) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val img = when (model) {
                    null -> null
                    is File -> ImageIO.read(model)
                    is String -> if (model.startsWith("http")) ImageIO.read(URL(model)) else ImageIO.read(File(model))
                    else -> null
                } ?: return@runCatching fallback
                // Average the more colourful pixels of a small version
                val small = BufferedImage(24, 24, BufferedImage.TYPE_INT_RGB)
                small.createGraphics().apply { drawImage(img, 0, 0, 24, 24, null); dispose() }
                var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
                for (y in 0 until 24) for (x in 0 until 24) {
                    val c = small.getRGB(x, y)
                    val cr = (c shr 16 and 255) / 255.0
                    val cg = (c shr 8 and 255) / 255.0
                    val cb = (c and 255) / 255.0
                    val max = maxOf(cr, cg, cb)
                    val sat = if (max == 0.0) 0.0 else (max - minOf(cr, cg, cb)) / max
                    val weight = 0.15 + sat * max
                    r += cr * weight; g += cg * weight; b += cb * weight; w += weight
                }
                Color((r / w * 0.62).toFloat(), (g / w * 0.62).toFloat(), (b / w * 0.62).toFloat())
            }.getOrDefault(fallback)
        }
    }

// ============================================================== styled QR codes (same look as the phone)

data class QrTheme(val name: String, val start: Int, val end: Int)

val QR_THEMES = listOf(
    QrTheme("Audify", 0xFF8B5CF6.toInt(), 0xFFEC4899.toInt()),
    QrTheme("Ocean", 0xFF0EA5E9.toInt(), 0xFF4F46E5.toInt()),
    QrTheme("Sunset", 0xFFF97316.toInt(), 0xFFE11D48.toInt()),
    QrTheme("Forest", 0xFF10B981.toInt(), 0xFF0F766E.toInt()),
    QrTheme("Gold", 0xFFF59E0B.toInt(), 0xFFB45309.toInt()),
    QrTheme("Mono", 0xFF111111.toInt(), 0xFF111111.toInt()),
)

fun styledQr(content: String, theme: QrTheme, px: Int = 960): BufferedImage {
    val qr = Encoder.encode(content, ErrorCorrectionLevel.H, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
    val m = qr.matrix
    val n = m.width
    val margin = 3
    val cell = px.toFloat() / (n + margin * 2)
    val off = margin * cell
    val img = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.color = java.awt.Color.WHITE
    g.fillRect(0, 0, px, px)
    val ink = GradientPaint(0f, 0f, java.awt.Color(theme.start, true), px.toFloat(), px.toFloat(), java.awt.Color(theme.end, true))
    g.paint = ink

    var logo = (n * 0.22f).toInt()
    if ((n - logo) % 2 != 0) logo++
    val lo = (n - logo) / 2
    val hi = lo + logo
    fun inEye(x: Int, y: Int) = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)

    for (y in 0 until n) for (x in 0 until n) {
        if (m.get(x, y).toInt() != 1 || inEye(x, y)) continue
        if (x in lo until hi && y in lo until hi) continue
        val inset = cell * 0.08f
        g.fill(RoundRectangle2D.Float(off + x * cell + inset, off + y * cell + inset, cell - 2 * inset, cell - 2 * inset, cell * 0.76f, cell * 0.76f))
    }
    for ((ex, ey) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
        val l = off + ex * cell
        val t = off + ey * cell
        g.stroke = BasicStroke(cell)
        g.draw(RoundRectangle2D.Float(l + cell / 2, t + cell / 2, 6 * cell, 6 * cell, cell * 4, cell * 4))
        g.fill(RoundRectangle2D.Float(l + 2 * cell, t + 2 * cell, 3 * cell, 3 * cell, cell * 2, cell * 2))
    }
    val bl = off + lo * cell
    val bs = logo * cell
    g.color = java.awt.Color.WHITE
    g.fill(RoundRectangle2D.Float(bl, bl, bs, bs, bs * 0.44f, bs * 0.44f))
    g.paint = ink
    val heights = floatArrayOf(0.38f, 0.72f, 1f, 0.6f, 0.3f)
    val area = bs * 0.62f
    val ax = bl + (bs - area) / 2
    val gap = area / 5f
    val barW = gap * 0.56f
    heights.forEachIndexed { i, h ->
        val barH = area * h
        g.fill(RoundRectangle2D.Float(ax + gap * i + (gap - barW) / 2, ax + (area - barH) / 2, barW, barH, barW, barW))
    }
    g.dispose()
    return img
}

/** Reads an Audify QR code from a picture (e.g. a screenshot a friend sent). */
fun decodeQr(file: File): String? = runCatching {
    val img = ImageIO.read(file) ?: return null
    val bitmap = BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(img)))
    MultiFormatReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
}.getOrNull()
