package audify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// ============================================================== folders

object Paths {
    /** App data: %APPDATA%\Audify */
    val data: File = File(System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/.config"), "Audify").apply { mkdirs() }

    /** Downloads go to your normal Music folder so other apps can see them: Music\Audify */
    val music: File = File(System.getProperty("user.home"), "Music/Audify").apply { mkdirs() }
    val videos: File = File(System.getProperty("user.home"), "Videos/Audify")
    val covers: File = File(data, "covers").apply { mkdirs() }
    val images: File = File(data, "images").apply { mkdirs() }
    val bin: File = File(data, "bin").apply { mkdirs() }
    val cache: File = File(data, "cache").apply { mkdirs() }

    /** ffmpeg ships inside the app; falls back to one on PATH. */
    val ffmpeg: String by lazy {
        val dir = System.getProperty("compose.application.resources.dir")
        val bundled = dir?.let { File(it, "ffmpeg.exe") }
        if (bundled != null && bundled.exists()) bundled.absolutePath else "ffmpeg"
    }

    /** yt-dlp is downloaded on first launch (and kept up to date) into %APPDATA%\Audify\bin. */
    val ytdlp: File get() = File(bin, if (isWindows) "yt-dlp.exe" else "yt-dlp")

    val isWindows = System.getProperty("os.name").lowercase().contains("win")
}

// ============================================================== settings

enum class Quality(val label: String, val detail: String) {
    BEST("Best · original", "No re-encoding: Opus/M4A exactly as YouTube serves it (~130–160 kbps)."),
    FLAC("Lossless · FLAC", "A bit-perfect copy of the source audio in FLAC. Larger files, same sound."),
    MP3_320("MP3 · 320 kbps", "Plays on any device or car stereo. Large files."),
    MP3_192("MP3 · 192 kbps", "Plays anywhere. Good balance of size and quality."),
    SAVER("Data saver", "Opus ~64 kbps. Smallest files."),
}

enum class StreamQuality(val label: String, val detail: String) {
    LOW("Data saver", "~50 kbps. Starts fastest, uses least data."),
    NORMAL("Normal", "~70 kbps Opus. Quick to start, sounds great."),
    HIGH("High", "~130 kbps. Best sound, slightly slower to start."),
}

object Prefs {
    private val file = File(Paths.data, "settings.properties")
    private val p = Properties().apply { runCatching { file.inputStream().use { load(it) } } }

    private fun save() {
        runCatching { file.outputStream().use { p.store(it, "Audify settings") } }
    }

    private fun bool(k: String, d: Boolean) = p.getProperty(k)?.toBooleanStrictOrNull() ?: d
    private fun setBool(k: String, v: Boolean) { p.setProperty(k, v.toString()); save() }

    var quality: Quality
        get() = runCatching { Quality.valueOf(p.getProperty("quality") ?: "") }.getOrDefault(Quality.BEST)
        set(v) { p.setProperty("quality", v.name); save() }
    var streamQuality: StreamQuality
        get() = runCatching { StreamQuality.valueOf(p.getProperty("streamQuality") ?: "") }.getOrDefault(StreamQuality.NORMAL)
        set(v) { p.setProperty("streamQuality", v.name); save() }
    var keepVideo: Boolean
        get() = bool("keepVideo", false)
        set(v) = setBool("keepVideo", v)
    var videoMode: Boolean
        get() = bool("videoMode", false)
        set(v) = setBool("videoMode", v)
    var videoHeight: Int
        get() = p.getProperty("videoHeight")?.toIntOrNull() ?: 720
        set(v) { p.setProperty("videoHeight", v.toString()); save() }
    var setupDone: Boolean
        get() = bool("setupDone", false)
        set(v) = setBool("setupDone", v)
    var djVoice: Boolean
        get() = bool("djVoice", true)
        set(v) = setBool("djVoice", v)
    var claudeKey: String
        get() = p.getProperty("claudeKey") ?: ""
        set(v) { p.setProperty("claudeKey", v.trim()); save() }
    var volume: Float
        get() = p.getProperty("volume")?.toFloatOrNull() ?: 0.8f
        set(v) { p.setProperty("volume", v.toString()); save() }
    var lastUpdateCheck: Long
        get() = p.getProperty("ytdlpChecked")?.toLongOrNull() ?: 0L
        set(v) { p.setProperty("ytdlpChecked", v.toString()); save() }
    var ytdlpTag: String?
        get() = p.getProperty("ytdlpTag")
        set(v) { if (v == null) p.remove("ytdlpTag") else p.setProperty("ytdlpTag", v); save() }
}

/** Your local profile: name and picture. */
object Profile {
    private val file = File(Paths.data, "profile.json")
    var name by mutableStateOf("Listener")
        private set
    var avatar by mutableStateOf<String?>(null)
        private set

    fun init() {
        runCatching {
            val o = JSONObject(file.readText())
            name = o.optString("name").ifBlank { "Listener" }
            avatar = o.optString("avatar").ifBlank { null }?.takeIf { File(it).exists() }
        }
    }

    private fun save() {
        runCatching { file.writeText(JSONObject().put("name", name).put("avatar", avatar ?: "").toString()) }
    }

    fun changeName(n: String) {
        name = n.trim().take(30).ifEmpty { name }
        save()
    }

    fun changeAvatar(path: String?) {
        avatar?.takeIf { it != path }?.let { runCatching { File(it).delete() } }
        avatar = path
        save()
    }
}

// ============================================================== songs

/**
 * A song from any platform (same model as the phone app).
 *  - YouTube: [id] is the 11-character video id.
 *  - SoundCloud / Bandcamp / Audius: "sc:…", "bc:…", "au:…" with [page] and [art].
 *  - Local files: "file:…" with [page] = the file path.
 */
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val durationSec: Int = 0,
    val source: String = "yt",
    val page: String? = null,
    val art: String? = null,
) {
    val isYouTube get() = source == "yt"
    val url get() = if (isYouTube) "https://www.youtube.com/watch?v=$id" else page ?: ""
    val thumb get() = art ?: if (isYouTube) "https://i.ytimg.com/vi/$id/mqdefault.jpg" else ""
    val thumbLarge get() = art ?: if (isYouTube) "https://i.ytimg.com/vi/$id/hq720.jpg" else ""
    val sourceLabel get() = Sources.label(source)

    fun toJson(): JSONObject = JSONObject().put("i", id).put("t", title).put("a", artist).put("d", durationSec).apply {
        if (!isYouTube) {
            put("s", source)
            put("p", page ?: "")
            put("r", art ?: "")
        }
    }

    companion object {
        fun fromJson(o: JSONObject) = Song(
            o.optString("i"), o.optString("t"), o.optString("a"), o.optInt("d"),
            o.optString("s").ifEmpty { "yt" }, o.optString("p").ifEmpty { null }, o.optString("r").ifEmpty { null },
        )
    }
}

object Sources {
    fun label(source: String) = when (source) {
        "sc" -> "SoundCloud"
        "bc" -> "Bandcamp"
        "au" -> "Audius"
        "file" -> "On this PC"
        "web" -> "Web video"
        else -> "YouTube"
    }
}

data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song>,
    val cover: String? = null,
    val owner: String? = null,
)

data class RemotePlaylist(
    val id: String,
    val title: String,
    val channel: String,
    val thumb: String?,
    val count: Int,
    val url: String? = null,
)

// ============================================================== store

/** Liked songs, playlists and history in %APPDATA%\Audify\audify.json (same format as the phone). */
object Store {
    private val file = File(Paths.data, "audify.json")
    private val io = Executors.newSingleThreadExecutor()

    private val _liked = MutableStateFlow<List<Song>>(emptyList())
    val liked: StateFlow<List<Song>> = _liked.asStateFlow()
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
    private val _history = MutableStateFlow<List<Song>>(emptyList())
    val history: StateFlow<List<Song>> = _history.asStateFlow()

    fun init() {
        runCatching {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            _liked.value = o.optJSONArray("liked").toSongs()
            _history.value = o.optJSONArray("history").toSongs()
            val pl = o.optJSONArray("playlists") ?: JSONArray()
            _playlists.value = (0 until pl.length()).mapNotNull { i ->
                pl.optJSONObject(i)?.let {
                    Playlist(
                        it.optString("id"), it.optString("name"), it.optJSONArray("songs").toSongs(),
                        it.optString("cover").ifEmpty { null }, it.optString("owner").ifEmpty { null },
                    )
                }
            }
        }
    }

    private fun save() {
        val o = JSONObject()
            .put("liked", JSONArray(_liked.value.map { it.toJson() }))
            .put("history", JSONArray(_history.value.map { it.toJson() }))
            .put("playlists", JSONArray(_playlists.value.map {
                JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songs.map { s -> s.toJson() }))
                    .put("cover", it.cover ?: "").put("owner", it.owner ?: "")
            }))
        val text = o.toString()
        io.execute {
            runCatching {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            }
        }
    }

    fun isLiked(id: String) = _liked.value.any { it.id == id }

    fun toggleLike(s: Song) {
        _liked.update { l -> if (l.any { it.id == s.id }) l.filterNot { it.id == s.id } else listOf(s) + l }
        save()
    }

    fun createPlaylist(name: String, songs: List<Song> = emptyList(), owner: String? = null): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "My playlist" }, songs.distinctBy { it.id }, owner = owner)
        _playlists.update { it + p }
        save()
        return p
    }

    fun addToPlaylist(playlistId: String, songs: List<Song>) {
        _playlists.update { list ->
            list.map { p -> if (p.id != playlistId) p else p.copy(songs = p.songs + songs.filter { s -> p.songs.none { it.id == s.id } }) }
        }
        save()
    }

    fun removeFromPlaylist(playlistId: String, songId: String) {
        _playlists.update { list -> list.map { if (it.id == playlistId) it.copy(songs = it.songs.filterNot { s -> s.id == songId }) else it } }
        save()
    }

    fun renamePlaylist(playlistId: String, name: String) {
        _playlists.update { list -> list.map { if (it.id == playlistId) it.copy(name = name.trim().ifEmpty { it.name }) else it } }
        save()
    }

    fun setPlaylistCover(playlistId: String, path: String?) {
        _playlists.update { list ->
            list.map {
                if (it.id != playlistId) it
                else {
                    if (it.cover != null && it.cover != path) runCatching { File(it.cover).delete() }
                    it.copy(cover = path)
                }
            }
        }
        save()
    }

    fun deletePlaylist(playlistId: String) {
        _playlists.value.firstOrNull { it.id == playlistId }?.cover?.let { runCatching { File(it).delete() } }
        _playlists.update { list -> list.filterNot { it.id == playlistId } }
        save()
    }

    fun addHistory(s: Song) {
        if (_history.value.firstOrNull()?.id == s.id) return
        _history.update { (listOf(s) + it.filterNot { x -> x.id == s.id }).take(60) }
        save()
    }

    fun updateSongs(resolved: Map<String, Song>) {
        if (resolved.isEmpty()) return
        fun fix(s: Song) = resolved[s.id] ?: s
        _playlists.update { list -> list.map { p -> p.copy(songs = p.songs.map(::fix)) } }
        _liked.update { l -> l.map(::fix) }
        save()
    }

    private fun JSONArray?.toSongs(): List<Song> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i -> optJSONObject(i)?.let(Song::fromJson) }.filter { it.id.isNotEmpty() }
    }
}

/** Non-YouTube songs seen in this session, so the player can look up their pages. */
object ExtSongs {
    private val map = ConcurrentHashMap<String, Song>()
    fun remember(s: Song) { map[s.id] = s }
    fun get(id: String): Song? = map[id]
}

// ============================================================== Audify codes (same as the phone)

object AudifyCodes {
    private val ID = Regex("[A-Za-z0-9_-]{11}")
    private val SONG_CODE = Regex("""^[Aa][Uu]-?([A-Za-z0-9_-]{11})$""")

    sealed interface Parsed {
        data class Songs(val ids: List<String>) : Parsed
        data class SharedPlaylist(val name: String, val ids: List<String>, val by: String?) : Parsed
        data class Page(val url: String) : Parsed
    }

    fun songCode(id: String) = "AU-$id"
    fun songUri(id: String) = "audify://s/$id"
    fun playlistUri(p: Playlist, by: String) =
        "audify://p/" + enc(p.name.take(40)) + "/" + p.songs.filter { it.isYouTube }.take(80).joinToString(",") { it.id } +
            "?by=" + enc(by.take(30))

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun dec(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    fun parse(text: String): Parsed? {
        val t = text.trim()
        SONG_CODE.find(t)?.let { return Parsed.Songs(listOf(it.groupValues[1])) }
        if (t.startsWith("audify://p/")) {
            val rest = t.removePrefix("audify://p/")
            val name = dec(rest.substringBefore('/'))
            val tail = rest.substringAfter('/', "")
            val ids = tail.substringBefore('?').split(',').filter { ID.matches(it) }
            val by = dec(tail.substringAfter("?by=", "")).ifBlank { null }
            return if (ids.isEmpty()) null else Parsed.SharedPlaylist(name.ifBlank { "Shared playlist" }, ids, by)
        }
        if (t.startsWith("audify://s/")) {
            val ids = t.removePrefix("audify://s/").split(',').filter { ID.matches(it) }
            return if (ids.isEmpty()) null else Parsed.Songs(ids)
        }
        if (OtherSources.isSupportedPage(t)) return Parsed.Page(t)
        YtDlp.videoIdFromUrl(t)?.let { return Parsed.Songs(listOf(it)) }
        if (ID.matches(t)) return Parsed.Songs(listOf(t))
        return null
    }
}

/** "Artist A, Artist B feat. C" -> "Artist A". */
fun primaryArtist(name: String): String =
    name.split(",", " & ", " feat.", " feat ", " ft.", " ft ", " x ", " X ", " with ").first()
        .removeSuffix(" - Topic").trim()

fun shortError(e: Throwable): String {
    val line = e.message?.lines()?.lastOrNull { it.isNotBlank() } ?: e.javaClass.simpleName
    return line.removePrefix("ERROR: ").replace(Regex("""^\[[^]]+] [\w-]+: """), "").take(200)
}
