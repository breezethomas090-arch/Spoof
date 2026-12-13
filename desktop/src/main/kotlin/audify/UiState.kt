package audify

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import kotlin.concurrent.thread

sealed interface Detail {
    data object Liked : Detail
    data object Downloaded : Detail
    data class PlaylistView(val id: String) : Detail
    data class Remote(val playlist: RemotePlaylist) : Detail
    data object Account : Detail
    data class Artist(val name: String) : Detail
    data object Videos : Detail
}

data class SongMenuTarget(val song: Song, val playlistId: String? = null)
data class ShareTarget(val title: String, val subtitle: String, val qrContent: String, val code: String?, val shareText: String)
data class ImportProgress(val name: String, val done: Int, val total: Int)

/** App-wide UI state, so any screen can open pages, menus and dialogs. */
object Ui {
    var setupDone by mutableStateOf(false)
    var tab by mutableIntStateOf(0)                 // 0 Home, 1 Search, 2 Library
    val stack = mutableStateListOf<Detail>()

    /** Setting a page opens it on top; null closes them all. */
    var detail: Detail?
        get() = stack.lastOrNull()
        set(v) {
            if (v == null) stack.clear() else if (stack.lastOrNull() != v) stack.add(v)
        }

    fun back() {
        if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
    }

    var showPlayer by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var section by mutableStateOf(Section.MUSIC)
    var showSettings by mutableStateOf(false)
    var showEq by mutableStateOf(false)
    var showCodeDialog by mutableStateOf(false)
    var showSpotifyDialog by mutableStateOf(false)
    var showYtDialog by mutableStateOf(false)
    var menu by mutableStateOf<SongMenuTarget?>(null)
    var addToPlaylist by mutableStateOf<List<Song>?>(null)
    var newPlaylistFor by mutableStateOf<List<Song>?>(null)
    var share by mutableStateOf<ShareTarget?>(null)
    var busy by mutableStateOf<String?>(null)
    var importing by mutableStateOf<ImportProgress?>(null)

    /** Bottom-of-window message (like an Android toast). */
    var message by mutableStateOf<String?>(null)
    private var messageId = 0

    fun toast(msg: String) {
        val id = ++messageId
        message = msg
        thread(isDaemon = true) {
            Thread.sleep(3200)
            if (messageId == id) message = null
        }
    }

    fun copy(text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
        toast("Copied")
    }

    fun openArtist(name: String) {
        val primary = primaryArtist(name)
        if (primary.isBlank()) return
        showPlayer = false
        detail = Detail.Artist(primary)
    }

    fun shareSong(s: Song) {
        share = if (!s.isYouTube) ShareTarget(
            s.title, "${s.artist} · ${s.sourceLabel}", s.url, null,
            "🎵 ${Profile.name} shared ${s.title} — ${s.artist} (${s.sourceLabel})\n${s.url}",
        ) else ShareTarget(
            s.title, s.artist, AudifyCodes.songUri(s.id), AudifyCodes.songCode(s.id),
            "🎵 ${Profile.name} shared ${s.title}${if (s.artist.isNotBlank()) " — ${s.artist}" else ""}\n" +
                "Open it in Audify with code ${AudifyCodes.songCode(s.id)}\n${s.url}",
        )
    }

    fun sharePlaylist(p: Playlist) {
        val uri = AudifyCodes.playlistUri(p, Profile.name)
        share = ShareTarget(
            p.name, "${p.songs.size} songs", uri, null,
            "🎧 \"${p.name}\" by ${Profile.name} on Audify (${p.songs.size} songs)\nPaste this into Audify → Enter code:\n$uri",
        )
    }

    /** Opens an Audify code, QR content, Spotify / YouTube Music playlist, or a song link. */
    fun openCode(text: String): Boolean {
        val t = text.trim()
        if (SpotifyImport.isSpotifyLink(t)) { SpotifyImport.start(t); return true }
        if (YtMusicImport.isPlaylistLink(t)) { YtMusicImport.start(t); return true }
        val parsed = AudifyCodes.parse(t)
        if (parsed == null) {
            toast("That isn't an Audify code or a supported link")
            return false
        }
        when (parsed) {
            is AudifyCodes.Parsed.Songs -> {
                busy = "Opening…"
                thread {
                    val songs = runCatching { YtDlp.resolveSongs(parsed.ids) }.getOrDefault(emptyList())
                    busy = null
                    if (songs.isEmpty()) toast("Couldn't find that song") else { Player.playSongs(songs, 0); showPlayer = true }
                }
            }
            is AudifyCodes.Parsed.Page -> {
                busy = "Opening…"
                thread {
                    val song = runCatching { OtherSources.songFromPage(parsed.url) }.getOrNull()
                    busy = null
                    if (song == null) toast("Couldn't open that link") else { Player.playSongs(listOf(song), 0); showPlayer = true }
                }
            }
            is AudifyCodes.Parsed.SharedPlaylist -> {
                val p = Store.createPlaylist(parsed.name, parsed.ids.map { Song(it, "Loading…", "") }, owner = parsed.by ?: "a friend")
                detail = Detail.PlaylistView(p.id)
                toast("Added \"${p.name}\" to your library")
                thread {
                    val songs = runCatching { YtDlp.resolveSongs(parsed.ids) }.getOrDefault(emptyList())
                    Store.updateSongs(songs.associateBy { it.id })
                }
            }
        }
        return true
    }
}
