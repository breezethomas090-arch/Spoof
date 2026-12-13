package audify

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * yt-dlp on Windows: the same searches and downloads as the phone app, run as yt-dlp.exe.
 * yt-dlp.exe is downloaded on first launch into %APPDATA%\Audify\bin and kept up to date.
 */
object YtDlp {
    private val ID_IN_URL = Regex("""(?:v=|youtu\.be/|shorts/|live/|embed/)([A-Za-z0-9_-]{11})""")
    private val running = ConcurrentHashMap<String, Process>()

    val ready: Boolean get() = Paths.ytdlp.exists() && Paths.ytdlp.length() > 1_000_000

    fun videoIdFromUrl(url: String): String? = ID_IN_URL.find(url)?.groupValues?.get(1)

    private fun enc(q: String) = URLEncoder.encode(q, "UTF-8")

    /** Runs yt-dlp and returns stdout. Throws with yt-dlp's last error line on failure. */
    fun run(args: List<String>, tag: String = "yt", onLine: ((String) -> Unit)? = null, timeoutMin: Long = 10): String {
        if (!ready) throw IOException("Audify is still setting up yt-dlp. Try again in a moment.")
        val cmd = listOf(Paths.ytdlp.absolutePath, "--no-colors", "--encoding", "utf-8") + args
        val pb = ProcessBuilder(cmd).redirectErrorStream(false)
        pb.environment()["PYTHONIOENCODING"] = "utf-8"
        val p = pb.start()
        running[tag] = p
        val err = StringBuilder()
        val errThread = Thread {
            runCatching { p.errorStream.bufferedReader(Charsets.UTF_8).forEachLine { err.appendLine(it); onLine?.invoke(it) } }
        }.apply { isDaemon = true; start() }
        val out = StringBuilder()
        try {
            p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                out.appendLine(line)
                onLine?.invoke(line)
            }
            if (!p.waitFor(timeoutMin, TimeUnit.MINUTES)) {
                p.destroyForcibly()
                throw IOException("yt-dlp took too long")
            }
            errThread.join(2000)
            if (p.exitValue() != 0 && out.isBlank()) {
                throw IOException(err.lines().lastOrNull { it.contains("ERROR") } ?: err.lines().lastOrNull { it.isNotBlank() } ?: "yt-dlp failed")
            }
            return out.toString()
        } finally {
            running.remove(tag)
        }
    }

    fun cancel(tag: String) {
        running.remove(tag)?.let { p -> p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }
    }

    // ---------------------------------------------------------------- song lists

    /** Catches "Top 100 songs 2026", "1 hour mix", full albums, nonstop playlists and similar. */
    private val COMPILATION = Regex(
        """(?i)(\btop\s*\d{2,3}\b|\b\d{2,3}\s*(songs|hits|tracks)\b|full\s*album|\bplaylist\b|compilation|non-?stop|megamix|""" +
            """\b\d+\s*(hours?|hrs?)\b|greatest\s*hits|\bbest\s*of\b|\bmix\s*20\d\d|\bhits\s*20\d\d|20\d\d\s*hits|\btop\s*hits\b|\bbillboard\b)"""
    )
    private val TOP_N = Regex("""(?i)(\btop\s*\d{2,3}\b|\b\d{2,3}\s*(songs|hits)\b|\bbillboard\b|non-?stop)""")

    fun isSingleSong(s: Song): Boolean =
        (s.durationSec == 0 || s.durationSec in 45..600) && !COMPILATION.containsMatchIn(s.title)

    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")

    private fun artistOf(e: JSONObject): String {
        e.optJSONArray("artists")?.let { a ->
            val names = (0 until a.length()).mapNotNull { i -> a.optString(i).takeIf { it.isNotBlank() && it != "null" } }
            if (names.isNotEmpty()) return names.joinToString(", ")
        }
        return e.str("artist").ifEmpty { e.str("channel") }.ifEmpty { e.str("uploader") }.removeSuffix(" - Topic")
    }

    private fun flatJson(target: String, limit: Int?): JSONObject {
        val args = mutableListOf("--flat-playlist", "-J", "--no-warnings")
        if (limit != null) args += listOf("--playlist-end", limit.toString())
        args += target
        return JSONObject(run(args, "list-${System.nanoTime()}"))
    }

    fun flatList(target: String, limit: Int? = null): List<Song> {
        val entries = flatJson(target, limit).optJSONArray("entries") ?: return emptyList()
        val out = ArrayList<Song>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val id = e.str("id")
            val title = e.str("title")
            if (id.length != 11 || title.isEmpty()) continue
            val dur = if (e.isNull("duration")) 0 else e.optDouble("duration", 0.0).toInt()
            out += Song(id, title, artistOf(e), dur)
        }
        return out.distinctBy { it.id }
    }

    private fun musicSongs(query: String, limit: Int): List<Song> =
        flatList("https://music.youtube.com/search?q=${enc(query)}#songs", limit).filter(::isSingleSong)

    fun search(query: String, limit: Int = 20): List<Song> {
        val music = runCatching { musicSongs(query, limit) }.getOrDefault(emptyList())
        if (music.size >= 5) return music
        val yt = flatList("ytsearch${limit + 10}:$query").filter(::isSingleSong)
        return (music + yt).distinctBy { it.id }.take(limit)
    }

    fun related(id: String, limit: Int = 25): List<Song> =
        flatList("https://www.youtube.com/watch?v=$id&list=RD$id", limit).filter { it.id != id && isSingleSong(it) }

    fun featuredPlaylists(query: String, limit: Int = 10): List<RemotePlaylist> =
        playlistResults("https://music.youtube.com/search?q=${enc(query)}#featured+playlists", limit)

    private fun songsFromFeatured(query: String, limit: Int): List<Song> {
        for (p in runCatching { featuredPlaylists(query, 3) }.getOrDefault(emptyList())) {
            val songs = runCatching { playlistSongs(p.id, limit + 10) }.getOrDefault(emptyList()).filter(::isSingleSong)
            if (songs.size >= 8) return songs.take(limit)
        }
        return emptyList()
    }

    fun viral(limit: Int = 30): List<Song> {
        for (q in listOf("viral hits", "trending now", "tiktok hits")) {
            val songs = songsFromFeatured(q, limit)
            if (songs.isNotEmpty()) return songs
        }
        return flatList("ytsearch40:new viral song official audio", 40).filter(::isSingleSong).take(limit)
    }

    fun genre(name: String, limit: Int = 30): List<Song> {
        songsFromFeatured("$name hits", limit).takeIf { it.isNotEmpty() }?.let { return it }
        songsFromFeatured(name, limit).takeIf { it.isNotEmpty() }?.let { return it }
        return flatList("ytsearch40:$name song official audio", 40).filter(::isSingleSong).take(limit)
    }

    fun publicPlaylists(query: String, limit: Int = 12): List<RemotePlaylist> {
        val featured = runCatching { featuredPlaylists(query, limit) }.getOrDefault(emptyList())
        if (featured.size >= 6) return featured
        val community = runCatching {
            playlistResults("https://music.youtube.com/search?q=${enc(query)}#community+playlists", limit)
        }.getOrDefault(emptyList())
        return (featured + community).distinctBy { it.id }.take(limit)
    }

    private fun playlistResults(url: String, limit: Int): List<RemotePlaylist> {
        val entries = flatJson(url, limit).optJSONArray("entries") ?: return emptyList()
        val out = ArrayList<RemotePlaylist>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            var id = e.str("id").removePrefix("VL")
            if (id.isEmpty()) id = e.str("url").substringAfter("list=", "").substringBefore('&')
            val title = e.str("title")
            if (id.length < 13 || title.isEmpty()) continue
            if (id.startsWith("RD") && !id.startsWith("RDCLAK")) continue
            if (TOP_N.containsMatchIn(title)) continue
            val thumbs = e.optJSONArray("thumbnails")
            var thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
            if (thumb != null && thumb.startsWith("//")) thumb = "https:$thumb"
            val count = if (e.isNull("playlist_count")) 0 else e.optInt("playlist_count")
            val link = e.str("url").takeIf { it.startsWith("http") && it.contains("/browse/") }
            out += RemotePlaylist(id, title, artistOf(e).ifEmpty { "YouTube Music" }, thumb?.takeIf { it.startsWith("http") }, count, link)
        }
        return out.distinctBy { it.id }
    }

    fun playlistSongs(playlistId: String, limit: Int = 100): List<Song> =
        flatList("https://music.youtube.com/playlist?list=$playlistId", limit)

    fun remoteSongs(r: RemotePlaylist, limit: Int = 100): List<Song> =
        if (r.url != null) flatList(r.url, limit) else playlistSongs(r.id, limit)

    // ---------------------------------------------------------------- artists

    fun artistSongs(name: String): List<Song> {
        val all = musicSongs(name, 40)
        return all.filter { it.artist.contains(name, ignoreCase = true) }.ifEmpty { all }.take(25)
    }

    fun artistAlbums(name: String): List<RemotePlaylist> =
        playlistResults("https://music.youtube.com/search?q=${enc(name)}#albums", 15)
            .filter { it.channel.contains(name, ignoreCase = true) || it.channel == "YouTube Music" }

    fun artistPlaylists(name: String): List<RemotePlaylist> = publicPlaylists(name, 12)

    fun artistThumb(name: String): String? {
        val entries = flatJson("https://music.youtube.com/search?q=${enc(name)}#artists", 3).optJSONArray("entries") ?: return null
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val thumbs = e.optJSONArray("thumbnails") ?: continue
            val url = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url") ?: continue
            if (url.startsWith("//")) return "https:$url"
            if (url.startsWith("http")) return url
        }
        return null
    }

    fun matchSong(title: String, artist: String): Song? {
        val q = "$title $artist".trim()
        runCatching { musicSongs(q, 5).firstOrNull() }.getOrNull()?.let { return it }
        return runCatching { flatList("ytsearch5:$q audio", 5).firstOrNull(::isSingleSong) }.getOrNull()
    }

    fun resolveSongs(ids: List<String>): List<Song> = ids.mapNotNull { id ->
        runCatching {
            val line = run(
                listOf("--skip-download", "--no-playlist", "--no-warnings", "--print", "%(id)s\t%(title)s\t%(uploader)s\t%(duration)s",
                    "https://www.youtube.com/watch?v=$id"),
                "lookup-$id",
            ).lines().firstOrNull { it.contains('\t') } ?: return@runCatching null
            val p = line.split('\t')
            Song(p[0], p[1], p.getOrNull(2)?.takeIf { it != "NA" } ?: "", p.getOrNull(3)?.toDoubleOrNull()?.toInt() ?: 0)
        }.getOrNull()
    }

    // ---------------------------------------------------------------- streams

    /** Direct audio URL + the user agent it must be fetched with. */
    fun audioSource(id: String, low: Boolean): AudioSource {
        val format = if (low) "worstaudio[abr>=40]/worstaudio/bestaudio" else when (Prefs.streamQuality) {
            StreamQuality.LOW -> "worstaudio[abr>=40]/worstaudio/bestaudio"
            StreamQuality.NORMAL -> "bestaudio[abr<=100]/bestaudio[ext=m4a]/bestaudio"
            StreamQuality.HIGH -> "bestaudio[ext=m4a]/bestaudio"
        }
        val out = run(listOf("-f", format, "--no-playlist", "--no-warnings", "--print", "%(url)s\t%(http_headers.User-Agent)s\t%(ext)s",
            "https://www.youtube.com/watch?v=$id"), "src-$id")
        val line = out.lines().lastOrNull { it.startsWith("http") } ?: throw IOException("No audio found")
        val p = line.split('\t')
        return AudioSource(p[0], p.getOrNull(1)?.takeIf { it.isNotBlank() && it != "NA" }, if (p.getOrNull(2) == "m4a") "m4a" else "webm", 0, "yt-dlp")
    }

    fun videoSource(id: String, maxHeight: Int): AudioSource {
        val h = maxHeight
        val format = "bv*[height<=$h][vcodec^=avc1]/bv*[height<=$h]/b[height<=$h]/bv*/b"
        val out = run(listOf("-f", format, "--no-playlist", "--no-warnings", "--print", "%(url)s\t%(http_headers.User-Agent)s",
            "https://www.youtube.com/watch?v=$id"), "vsrc-$id")
        val line = out.lines().lastOrNull { it.startsWith("http") } ?: throw IOException("No video found")
        val p = line.split('\t')
        return AudioSource(p[0], p.getOrNull(1)?.takeIf { it.isNotBlank() && it != "NA" }, "mp4", 0, "yt-dlp")
    }

    /** Picture stream for a link from any site (may include sound too, which the video player ignores). */
    fun videoSourceFor(page: String, maxHeight: Int): AudioSource {
        val h = maxHeight
        val out = run(listOf("-f", "bv*[height<=$h]/b[height<=$h]/bv*/b", "--no-playlist", "--no-warnings", "--print",
            "%(url)s\t%(http_headers.User-Agent)s", page), "vsrc-web")
        val line = out.lines().lastOrNull { it.startsWith("http") } ?: throw IOException("No video found")
        val p = line.split('\t')
        return AudioSource(p[0], p.getOrNull(1)?.takeIf { it.isNotBlank() && it != "NA" }, "mp4", 0, "yt-dlp")
    }

    fun directUrl(page: String): String =
        run(listOf("-f", "bestaudio/best", "--no-playlist", "--no-warnings", "--print", "%(url)s", page), "direct")
            .lines().lastOrNull { it.startsWith("http") } ?: throw IOException("No audio found")

    // ---------------------------------------------------------------- downloads

    private val PROGRESS = Regex("""\[download]\s+(\d+(?:\.\d+)?)%""")

    /** yt-dlp download with ffmpeg conversion, into [outDir]. Returns the audio file. */
    fun download(url: String, quality: Quality, keepVideo: Boolean, outDir: File, tag: String, onProgress: (Float, String) -> Unit): File {
        val work = File(Paths.cache, "dl_${System.nanoTime()}").apply { mkdirs() }
        try {
            val args = mutableListOf("--no-playlist", "--windows-filenames", "--no-mtime", "--newline", "--concurrent-fragments", "4")
            if (Paths.ffmpeg != "ffmpeg") args += listOf("--ffmpeg-location", Paths.ffmpeg)
            if (keepVideo) args += listOf("-f", "bv*+ba/b", "--merge-output-format", "mp4", "-k") else args += listOf("-f", "bestaudio/best")
            args += "-x"
            when (quality) {
                Quality.BEST -> Unit
                Quality.FLAC -> args += listOf("--audio-format", "flac")
                Quality.MP3_320 -> args += listOf("--audio-format", "mp3", "--audio-quality", "320K")
                Quality.MP3_192 -> args += listOf("--audio-format", "mp3", "--audio-quality", "192K")
                Quality.SAVER -> args += listOf("--audio-format", "opus", "--audio-quality", "64K")
            }
            args += listOf("--embed-metadata", "--write-thumbnail", "--convert-thumbnails", "jpg")
            args += listOf("-o", File(work, "%(title).120B [%(id)s].%(ext)s").absolutePath, url)
            run(args, tag, onLine = { line ->
                PROGRESS.find(line)?.let { onProgress(it.groupValues[1].toFloat(), "Downloading") }
                if (line.contains("[ExtractAudio]")) onProgress(-1f, "Converting…")
            }, timeoutMin = 30)
            val files = work.walkTopDown().filter { it.isFile }.toList()
            val audio = files.firstOrNull { it.extension.lowercase() in Library.AUDIO_EXTS && !Regex("""\.f\d+\.""").containsMatchIn(it.name) }
                ?: throw IOException("Download produced no audio")
            val dest = Library.uniqueFile(outDir, audio.name)
            audio.copyTo(dest)
            files.firstOrNull { it.extension.equals("jpg", true) }?.copyTo(File(Paths.covers, dest.nameWithoutExtension + ".jpg"), overwrite = true)
            if (keepVideo) {
                Paths.videos.mkdirs()
                files.filter { it.extension.lowercase() in setOf("mp4", "webm", "mkv") && !Regex("""\.f\d+\.""").containsMatchIn(it.name) }
                    .forEach { it.copyTo(Library.uniqueFile(Paths.videos, it.name)) }
            }
            return dest
        } finally {
            work.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- updates

    private const val LATEST_PAGE = "https://github.com/yt-dlp/yt-dlp/releases/latest"

    private fun binUrl() = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/" + if (Paths.isWindows) "yt-dlp.exe" else "yt-dlp"

    private fun latestTag(): String? {
        val c = URL(LATEST_PAGE).openConnection() as HttpURLConnection
        return try {
            c.instanceFollowRedirects = false
            c.requestMethod = "HEAD"
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "Audify")
            c.getHeaderField("Location")?.substringAfterLast("/tag/", "")?.takeIf { it.isNotBlank() }
        } finally {
            c.disconnect()
        }
    }

    /** Downloads the newest yt-dlp.exe from its GitHub release (no API, so no rate limit), with rollback. */
    @Synchronized
    fun update(onStatus: (String) -> Unit = {}): String {
        onStatus("Checking for updates…")
        val tag = runCatching { latestTag() }.getOrNull()
        if (ready && tag != null && tag == Prefs.ytdlpTag) {
            Prefs.lastUpdateCheck = System.currentTimeMillis()
            return "Already up to date ($tag)"
        }
        onStatus("Downloading the latest yt-dlp…")
        val tmp = File(Paths.bin, "yt-dlp.new")
        val target = Paths.ytdlp
        val backup = File(Paths.bin, "yt-dlp.bak")
        try {
            Http.download(binUrl(), tmp) { p -> onStatus("Downloading the latest yt-dlp… ${p.toInt()}%") }
            if (tmp.length() < 1_000_000) throw IOException("Downloaded file looks wrong")
            onStatus("Installing…")
            if (target.exists()) target.copyTo(backup, overwrite = true)
            tmp.copyTo(target, overwrite = true)
            if (!Paths.isWindows) target.setExecutable(true)
            val version = try {
                run(listOf("--version"), "version").trim().lines().last().trim()
            } catch (e: Exception) {
                if (backup.exists()) backup.copyTo(target, overwrite = true)
                throw IOException("New version didn't start, kept the old one", e)
            }
            backup.delete()
            Prefs.ytdlpTag = tag ?: version
            Prefs.lastUpdateCheck = System.currentTimeMillis()
            return "Updated to $version"
        } finally {
            tmp.delete()
        }
    }
}

/** Small HTTP helpers. */
object Http {
    const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", BROWSER_UA)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (c.responseCode != 200) throw IOException("Server returned ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Download following redirects (GitHub -> release asset host). */
    fun download(url: String, dest: File, onProgress: (Float) -> Unit = {}) {
        var current = url
        repeat(6) {
            val c = URL(current).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 20_000
                c.readTimeout = 60_000
                c.setRequestProperty("User-Agent", "Audify")
                val code = c.responseCode
                if (code in 300..399) {
                    current = c.getHeaderField("Location") ?: throw IOException("Bad redirect")
                    return@repeat
                }
                if (code != 200) throw IOException("Download failed (HTTP $code)")
                val total = c.contentLengthLong
                var done = 0L
                c.inputStream.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done * 100f / total)
                        }
                    }
                }
                return
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }
}
