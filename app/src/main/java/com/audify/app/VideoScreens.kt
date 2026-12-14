@file:kotlin.OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.audify.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val VideoBrush = Brush.linearGradient(listOf(Color(0xFFF43F5E), Violet))

object VIcons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    val Video = icon("Video", "M21,3H3c-1.11,0 -2,0.89 -2,2v12c0,1.1 0.89,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.11 -0.9,-2 -2,-2zM21,17H3V5h18v12zM16,11l-7,4V7z")
    val Fullscreen = icon("Fullscreen", "M7,14H5v5h5v-2H7v-3zM5,10h2V7h3V5H5v5zM17,17h-3v2h5v-5h-2v3zM14,5v2h3v3h2V5h-5z")
    val FullscreenExit = icon("FullscreenExit", "M5,16h3v3h2v-5H5v2zM8,8H5v2h5V5H8v3zM14,19h2v-3h3v-2h-5v5zM16,8V5h-2v5h5V8h-3z")
    val Movie = icon("Movie", "M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4h-4z")
    val History = icon("History", "M13,3c-4.97,0 -9,4.03 -9,9H1l3.89,3.89 0.07,0.14L9,12H6c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08V8H12z")
    val Later = icon("WatchLater", "M12,2C6.5,2 2,6.5 2,12s4.5,10 10,10 10,-4.5 10,-10S17.5,2 12,2zM16.2,16.2L11,13V7h1.5v5.2l4.5,2.7 -0.8,1.3z")
    val Link = icon("Link", "M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4V7H7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h4v-1.9H7c-1.71,0 -3.1,-1.39 -3.1,-3.1zM8,13h8v-2H8v2zM17,7h-4v1.9h4c1.71,0 3.1,1.39 3.1,3.1s-1.39,3.1 -3.1,3.1h-4V17h4c2.76,0 5,-2.24 5,-5s-2.24,-5 -5,-5z")
    val Rewind = icon("Rewind", "M11,18V6l-8.5,6 8.5,6zM11.5,12l8.5,6V6l-8.5,6z")
    val Forward = icon("Forward", "M4,18l8.5,-6L4,6v12zM13,6v12l8.5,-6L13,6z")
    val Folder = icon("Folder", "M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z")
    val Headphones = icon("Headphones", "M12,3c-4.97,0 -9,4.03 -9,9v7c0,1.1 0.9,2 2,2h4v-8H5v-1c0,-3.87 3.13,-7 7,-7s7,3.13 7,7v1h-4v8h4c1.1,0 2,-0.9 2,-2v-7c0,-4.97 -4.03,-9 -9,-9z")
    val Browser = icon("Browser", "M19,4H5c-1.11,0 -2,0.9 -2,2v12c0,1.1 0.89,2 2,2h4v-2H5V8h14v10h-4v2h4c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.89,-2 -2,-2zM12,10l-4,4h3v6h2v-6h3l-4,-4z")
}

private fun thumbOf(s: Song): Any? = if (s.isYouTube) "https://i.ytimg.com/vi/${s.id}/hq720.jpg" else s.art
private fun fallbackThumb(s: Song): Any? = if (s.isYouTube) "https://i.ytimg.com/vi/${s.id}/hqdefault.jpg" else null

fun playVideo(list: List<Song>, index: Int) {
    PlayerConn.playVideos(list, index)
    Ui.showPlayer = true
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

// ============================================================== section switch

@Composable
fun SectionSwitch(modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f)).padding(3.dp)) {
        listOf(Section.MUSIC to (AppIcons.MusicNote to "Music"), Section.VIDEO to (VIcons.Video to "Video")).forEach { (sec, v) ->
            val selected = Ui.section == sec
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .then(if (selected) Modifier.background(if (sec == Section.VIDEO) VideoBrush else BrandBrush) else Modifier)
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

@Composable
fun VideoContent() {
    when (VideoState.tab) {
        0 -> VideoHomeScreen()
        1 -> VideoSearchScreen()
        else -> VideoLibraryScreen()
    }
    VideoState.menuFor?.let { VideoMenuSheet(it) }
}

// ============================================================== home & search

@Composable
private fun VideoSearchField() {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val q = VideoState.query
    TextField(
        value = q, onValueChange = { VideoState.query = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = { Text("Search videos or paste any link", color = Color(0xFF555555), maxLines = 1) },
        leadingIcon = { Icon(if (VideoState.isLink(q.trim())) VIcons.Link else Icons.Rounded.Search, null, tint = Color(0xFF222222)) },
        trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { VideoState.query = "" }) { Icon(Icons.Rounded.Clear, "Clear", tint = Color(0xFF222222)) } },
        singleLine = true, shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
            focusedTextColor = Color.Black, unfocusedTextColor = Color.Black,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); VideoState.search(ctx) }),
    )
}

@Composable
private fun VideoHomeScreen() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (VideoState.feed.isEmpty() && !VideoState.feedLoading) VideoState.loadCategory(ctx, VideoState.category) }
    val history by VideoLib.history.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            VideoSearchField()
            Spacer(Modifier.height(12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(VideoState.CATEGORIES) { (name, _) ->
                    val sel = VideoState.category == name
                    Text(name, style = MaterialTheme.typography.labelLarge, color = if (sel) Color.Black else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (sel) Color.White else MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable { VideoState.loadCategory(ctx, name) }.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (VideoState.category == "For you" && history.isNotEmpty()) {
            item {
                Text("Continue watching", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(history.take(15)) { i, s -> SmallVideoCard(s) { playVideo(history, i) } }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        when {
            VideoState.feedLoading -> item { Loading() }
            VideoState.feedError != null -> item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(VideoState.feedError ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { VideoState.loadCategory(ctx, VideoState.category, force = true) }) { Text("Try again") }
                }
            }
            else -> {
                val feed = VideoState.feed
                itemsIndexed(feed, key = { _, s -> "f" + s.id }) { i, s -> VideoCard(s) { playVideo(feed, i) } }
            }
        }
    }
}

@Composable
private fun VideoSearchScreen() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { VideoSearchField(); Spacer(Modifier.height(12.dp)) }
        when {
            VideoState.searching -> item { Loading() }
            VideoState.searchError != null -> item { Text(VideoState.searchError ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
            VideoState.results.isEmpty() -> item {
                EmptyState(VIcons.Video, "Search any video",
                    "Every YouTube video, not just music. Or paste a link from TikTok, Vimeo, X, Instagram, Twitch, Reddit and 1,800+ other sites to watch or download it.")
            }
            else -> {
                val list = VideoState.results
                itemsIndexed(list, key = { _, s -> "r" + s.id }) { i, s -> VideoCard(s) { playVideo(list, i) } }
            }
        }
    }
}

// ============================================================== library

@Composable
private fun VideoLibraryScreen() {
    val ctx = LocalContext.current
    val saved by VideoLib.saved.collectAsStateWithLifecycle()
    val later by VideoLib.later.collectAsStateWithLifecycle()
    val history by VideoLib.history.collectAsStateWithLifecycle()
    val jobs by VideoLib.jobs.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) playVideo(uris.map { VideoLib.songForUri(ctx, it) }, 0)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Your videos", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
            Row(Modifier.fillMaxWidth().clickable { picker.launch(arrayOf("video/*")) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(VIcons.Folder, 56.dp, VideoBrush)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Play a video from your phone", style = MaterialTheme.typography.bodyLarge)
                    Text("Any video file, e.g. from your camera or Downloads", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (jobs.isNotEmpty()) {
            item { SectionTitle("Downloading", Modifier.padding(horizontal = 16.dp)) }
            items(jobs.values.toList(), key = { "j" + it.song.id }) { j -> JobRow(j) }
        }
        item { SectionTitle("Watch later", Modifier.padding(horizontal = 16.dp)) }
        if (later.isEmpty()) item { Hint("Tap ⋮ on any video → Save to Watch later.") }
        else item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(later) { i, s -> SmallVideoCard(s) { playVideo(later, i) } }
            }
        }
        item {
            SectionTitle("History", Modifier.padding(horizontal = 16.dp)) {
                if (history.isNotEmpty()) TextButton(onClick = { VideoLib.clearHistory() }) { Text("Clear") }
            }
        }
        if (history.isEmpty()) item { Hint("Videos you watch show up here.") }
        else item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(history.take(30)) { i, s -> SmallVideoCard(s) { playVideo(history, i) } }
            }
        }
        item { SectionTitle("Downloads · Movies/Audify", Modifier.padding(horizontal = 16.dp)) }
        if (saved.isEmpty()) item { Hint("Tap Download on any video to save it as an MP4. Downloads play offline and show up in your gallery.") }
        val songs = saved.map { it.song }
        itemsIndexed(saved, key = { _, v -> "s" + v.path }) { i, v ->
            Row(Modifier.fillMaxWidth().clickable { playVideo(songs, i) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumb(v.song, Modifier.width(140.dp).aspectRatio(16f / 9f))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(v.song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                IconButton(onClick = { VideoLib.deleteSaved(ctx, v); Ui.toast(ctx, "Deleted") }) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
private fun JobRow(j: VideoLib.Job) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumb(j.song, Modifier.width(112.dp).aspectRatio(16f / 9f))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(j.song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${j.quality.label.substringBefore(" ·")} · ${j.error ?: if (j.percent >= 0) "%.0f%%".format(j.percent) else j.status}",
                style = MaterialTheme.typography.bodySmall, maxLines = 2,
                color = if (j.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (j.error == null) {
                Spacer(Modifier.height(4.dp))
                if (j.percent in 0f..100f) LinearProgressIndicator(progress = { j.percent / 100f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (j.error != null) TextButton(onClick = { VideoLib.cancel(j.song.id); VideoLib.download(ctx, j.song, j.quality) }) { Text("Retry") }
        IconButton(onClick = { VideoLib.cancel(j.song.id) }) { Icon(Icons.Rounded.Close, "Cancel") }
    }
}

// ============================================================== cards

@Composable
private fun Thumb(s: Song, modifier: Modifier) {
    val jobs by VideoLib.jobs.collectAsStateWithLifecycle()
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))) {
        val t = thumbOf(s)
        if (t != null) Artwork(t, Modifier.fillMaxSize(), RoundedCornerShape(10.dp), fallbackThumb(s))
        else Icon(VIcons.Movie, null, Modifier.align(Alignment.Center).size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        val live = VideoLib.meta[s.id]?.live == true
        if (s.durationSec > 0 || live) {
            Text(if (live) "LIVE" else fmtSec(s.durationSec), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (live) Color(0xFFDC2626) else Color.Black.copy(alpha = 0.8f)).padding(horizontal = 5.dp, vertical = 2.dp))
        }
        if (VideoLib.isDownloaded(s)) Icon(AppIcons.DownloadDone, "Downloaded", Modifier.align(Alignment.TopEnd).padding(6.dp)
            .clip(CircleShape).background(Color.Black.copy(alpha = 0.7f)).padding(4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
        jobs[s.id]?.takeIf { it.error == null }?.let { j ->
            LinearProgressIndicator(progress = { j.percent.coerceIn(0f, 100f) / 100f }, modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp))
        }
    }
}

/** Full-width card, YouTube-app style. Hold = Watch later. */
@Composable
fun VideoCard(s: Song, onClick: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { VideoState.menuFor = s }).padding(bottom = 16.dp)) {
        Thumb(s, Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(horizontal = 12.dp))
        Row(Modifier.padding(start = 16.dp, top = 10.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(VideoBrush), contentAlignment = Alignment.Center) {
                Text(s.artist.take(1).uppercase().ifEmpty { "▶" }, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (PlayerConn.currentSong?.id == s.id) MaterialTheme.colorScheme.primary else Color.White)
                Text(listOf(s.artist, VideoLib.subtitle(s)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            IconButton(onClick = { VideoState.menuFor = s }) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SmallVideoCard(s: Song, onClick: () -> Unit) {
    Column(Modifier.width(200.dp).combinedClickable(onClick = onClick, onLongClick = { VideoState.menuFor = s })) {
        Thumb(s, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(s.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(strokeWidth = 2.dp) }
}

// ============================================================== menu & downloads

@Composable
fun VideoMenuSheet(s: Song) {
    val ctx = LocalContext.current
    val dismiss = { VideoState.menuFor = null }
    var pickQuality by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(s, Modifier.width(96.dp).aspectRatio(16f / 9f))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (pickQuality) {
            Text("Download as", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            VideoLib.DlQuality.entries.forEach { q ->
                SheetItem(if (q.audioOnly) AppIcons.MusicNote else VIcons.Movie, q.label) { VideoLib.download(ctx, s, q); dismiss() }
            }
        } else {
            SheetItem(Icons.Rounded.PlayArrow, "Play") { playVideo(listOf(s), 0); dismiss() }
            SheetItem(AppIcons.PlayNext, "Play next") { PlayerConn.playVideoNext(s); Ui.toast(ctx, "Playing next"); dismiss() }
            if (!VideoLib.isDownloaded(s)) SheetItem(AppIcons.Download, "Download…") { pickQuality = true }
            SheetItem(VIcons.Later, if (VideoLib.isLater(s.id)) "Remove from Watch later" else "Save to Watch later") { VideoLib.toggleLater(ctx, s); dismiss() }
            if (s.isYouTube || s.source == "web") {
                SheetItem(VIcons.Headphones, "Play as music (audio only)") {
                    PlayerConn.playSongs(listOf(s), 0); Ui.section = Section.MUSIC; Ui.showPlayer = true; dismiss()
                }
                SheetItem(Icons.Rounded.Share, "Share link") {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s.url), "Share video"))
                    dismiss()
                }
                SheetItem(VIcons.Browser, "Open in browser") {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }; dismiss()
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SheetItem(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

// ============================================================== watch page

/** Shows the player's picture. The player keeps running in the background service. */
@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(modifier: Modifier) {
    val player = PlayerConn.player
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(true)
                keepScreenOn = true
            }
        },
        update = { it.player = player },
        onRelease = { it.player = null },
        modifier = modifier.background(Color.Black),
    )
}

@Composable
private fun VideoPlayerBox(modifier: Modifier, fullscreen: Boolean) {
    var controls by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(controls, tick, PlayerConn.isPlaying) {
        if (controls && PlayerConn.isPlaying) { delay(3000); controls = false }
    }
    val pos by rememberPosition()
    val dur = PlayerConn.duration
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val max = dur.toFloat().coerceAtLeast(1f)
    Box(modifier.background(Color.Black).pointerInput(Unit) {
        detectTapGestures(
            onTap = { controls = !controls; tick++ },
            onDoubleTap = { o ->
                val back = o.x < size.width / 2
                PlayerConn.seekTo((PlayerConn.position + if (back) -10_000 else 10_000).coerceAtLeast(0))
                controls = true; tick++
            },
        )
    }) {
        VideoSurface(Modifier.fillMaxSize())
        if (PlayerConn.isBuffering) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    IconButton(onClick = { PlayerConn.previous(); tick++ }) { Icon(AppIcons.SkipPrevious, "Previous", Modifier.size(32.dp), tint = Color.White) }
                    IconButton(onClick = { PlayerConn.seekTo((PlayerConn.position - 10_000).coerceAtLeast(0)); tick++ }) { Icon(VIcons.Rewind, "Back 10 seconds", tint = Color.White) }
                    Box(Modifier.size(60.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).clickable { PlayerConn.toggle(); tick++ }, contentAlignment = Alignment.Center) {
                        Icon(if (PlayerConn.isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow, "Play/pause", Modifier.size(40.dp), tint = Color.White)
                    }
                    IconButton(onClick = { PlayerConn.seekTo(PlayerConn.position + 10_000); tick++ }) { Icon(VIcons.Forward, "Forward 10 seconds", tint = Color.White) }
                    IconButton(onClick = { PlayerConn.next(); tick++ }) { Icon(AppIcons.SkipNext, "Next", Modifier.size(32.dp), tint = Color.White) }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${fmtMs(if (dragging) dragValue.toLong() else pos)} / ${fmtMs(dur)}", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { Ui.fullscreen = !fullscreen }) {
                            Icon(if (fullscreen) VIcons.FullscreenExit else VIcons.Fullscreen, "Full screen", tint = Color.White)
                        }
                    }
                    Slider(
                        value = if (dragging) dragValue else pos.toFloat().coerceIn(0f, max),
                        onValueChange = { dragging = true; dragValue = it; tick++ },
                        onValueChangeFinished = { PlayerConn.seekTo(dragValue.toLong()); dragging = false },
                        valueRange = 0f..max,
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFF43F5E), activeTrackColor = Color(0xFFF43F5E), inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                        modifier = Modifier.height(24.dp),
                    )
                }
                if (fullscreen) {
                    val song = PlayerConn.currentSong
                    Text(song?.title ?: "", style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.TopStart).padding(20.dp))
                }
            }
        }
    }
}

/** YouTube-style watch page: video on top, details, download, up next. */
@Composable
fun WatchScreen() {
    val ctx = LocalContext.current
    val song = PlayerConn.currentSong ?: return
    val fullscreen = Ui.fullscreen
    val jobs by VideoLib.jobs.collectAsStateWithLifecycle()
    val laterList by VideoLib.later.collectAsStateWithLifecycle()
    var details by remember(song.id) { mutableStateOf<VideoDetails?>(null) }
    var more by remember(song.id) { mutableStateOf(false) }

    // Full screen = landscape with the status and navigation bars hidden
    DisposableEffect(fullscreen) {
        val activity = ctx.findActivity()
        val window = activity?.window
        if (window != null) {
            val ctl = WindowCompat.getInsetsController(window, window.decorView)
            if (fullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctl.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ctl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (fullscreen && window != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    BackHandler(enabled = fullscreen) { Ui.fullscreen = false }

    LaunchedEffect(song.id) {
        details = withContext(Dispatchers.IO) { runCatching { VideoLib.details(ctx, song) }.getOrNull() }
        // Autoplay: when nothing else is queued, line up related videos
        val related = details?.related.orEmpty()
        val p = PlayerConn.player
        if (related.isNotEmpty() && p != null && !p.hasNextMediaItem() && PlayerConn.currentSong?.id == song.id) PlayerConn.appendVideos(related.take(10))
    }

    if (fullscreen) {
        VideoPlayerBox(Modifier.fillMaxSize(), true)
        return
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0B0F)).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { Ui.showPlayer = false }) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(30.dp)) }
            Spacer(Modifier.weight(1f))
            if (song.isYouTube) {
                TextButton(onClick = { PlayerConn.setVideoMode(false) }) {
                    Icon(VIcons.Headphones, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Audio only")
                }
            }
        }
        VideoPlayerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), false)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val d = details
                    Text(listOfNotNull(d?.views?.let { VideoLib.views(it) }?.takeIf { it.isNotEmpty() }, d?.uploaded,
                        d?.likes?.takeIf { it > 0 }?.let { "%,d likes".format(it) }).joinToString(" · ").ifEmpty { if (d == null) "Loading details…" else song.sourceLabel },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(VideoBrush), contentAlignment = Alignment.Center) {
                            Text(song.artist.take(1).uppercase().ifEmpty { "▶" }, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(song.artist.ifBlank { song.sourceLabel }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable {
                                if (song.artist.isNotBlank()) { Ui.showPlayer = false; Ui.section = Section.VIDEO; VideoState.search(ctx, song.artist) }
                            })
                    }
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            val job = jobs[song.id]
                            when {
                                VideoLib.isDownloaded(song) || song.source == "vfile" -> ActionChip(AppIcons.DownloadDone, "Downloaded") {}
                                job != null && job.error == null -> ActionChip(AppIcons.Download, if (job.percent >= 0) "%.0f%% · Cancel".format(job.percent) else "${job.status} · Cancel") { VideoLib.cancel(song.id) }
                                else -> ActionChip(AppIcons.Download, "Download") { VideoState.menuFor = song }
                            }
                        }
                        if (song.source != "vfile") {
                            item { ActionChip(VIcons.Later, if (laterList.any { it.id == song.id }) "Saved" else "Watch later") { VideoLib.toggleLater(ctx, song) } }
                            item {
                                ActionChip(Icons.Rounded.Share, "Share") {
                                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, song.url), "Share video"))
                                }
                            }
                        }
                        item { ActionChip(VIcons.Fullscreen, "Full screen") { Ui.fullscreen = true } }
                    }
                    if (!d?.description.isNullOrBlank()) {
                        Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clickable { more = !more }) {
                            Column(Modifier.padding(12.dp)) {
                                Text(d!!.description, style = MaterialTheme.typography.bodySmall, maxLines = if (more) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                                Text(if (more) "Show less" else "…more", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
            val related = details?.related.orEmpty().filter { it.id != song.id }
            if (related.isNotEmpty()) {
                item { Text("Up next", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                items(related, key = { "rel" + it.id }) { s ->
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { PlayerConn.playVideoNext(s); PlayerConn.next() }, onLongClick = { VideoState.menuFor = s })
                        .padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Thumb(s, Modifier.width(160.dp).aspectRatio(16f / 9f))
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
        }
    }
    VideoState.menuFor?.let { VideoMenuSheet(it) }
}

@Composable
private fun ActionChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.1f)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
