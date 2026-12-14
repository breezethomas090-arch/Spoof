package com.audify.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class VideoMeta(val views: Long = -1, val uploaded: String? = null, val live: Boolean = false)
data class VideoDetails(val views: Long, val likes: Long, val uploaded: String?, val description: String, val related: List<Song>)

/** A downloaded video: [path] is a file path or a content:// address in the phone's Movies folder. */
data class SavedVideo(val song: Song, val path: String, val at: Long)

/**
 * The Video section: all of YouTube (not just YouTube Music), links from the 1,800+ sites
 * yt-dlp supports, and MP4 downloads saved to Movies/Audify (they show up in the gallery).
 */
object VideoLib {
    private lateinit var app: Context
    private val file get() = File(app.filesDir, "videos.json")
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _history = MutableStateFlow<List<Song>>(emptyList())
    val history: StateFlow<List<Song>> = _history.asStateFlow()
    private val _later = MutableStateFlow<List<Song>>(emptyList())
    val later: StateFlow<List<Song>> = _later.asStateFlow()
    private val _saved = MutableStateFlow<List<SavedVideo>>(emptyList())
    val saved: StateFlow<List<SavedVideo>> = _saved.asStateFlow()
    val meta = ConcurrentHashMap<String, VideoMeta>()

    fun init(ctx: Context) {
        app = ctx.applicationContext
        runCatching {
            val o = JSONObject(file.readText())
            _history.value = o.optJSONArray("history").songs()
            _later.value = o.optJSONArray("later").songs()
            val arr = o.optJSONArray("saved") ?: JSONArray()
            _saved.value = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { e -> songOf(e.optJSONObject("s"))?.let { SavedVideo(it, e.getString("p"), e.optLong("at")) } }
            }
        }
        io.launch { _saved.update { list -> list.filter { exists(it.path) } } }
    }

    private fun songOf(o: JSONObject?): Song? = o?.let {
        Song(it.getString("i"), it.optString("t"), it.optString("a"), it.optInt("d"), it.optString("s", "yt"),
            it.optString("p").ifEmpty { null }, it.optString("r").ifEmpty { null })
    }

    private fun JSONArray?.songs(): List<Song> = if (this == null) emptyList() else (0 until length()).mapNotNull { songOf(optJSONObject(it)) }

    @Synchronized
    private fun save() {
        runCatching {
            file.writeText(JSONObject()
                .put("history", JSONArray(_history.value.map { it.toJson() }))
                .put("later", JSONArray(_later.value.map { it.toJson() }))
                .put("saved", JSONArray(_saved.value.map { JSONObject().put("s", it.song.toJson()).put("p", it.path).put("at", it.at) }))
                .toString())
        }
    }

    // ---------------------------------------------------------------- what counts as a video

    fun isVideoItem(item: MediaItem?): Boolean {
        val id = item?.mediaId ?: return false
        return id.startsWith("ytv:") || id.startsWith("vfile:") ||
            (id.startsWith("ext:") && ExtSongs.get(id.removePrefix("ext:"))?.source == "web")
    }

    fun addHistory(s: Song) {
        if (_history.value.firstOrNull()?.id == s.id) return
        _history.update { (listOf(s) + it.filterNot { x -> x.id == s.id }).take(100) }
        save()
    }

    fun clearHistory() { _history.value = emptyList(); save() }

    fun isLater(id: String) = _later.value.any { it.id == id }

    fun toggleLater(ctx: Context, s: Song) {
        _later.update { l -> if (l.any { it.id == s.id }) l.filterNot { it.id == s.id } else listOf(s) + l }
        save()
        Ui.toast(ctx, if (isLater(s.id)) "Saved to Watch later" else "Removed from Watch later")
    }

    // ---------------------------------------------------------------- downloaded files

    private fun exists(path: String): Boolean =
        if (path.startsWith("content:")) runCatching { app.contentResolver.openFileDescriptor(Uri.parse(path), "r")?.use { true } ?: false }.getOrDefault(false)
        else File(path).exists()

    fun savedFor(id: String): SavedVideo? = _saved.value.firstOrNull { it.song.id == id }
    fun isDownloaded(s: Song) = savedFor(s.id) != null

    fun songForFile(path: String): Song? = _saved.value.firstOrNull { it.path == path }?.song

    fun localItem(s: Song): MediaItem? {
        val v = savedFor(s.id) ?: return null
        val md = MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist.ifEmpty { null })
            .setArtworkUri(s.thumbLarge.takeIf { it.isNotEmpty() }?.let(Uri::parse)).build()
        return MediaItem.Builder().setMediaId("vfile:${v.path}").setMediaMetadata(md).build()
    }

    fun deleteSaved(ctx: Context, v: SavedVideo) {
        runCatching { if (v.path.startsWith("content:")) ctx.contentResolver.delete(Uri.parse(v.path), null, null) else File(v.path).delete() }
        _saved.update { l -> l.filterNot { it.path == v.path } }
        save()
    }

    /** A video file picked from the phone. */
    fun songForUri(ctx: Context, uri: Uri): Song {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "Video"
        return Song("vfile:$uri", name.substringBeforeLast('.'), "On this phone", 0, "vfile", uri.toString())
    }

    // ---------------------------------------------------------------- finding videos

    private val ID = Regex("""(?:v=|youtu\.be/|shorts/|embed/|live/)([\w-]{11})""")

    private fun fromItem(it: StreamInfoItem): Song? {
        val id = ID.find(it.url)?.groupValues?.get(1) ?: return null
        meta[id] = VideoMeta(it.viewCount, it.textualUploadDate, it.streamType == StreamType.LIVE_STREAM)
        return Song(id, it.name, it.uploaderName ?: "", it.duration.toInt().coerceAtLeast(0))
    }

    /** All of YouTube: NewPipe first (fast), yt-dlp as the fallback. */
    fun search(ctx: Context, query: String, limit: Int = 40): List<Song> {
        runCatching {
            NewPipeSource.ensureInit()
            val ex = ServiceList.YouTube.getSearchExtractor(query, listOf("videos"), "")
            ex.fetchPage()
            val items = ex.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull(::fromItem).toMutableList()
            var page = ex.initialPage
            while (items.size < limit && page.hasNextPage()) {
                page = ex.getPage(page.nextPage)
                items += page.items.filterIsInstance<StreamInfoItem>().mapNotNull(::fromItem)
            }
            if (items.isNotEmpty()) return items.distinctBy { it.id }.take(limit)
        }
        return Downloader.searchVideos(ctx, query, limit).map { p ->
            meta[p[0]] = VideoMeta(p[4].toLongOrNull() ?: -1)
            Song(p[0], p[1], p[2].takeIf { it != "NA" } ?: "", p[3].toDoubleOrNull()?.toInt() ?: 0)
        }
    }

    private val detailsCache = ConcurrentHashMap<String, VideoDetails>()

    fun details(ctx: Context, s: Song): VideoDetails {
        detailsCache[s.id]?.let { return it }
        val d = if (s.isYouTube) {
            NewPipeSource.ensureInit()
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=${s.id}")
            val related = info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull(::fromItem)
            meta[s.id] = VideoMeta(info.viewCount, info.textualUploadDate)
            VideoDetails(info.viewCount, info.likeCount, info.textualUploadDate, info.description?.content?.let(::stripHtml) ?: "",
                related.ifEmpty { runCatching { search(ctx, s.artist.ifBlank { s.title }, 20) }.getOrDefault(emptyList()).filter { it.id != s.id } })
        } else VideoDetails(-1, -1, null, if (s.source == "web") s.page ?: "" else "", emptyList())
        detailsCache[s.id] = d
        return d
    }

    private fun stripHtml(h: String) = h.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

    /** Opens a link from any site yt-dlp supports. */
    fun probe(ctx: Context, link: String): Song {
        if (link.contains("youtu")) ID.find(link)?.groupValues?.get(1)?.let { id ->
            runCatching {
                NewPipeSource.ensureInit()
                StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
            }.getOrNull()?.let { info -> return Song(id, info.name ?: "YouTube video", info.uploaderName ?: "", info.duration.toInt()) }
        }
        val p = Downloader.probe(ctx, link)
        fun v(i: Int) = p.getOrNull(i)
        if (v(6) == "Youtube" && v(0)?.length == 11) return Song(v(0)!!, v(1) ?: "Video", v(2) ?: "", v(3)?.toDoubleOrNull()?.toInt() ?: 0)
        val site = v(6) ?: "Web"
        val s = Song("web:${site.lowercase()}:${v(0) ?: link.hashCode()}", v(1) ?: "Video", v(2) ?: site,
            v(3)?.toDoubleOrNull()?.toInt() ?: 0, "web", v(5) ?: link, v(4))
        ExtSongs.remember(s)
        return s
    }

    // ---------------------------------------------------------------- downloads

    enum class DlQuality(val label: String, val height: Int, val audioOnly: Boolean = false) {
        BEST("Best available (up to 4K)", 4320), P1080("1080p · Full HD", 1080), P720("720p · HD", 720),
        P480("480p", 480), P360("360p · smallest", 360), AUDIO("Audio only (MP3)", 0, true),
    }

    data class Job(val song: Song, val quality: DlQuality, val percent: Float = -1f, val status: String = "Waiting…", val error: String? = null)

    private val _jobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    val jobs: StateFlow<Map<String, Job>> = _jobs.asStateFlow()
    private val pool = Executors.newFixedThreadPool(2)

    private fun setJob(id: String, f: (Job) -> Job) = _jobs.update { m -> m[id]?.let { m + (id to f(it)) } ?: m }

    fun download(ctx: Context, s: Song, q: DlQuality) {
        val existing = _jobs.value[s.id]
        if (existing != null && existing.error == null) return
        // Music from YouTube: use Audify's normal (faster, chunked) song downloader
        if (q.audioOnly && s.isYouTube) {
            Downloads.enqueue(ctx, s)
            Ui.toast(ctx, "Downloading to your music")
            return
        }
        _jobs.update { it + (s.id to Job(s, q)) }
        Ui.toast(ctx, "Downloading ${q.label.substringBefore(" ·")}")
        pool.execute { runJob(ctx.applicationContext, s, q) }
    }

    fun cancel(id: String) {
        runCatching { Downloader.cancel("vdl-$id") }
        _jobs.update { it - id }
    }

    private fun runJob(ctx: Context, s: Song, q: DlQuality) {
        if (!_jobs.value.containsKey(s.id)) return
        val work = File(ctx.cacheDir, "vdl_${System.nanoTime()}").apply { mkdirs() }
        try {
            setJob(s.id) { it.copy(status = "Starting…") }
            val files = Downloader.fetchVideo(ctx, s.url, q.height, q.audioOnly, work, "vdl-${s.id}") { pct, line ->
                when {
                    line.contains("[Merger]") || line.contains("[VideoRemuxer]") -> setJob(s.id) { it.copy(percent = -1f, status = "Joining video and audio…") }
                    line.contains("[ExtractAudio]") -> setJob(s.id) { it.copy(percent = -1f, status = "Converting to MP3…") }
                    pct >= 0f -> setJob(s.id) { it.copy(percent = pct, status = "Downloading") }
                }
            }
            if (!_jobs.value.containsKey(s.id)) return
            val thumb = files.firstOrNull { it.extension.equals("jpg", true) }
            if (q.audioOnly) {
                val audio = files.firstOrNull { it.extension.equals("mp3", true) } ?: throw IOException("Download produced no audio")
                val dest = Downloader.uniqueFile(Downloader.audioDir(ctx), audio.name)
                audio.copyTo(dest)
                thumb?.copyTo(File(Downloader.coversDir(ctx), dest.nameWithoutExtension + ".jpg"), overwrite = true)
                Library.refresh(ctx)
            } else {
                val vid = files.firstOrNull { it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov") } ?: throw IOException("Download produced no video")
                setJob(s.id) { it.copy(percent = -1f, status = "Saving to Movies…") }
                val path = saveToMovies(ctx, vid)
                _saved.update { l -> listOf(SavedVideo(s, path, System.currentTimeMillis())) + l.filterNot { it.song.id == s.id } }
                save()
            }
            _jobs.update { it - s.id }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Ui.toast(ctx, if (q.audioOnly) "Saved to your music" else "Saved to Movies/Audify")
            }
        } catch (e: Exception) {
            if (_jobs.value.containsKey(s.id)) setJob(s.id) { it.copy(percent = -1f, status = "Failed", error = shortError(e)) }
        } finally {
            work.deleteRecursively()
        }
    }

    /** Android 10+: the public Movies/Audify folder (gallery apps see it). Older phones: the app's own folder. */
    private fun saveToMovies(ctx: Context, f: File): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, f.name)
                put(MediaStore.Video.Media.MIME_TYPE, if (f.extension.equals("webm", true)) "video/webm" else "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Audify")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Couldn't save to Movies")
            try {
                resolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out, 1 shl 20) } } ?: throw IOException("Couldn't save to Movies")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri.toString()
        }
        val dest = Downloader.uniqueFile(Downloader.videoDir(ctx), f.name)
        f.copyTo(dest)
        return dest.absolutePath
    }

    // ---------------------------------------------------------------- formatting

    fun views(n: Long): String = when {
        n < 0 -> ""
        n >= 1_000_000_000 -> "%.1fB views".format(n / 1e9).replace(".0B", "B")
        n >= 1_000_000 -> "%.1fM views".format(n / 1e6).replace(".0M", "M")
        n >= 1_000 -> "%.0fK views".format(n / 1e3)
        n == 1L -> "1 view"
        else -> "$n views"
    }

    fun subtitle(s: Song): String {
        val m = meta[s.id]
        return listOfNotNull(
            if (s.source == "web") s.page?.let { runCatching { Uri.parse(it).host?.removePrefix("www.") }.getOrNull() } else null,
            m?.let { views(it.views) }?.takeIf { it.isNotEmpty() },
            m?.uploaded,
        ).joinToString(" · ")
    }
}

/** Which half of the app is showing. */
enum class Section { MUSIC, VIDEO }

/** UI state for the Video section (kept when you switch tabs). */
object VideoState {
    var tab by mutableStateOf(0)   // 0 Home, 1 Search, 2 Library
    var menuFor by mutableStateOf<Song?>(null)
    var category by mutableStateOf("For you")
    var feed by mutableStateOf<List<Song>>(emptyList())
    var feedLoading by mutableStateOf(false)
    var feedError by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Song>>(emptyList())
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    private val feeds = HashMap<String, List<Song>>()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val CATEGORIES = listOf(
        "For you" to "", "Music videos" to "official music video", "Trending" to "trending today", "Gaming" to "gaming highlights",
        "Comedy" to "funny videos", "Sports" to "sports highlights", "News" to "news today", "Tech" to "tech review",
        "Science" to "science explained", "Trailers" to "official trailer", "Podcasts" to "podcast full episode",
        "Cooking" to "easy recipe", "Live" to "live now",
    )

    fun loadCategory(ctx: Context, name: String, force: Boolean = false) {
        category = name
        if (!force) feeds[name]?.let { feed = it; feedError = null; return }
        feedLoading = true
        feedError = null
        val app = ctx.applicationContext
        io.launch {
            try {
                val list = if (name == "For you") forYou(app) else VideoLib.search(app, CATEGORIES.first { it.first == name }.second, 40)
                feeds[name] = list
                if (category == name) feed = list
            } catch (e: Exception) {
                if (category == name) feedError = shortError(e)
            } finally {
                if (category == name) feedLoading = false
            }
        }
    }

    private fun forYou(ctx: Context): List<Song> {
        val seeds = VideoLib.history.value.filter { it.isYouTube }.take(3)
        val related = seeds.flatMap { s -> runCatching { VideoLib.details(ctx, s).related.take(12) }.getOrDefault(emptyList()) }
        val fresh = runCatching { VideoLib.search(ctx, "trending today", 24) }.getOrDefault(emptyList())
        val watched = VideoLib.history.value.map { it.id }.toSet()
        return (related.shuffled() + fresh).filter { it.id !in watched }.distinctBy { it.id }.take(40)
    }

    fun isLink(t: String) = t.startsWith("http://") || t.startsWith("https://") || t.startsWith("www.")

    fun search(ctx: Context, q: String = query) {
        val text = q.trim()
        if (text.isEmpty()) return
        query = text
        tab = 1
        if (isLink(text)) return openLink(ctx, text)
        searching = true
        searchError = null
        val app = ctx.applicationContext
        io.launch {
            try {
                results = VideoLib.search(app, text, 40)
                if (results.isEmpty()) searchError = "No videos found for \"$text\""
            } catch (e: Exception) {
                searchError = shortError(e)
            } finally {
                searching = false
            }
        }
    }

    fun openLink(ctx: Context, link: String) {
        Ui.busy = "Opening link…"
        val app = ctx.applicationContext
        io.launch {
            try {
                val s = VideoLib.probe(app, if (link.startsWith("www.")) "https://$link" else link)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    PlayerConn.playVideos(listOf(s), 0)
                    Ui.showPlayer = true
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { Ui.toast(app, shortError(e)) }
            } finally {
                Ui.busy = null
            }
        }
    }
}
