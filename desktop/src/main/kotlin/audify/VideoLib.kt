package audify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/** Extra details shown on video cards. */
data class VideoMeta(val views: Long = -1, val uploaded: String? = null, val live: Boolean = false)

/** Full details for the watch page. */
data class VideoDetails(val views: Long, val likes: Long, val uploaded: String?, val description: String, val related: List<Song>)

/**
 * The Video section: all of YouTube (not just YouTube Music), plus links from the 1,800+ sites
 * yt-dlp supports (TikTok, Vimeo, X, Instagram, Twitch, Dailymotion, Reddit…), and MP4 downloads.
 * Videos reuse [Song]: YouTube = normal id; other sites = source "web" with [Song.page] = link.
 */
object VideoLib {
    private val file = File(Paths.data, "videos.json")
    private val _history = MutableStateFlow<List<Song>>(emptyList())
    val history: StateFlow<List<Song>> = _history.asStateFlow()
    private val _later = MutableStateFlow<List<Song>>(emptyList())
    val later: StateFlow<List<Song>> = _later.asStateFlow()
    /** Downloaded video files by video id. */
    private val files = ConcurrentHashMap<String, String>()
    /** Ids of things started from the Video section (they don't go into music history). */
    private val videoIds = ConcurrentHashMap.newKeySet<String>()
    val meta = ConcurrentHashMap<String, VideoMeta>()

    fun init() {
        runCatching {
            val o = JSONObject(file.readText())
            _history.value = o.optJSONArray("history").songs()
            _later.value = o.optJSONArray("later").songs()
            o.optJSONObject("files")?.let { f -> f.keys().forEach { k -> files[k] = f.getString(k) } }
        }
        (_history.value + _later.value).forEach { videoIds += it.id }
    }

    private fun JSONArray?.songs(): List<Song> = if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
        optJSONObject(i)?.let { o -> Song(o.getString("i"), o.optString("t"), o.optString("a"), o.optInt("d"), o.optString("s", "yt"),
            o.optString("p").ifEmpty { null }, o.optString("r").ifEmpty { null }) }
    }

    @Synchronized
    private fun save() {
        runCatching {
            Paths.data.mkdirs()
            file.writeText(JSONObject()
                .put("history", JSONArray(_history.value.map { it.toJson() }))
                .put("later", JSONArray(_later.value.map { it.toJson() }))
                .put("files", JSONObject(files as Map<*, *>)).toString())
        }
    }

    fun isVideo(s: Song?) = s != null && (s.id in videoIds || s.source == "web" || (s.source == "file" && Video.localFor(s) != null))
    fun markVideos(songs: List<Song>) { songs.forEach { videoIds += it.id } }

    fun addHistory(s: Song) {
        if (_history.value.firstOrNull()?.id == s.id) return
        _history.update { (listOf(s) + it.filterNot { x -> x.id == s.id }).take(100) }
        save()
    }

    fun clearHistory() { _history.value = emptyList(); save() }

    fun isLater(id: String) = _later.value.any { it.id == id }
    fun toggleLater(s: Song) {
        _later.update { l -> if (l.any { it.id == s.id }) l.filterNot { it.id == s.id } else listOf(s) + l }
        save()
        Ui.toast(if (isLater(s.id)) "Saved to Watch later" else "Removed from Watch later")
    }

    fun fileFor(id: String): File? = files[id]?.let(::File)?.takeIf { it.exists() }

    /** Play videos (opens the watch page). */
    fun play(list: List<Song>, startAt: Int = 0) {
        markVideos(list)
        Video.changeEnabled(true)
        Player.playSongs(list, startAt, inOrder = true)
        Ui.showPlayer = true
    }

    // ---------------------------------------------------------------- finding videos

    private val ID = Regex("""(?:v=|youtu\.be/|shorts/|embed/|live/)([\w-]{11})""")

    private fun fromItem(it: StreamInfoItem): Song? {
        val id = ID.find(it.url)?.groupValues?.get(1) ?: return null
        meta[id] = VideoMeta(it.viewCount, it.textualUploadDate, it.streamType == StreamType.LIVE_STREAM)
        // YouTube artwork comes from the id, so saved videos look the same as songs on the phone
        return Song(id, it.name, it.uploaderName ?: "", it.duration.toInt().coerceAtLeast(0))
    }

    /** YouTube video search: NewPipe first (fast), yt-dlp as the fallback. */
    fun search(query: String, limit: Int = 40): List<Song> {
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
        val out = YtDlp.run(listOf("--flat-playlist", "--no-warnings", "--print",
            "%(id)s\t%(title)s\t%(channel,uploader)s\t%(duration)s\t%(view_count)s", "ytsearch$limit:$query"), "vsearch")
        return out.lines().mapNotNull { l ->
            val p = l.split('\t')
            if (p.size < 5 || p[0].length != 11) return@mapNotNull null
            meta[p[0]] = VideoMeta(p[4].toLongOrNull() ?: -1)
            Song(p[0], p[1], p[2].takeIf { it != "NA" } ?: "", p[3].toDoubleOrNull()?.toInt() ?: 0)
        }
    }

    private val detailsCache = ConcurrentHashMap<String, VideoDetails>()

    /** Views, description and related videos for the watch page. */
    fun details(s: Song): VideoDetails {
        detailsCache[s.id]?.let { return it }
        val d = if (s.isYouTube) {
            NewPipeSource.ensureInit()
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=${s.id}")
            val related = info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull(::fromItem)
            meta[s.id] = VideoMeta(info.viewCount, info.textualUploadDate)
            VideoDetails(info.viewCount, info.likeCount, info.textualUploadDate, info.description?.content?.let(::stripHtml) ?: "",
                related.ifEmpty { runCatching { search(s.artist.ifBlank { s.title }, 20) }.getOrDefault(emptyList()).filter { it.id != s.id } })
        } else VideoDetails(-1, -1, null, s.page ?: "", emptyList())
        detailsCache[s.id] = d
        return d
    }

    private fun stripHtml(h: String) = h.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

    /** Opens a link from any site yt-dlp supports. */
    fun probe(link: String): Song {
        ID.find(link)?.takeIf { link.contains("youtu") }?.let { m ->
            val id = m.groupValues[1]
            val info = runCatching {
                NewPipeSource.ensureInit()
                StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
            }.getOrNull()
            if (info != null) return Song(id, info.name ?: "YouTube video", info.uploaderName ?: "", info.duration.toInt())
        }
        val out = YtDlp.run(listOf("--no-playlist", "--no-warnings", "--skip-download", "--print",
            "%(id)s\t%(title)s\t%(uploader,channel,creator)s\t%(duration)s\t%(thumbnail)s\t%(webpage_url)s\t%(extractor_key)s", link), "probe")
        val p = out.lines().lastOrNull { it.count { c -> c == '\t' } >= 6 }?.split('\t') ?: throw IOException("That link doesn't have a video Audify can play")
        fun v(i: Int) = p.getOrNull(i)?.takeIf { it.isNotBlank() && it != "NA" }
        if (v(6) == "Youtube" && v(0)?.length == 11) return Song(v(0)!!, v(1) ?: "Video", v(2) ?: "", v(3)?.toDoubleOrNull()?.toInt() ?: 0)
        val site = v(6) ?: "Web"
        return Song("web:${site.lowercase()}:${v(0) ?: link.hashCode()}", v(1) ?: "Video", v(2) ?: site,
            v(3)?.toDoubleOrNull()?.toInt() ?: 0, "web", v(5) ?: link, v(4))
    }

    // ---------------------------------------------------------------- downloads

    enum class DlQuality(val label: String, val height: Int, val audioOnly: Boolean = false) {
        BEST("Best available (up to 4K)", 4320), P1080("1080p · Full HD", 1080), P720("720p · HD", 720),
        P480("480p", 480), P360("360p · smallest", 360), AUDIO("Audio only (MP3)", 0, true),
    }

    data class Job(val song: Song, val quality: DlQuality, val percent: Float = -1f, val status: String = "Waiting…", val error: String? = null)

    val jobs = mutableStateMapOf<String, Job>()
    private val pool = Executors.newFixedThreadPool(2)
    private val PROGRESS = Regex("""\[download]\s+(\d+(?:\.\d+)?)%.*?(?:at\s+(\S+))?""")

    fun isDownloaded(s: Song) = fileFor(s.id) != null || Video.localFor(s) != null

    fun download(s: Song, q: DlQuality) {
        if (jobs[s.id]?.error == null && jobs.containsKey(s.id)) return
        markVideos(listOf(s))
        jobs[s.id] = Job(s, q)
        pool.execute { runJob(s, q) }
    }

    fun cancel(id: String) {
        YtDlp.cancel("vdl-$id")
        jobs.remove(id)
    }

    private fun runJob(s: Song, q: DlQuality) {
        if (!jobs.containsKey(s.id)) return
        val work = File(Paths.cache, "vdl_${System.nanoTime()}").apply { mkdirs() }
        try {
            jobs[s.id] = Job(s, q, -1f, "Starting…")
            val args = mutableListOf("--no-playlist", "--windows-filenames", "--no-mtime", "--newline", "--concurrent-fragments", "8")
            if (Paths.ffmpeg != "ffmpeg") args += listOf("--ffmpeg-location", Paths.ffmpeg)
            if (q.audioOnly) args += listOf("-f", "bestaudio/best", "-x", "--audio-format", "mp3", "--audio-quality", "0")
            else {
                val h = q.height
                // H.264 + AAC first: plays everywhere. Higher than 1080p on YouTube needs VP9/AV1.
                val fmt = if (h > 1080) "bv*+ba/b" else "bv*[height<=$h][vcodec^=avc1]+ba[ext=m4a]/bv*[height<=$h]+ba/b[height<=$h]/bv*+ba/b"
                args += listOf("-f", fmt, "--merge-output-format", "mp4", "--remux-video", "mp4")
            }
            args += listOf("--embed-metadata", "--write-thumbnail", "--convert-thumbnails", "jpg")
            args += listOf("-o", File(work, "%(title).120B [%(id)s].%(ext)s").absolutePath, s.url)
            var part = 0
            YtDlp.run(args, "vdl-${s.id}", onLine = { line ->
                if (line.startsWith("[download] Destination")) part++
                PROGRESS.find(line)?.let { m ->
                    val pct = m.groupValues[1].toFloat()
                    val label = if (!q.audioOnly && part >= 2) "Downloading audio" else "Downloading"
                    jobs.computeIfPresent(s.id) { _, j -> j.copy(percent = pct, status = label + (m.groupValues[2].takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) }
                }
                if (line.contains("[Merger]") || line.contains("[VideoRemuxer]")) jobs.computeIfPresent(s.id) { _, j -> j.copy(percent = -1f, status = "Joining video and audio…") }
                if (line.contains("[ExtractAudio]")) jobs.computeIfPresent(s.id) { _, j -> j.copy(percent = -1f, status = "Converting to MP3…") }
            }, timeoutMin = 180)
            if (!jobs.containsKey(s.id)) return
            val all = work.walkTopDown().filter { it.isFile }.toList()
            val partial = Regex("""\.f\d+\.""")
            val thumb = all.firstOrNull { it.extension.equals("jpg", true) }
            if (q.audioOnly) {
                val audio = all.firstOrNull { it.extension.equals("mp3", true) } ?: throw IOException("Download produced no audio")
                val dest = Library.uniqueFile(Paths.music.apply { mkdirs() }, audio.name)
                audio.copyTo(dest)
                thumb?.copyTo(File(Paths.covers.apply { mkdirs() }, dest.nameWithoutExtension + ".jpg"), overwrite = true)
                Library.refresh()
                Ui.toast("Saved to Music\\Audify")
            } else {
                val vid = all.firstOrNull { Video.isVideoFile(it) && !partial.containsMatchIn(it.name) } ?: throw IOException("Download produced no video")
                val dest = Library.uniqueFile(Paths.videos.apply { mkdirs() }, vid.name)
                vid.copyTo(dest)
                thumb?.copyTo(File(Paths.covers.apply { mkdirs() }, dest.nameWithoutExtension + ".jpg"), overwrite = true)
                files[s.id] = dest.absolutePath
                save()
                Ui.toast("Saved to Videos\\Audify")
            }
            jobs.remove(s.id)
        } catch (e: Exception) {
            if (jobs.containsKey(s.id)) jobs[s.id] = Job(s, q, -1f, "Failed", shortError(e))
        } finally {
            work.deleteRecursively()
        }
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
            if (s.source == "web") s.page?.let { runCatching { java.net.URI(it).host.removePrefix("www.") }.getOrNull() } else null,
            m?.let { views(it.views) }?.takeIf { it.isNotEmpty() },
            m?.uploaded,
        ).joinToString(" · ")
    }
}

/** UI state for the Video section (kept when you switch pages). */
object VideoState {
    enum class Page { HOME, SEARCH, DOWNLOADS, LATER, HISTORY }
    var page by mutableStateOf(Page.HOME)
    var category by mutableStateOf("For you")
    var feed by mutableStateOf<List<Song>>(emptyList())
    var feedLoading by mutableStateOf(false)
    var feedError by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Song>>(emptyList())
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    private val feeds = HashMap<String, List<Song>>()

    val CATEGORIES = listOf(
        "For you" to "", "Music videos" to "official music video", "Trending" to "trending today", "Gaming" to "gaming highlights",
        "Comedy" to "funny videos", "Sports" to "sports highlights", "News" to "news today", "Tech" to "tech review",
        "Science" to "science explained", "Movies & trailers" to "official trailer", "Podcasts" to "podcast full episode",
        "Cooking" to "easy recipe", "Live" to "live now",
    )

    fun loadCategory(name: String, force: Boolean = false) {
        category = name
        if (!force) feeds[name]?.let { feed = it; feedError = null; return }
        feedLoading = true
        feedError = null
        bg.launch {
            try {
                val list = if (name == "For you") forYou() else VideoLib.search(CATEGORIES.first { it.first == name }.second, 40)
                feeds[name] = list
                if (category == name) feed = list
            } catch (e: Exception) {
                if (category == name) feedError = shortError(e)
            } finally {
                if (category == name) feedLoading = false
            }
        }
    }

    private fun forYou(): List<Song> {
        val seeds = VideoLib.history.value.filter { it.isYouTube }.take(3)
        val related = seeds.flatMap { s -> runCatching { VideoLib.details(s).related.take(12) }.getOrDefault(emptyList()) }
        val fresh = runCatching { VideoLib.search("trending today", 24) }.getOrDefault(emptyList())
        val watched = VideoLib.history.value.map { it.id }.toSet()
        return (related.shuffled() + fresh).filter { it.id !in watched }.distinctBy { it.id }.take(40)
    }

    fun search(q: String = query) {
        val text = q.trim()
        if (text.isEmpty()) return
        query = text
        page = Page.SEARCH
        if (isUrl(text)) return openLink(text)
        searching = true
        searchError = null
        bg.launch {
            try {
                results = VideoLib.search(text, 40)
                if (results.isEmpty()) searchError = "No videos found for \"$text\""
            } catch (e: Exception) {
                searchError = shortError(e)
            } finally {
                searching = false
            }
        }
    }

    fun openLink(link: String) {
        Ui.busy = "Opening link…"
        bg.launch {
            try {
                val s = VideoLib.probe(link)
                VideoLib.play(listOf(s), 0)
            } catch (e: Exception) {
                Ui.toast(shortError(e))
            } finally {
                Ui.busy = null
            }
        }
    }
}
