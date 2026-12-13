package audify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread

/** Finds and caches stream URLs: NewPipe first (fast), yt-dlp as the fallback. */
object Streams {
    private const val TTL_MS = 4 * 60 * 60 * 1000L
    private data class Entry(val src: AudioSource, val at: Long)
    private val cache = ConcurrentHashMap<String, Entry>()
    private val prefetcher = Executors.newSingleThreadExecutor()
    private val pending = ConcurrentHashMap.newKeySet<String>()

    fun clear() = cache.clear()
    fun invalidate(id: String) { cache.remove(id) }

    fun source(id: String, forceYtDlp: Boolean = false): AudioSource {
        if (!forceYtDlp) cache[id]?.takeIf { System.currentTimeMillis() - it.at < TTL_MS }?.let { return it.src }
        val pick = when (Prefs.streamQuality) {
            StreamQuality.LOW -> NewPipeSource.Pick.LOWEST
            StreamQuality.NORMAL -> NewPipeSource.Pick.NORMAL
            StreamQuality.HIGH -> NewPipeSource.Pick.HIGHEST
        }
        val src = (if (forceYtDlp) null else runCatching { NewPipeSource.audio(id, pick) }.getOrNull()?.takeIf { ChunkedDownloader.works(it) })
            ?: YtDlp.audioSource(id, low = false)
        cache[id] = Entry(src, System.currentTimeMillis())
        return src
    }

    fun prefetch(id: String) {
        if (cache[id]?.let { System.currentTimeMillis() - it.at < TTL_MS } == true || !pending.add(id)) return
        prefetcher.execute {
            try { source(id) } catch (_: Exception) {} finally { pending.remove(id) }
        }
    }
}

/**
 * The Windows audio engine. ffmpeg decodes any source (file, YouTube, SoundCloud, HLS…)
 * to raw audio, Audify runs its equalizer over it, and Java's sound system plays it.
 */
object Player {
    enum class ShuffleMode { OFF, NORMAL, SMART }

    var current by mutableStateOf<Song?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var shuffleMode by mutableStateOf(ShuffleMode.OFF)
        private set
    var repeatMode by mutableIntStateOf(0)   // 0 off, 1 all, 2 one
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var smartAdded by mutableStateOf<Set<String>>(emptySet())
        private set
    var smartLoading by mutableStateOf(false)
        private set
    var volume by mutableFloatStateOf(Prefs.volume)
        private set

    @Volatile var duckGain = 1f
        private set

    /** Everything in the queue, in the order it was added. */
    val queue = mutableStateListOf<Song>()
    private var order = ArrayList<Int>()     // play order (indices into queue)
    private var pos = -1
    private var decoder: Decoder? = null
    private var generation = 0
    private val lock = Any()

    val position: Long get() = decoder?.positionMs ?: 0L

    /** Songs coming up, in play order. */
    val upNext: List<Song>
        get() = synchronized(lock) { order.drop(pos + 1).mapNotNull { queue.getOrNull(it) } }

    // ---------------------------------------------------------------- queue

    fun playSongs(all: List<Song>, startAt: Int, shuffled: Boolean = false, inOrder: Boolean = false) {
        if (all.isEmpty()) return
        all.filter { !it.isYouTube && it.source != "file" }.forEach(ExtSongs::remember)
        synchronized(lock) {
            queue.clear()
            queue.addAll(all)
            smartAdded = emptySet()
            when {
                inOrder -> shuffleMode = ShuffleMode.OFF
                shuffled && shuffleMode == ShuffleMode.OFF -> shuffleMode = ShuffleMode.NORMAL
            }
            buildOrder(startAt.coerceIn(0, all.size - 1))
        }
        if (!inOrder && Dj.active) Dj.stop()
        playAtPos(pos)
        if (shuffleMode == ShuffleMode.SMART) addSmartPicks()
    }

    private fun buildOrder(start: Int) {
        val idx = queue.indices.toMutableList()
        order = if (shuffleMode != ShuffleMode.OFF) {
            idx.remove(start)
            ArrayList(listOf(start) + idx.shuffled())
        } else ArrayList(idx)
        pos = order.indexOf(start)
    }

    private fun playAtPos(p: Int, startMs: Long = 0L) {
        val song = synchronized(lock) {
            if (p !in order.indices) return
            pos = p
            queue.getOrNull(order[p])
        } ?: return
        current = song
        duration = song.durationSec * 1000L
        error = null
        if (VideoLib.isVideo(song)) VideoLib.addHistory(song) else Store.addHistory(song)
        Dj.onTransition(song)
        startDecoder(song, startMs, startPaused = false)
        prefetchUpcoming()
    }

    private fun prefetchUpcoming() {
        upNext.take(2).filter { it.isYouTube && Library.byId(it.id) == null }.forEach { Streams.prefetch(it.id) }
    }

    fun playNext(s: Song) {
        if (queue.isEmpty()) return playSongs(listOf(s), 0)
        if (!s.isYouTube && s.source != "file") ExtSongs.remember(s)
        synchronized(lock) {
            queue.add(s)
            order.add(pos + 1, queue.size - 1)
        }
    }

    fun appendSongs(songs: List<Song>) {
        synchronized(lock) {
            songs.forEach { queue.add(it); order.add(queue.size - 1) }
        }
    }

    /** Position in play order of a song (used by the DJ). */
    fun queueIndexOf(songId: String): Int = synchronized(lock) { order.indexOfFirst { queue.getOrNull(it)?.id == songId } }

    fun seekToIndex(p: Int) = playAtPos(p)

    fun removeFromQueue(songId: String) {
        synchronized(lock) {
            val qi = queue.indexOfFirst { it.id == songId }
            if (qi < 0 || (pos in order.indices && order[pos] == qi)) return
            queue.removeAt(qi)
            val curQ = order.getOrNull(pos)
            order = ArrayList(order.filter { it != qi }.map { if (it > qi) it - 1 else it })
            pos = curQ?.let { c -> order.indexOf(if (c > qi) c - 1 else c) } ?: -1
        }
    }

    // ---------------------------------------------------------------- transport

    private var pausedAt = 0L

    fun toggle() {
        val d = decoder
        val song = current ?: return
        when {
            d == null || d.finished -> startDecoder(song, 0L, startPaused = false)
            isPlaying -> { d.pause(); pausedAt = System.currentTimeMillis(); isPlaying = false }
            Library.fileFor(song) == null && System.currentTimeMillis() - pausedAt > 60_000 ->
                startDecoder(song, d.positionMs, startPaused = false)   // stream may have timed out
            else -> { d.resume(); isPlaying = true }
        }
    }

    fun next(auto: Boolean = false) {
        if (queue.isEmpty()) return
        if (auto && repeatMode == 2) return playAtPos(pos)
        val size = synchronized(lock) { order.size }
        when {
            pos + 1 < size -> playAtPos(pos + 1)
            repeatMode == 1 -> playAtPos(0)
            auto -> { isPlaying = false }
        }
    }

    fun previous() {
        if (position > 3000 || pos <= 0) seekTo(0) else playAtPos(pos - 1)
    }

    fun seekTo(ms: Long) {
        val song = current ?: return
        startDecoder(song, ms.coerceAtLeast(0), startPaused = !isPlaying && decoder != null)
    }

    fun changeVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        Prefs.volume = volume
    }

    /** Lower the music while the DJ talks. */
    fun duck(on: Boolean) { duckGain = if (on) 0.22f else 1f }

    fun cycleRepeat() { repeatMode = (repeatMode + 1) % 3 }

    // ---------------------------------------------------------------- shuffle

    fun cycleShuffle(): ShuffleMode {
        val next = when (shuffleMode) {
            ShuffleMode.OFF -> ShuffleMode.NORMAL
            ShuffleMode.NORMAL -> ShuffleMode.SMART
            ShuffleMode.SMART -> ShuffleMode.OFF
        }
        setShuffle(next)
        return next
    }

    fun setShuffle(mode: ShuffleMode) {
        shuffleMode = mode
        if (mode != ShuffleMode.SMART) removeSmartPicks()
        synchronized(lock) {
            val curQ = order.getOrNull(pos) ?: return@synchronized
            if (mode == ShuffleMode.OFF) {
                order = ArrayList(queue.indices.toList())
                pos = curQ
            } else {
                // Keep what's already played, shuffle what's left
                val played = order.take(pos + 1)
                val rest = queue.indices.filter { it !in played }.shuffled()
                order = ArrayList(played + rest)
            }
        }
        if (mode == ShuffleMode.SMART) addSmartPicks()
    }

    /** Smart Shuffle: mixes in songs related to your queue, about one for every three. */
    private fun addSmartPicks() {
        val songs = queue.toList()
        val inQueue = songs.map { it.id }.toSet()
        val seeds = songs.filter { it.isYouTube }.shuffled().take(3).ifEmpty { listOfNotNull(Store.history.value.firstOrNull { it.isYouTube }) }
        if (seeds.isEmpty()) return
        val wanted = (songs.size / 3).coerceIn(3, 15)
        smartLoading = true
        thread(name = "smart-shuffle", isDaemon = true) {
            val picks = seeds.flatMap { runCatching { YtDlp.related(it.id, 15) }.getOrDefault(emptyList()) }
                .distinctBy { it.id }.filter { it.id !in inQueue }.shuffled().take(wanted)
            smartLoading = false
            if (shuffleMode != ShuffleMode.SMART || picks.isEmpty()) return@thread
            synchronized(lock) {
                picks.forEach { s ->
                    queue.add(s)
                    val at = if (order.size > pos + 1) (pos + 1..order.size).random() else order.size
                    order.add(at, queue.size - 1)
                }
            }
            smartAdded = smartAdded + picks.map { it.id }
        }
    }

    private fun removeSmartPicks() {
        if (smartAdded.isEmpty()) return
        smartAdded.toList().forEach { removeFromQueue(it) }
        smartAdded = emptySet()
    }

    // ---------------------------------------------------------------- decoder plumbing

    private fun startDecoder(song: Song, startMs: Long, startPaused: Boolean, attempt: Int = 0) {
        val gen: Int
        synchronized(lock) {
            decoder?.stop()
            gen = ++generation
            decoder = Decoder(song, startMs, gen, attempt).also { it.start(startPaused) }
        }
        isBuffering = true
        isPlaying = !startPaused
        Video.onAudioStart(song, startMs)
    }

    internal fun onStarted(gen: Int) {
        if (gen != generation) return
        isBuffering = false
    }

    internal fun onDuration(gen: Int, ms: Long) {
        if (gen == generation && ms > 0) duration = ms
    }

    internal fun onEnded(gen: Int, song: Song, producedAudio: Boolean, attempt: Int, err: String?) {
        if (gen != generation) return
        isBuffering = false
        if (producedAudio) return next(auto = true)
        // Nothing played: retry YouTube with yt-dlp once, then skip
        if (song.isYouTube && attempt == 0 && Library.byId(song.id) == null) {
            Streams.invalidate(song.id)
            return startDecoder(song, 0L, startPaused = false, attempt = 1)
        }
        error = if (err?.contains("HTTP", true) == true || err?.contains("network", true) == true) "Network problem: check your connection"
        else "Couldn't play this song"
        isPlaying = false
        thread(isDaemon = true) {
            Thread.sleep(1500)
            if (gen == generation) next(auto = true)
        }
    }

    private class Decoder(val song: Song, val startMs: Long, val gen: Int, val attempt: Int) {
        @Volatile private var proc: Process? = null
        @Volatile private var line: SourceDataLine? = null
        @Volatile private var stopped = false
        @Volatile private var paused = false
        private val pauseLock = Object()
        @Volatile var finished = false
            private set

        val positionMs: Long
            get() = line?.let { startMs + it.longFramePosition * 1000 / RATE } ?: startMs

        fun start(paused: Boolean) {
            thread(name = "audify-decoder", isDaemon = true) { run(paused) }
        }

        private fun input(): Pair<String, String?> {
            Library.fileFor(song)?.let { return it.absolutePath to null }
            return when {
                song.isYouTube -> Streams.source(song.id, forceYtDlp = attempt > 0).let { it.url to it.userAgent }
                else -> OtherSources.stream(song).url to Http.BROWSER_UA
            }
        }

        private fun run(startPaused: Boolean) {
            var produced = false
            var err: String? = null
            try {
                val (src, ua) = input()
                if (stopped) return
                val cmd = mutableListOf(Paths.ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-loglevel", "info")
                if (startMs > 0) cmd += listOf("-ss", "%.2f".format(java.util.Locale.ROOT, startMs / 1000.0))
                if (src.startsWith("http")) {
                    cmd += listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5")
                    if (ua != null) cmd += listOf("-user_agent", ua)
                }
                cmd += listOf("-i", src, "-vn", "-f", "s16le", "-acodec", "pcm_s16le", "-ac", "2", "-ar", RATE.toString(), "pipe:1")
                val p = ProcessBuilder(cmd).start()
                proc = p
                val errLines = ArrayList<String>()
                thread(isDaemon = true) {
                    runCatching {
                        p.errorStream.bufferedReader().forEachLine { l ->
                            synchronized(errLines) { errLines += l; if (errLines.size > 20) errLines.removeAt(0) }
                            DURATION.find(l)?.let { m ->
                                val (h, mi, s) = m.destructured
                                onDuration(gen, ((h.toInt() * 3600 + mi.toInt() * 60) * 1000 + (s.toDouble() * 1000)).toLong())
                            }
                        }
                    }
                }
                val fmt = AudioFormat(RATE.toFloat(), 16, 2, true, false)
                val l = AudioSystem.getSourceDataLine(fmt)
                l.open(fmt, RATE * 4 / 2)   // half a second of buffer
                line = l
                paused = startPaused
                if (!startPaused) l.start()
                val dsp = Dsp(RATE)
                val buf = ByteArray(16384)
                val floats = FloatArray(buf.size / 2)
                var filled = 0
                val ins = p.inputStream
                while (!stopped) {
                    val n = ins.read(buf, filled, buf.size - filled)
                    if (n < 0) break
                    filled += n
                    val usable = filled - filled % 4
                    if (usable == 0) continue
                    if (!produced) { produced = true; onStarted(gen) }
                    val samples = usable / 2
                    for (i in 0 until samples) {
                        val v = (buf[2 * i + 1].toInt() shl 8) or (buf[2 * i].toInt() and 0xff)
                        floats[i] = v.toShort() / 32768f
                    }
                    dsp.process(floats, samples, Player.volume * Player.duckGain)
                    for (i in 0 until samples) {
                        val v = (floats[i] * 32767f).toInt().coerceIn(-32768, 32767)
                        buf[2 * i] = (v and 0xff).toByte()
                        buf[2 * i + 1] = (v shr 8 and 0xff).toByte()
                    }
                    var off = 0
                    while (off < usable && !stopped) {
                        waitWhilePaused()
                        if (stopped) break
                        val w = l.write(buf, off, usable - off)
                        off += w
                        if (w == 0) Thread.sleep(5)
                    }
                    val rest = filled - usable
                    if (rest > 0) System.arraycopy(buf, usable, buf, 0, rest)
                    filled = rest
                }
                if (!stopped) {
                    // Wait for the buffered tail to play, respecting pauses
                    while (!stopped && (paused || l.available() < l.bufferSize)) {
                        waitWhilePaused()
                        if (stopped) break
                        Thread.sleep(20)
                    }
                    p.waitFor()
                    if (!produced) err = synchronized(errLines) { errLines.lastOrNull { it.isNotBlank() } }
                }
            } catch (e: Exception) {
                if (!stopped) err = shortError(e)
            } finally {
                finished = true
                runCatching { line?.close() }
                runCatching { proc?.destroyForcibly() }
                if (!stopped) onEnded(gen, song, produced, attempt, err)
            }
        }

        private fun waitWhilePaused() {
            synchronized(pauseLock) { while (paused && !stopped) pauseLock.wait(200) }
        }

        fun pause() { paused = true; line?.stop() }
        fun resume() {
            line?.start()
            synchronized(pauseLock) { paused = false; pauseLock.notifyAll() }
        }

        fun stop() {
            stopped = true
            synchronized(pauseLock) { pauseLock.notifyAll() }
            runCatching { proc?.destroyForcibly() }
            runCatching { line?.stop(); line?.flush(); line?.close() }
        }

        companion object {
            const val RATE = 44100
            val DURATION = Regex("""Duration: (\d+):(\d+):(\d+(?:\.\d+)?)""")
        }
    }
}
