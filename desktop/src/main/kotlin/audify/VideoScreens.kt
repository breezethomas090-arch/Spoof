@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package audify

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

enum class Section { MUSIC, VIDEO }

val VideoBrush = Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFF7C3AED)))

private fun thumbOf(s: Song): Any? = when {
    s.isYouTube -> "https://i.ytimg.com/vi/${s.id}/hq720.jpg"
    else -> s.art
}

private fun fallbackThumb(s: Song): Any? = if (s.isYouTube) "https://i.ytimg.com/vi/${s.id}/hqdefault.jpg" else null

fun videoMenuItems(s: Song): List<ContextMenuItem> = buildList {
    add(ContextMenuItem("Play") { VideoLib.play(listOf(s)) })
    add(ContextMenuItem(if (VideoLib.isLater(s.id)) "Remove from Watch later" else "Save to Watch later") { VideoLib.toggleLater(s) })
    if (!VideoLib.isDownloaded(s)) {
        add(ContextMenuItem("Download MP4 · 1080p") { VideoLib.download(s, VideoLib.DlQuality.P1080) })
        add(ContextMenuItem("Download MP4 · 720p") { VideoLib.download(s, VideoLib.DlQuality.P720) })
        add(ContextMenuItem("Download audio only (MP3)") { VideoLib.download(s, VideoLib.DlQuality.AUDIO) })
    }
    add(ContextMenuItem("Play as music (audio only)") { Video.changeEnabled(false); Player.playSongs(listOf(s), 0); Ui.section = Section.MUSIC })
    add(ContextMenuItem("Copy link") { Ui.copy(s.url); Ui.toast("Link copied") })
    add(ContextMenuItem("Open in browser") { runCatching { Desktop.getDesktop().browse(URI(s.url)) } })
}

@Composable
fun SectionSwitch() {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f)).padding(3.dp)) {
        listOf(Section.MUSIC to (Icons.Rounded.MusicNote to "Music"), Section.VIDEO to (Icons.Rounded.SmartDisplay to "Video")).forEach { (sec, v) ->
            val selected = Ui.section == sec
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (selected) (if (sec == Section.VIDEO) VideoBrush else BrandBrush) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { Ui.section = sec; Ui.detail = null }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(v.first, null, Modifier.size(18.dp), tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(v.second, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ============================================================== sidebar

@Composable
fun VideoSidebarNav() {
    VNav(Icons.Rounded.Home, "Home", VideoState.page == VideoState.Page.HOME) { VideoState.page = VideoState.Page.HOME }
    VNav(Icons.Rounded.Search, "Search", VideoState.page == VideoState.Page.SEARCH) { VideoState.page = VideoState.Page.SEARCH }
}

@Composable
fun VideoSidebarLibrary(modifier: Modifier) {
    val later by VideoLib.later.collectAsState()
    val history by VideoLib.history.collectAsState()
    Column(modifier) {
        Text("Your videos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 8.dp))
        val jobs = VideoLib.jobs.size
        VSide(Icons.Rounded.Download, "Downloads", if (jobs > 0) "Downloading $jobs…" else "MP4s on this PC", VideoState.page == VideoState.Page.DOWNLOADS) { VideoState.page = VideoState.Page.DOWNLOADS }
        VSide(Icons.Rounded.WatchLater, "Watch later", "${later.size} videos", VideoState.page == VideoState.Page.LATER) { VideoState.page = VideoState.Page.LATER }
        VSide(Icons.Rounded.History, "History", "${history.size} watched", VideoState.page == VideoState.Page.HISTORY) { VideoState.page = VideoState.Page.HISTORY }
        VSide(Icons.Rounded.FolderOpen, "Open video file…", "Play any video on this PC", false) { Video.openFiles() }
    }
}

@Composable
private fun VNav(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VSide(icon: ImageVector, title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (selected) Color.White.copy(alpha = 0.1f) else Color.Transparent)
        .clickable(onClick = onClick).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, 44.dp, VideoBrush)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (selected) MaterialTheme.colorScheme.primary else Color.White, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

// ============================================================== pages

@Composable
fun VideoContent() {
    when (VideoState.page) {
        VideoState.Page.HOME -> VideoHome()
        VideoState.Page.SEARCH -> VideoSearch()
        VideoState.Page.DOWNLOADS -> VideoDownloads()
        VideoState.Page.LATER -> {
            val later by VideoLib.later.collectAsState()
            VideoGridPage("Watch later", "${later.size} videos", later, Icons.Rounded.WatchLater, "Right-click any video → Save to Watch later.")
        }
        VideoState.Page.HISTORY -> {
            val history by VideoLib.history.collectAsState()
            VideoGridPage("History", "${history.size} watched", history, Icons.Rounded.History, "Videos you watch show up here.",
                action = { if (history.isNotEmpty()) TextButton(onClick = { VideoLib.clearHistory() }) { Text("Clear history") } })
        }
    }
}

@Composable
private fun VideoSearchField(modifier: Modifier = Modifier) {
    val q = VideoState.query
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = q, onValueChange = { VideoState.query = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("Search YouTube, or paste a link from TikTok, Vimeo, X, Instagram…", color = Color(0xFF555555), maxLines = 1) },
            leadingIcon = { Icon(if (isUrl(q.trim())) Icons.Rounded.Link else Icons.Rounded.Search, null, tint = Color(0xFF222222)) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { VideoState.query = "" }) { Icon(Icons.Rounded.Clear, "Clear", tint = Color(0xFF222222)) } },
            singleLine = true, shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                focusedTextColor = Color.Black, unfocusedTextColor = Color.Black,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { VideoState.search() }),
        )
        Spacer(Modifier.width(12.dp))
        Button(onClick = { VideoState.search() }) { Text(if (isUrl(q.trim())) "Open link" else "Search") }
    }
}

@Composable
private fun VideoHome() {
    LaunchedEffect(Unit) { if (VideoState.feed.isEmpty() && !VideoState.feedLoading) VideoState.loadCategory(VideoState.category) }
    val history by VideoLib.history.collectAsState()
    LazyVerticalGrid(GridCells.Adaptive(270.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        full {
            Column {
                VideoSearchField(Modifier.widthIn(max = 760.dp).fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VideoState.CATEGORIES) { (name, _) -> Pill(name, VideoState.category == name) { VideoState.loadCategory(name) } }
                }
            }
        }
        if (VideoState.category == "For you" && history.isNotEmpty()) {
            full {
                Column {
                    Text("Continue watching", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(history.take(15)) { i, s -> Box(Modifier.width(240.dp)) { VideoCard(s) { VideoLib.play(history, i) } } }
                    }
                }
            }
        }
        when {
            VideoState.feedLoading -> full { Loading() }
            VideoState.feedError != null -> full {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(VideoState.feedError ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { VideoState.loadCategory(VideoState.category, force = true) }) { Text("Try again") }
                }
            }
            else -> {
                full { Text(VideoState.category, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                val feed = VideoState.feed
                itemsIndexed(feed, key = { _, s -> "f" + s.id }) { i, s -> VideoCard(s) { VideoLib.play(feed, i) } }
            }
        }
    }
}

@Composable
private fun VideoSearch() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item { VideoSearchField(Modifier.widthIn(max = 760.dp).fillMaxWidth()); Spacer(Modifier.height(16.dp)) }
        when {
            VideoState.searching -> item { Loading() }
            VideoState.searchError != null -> item { Text(VideoState.searchError ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
            VideoState.results.isEmpty() -> item {
                EmptyState(Icons.Rounded.SmartDisplay, "Search any video",
                    "Every YouTube video, not just music. Or paste a link from TikTok, Vimeo, X, Instagram, Twitch, Dailymotion, Reddit and 1,800+ other sites to watch or download it.")
            }
            else -> {
                val list = VideoState.results
                itemsIndexed(list, key = { _, s -> "r" + s.id }) { i, s -> VideoListRow(s) { VideoLib.play(list, i) } }
            }
        }
    }
}

@Composable
private fun VideoGridPage(title: String, subtitle: String, list: List<Song>, icon: ImageVector, empty: String, action: (@Composable () -> Unit)? = null) {
    LazyVerticalGrid(GridCells.Adaptive(270.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        full {
            Row(verticalAlignment = Alignment.Bottom) {
                IconTile(icon, 140.dp, VideoBrush)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                    Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        if (list.isNotEmpty()) GradientPlayButton(52.dp, false) { VideoLib.play(list, 0) }
                        Spacer(Modifier.width(12.dp))
                        action?.invoke()
                    }
                }
            }
        }
        if (list.isEmpty()) full { EmptyState(icon, "Nothing here yet", empty) }
        itemsIndexed(list, key = { _, s -> "g" + s.id }) { i, s -> VideoCard(s) { VideoLib.play(list, i) } }
    }
}

@Composable
private fun VideoDownloads() {
    Column(Modifier.fillMaxSize()) {
        val jobs = VideoLib.jobs.values.toList()
        if (jobs.isNotEmpty()) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
                Text("Downloading", style = MaterialTheme.typography.titleMedium)
                jobs.forEach { j -> VideoJobRow(j) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Box(Modifier.weight(1f)) { VideosPage() }
    }
}

@Composable
private fun VideoJobRow(j: VideoLib.Job) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(thumbOf(j.song), Modifier.size(width = 96.dp, height = 54.dp), RoundedCornerShape(4.dp), fallbackThumb(j.song))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(j.song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${j.quality.label} · ${j.error ?: j.status}", style = MaterialTheme.typography.bodySmall,
                color = if (j.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            if (j.error == null) {
                if (j.percent in 0f..100f) LinearProgressIndicator(progress = { j.percent / 100f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (j.error != null) TextButton(onClick = { VideoLib.jobs.remove(j.song.id); VideoLib.download(j.song, j.quality) }) { Text("Retry") }
        IconButton(onClick = { VideoLib.cancel(j.song.id) }) { Icon(Icons.Rounded.Close, "Cancel") }
    }
}

// ============================================================== cards

@Composable
fun VideoCard(s: Song, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    ContextMenuArea(items = { videoMenuItems(s) }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).hoverable(hover)
            .combinedClickable(onClick = onClick, onLongClick = { VideoLib.toggleLater(s) })) {
            Thumb(s, Modifier.fillMaxWidth().aspectRatio(16f / 9f), hovered)
            Row(Modifier.padding(top = 10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (Player.current?.id == s.id) MaterialTheme.colorScheme.primary else Color.White)
                    if (s.artist.isNotBlank()) Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        modifier = Modifier.clickable { VideoState.search(s.artist) })
                    val sub = VideoLib.subtitle(s)
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                VideoMoreButton(s)
            }
        }
    }
}

@Composable
private fun VideoListRow(s: Song, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    ContextMenuArea(items = { videoMenuItems(s) }) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (hovered) Color.White.copy(alpha = 0.05f) else Color.Transparent)
            .hoverable(hover).clickable(onClick = onClick).padding(8.dp)) {
            Thumb(s, Modifier.width(320.dp).aspectRatio(16f / 9f), hovered)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = VideoLib.subtitle(s)
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (s.artist.isNotBlank()) Text(s.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { VideoState.search(s.artist) })
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VideoDownloadButton(s)
                    IconButton(onClick = { VideoLib.toggleLater(s) }) {
                        Icon(if (VideoLib.isLater(s.id)) Icons.Rounded.WatchLater else Icons.Rounded.AccessTime, "Watch later",
                            tint = if (VideoLib.isLater(s.id)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            VideoMoreButton(s)
        }
    }
}

@Composable
private fun Thumb(s: Song, modifier: Modifier, hovered: Boolean) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))) {
        val local = remember(s.id) { if (s.source == "file") Video.localFor(s) else null }
        val coverFile = local?.let { java.io.File(Paths.covers, it.nameWithoutExtension + ".jpg").takeIf { f -> f.exists() } }
        if (thumbOf(s) != null || coverFile != null) Artwork(coverFile ?: thumbOf(s), Modifier.fillMaxSize(), RoundedCornerShape(10.dp), fallbackThumb(s))
        else Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center).size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        val live = VideoLib.meta[s.id]?.live == true
        if (s.durationSec > 0 || live) {
            Text(if (live) "LIVE" else fmtSec(s.durationSec), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (live) Color(0xFFDC2626) else Color.Black.copy(alpha = 0.8f)).padding(horizontal = 5.dp, vertical = 2.dp))
        }
        if (VideoLib.isDownloaded(s)) Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.align(Alignment.TopEnd).padding(6.dp)
            .clip(CircleShape).background(Color.Black.copy(alpha = 0.7f)).padding(4.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
        VideoLib.jobs[s.id]?.takeIf { it.error == null }?.let { j ->
            LinearProgressIndicator(progress = { (j.percent.coerceIn(0f, 100f)) / 100f }, modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp))
        }
        if (hovered) Box(Modifier.align(Alignment.Center)) { GradientPlayButton(48.dp, Player.current?.id == s.id && Player.isPlaying) {} }
    }
}

@Composable
private fun VideoMoreButton(s: Song) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(open, { open = false }) {
            videoMenuItems(s).forEach { item -> DropdownMenuItem(text = { Text(item.label) }, onClick = { open = false; item.onClick() }) }
        }
    }
}

/** Download button with a quality menu; shows progress while downloading. */
@Composable
fun VideoDownloadButton(s: Song, filled: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val job = VideoLib.jobs[s.id]
    Box {
        when {
            VideoLib.isDownloaded(s) -> AssistChip(onClick = { VideoState.page = VideoState.Page.DOWNLOADS; Ui.section = Section.VIDEO; Ui.showPlayer = false },
                label = { Text("Downloaded") }, leadingIcon = { Icon(Icons.Rounded.DownloadDone, null, Modifier.size(18.dp)) })
            job != null && job.error == null -> AssistChip(onClick = { VideoLib.cancel(s.id) },
                label = { Text(if (job.percent in 0f..100f) "%.0f%% · Cancel".format(job.percent) else "${job.status} · Cancel") },
                leadingIcon = { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) })
            filled -> Button(onClick = { open = true }) { Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(6.dp)); Text("Download") }
            else -> AssistChip(onClick = { open = true }, label = { Text("Download") }, leadingIcon = { Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)) })
        }
        DropdownMenu(open, { open = false }) {
            Text("Save as MP4", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            VideoLib.DlQuality.entries.forEach { q ->
                DropdownMenuItem(text = { Text(q.label) }, leadingIcon = { Icon(if (q.audioOnly) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null) },
                    onClick = { open = false; VideoLib.download(s, q); Ui.toast("Downloading ${q.label.substringBefore(" ·")}") })
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(strokeWidth = 2.dp) }
}

private fun LazyGridScope.full(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

// ============================================================== watch page

/** YouTube-style watch page: big player, details, download, and up next. */
@Composable
fun WatchView() {
    val song = Player.current ?: return
    var details by remember(song.id) { mutableStateOf<VideoDetails?>(null) }
    var showMore by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(song.id) {
        details = withContext(Dispatchers.IO) { runCatching { VideoLib.details(song) }.getOrNull() }
        // Autoplay: when nothing else is queued, line up related videos
        val related = details?.related.orEmpty()
        if (related.isNotEmpty() && Player.upNext.isEmpty() && Player.current?.id == song.id) {
            VideoLib.markVideos(related)
            Player.appendSongs(related.take(10))
        }
    }
    Row(Modifier.fillMaxSize().background(Color(0xFF0B0B0F)).padding(24.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { Ui.showPlayer = false }) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(32.dp)) }
                    Spacer(Modifier.weight(1f))
                    if (Video.hasVideo(song)) SongVideoSwitch()
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { Ui.fullscreen = true }) { Icon(Icons.Rounded.Fullscreen, "Full screen") }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).shadow(24.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))) {
                    if (Video.enabled && Video.hasVideo(song) && !Ui.fullscreen) VideoSurface(Modifier.fillMaxSize())
                    else Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        Artwork(thumbOf(song) ?: song.thumbLarge, Modifier.fillMaxSize(), RoundedCornerShape(12.dp), fallbackThumb(song))
                    }
                }
                Spacer(Modifier.height(10.dp))
                SeekBar(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { Player.seekTo(Player.position - 10_000) }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds") }
                    IconButton(onClick = { Player.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(32.dp)) }
                    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                        GradientPlayButton(56.dp, Player.isPlaying) { Player.toggle() }
                        if (Player.isBuffering) CircularProgressIndicator(Modifier.size(60.dp), color = Color.White, strokeWidth = 2.dp)
                    }
                    IconButton(onClick = { Player.next() }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(32.dp)) }
                    IconButton(onClick = { Player.seekTo(Player.position + 10_000) }) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds") }
                }
                Text(song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(VideoBrush), contentAlignment = Alignment.Center) {
                        Text(song.artist.take(1).uppercase().ifEmpty { "▶" }, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.artist.ifBlank { song.sourceLabel }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { Ui.showPlayer = false; Ui.section = Section.VIDEO; VideoState.search(song.artist) })
                        Text(song.sourceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    VideoDownloadButton(song, filled = true)
                    Spacer(Modifier.width(8.dp))
                    FilledTonalIconButton(onClick = { VideoLib.toggleLater(song) }) {
                        Icon(if (VideoLib.isLater(song.id)) Icons.Rounded.WatchLater else Icons.Rounded.AccessTime, "Watch later")
                    }
                    FilledTonalIconButton(onClick = { Ui.copy(song.url); Ui.toast("Link copied") }, enabled = song.source != "file") { Icon(Icons.Rounded.Link, "Copy link") }
                    FilledTonalIconButton(onClick = { runCatching { Desktop.getDesktop().browse(URI(song.url)) } }, enabled = song.source != "file") {
                        Icon(Icons.Rounded.OpenInBrowser, "Open in browser")
                    }
                }
                Spacer(Modifier.height(14.dp))
                val d = details
                Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { showMore = !showMore }) {
                    Column(Modifier.padding(14.dp)) {
                        Text(listOfNotNull(d?.views?.let { VideoLib.views(it) }?.takeIf { it.isNotEmpty() }, d?.uploaded,
                            d?.likes?.takeIf { it > 0 }?.let { "%,d likes".format(it) }).joinToString(" · ").ifEmpty { if (d == null) "Loading details…" else " " },
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        if (!d?.description.isNullOrBlank()) {
                            Text(d!!.description, style = MaterialTheme.typography.bodyMedium, maxLines = if (showMore) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp))
                            Text(if (showMore) "Show less" else "…more", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.width(400.dp).fillMaxHeight()) {
            val queue = Player.upNext
            val related = details?.related.orEmpty().filter { r -> queue.none { it.id == r.id } && r.id != song.id }
            LazyColumn {
                if (queue.isNotEmpty()) {
                    item { Text("Up next", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp)) }
                    items(queue.take(20), key = { "q" + it.id }) { s -> SmallVideoRow(s) { Player.queueIndexOf(s.id).takeIf { it >= 0 }?.let { Player.seekToIndex(it) } } }
                }
                if (related.isNotEmpty()) {
                    item { Text("Related", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                    items(related, key = { "rel" + it.id }) { s -> SmallVideoRow(s) { VideoLib.markVideos(listOf(s)); Player.playNext(s); Player.next() } }
                }
            }
        }
    }
}

@Composable
private fun SmallVideoRow(s: Song, onClick: () -> Unit) {
    ContextMenuArea(items = { videoMenuItems(s) }) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 5.dp)) {
            Thumb(s, Modifier.width(168.dp).aspectRatio(16f / 9f), false)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                val sub = VideoLib.subtitle(s)
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
