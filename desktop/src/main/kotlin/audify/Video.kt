package audify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.awt.FileDialog
import java.awt.Frame
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * The video player. Audio keeps going through Audify's normal engine (with the equalizer);
 * a second ffmpeg decodes just the picture and each frame is shown when the audio clock
 * reaches it, so picture and sound stay in sync through pauses, seeks and skips.
 */
object Video {
    const val FPS = 30
    private const val MAX_WIDTH = 1920
    private const val TTL_MS = 3 * 60 * 60 * 1000L
    val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "wmv", "flv", "mpg", "mpeg", "ts", "3gp")

    /** Show video instead of artwork when the song has one. */
    var enabled by mutableStateOf(Prefs.videoMode)
        private set
    var frame by mutableStateOf<Image?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val viewers = AtomicInteger(0)
    private val generation = AtomicInteger(0)
    private var decoder: Decoder? = null
    private val lock = Any()
    private data class Src(val url: String, val ua: String?)
    private val cache = ConcurrentHashMap<String, Pair<Src, Long>>()
    private val pendingFrame = AtomicReference<Pair<Int, Image>?>(null)

    fun changeEnabled(on: Boolean) {
        enabled = on
        Prefs.videoMode = on
        if (!on) stop()
    }

    fun isVideoFile(f: File) = f.extension.lowercase() in VIDEO_EXTS

    /** A video file on this PC for the song: an opened video, or one kept by "Keep video too". */
    fun localFor(s: Song): File? = VideoLib.fileFor(s.id) ?: when {
        s.source == "file" -> s.page?.let(::File)?.takeIf { it.exists() && isVideoFile(it) }
        s.isYouTube -> Paths.videos.listFiles()?.firstOrNull { isVideoFile(it) && it.name.contains("[${s.id}]") }
        else -> null
    }

    fun hasVideo(s: Song?): Boolean = s != null && (s.isYouTube || s.source == "web" || localFor(s) != null)

    /** Play [song] with its video showing. */
    fun watch(song: Song) {
        changeEnabled(true)
        if (Player.current?.id != song.id) {
            if (Player.current == null) Player.playSongs(listOf(song), 0) else { Player.playNext(song); Player.next() }
        }
        Ui.showPlayer = true
    }

    /** Pick video files on this PC and play them. */
    fun openFiles() {
        val fd = FileDialog(null as Frame?, "Open video", FileDialog.LOAD)
        fd.isMultipleMode = true
        fd.file = VIDEO_EXTS.joinToString(";") { "*.$it" }
        fd.isVisible = true
        val files = fd.files.orEmpty().filter { it.exists() }
        if (files.isEmpty()) return
        playFiles(files, 0)
    }

    fun playFiles(files: List<File>, startAt: Int) {
        val songs = files.map { fileSong(it) }
        changeEnabled(true)
        Player.playSongs(songs, startAt, inOrder = true)
        Ui.showPlayer = true
    }

    fun fileSong(f: File) = Song("file:${f.absolutePath}", f.nameWithoutExtension.replace(Regex("""\s*\[[\w-]{11}]$"""), ""), "Video", 0, "file", f.absolutePath)

    fun videoFiles(): List<File> = Paths.videos.listFiles()?.filter { it.isFile && isVideoFile(it) }?.sortedByDescending { it.lastModified() }.orEmpty()

    // ---------------------------------------------------------------- lifecycle

    /** A video surface appeared on screen. */
    fun attach() {
        if (viewers.incrementAndGet() == 1) ensureRunning()
    }

    /** A video surface left the screen. Waits a moment in case another one is replacing it. */
    fun detach() {
        if (viewers.decrementAndGet() > 0) return
        thread(isDaemon = true) {
            Thread.sleep(600)
            if (viewers.get() == 0) stop()
        }
    }

    /** Called by the player whenever audio (re)starts: a new song, a seek or a reload. */
    fun onAudioStart(song: Song, startMs: Long) {
        if (!enabled || viewers.get() == 0 || !hasVideo(song)) {
            stop()
            return
        }
        start(song, startMs)
    }

    private fun ensureRunning() {
        val song = Player.current ?: return
        if (!enabled || !hasVideo(song)) return
        synchronized(lock) { if (decoder?.let { it.song.id == song.id && !it.dead } == true) return }
        start(song, Player.position)
    }

    private fun start(song: Song, startMs: Long) {
        synchronized(lock) {
            decoder?.stop()
            val gen = generation.incrementAndGet()
            loading = true
            error = null
            decoder = Decoder(song, startMs, gen).also { it.start() }
        }
    }

    fun stop() {
        synchronized(lock) {
            decoder?.stop()
            decoder = null
            generation.incrementAndGet()
        }
        loading = false
        SwingUtilities.invokeLater {
            val old = frame
            frame = null
            old?.close()
        }
    }

    private fun resolve(song: Song): Src {
        localFor(song)?.let { return Src(it.absolutePath, null) }
        cache[song.id]?.takeIf { System.currentTimeMillis() - it.second < TTL_MS }?.let { return it.first }
        val h = Prefs.videoHeight
        if (song.source == "web") {
            val page = song.page ?: throw IOException("No link for this video")
            return YtDlp.videoSourceFor(page, h).let { Src(it.url, it.userAgent) }.also { cache[song.id] = it to System.currentTimeMillis() }
        }
        val src = runCatching { NewPipeSource.video(song.id, h) }.getOrNull()?.let { Src(it.url, it.userAgent) }
            ?: YtDlp.videoSource(song.id, h).let { Src(it.url, it.userAgent) }
        cache[song.id] = src to System.currentTimeMillis()
        return src
    }

    /** Hands a frame to the UI thread. If the UI is behind, the older waiting frame is dropped. */
    private fun publish(gen: Int, img: Image) {
        pendingFrame.getAndSet(gen to img)?.second?.close() ?: SwingUtilities.invokeLater {
            val (g, next) = pendingFrame.getAndSet(null) ?: return@invokeLater
            if (g != generation.get()) { next.close(); return@invokeLater }
            val old = frame
            frame = next
            old?.close()
            if (loading) loading = false
        }
    }

    private fun failed(gen: Int, msg: String) {
        if (gen != generation.get()) return
        loading = false
        error = msg
    }

    private class Decoder(val song: Song, val startMs: Long, val gen: Int) {
        @Volatile private var stopped = false
        @Volatile private var proc: Process? = null
        @Volatile var dead = false
            private set

        fun start() { thread(name = "audify-video", isDaemon = true) { run() } }

        fun stop() {
            stopped = true
            runCatching { proc?.destroyForcibly() }
        }

        private fun run() {
            try {
                val src = resolve(song)
                if (stopped) return
                val cmd = mutableListOf(Paths.ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-loglevel", "info", "-hwaccel", "auto")
                if (startMs > 0) cmd += listOf("-ss", "%.3f".format(Locale.ROOT, startMs / 1000.0))
                if (src.url.startsWith("http")) {
                    cmd += listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5")
                    src.ua?.let { cmd += listOf("-user_agent", it) }
                }
                cmd += listOf("-i", src.url, "-an", "-sn", "-dn",
                    "-vf", "scale='min($MAX_WIDTH,iw)':-2,fps=$FPS",
                    "-pix_fmt", "bgra", "-f", "rawvideo", "pipe:1")
                val p = ProcessBuilder(cmd).start()
                proc = p
                if (stopped) { p.destroyForcibly(); return }

                // ffmpeg prints the output picture size on stderr before the first frame
                val size = CompletableFuture<Pair<Int, Int>>()
                val lastErr = AtomicReference<String?>(null)
                thread(isDaemon = true) {
                    runCatching {
                        var inOutput = false
                        p.errorStream.bufferedReader().forEachLine { l ->
                            if (l.isNotBlank()) lastErr.set(l.trim())
                            if (l.startsWith("Output #")) inOutput = true
                            if (inOutput && !size.isDone && l.contains("Video:")) {
                                SIZE.find(l)?.let { m -> size.complete(m.groupValues[1].toInt() to m.groupValues[2].toInt()) }
                            }
                        }
                    }
                    size.complete(0 to 0)
                }
                val (w, h) = runCatching { size.get(90, TimeUnit.SECONDS) }.getOrDefault(0 to 0)
                if (stopped) return
                if (w <= 0 || h <= 0) throw IOException(lastErr.get() ?: "Couldn't open the video")

                val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                val buf = ByteArray(w * h * 4)
                val ins = DataInputStream(p.inputStream.buffered(1 shl 20))
                var index = 0L
                while (!stopped) {
                    try { ins.readFully(buf) } catch (_: EOFException) { break }
                    val pts = startMs + index * 1000 / FPS
                    index++
                    // Wait for the audio to catch up to this frame (also holds still while paused)
                    while (!stopped) {
                        val ahead = pts - Player.position
                        if (ahead <= 10) break
                        Thread.sleep(ahead.coerceAtMost(25))
                    }
                    if (stopped) break
                    // Too late to show (slow PC or just after a seek): skip it, unless it's the first one
                    if (index > 1 && Player.position - pts > 150) continue
                    publish(gen, Image.makeRaster(info, buf, w * 4))
                }
            } catch (e: Exception) {
                if (!stopped) failed(gen, shortError(e))
            } finally {
                dead = true
                runCatching { proc?.destroyForcibly() }
            }
        }

        companion object {
            val SIZE = Regex("""(\d{2,5})x(\d{2,5})""")
        }
    }
}
