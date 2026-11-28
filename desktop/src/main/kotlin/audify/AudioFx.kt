package audify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Equalizer (same presets and controls as the phone). On Windows Audify processes the
 * audio itself: five peaking filters, a bass shelf, stereo widening and loudness.
 */
object AudioFx {
    val FREQS = intArrayOf(60, 230, 910, 3600, 14000)
    val LABELS = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")
    const val MAX_DB = 12f

    data class Preset(val name: String, val gains: FloatArray, val bass: Int = 0, val loud: Int = 0)

    val PRESETS = listOf(
        Preset("Flat", floatArrayOf(0f, 0f, 0f, 0f, 0f)),
        Preset("Bass boost", floatArrayOf(7f, 4.5f, 0f, 0f, 0.5f), bass = 450),
        Preset("Extra bass", floatArrayOf(10f, 7f, 0.5f, -1f, 0f), bass = 800),
        Preset("Vocal", floatArrayOf(-2.5f, -1f, 3.5f, 4.5f, 1.5f)),
        Preset("Treble", floatArrayOf(-1f, -0.5f, 0f, 4f, 7f)),
        Preset("Pop", floatArrayOf(-1f, 2f, 4f, 2f, -0.5f)),
        Preset("Hip-hop", floatArrayOf(6f, 4f, -1f, 1.5f, 2.5f), bass = 300),
        Preset("Rock", floatArrayOf(4.5f, 2f, -2f, 2.5f, 5f)),
        Preset("Electronic", floatArrayOf(5f, 2.5f, 0f, 2f, 5f), bass = 250),
        Preset("Acoustic", floatArrayOf(3f, 1.5f, 1f, 2.5f, 3f)),
        Preset("Classical", floatArrayOf(3.5f, 2f, -1f, 2f, 3.5f)),
        Preset("Late night", floatArrayOf(2f, 1f, 1f, 1f, -1f), loud = 400),
        Preset("Spoken word", floatArrayOf(-3f, 0f, 4f, 3f, -1f)),
    )

    var enabled by mutableStateOf(false)
        private set
    var presetName by mutableStateOf("Flat")
        private set
    var gains by mutableStateOf(FloatArray(5))
        private set
    var bassBoost by mutableIntStateOf(0)
        private set
    var surround by mutableIntStateOf(0)
        private set
    var loudness by mutableIntStateOf(0)
        private set

    /** Bumped on every change so the audio thread recalculates its filters. */
    @Volatile var version = 0
        private set

    private val file = File(Paths.data, "eq.json")

    fun init() {
        runCatching {
            val o = JSONObject(file.readText())
            enabled = o.optBoolean("enabled")
            presetName = o.optString("preset", "Flat")
            val a = o.optJSONArray("gains") ?: JSONArray()
            gains = FloatArray(5) { a.optDouble(it, 0.0).toFloat() }
            bassBoost = o.optInt("bass")
            surround = o.optInt("surround")
            loudness = o.optInt("loud")
        }
        version++
    }

    private fun changed() {
        version++
        runCatching {
            file.writeText(
                JSONObject().put("enabled", enabled).put("preset", presetName)
                    .put("gains", JSONArray(gains.map { it.toDouble() })).put("bass", bassBoost)
                    .put("surround", surround).put("loud", loudness).toString()
            )
        }
    }

    fun turnOn(on: Boolean) { enabled = on; changed() }

    fun choosePreset(p: Preset) {
        presetName = p.name
        gains = p.gains.copyOf()
        bassBoost = p.bass
        loudness = p.loud
        enabled = true
        changed()
    }

    fun setGain(i: Int, db: Float) {
        gains = gains.copyOf().also { it[i] = db.coerceIn(-MAX_DB, MAX_DB) }
        presetName = "Custom"
        enabled = true
        changed()
    }

    fun setBass(v: Int) { bassBoost = v.coerceIn(0, 1000); enabled = true; changed() }
    fun changeSurround(v: Int) { surround = v.coerceIn(0, 1000); enabled = true; changed() }
    fun changeLoudness(v: Int) { loudness = v.coerceIn(0, 1000); enabled = true; changed() }
    fun reset() { choosePreset(PRESETS.first()); surround = 0; changed() }

    fun gainAt(hz: Float): Float {
        val g = gains
        if (hz <= FREQS.first()) return g.first()
        if (hz >= FREQS.last()) return g.last()
        for (i in 0 until FREQS.size - 1) {
            val f0 = FREQS[i].toFloat()
            val f1 = FREQS[i + 1].toFloat()
            if (hz in f0..f1) return g[i] + (g[i + 1] - g[i]) * (ln(hz / f0) / ln(f1 / f0))
        }
        return 0f
    }
}

/** The actual sound processing, run on the audio thread for each block of samples. */
class Dsp(private val rate: Int = 44100) {
    private class Biquad {
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
        private val z1 = DoubleArray(2)
        private val z2 = DoubleArray(2)

        fun process(x: Double, ch: Int): Double {
            val y = b0 * x + z1[ch]
            z1[ch] = b1 * x - a1 * y + z2[ch]
            z2[ch] = b2 * x - a2 * y
            return y
        }

        fun peaking(fs: Int, f: Double, db: Double, q: Double) {
            val a = 10.0.pow(db / 40)
            val w0 = 2 * PI * f / fs
            val alpha = sin(w0) / (2 * q)
            val a0 = 1 + alpha / a
            b0 = (1 + alpha * a) / a0; b1 = (-2 * cos(w0)) / a0; b2 = (1 - alpha * a) / a0
            a1 = (-2 * cos(w0)) / a0; a2 = (1 - alpha / a) / a0
        }

        fun lowShelf(fs: Int, f: Double, db: Double) {
            val a = 10.0.pow(db / 40)
            val w0 = 2 * PI * f / fs
            val c = cos(w0)
            val alpha = sin(w0) / 2 * sqrt(2.0)
            val s = 2 * sqrt(a) * alpha
            val a0 = (a + 1) + (a - 1) * c + s
            b0 = a * ((a + 1) - (a - 1) * c + s) / a0
            b1 = 2 * a * ((a - 1) - (a + 1) * c) / a0
            b2 = a * ((a + 1) - (a - 1) * c - s) / a0
            a1 = -2 * ((a - 1) + (a + 1) * c) / a0
            a2 = ((a + 1) + (a - 1) * c - s) / a0
        }
    }

    private val bands = Array(5) { Biquad() }
    private val shelf = Biquad()
    private var version = -1
    private var on = false
    private var preamp = 1.0
    private var width = 1.0
    private var useShelf = false

    private fun update() {
        version = AudioFx.version
        on = AudioFx.enabled
        if (!on) return
        val g = AudioFx.gains
        for (i in 0 until 5) bands[i].peaking(rate, AudioFx.FREQS[i].toDouble().coerceAtMost(rate * 0.45), g[i].toDouble(), 0.9)
        val bassDb = AudioFx.bassBoost / 1000.0 * 9.0
        useShelf = bassDb > 0.1
        if (useShelf) shelf.lowShelf(rate, 110.0, bassDb)
        // Leave headroom for boosts, then add loudness back
        val maxBoost = (g.maxOrNull() ?: 0f).coerceAtLeast(0f) + bassDb.toFloat() * 0.6f
        preamp = 10.0.pow((-maxBoost * 0.6 + AudioFx.loudness / 100.0) / 20)
        width = 1.0 + AudioFx.surround / 1000.0 * 0.9
    }

    /** [samples] are interleaved stereo floats in -1..1, processed in place. [gain] is volume × DJ ducking. */
    fun process(samples: FloatArray, count: Int, gain: Float) {
        if (version != AudioFx.version) update()
        var i = 0
        while (i + 1 < count) {
            var l = samples[i].toDouble()
            var r = samples[i + 1].toDouble()
            if (on) {
                for (b in bands) { l = b.process(l, 0); r = b.process(r, 1) }
                if (useShelf) { l = shelf.process(l, 0); r = shelf.process(r, 1) }
                if (width != 1.0) {
                    val mid = (l + r) / 2
                    val side = (l - r) / 2 * width
                    l = mid + side; r = mid - side
                }
                l *= preamp; r *= preamp
            }
            l *= gain; r *= gain
            // Soft limiter so boosts never crackle
            samples[i] = (if (l > 0.9 || l < -0.9) tanh(l) else l).toFloat()
            samples[i + 1] = (if (r > 0.9 || r < -0.9) tanh(r) else r).toFloat()
            i += 2
        }
    }
}
