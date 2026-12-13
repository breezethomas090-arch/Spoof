@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package audify

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

/** Background work for screens (keeps results when you switch pages). */
val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

val GENRES = listOf(
    "Pop" to listOf(Color(0xFFE11D48), Color(0xFFF97316)), "Hip-hop" to listOf(Color(0xFF7C3AED), Color(0xFF2563EB)),
    "R&B" to listOf(Color(0xFFDB2777), Color(0xFF7C3AED)), "Chill" to listOf(Color(0xFF0D9488), Color(0xFF0EA5E9)),
    "Lo-fi" to listOf(Color(0xFF6D28D9), Color(0xFF1E3A8A)), "Rock" to listOf(Color(0xFF991B1B), Color(0xFF1F2937)),
    "Workout" to listOf(Color(0xFFEA580C), Color(0xFFDC2626)), "Party" to listOf(Color(0xFFC026D3), Color(0xFFF43F5E)),
    "Throwbacks" to listOf(Color(0xFFB45309), Color(0xFF7C2D12)), "Focus" to listOf(Color(0xFF334155), Color(0xFF0F766E)),
    "Jazz" to listOf(Color(0xFF92400E), Color(0xFF1E293B)), "Classical" to listOf(Color(0xFFF59E0B), Color(0xFFF97316)),
)

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

// ============================================================== home

object HomeState {
    var recs by mutableStateOf<List<Song>>(emptyList()); private set
    var seed by mutableStateOf<Song?>(null); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var publicLists by mutableStateOf<List<RemotePlaylist>>(emptyList()); private set
    var viral by mutableStateOf<List<Song>>(emptyList()); private set
    var viralLoading by mutableStateOf(false); private set
    private var loadedFor: String? = null
    private var publicLoaded = false
    private var viralLoaded = false

    fun load(force: Boolean = false) {
        if (!YtDlp.ready) return
        val s = Store.history.value.firstOrNull { it.isYouTube } ?: Store.liked.value.firstOrNull { it.isYouTube }
        if (force || loadedFor != (s?.id ?: "none") || recs.isEmpty()) {
            seed = s
            loadedFor = s?.id ?: "none"
            loading = true
            error = null
            bg.launch {
                runCatching { if (s != null) YtDlp.related(s.id) else YtDlp.genre("Pop", 20) }
                    .onSuccess { recs = it }.onFailure { error = shortError(it) }
                loading = false
            }
        }
        if (!viralLoaded || force) {
            viralLoaded = true
            viralLoading = true
            bg.launch { runCatching { YtDlp.viral() }.onSuccess { viral = it }; viralLoading = false }
        }
        if (!publicLoaded || force) {
            publicLoaded = true
            val q = s?.artist?.takeIf { it.isNotBlank() }?.let(::primaryArtist) ?: "viral hits"
            bg.launch { runCatching { YtDlp.publicPlaylists(q) }.onSuccess { publicLists = it } }
        }
    }
}

private class QuickTileSpec(val title: String, val onClick: () -> Unit, val song: Song? = null, val cover: @Composable () -> Unit)

@Composable
private fun QuickTile(t: QuickTileSpec, modifier: Modifier) {
    val content: @Composable () -> Unit = {
        Row(
            modifier.height(64.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f))
                .combinedClickable(onClick = t.onClick, onLongClick = t.song?.let { s -> { Ui.addToPlaylist = listOf(s) } }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            t.cover()
            Spacer(Modifier.width(12.dp))
            Text(t.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
        }
    }
    val song = t.song
    if (song != null) androidx.compose.foundation.ContextMenuArea(items = { songMenuItems(song) }) { content() } else content()
}

@Composable
fun HomePage() {
    val history by Store.history.collectAsState()
    val playlists by Store.playlists.collectAsState()
    var filter by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { HomeState.load() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF2A1D52), Panel))).padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(greeting() + if (Profile.name != "Listener") ", ${Profile.name}" else "", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { Ui.showCodeDialog = true }) { Icon(Icons.Rounded.QrCode, "Enter Audify code") }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("All", filter == 0) { filter = 0 }
                    Pill("Music", filter == 1) { filter = 1 }
                    Pill("Playlists", filter == 2) { filter = 2 }
                }
                if (filter != 2) { Spacer(Modifier.height(16.dp)); DjCard() }
                if (filter != 1) {
                    Spacer(Modifier.height(16.dp))
                    val tiles = ArrayList<QuickTileSpec>()
                    tiles += QuickTileSpec("Liked Songs", { Ui.detail = Detail.Liked }) { IconTile(Icons.Rounded.Favorite, 64.dp, BrandBrush, RoundedCornerShape(0.dp)) }
                    playlists.take(5).forEach { p -> tiles += QuickTileSpec(p.name, { Ui.detail = Detail.PlaylistView(p.id) }) { PlaylistCover(p, 64.dp, RoundedCornerShape(0.dp)) } }
                    history.take((8 - tiles.size).coerceAtLeast(0)).forEachIndexed { i, s ->
                        tiles += QuickTileSpec(s.title, { Player.playSongs(history, i) }, s) { SongArt(s, Modifier.size(64.dp), RoundedCornerShape(0.dp)) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tiles.chunked(4).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { QuickTile(it, Modifier.weight(1f)) }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        if (filter != 2) {
            item {
                SectionHeader("Viral right now") {
                    if (HomeState.viral.isNotEmpty()) TextButton(onClick = { Player.playSongs(HomeState.viral, 0) }) { Text("Play all") }
                }
            }
            item { SongCardRow(HomeState.viral, HomeState.viralLoading, "Couldn't load what's trending") }
            item {
                SectionHeader(HomeState.seed?.let { "More like ${primaryArtist(it.artist).ifBlank { it.title }}" } ?: "Popular in Pop") {
                    IconButton(onClick = { HomeState.load(force = true) }) { Icon(Icons.Rounded.Refresh, "Refresh", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            item { SongCardRow(HomeState.recs, HomeState.loading, HomeState.error ?: "Nothing yet") }
            if (history.isNotEmpty()) {
                item { SectionHeader("Recently played") }
                item { SongCardRow(history.take(20), false, "") }
            }
        }
        if (filter != 1 && playlists.isNotEmpty()) {
            item { SectionHeader("Your playlists") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(playlists, key = { it.id }) { p ->
                        CoverCard(p.name, "By ${p.owner ?: Profile.name}", onClick = { Ui.detail = Detail.PlaylistView(p.id) }) { PlaylistCover(p, 156.dp) }
                    }
                }
            }
        }
        if (filter != 1 && HomeState.publicLists.isNotEmpty()) {
            item { SectionHeader("Playlists for you") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(HomeState.publicLists, key = { "p:" + it.id }) { r ->
                        CoverCard(r.title, r.channel, onClick = { Ui.detail = Detail.Remote(r) }) { RemoteCover(r, 156.dp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongCardRow(songs: List<Song>, loading: Boolean, emptyText: String) {
    when {
        songs.isEmpty() && loading -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(strokeWidth = 2.dp) }
        songs.isEmpty() -> Text(emptyText, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        else -> LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
            itemsIndexed(songs, key = { _, s -> s.id }) { i, s -> SongCard(s) { Player.playSongs(songs, i) } }
        }
    }
}

/** Spotify-style DJ entry. */
@Composable
fun DjCard() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B1E7A), Color(0xFF7A1E5B))))
            .clickable { if (Dj.active) Dj.switchItUp() else Dj.start() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(BrandBrush), contentAlignment = Alignment.Center) {
            Text("DJ", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Your DJ", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(
                when {
                    Dj.building -> "Putting your set together…"
                    Dj.active -> "On air: ${Dj.sectionTitle ?: "your mix"} · click to switch it up"
                    else -> "A personal mix with a host who talks you through it"
                },
                style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), maxLines = 2,
            )
        }
        if (Dj.building) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
        else Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(if (Dj.active) Icons.Rounded.Shuffle else Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(22.dp))
        }
    }
}

// ============================================================== search

val SEARCH_SOURCES = listOf("yt", "sc", "au", "bc")

fun isUrl(s: String) = s.startsWith("http://") || s.startsWith("https://") || s.contains("youtu.be/") ||
    s.contains("youtube.com/") || s.startsWith("audify://")

object SearchState {
    var query by mutableStateOf("")
    var bySource by mutableStateOf<Map<String, List<Song>>>(emptyMap()); private set
    var pending by mutableStateOf<Set<String>>(emptySet()); private set
    var filter by mutableStateOf("all")
    var error by mutableStateOf<String?>(null); private set
    private var seq = 0

    val results: List<Song> get() = bySource["yt"].orEmpty()
    val loading: Boolean get() = pending.isNotEmpty() && bySource.values.all { it.isEmpty() }

    fun search(q: String = query.trim()) {
        if (q.isEmpty() || isUrl(q)) return
        val mine = ++seq
        bySource = emptyMap(); pending = SEARCH_SOURCES.toSet(); error = null; filter = "all"
        for (src in SEARCH_SOURCES) bg.launch {
            val r = runCatching { if (src == "yt") YtDlp.search(q) else OtherSources.search(src, q) }
            if (mine != seq) return@launch
            bySource = bySource + (src to r.getOrDefault(emptyList()))
            pending = pending - src
            if (pending.isEmpty() && bySource.values.all { it.isEmpty() }) error = r.exceptionOrNull()?.let { shortError(it) } ?: "No results for \"$q\""
        }
    }

    fun genre(name: String) {
        query = name
        val mine = ++seq
        bySource = emptyMap(); pending = setOf("yt"); error = null; filter = "all"
        bg.launch {
            val r = runCatching { YtDlp.genre(name) }
            if (mine != seq) return@launch
            pending = emptySet()
            r.onSuccess { bySource = mapOf("yt" to it); if (it.isEmpty()) error = "Couldn't load $name right now" }.onFailure { error = shortError(it) }
        }
    }

    fun clear() { query = ""; bySource = emptyMap(); error = null; seq++; pending = emptySet() }
}

@Composable
fun SearchPage() {
    val q = SearchState.query.trim()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = SearchState.query, onValueChange = { SearchState.query = it },
                    modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                    placeholder = { Text("What do you want to listen to?", color = Color(0xFF555555)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Color(0xFF222222)) },
                    trailingIcon = { if (SearchState.query.isNotEmpty()) IconButton(onClick = { SearchState.clear() }) { Icon(Icons.Rounded.Clear, "Clear", tint = Color(0xFF222222)) } },
                    singleLine = true, shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                        focusedTextColor = Color.Black, unfocusedTextColor = Color.Black, cursorColor = Violet,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (isUrl(q)) { if (Ui.openCode(q)) SearchState.query = "" } else SearchState.search() }),
                )
                Spacer(Modifier.width(12.dp))
                Button(onClick = { if (isUrl(q)) { if (Ui.openCode(q)) SearchState.query = "" } else SearchState.search() }) { Text(if (isUrl(q)) "Open" else "Search") }
            }
        }
        when {
            SearchState.loading -> item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(strokeWidth = 2.dp) } }
            SearchState.error != null -> item { Text(SearchState.error ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp)) }
            SearchState.bySource.isEmpty() -> {
                item { Text("Browse all", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 24.dp, bottom = 12.dp)) }
                items(GENRES.chunked(4)) { row ->
                    Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (name, colors) ->
                            Box(Modifier.weight(1f).height(110.dp).clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(colors))
                                .clickable { SearchState.genre(name) }.padding(16.dp)) {
                                Text(name, style = MaterialTheme.typography.titleLarge, color = Color.White)
                            }
                        }
                    }
                }
            }
            else -> {
                item {
                    Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("All", SearchState.filter == "all") { SearchState.filter = "all" }
                        SEARCH_SOURCES.forEach { src ->
                            val n = SearchState.bySource[src]?.size
                            Pill(Sources.label(src) + when { src in SearchState.pending -> " …"; n != null -> " ($n)"; else -> "" }, SearchState.filter == src) { SearchState.filter = src }
                        }
                    }
                }
                val top = SearchState.results.groupingBy { primaryArtist(it.artist) }.eachCount().maxByOrNull { it.value }?.key
                if (SearchState.filter in listOf("all", "yt") && top != null && top.isNotBlank() && (q.contains(top, true) || top.contains(q, true))) {
                    item {
                        Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f))
                            .clickable { Ui.openArtist(top) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(64.dp).clip(CircleShape).background(BrandBrush), contentAlignment = Alignment.Center) {
                                Text(top.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                            }
                            Spacer(Modifier.width(16.dp))
                            Column { Text(top, style = MaterialTheme.typography.titleLarge); Text("Artist", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                if (SearchState.filter == "all") {
                    for (src in SEARCH_SOURCES) {
                        val list = SearchState.bySource[src].orEmpty()
                        if (list.isEmpty() && src !in SearchState.pending) continue
                        item(key = "h:$src") {
                            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("On ${Sources.label(src)}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                if (src in SearchState.pending) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else if (list.size > 5) TextButton(onClick = { SearchState.filter = src }) { Text("See all") }
                            }
                        }
                        itemsIndexed(list.take(if (src == "yt") 6 else 4), key = { _, s -> "$src:" + s.id }) { i, s ->
                            Box(Modifier.padding(horizontal = 12.dp)) { SongRow(s, onClick = { Player.playSongs(list, i) }) }
                        }
                    }
                } else {
                    val list = SearchState.bySource[SearchState.filter].orEmpty()
                    itemsIndexed(list, key = { _, s -> "f:" + s.id }) { i, s ->
                        Box(Modifier.padding(horizontal = 12.dp)) { SongRow(s, onClick = { Player.playSongs(list, i) }, index = i) }
                    }
                }
            }
        }
    }
}

// ============================================================== library page

@Composable
fun LibraryPage() {
    val liked by Store.liked.collectAsState()
    val playlists by Store.playlists.collectAsState()
    val tracks by Library.tracks.collectAsState()
    val jobs by Downloads.jobs.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your Library", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { Ui.newPlaylistFor = emptyList() }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("New playlist") }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (jobs.isNotEmpty()) {
            item { Text("Downloading", style = MaterialTheme.typography.titleMedium) }
            items(jobs.values.toList(), key = { "job:" + it.key }) { JobRow(it) }
        }
        item { LibRow({ IconTile(Icons.Rounded.Favorite, 64.dp, BrandBrush) }, "Liked Songs", "Playlist · ${liked.size} songs") { Ui.detail = Detail.Liked } }
        item { LibRow({ IconTile(Icons.Rounded.DownloadDone, 64.dp, Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF0F766E)))) }, "Downloads", "${tracks.size} songs · Music\\Audify") { Ui.detail = Detail.Downloaded } }
        item { LibRow({ IconTile(Icons.Rounded.VideoLibrary, 64.dp, Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFF7C3AED)))) }, "Videos", "Watch, search and download videos") { Ui.section = Section.VIDEO; VideoState.page = VideoState.Page.DOWNLOADS } }
        items(playlists, key = { it.id }) { p -> LibRow({ PlaylistCover(p, 64.dp) }, p.name, "Playlist · ${p.owner ?: Profile.name}") { Ui.detail = Detail.PlaylistView(p.id) } }
        item { LibRow({ IconTile(Icons.Rounded.Add, 64.dp) }, "Create playlist", "") { Ui.newPlaylistFor = emptyList() } }
        item { LibRow({ IconTile(Icons.Rounded.PlaylistAdd, 64.dp, SpotifyBrush) }, "Import from Spotify", "Playlists, albums and songs") { Ui.showSpotifyDialog = true } }
        item { LibRow({ IconTile(Icons.Rounded.PlaylistAdd, 64.dp, YtMusicBrush) }, "Import from YouTube Music", "Playlists and albums, any size") { Ui.showYtDialog = true } }
    }
}

@Composable
fun LibRow(tile: @Composable () -> Unit, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        tile()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
fun JobRow(job: DlJob) {
    val failed = job.state as? DlState.Failed
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when (val s = job.state) { is DlState.Running -> statusText(s); is DlState.Failed -> s.message; DlState.Queued -> "Queued" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                )
            }
            if (failed != null) TextButton(onClick = { Downloads.enqueue(job.song) }) { Text("Retry") }
            IconButton(onClick = { if (failed != null) Downloads.dismiss(job.key) else Downloads.cancel(job.key) }) { Icon(Icons.Rounded.Close, "Cancel") }
        }
        if (failed == null) {
            val pct = (job.state as? DlState.Running)?.percent ?: -1f
            if (pct in 0f..100f) LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

// ============================================================== detail pages

@Composable
fun DetailPage(d: Detail) {
    when (d) {
        Detail.Liked -> {
            val liked by Store.liked.collectAsState()
            SongCollection("Liked Songs", "${Profile.name} · ${liked.size} songs", null,
                { IconTile(Icons.Rounded.Favorite, 220.dp, BrandBrush) }, liked, "Click ♡ on any song to save it here.")
        }
        Detail.Downloaded -> {
            val tracks by Library.tracks.collectAsState()
            SongCollection("Downloads", "${tracks.size} songs · saved in Music\\Audify", null,
                { IconTile(Icons.Rounded.DownloadDone, 220.dp, Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF0F766E)))) },
                tracks.map { it.toSong() }, "Download any song to keep it on this PC.",
                actions = {
                    TextButton(onClick = { runCatching { java.awt.Desktop.getDesktop().open(Paths.music) } }) { Text("Open folder") }
                })
        }
        Detail.Account -> AccountPage()
        is Detail.Remote -> RemotePage(d.playlist)
        is Detail.PlaylistView -> PlaylistPage(d.id)
        is Detail.Artist -> ArtistPage(d.name)
        Detail.Videos -> VideosPage()
    }
}

@Composable
private fun DetailHeader(
    title: String, subtitle: String, colorModel: Any?, cover: @Composable () -> Unit,
    canPlay: Boolean, onPlay: () -> Unit, onShuffle: () -> Unit, actions: @Composable RowScope.() -> Unit,
) {
    val tint by rememberArtColor(colorModel)
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(tint, Panel))).padding(24.dp)) {
        IconButton(onClick = { Ui.back() }) { Icon(Icons.Rounded.KeyboardArrowLeft, "Back", Modifier.size(30.dp)) }
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.shadow(24.dp, RoundedCornerShape(6.dp))) { cover() }
            Spacer(Modifier.width(24.dp))
            Column {
                Text(title, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canPlay) {
                GradientPlayButton(56.dp, playing = false, onClick = onPlay)
                Spacer(Modifier.width(12.dp))
                IconButton(onClick = onShuffle) { Icon(Icons.Rounded.Shuffle, "Shuffle", Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            actions()
        }
    }
}

@Composable
private fun SongCollection(
    title: String, subtitle: String, colorModel: Any?, cover: @Composable () -> Unit, songs: List<Song>, emptyText: String,
    playlistId: String? = null, loading: Boolean = false, actions: @Composable RowScope.() -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            DetailHeader(title, subtitle, colorModel, cover, songs.isNotEmpty(),
                onPlay = { Player.playSongs(songs, 0) },
                onShuffle = { Player.playSongs(songs, songs.indices.random(), shuffled = true) }, actions = actions)
        }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(strokeWidth = 2.dp) } }
        else if (songs.isEmpty() && emptyText.isNotEmpty()) item { EmptyState(Icons.Rounded.MusicNote, "Nothing here yet", emptyText) }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            Box(Modifier.padding(horizontal = 12.dp)) { SongRow(s, onClick = { Player.playSongs(songs, i) }, index = i, playlistId = playlistId) }
        }
    }
}

@Composable
private fun PlaylistPage(id: String) {
    val playlists by Store.playlists.collectAsState()
    val p = playlists.firstOrNull { it.id == id }
    if (p == null) { LaunchedEffect(Unit) { Ui.back() }; return }
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    SongCollection(
        p.name, "Playlist · ${p.owner ?: Profile.name} · ${p.songs.size} songs", p.cover?.let(::File) ?: p.songs.firstOrNull()?.thumb,
        { PlaylistCover(p, 220.dp) }, p.songs, "Add songs with right-click → Add to playlist.", playlistId = p.id,
        actions = {
            IconButton(onClick = { Ui.sharePlaylist(p) }, enabled = p.songs.isNotEmpty()) { Icon(Icons.Rounded.Share, "Share playlist") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Change image…") }, leadingIcon = { Icon(Icons.Rounded.Image, null) }, onClick = {
                        menu = false
                        pickImage()?.let { f -> saveImageFile(f, p.id)?.let { Store.setPlaylistCover(p.id, it) } ?: Ui.toast("Couldn't use that image") }
                    })
                    if (p.cover != null) DropdownMenuItem(text = { Text("Use automatic cover") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        onClick = { menu = false; Store.setPlaylistCover(p.id, null) })
                    DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; rename = true })
                    DropdownMenuItem(text = { Text("Delete playlist") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; confirmDelete = true })
                }
            }
        },
    )
    if (rename) NameDialog("Rename playlist", p.name, "Save", onDismiss = { rename = false }) { Store.renamePlaylist(p.id, it); rename = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Delete \"${p.name}\"?") }, text = { Text("The songs stay in your library.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; Ui.back(); Store.deletePlaylist(p.id) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun RemotePage(r: RemotePlaylist) {
    var songs by remember(r.id) { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember(r.id) { mutableStateOf(true) }
    var error by remember(r.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(r.id) {
        bg.launch {
            runCatching { YtDlp.remoteSongs(r) }.onSuccess { songs = it }.onFailure { error = shortError(it) }
            loading = false
        }
    }
    val playlists by Store.playlists.collectAsState()
    val saved = playlists.any { it.name == r.title && it.owner == r.channel.ifBlank { "YouTube" } }
    SongCollection(
        r.title, listOf(r.channel.ifBlank { "YouTube" }, if (songs.isNotEmpty()) "${songs.size} songs" else "").filter { it.isNotEmpty() }.joinToString(" · "),
        r.thumb ?: songs.firstOrNull()?.thumb,
        { if (r.thumb != null) RemoteCover(r, 220.dp) else PlaylistCover(Playlist(r.id, r.title, songs), 220.dp) },
        songs, if (loading) "" else (error ?: "This playlist is empty."), loading = loading,
        actions = {
            IconButton(enabled = songs.isNotEmpty() && !saved, onClick = {
                Store.createPlaylist(r.title, songs, owner = r.channel.ifBlank { "YouTube" }); Ui.toast("Saved to Your Library")
            }) { Icon(if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Save", tint = if (saved) Pink else MaterialTheme.colorScheme.onSurface) }
        },
    )
}

@Composable
private fun ArtistPage(name: String) {
    var thumb by remember(name) { mutableStateOf<String?>(null) }
    var songs by remember(name) { mutableStateOf<List<Song>>(emptyList()) }
    var albums by remember(name) { mutableStateOf<List<RemotePlaylist>>(emptyList()) }
    var lists by remember(name) { mutableStateOf<List<RemotePlaylist>>(emptyList()) }
    var loading by remember(name) { mutableStateOf(true) }
    var showAll by remember(name) { mutableStateOf(false) }
    LaunchedEffect(name) {
        bg.launch { runCatching { YtDlp.artistSongs(name) }.onSuccess { songs = it }; loading = false }
        bg.launch { runCatching { YtDlp.artistThumb(name) }.onSuccess { thumb = it } }
        bg.launch { runCatching { YtDlp.artistAlbums(name) }.onSuccess { albums = it } }
        bg.launch { runCatching { YtDlp.artistPlaylists(name) }.onSuccess { lists = it } }
    }
    val tint by rememberArtColor(thumb ?: songs.firstOrNull()?.thumb)
    val shown = if (showAll) songs else songs.take(10)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(tint, Panel))).padding(24.dp)) {
                IconButton(onClick = { Ui.back() }) { Icon(Icons.Rounded.KeyboardArrowLeft, "Back", Modifier.size(30.dp)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val photo = thumb
                    if (photo != null) Artwork(photo, Modifier.size(200.dp).shadow(20.dp, CircleShape), CircleShape)
                    else Box(Modifier.size(200.dp).clip(CircleShape).background(BrandBrush), contentAlignment = Alignment.Center) {
                        Text(name.take(1).uppercase(), style = MaterialTheme.typography.displayMedium, color = Color.White)
                    }
                    Spacer(Modifier.width(24.dp))
                    Column {
                        Text("Artist", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                    }
                }
                Spacer(Modifier.height(20.dp))
                if (songs.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    GradientPlayButton(56.dp, playing = false) { Player.playSongs(songs, 0) }
                    Spacer(Modifier.width(12.dp))
                    IconButton(onClick = { Player.playSongs(songs, songs.indices.random(), shuffled = true) }) { Icon(Icons.Rounded.Shuffle, "Shuffle", Modifier.size(28.dp)) }
                }
            }
        }
        item { Text("Popular", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 8.dp)) }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(strokeWidth = 2.dp) } }
        itemsIndexed(shown, key = { _, s -> "a:" + s.id }) { i, s -> Box(Modifier.padding(horizontal = 12.dp)) { SongRow(s, onClick = { Player.playSongs(songs, i) }, index = i) } }
        if (songs.size > 10) item { TextButton(onClick = { showAll = !showAll }, modifier = Modifier.padding(start = 16.dp)) { Text(if (showAll) "Show less" else "See all ${songs.size} songs") } }
        if (albums.isNotEmpty()) {
            item { SectionHeader("Albums & singles") }
            item { LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) { items(albums, key = { "al:" + it.id }) { r -> CoverCard(r.title, "Album", onClick = { Ui.detail = Detail.Remote(r) }) { RemoteCover(r, 156.dp) } } } }
        }
        if (lists.isNotEmpty()) {
            item { SectionHeader("Featuring $name") }
            item { LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) { items(lists, key = { "pl:" + it.id }) { r -> CoverCard(r.title, r.channel, onClick = { Ui.detail = Detail.Remote(r) }) { RemoteCover(r, 156.dp) } } } }
        }
    }
}

@Composable
private fun AccountPage() {
    val liked by Store.liked.collectAsState()
    val playlists by Store.playlists.collectAsState()
    val tracks by Library.tracks.collectAsState()
    var editName by remember { mutableStateOf(false) }
    val tint by rememberArtColor(Profile.avatar)
    val pickPhoto = { pickImage()?.let { f -> saveImageFile(f, "avatar", 512)?.let { Profile.changeAvatar(it) } ?: Ui.toast("Couldn't use that image") } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(tint, Panel))).padding(24.dp)) {
            IconButton(onClick = { Ui.back() }) { Icon(Icons.Rounded.KeyboardArrowLeft, "Back", Modifier.size(30.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Avatar(180.dp, Modifier.shadow(16.dp, CircleShape).clip(CircleShape).clickable { pickPhoto() })
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White).clickable { pickPhoto() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Edit, "Change photo", tint = Color.Black, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.width(28.dp))
                Column {
                    Text("Profile", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Profile.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                        IconButton(onClick = { editName = true }) { Icon(Icons.Rounded.Edit, "Edit name") }
                    }
                    Text("${liked.size} liked · ${playlists.size} playlists · ${tracks.size} downloads", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { editName = true }) { Text("Edit profile") }
                        if (Profile.avatar != null) OutlinedButton(onClick = { Profile.changeAvatar(null) }) { Text("Remove photo") }
                    }
                }
            }
        }
        if (playlists.isNotEmpty()) {
            Text("Your playlists", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 8.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                playlists.forEach { p -> LibRow({ PlaylistCover(p, 56.dp) }, p.name, "${p.songs.size} songs") { Ui.detail = Detail.PlaylistView(p.id) } }
            }
        }
        Text("Your profile is saved on this PC. Your name appears when you share songs and playlists. Use Audify codes to move playlists between your phone and PC.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
    }
    if (editName) NameDialog("Edit profile", Profile.name, "Save", label = "Username", onDismiss = { editName = false }) { Profile.changeName(it); editName = false }
}
