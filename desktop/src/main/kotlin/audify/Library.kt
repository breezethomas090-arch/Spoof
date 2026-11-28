package audify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A downloaded audio file in Music\Audify. */
data class Track(
    val file: File,
    val title: String,
    val artist: String,
    val key: String?,          // song id it came from (YouTube id, "sc:…", …)
    val cover: File?,
    val source: String = "yt",
    val page: String? = null,
    val art: String? = null,
    val durationSec: Int = 0,
) {
    val path: String get() = file.absolutePath

    /** The song this file plays as. Files that didn't come from Audify become "file:" songs. */
    fun toSong(): Song = if (key != null) Song(key, title, artist, durationSec, source, page, art)
    else Song("file:$path", title, artist, durationSec, "file", path, cover?.absolutePath)
}

object Library {
    val AUDIO_EXTS = setOf("mp3", "m4a", "opus", "ogg", "flac", "wav", "aac", "webm")
    private val ID_RE = Regex("""\s*\[([A-Za-z0-9_-]{11})]$""")

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()
    private val cache = HashMap<String, Pair<Long, Track>>()

    fun byId(id: String): Track? = _tracks.value.firstOrNull { it.key == id || "file:${it.path}" == id }
    fun fileFor(s: Song): File? = byId(s.id)?.file ?: if (s.source == "file") s.page?.let(::File)?.takeIf { it.exists() } else null

    @Synchronized
    fun refresh() {
        val files = Paths.music.listFiles { f -> f.isFile && f.extension.lowercase() in AUDIO_EXTS }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
        _tracks.value = files.map { f ->
            cache[f.path]?.takeIf { it.first == f.lastModified() }?.second ?: load(f).also { cache[f.path] = f.lastModified() to it }
        }
    }

    fun delete(t: Track) {
        t.file.delete()
        t.cover?.delete()
        File(Paths.covers, t.file.nameWithoutExtension + ".json").delete()
        synchronized(this) { cache.remove(t.file.path) }
        refresh()
    }

    private fun load(f: File): Track {
        val stem = f.nameWithoutExtension
        var key = ID_RE.find(stem)?.groupValues?.get(1)
        var title = stem.replace(ID_RE, "").replace('_', ' ').trim()
        var artist = ""
        var source = "yt"
        var page: String? = null
        var art: String? = null
        var dur = 0
        File(Paths.covers, "$stem.json").takeIf { it.exists() }?.let { meta ->
            runCatching {
                val o = JSONObject(meta.readText())
                o.optString("t").takeIf { it.isNotBlank() }?.let { title = it }
                o.optString("a").takeIf { it.isNotBlank() }?.let { artist = it }
                o.optString("k").takeIf { it.isNotBlank() }?.let { key = it }
                o.optString("s").takeIf { it.isNotBlank() }?.let { source = it }
                page = o.optString("p").ifBlank { null }
                art = o.optString("r").ifBlank { null }
                dur = o.optInt("d")
            }
        }
        val cover = File(Paths.covers, "$stem.jpg").takeIf { it.exists() }
        return Track(f, title, artist, key, cover, source, page, art, dur)
    }

    fun writeMeta(audio: File, s: Song) {
        runCatching {
            val o = JSONObject().put("t", s.title).put("a", s.artist).put("d", s.durationSec).put("k", s.id)
                .put("s", s.source).put("p", s.page ?: "").put("r", s.art ?: "")
            File(Paths.covers, audio.nameWithoutExtension + ".json").writeText(o.toString())
        }
    }

    fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        var n = 1
        while (f.exists()) {
            f = File(dir, "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.')}")
            n++
        }
        return f
    }
}

// ============================================================== downloads

sealed interface DlState {
    data object Queued : DlState
    data class Running(val percent: Float, val line: String) : DlState
    data class Failed(val message: String) : DlState
}

data class DlJob(val key: String, val song: Song, val state: DlState)

/**
 * Download queue, three at a time. Each song tries: NewPipe + parallel chunked download
 * (converted with ffmpeg if you picked MP3/FLAC), then yt-dlp, then yt-dlp as other YouTube apps.
 */
object Downloads {
    private val _jobs = MutableStateFlow<Map<String, DlJob>>(emptyMap())
    val jobs: StateFlow<Map<String, DlJob>> = _jobs.asStateFlow()
    private val pool = Executors.newFixedThreadPool(3)
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val BAD_CHARS = Regex("""[\\/:*?"<>|\n\r\t]""")

    fun enqueue(s: Song) {
        if (s.source == "file" || Library.byId(s.id) != null) return
        val existing = _jobs.value[s.id]
        if (existing != null && existing.state !is DlState.Failed) return
        cancelled.remove(s.id)
        _jobs.update { it + (s.id to DlJob(s.id, s, DlState.Queued)) }
        pool.execute {
            if (cancelled.remove(s.id)) return@execute
            val progress = { pct: Float, line: String -> setState(s.id, DlState.Running(pct, line)) }
            progress(-1f, "Starting…")
            try {
                val f = fetch(s, progress)
                Library.writeMeta(f, s)
                Library.refresh()
                remove(s.id)
                Ui.toast("Downloaded ${s.title}")
            } catch (e: Exception) {
                if (cancelled.remove(s.id)) remove(s.id) else setState(s.id, DlState.Failed(shortError(e)))
            }
        }
    }

    private fun fetch(s: Song, progress: (Float, String) -> Unit): File {
        val q = Prefs.quality
        val errors = ArrayList<Throwable>()
        // 1) Direct download (NewPipe / platform file URL) + ffmpeg conversion if needed
        runCatching {
            val src: AudioSource = when {
                s.isYouTube -> NewPipeSource.audio(s.id, if (q == Quality.SAVER) NewPipeSource.Pick.LOWEST else NewPipeSource.Pick.HIGHEST)
                    .takeIf { ChunkedDownloader.works(it) } ?: YtDlp.audioSource(s.id, low = q == Quality.SAVER)
                else -> OtherSources.stream(s).let { st ->
                    if (st.mimeType != null) throw IOException("Segmented stream: needs yt-dlp")
                    AudioSource(st.url, Http.BROWSER_UA, st.ext, 0, s.sourceLabel)
                }
            }
            val tmp = File(Paths.cache, "${System.nanoTime()}.${src.ext}")
            try {
                ChunkedDownloader.download(src, tmp) { p -> progress(p, "Downloading") }
                if (cancelled.contains(s.id)) throw IOException("Cancelled")
                val stem = s.title.replace(BAD_CHARS, "_").trim().take(110).ifEmpty { "song" } + " [" + s.id.replace(':', '-') + "]"
                val dest = convert(tmp, stem, q, progress)
                saveCover(s, dest)
                return dest
            } finally {
                tmp.delete()
            }
        }.onFailure { errors += it }
        // 2) yt-dlp (handles everything, incl. SoundCloud HLS)
        if (cancelled.contains(s.id)) throw IOException("Cancelled")
        progress(-1f, "Trying another way…")
        runCatching { return YtDlp.download(s.url, q, Prefs.keepVideo, Paths.music, "dl-${s.id}", progress) }.onFailure { errors += it }
        throw errors.lastOrNull() ?: IOException("Download failed")
    }

    /** Keeps the original audio (Best) or converts with ffmpeg (MP3 / FLAC / Data saver). */
    private fun convert(tmp: File, stem: String, q: Quality, progress: (Float, String) -> Unit): File {
        val (ext, codec) = when (q) {
            Quality.BEST -> return File(Paths.music, "$stem.${tmp.extension}").also { tmp.copyTo(it, overwrite = true) }
            Quality.FLAC -> "flac" to listOf("-c:a", "flac")
            Quality.MP3_320 -> "mp3" to listOf("-c:a", "libmp3lame", "-b:a", "320k")
            Quality.MP3_192 -> "mp3" to listOf("-c:a", "libmp3lame", "-b:a", "192k")
            Quality.SAVER -> "opus" to listOf("-c:a", "libopus", "-b:a", "64k")
        }
        progress(-1f, "Converting…")
        val dest = File(Paths.music, "$stem.$ext")
        val p = ProcessBuilder(listOf(Paths.ffmpeg, "-y", "-hide_banner", "-loglevel", "error", "-i", tmp.absolutePath, "-vn") + codec + dest.absolutePath)
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(10, TimeUnit.MINUTES) || p.exitValue() != 0) {
            dest.delete()
            throw IOException("ffmpeg couldn't convert: ${out.lines().lastOrNull { it.isNotBlank() } ?: "error"}")
        }
        return dest
    }

    private fun saveCover(s: Song, audio: File) {
        val out = File(Paths.covers, audio.nameWithoutExtension + ".jpg")
        val urls = if (s.isYouTube) listOf("https://i.ytimg.com/vi/${s.id}/hq720.jpg", s.thumb) else listOfNotNull(s.art)
        for (u in urls) if (runCatching { Http.download(u, out); out.length() > 1000 }.getOrDefault(false)) return
    }

    fun cancel(key: String) {
        cancelled.add(key)
        YtDlp.cancel("dl-$key")
        remove(key)
    }

    fun dismiss(key: String) = remove(key)

    private fun setState(key: String, st: DlState) = _jobs.update { m -> m[key]?.let { m + (key to it.copy(state = st)) } ?: m }
    private fun remove(key: String) = _jobs.update { it - key }
}
