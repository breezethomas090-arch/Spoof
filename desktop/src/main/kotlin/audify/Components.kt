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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.io.File

/** Cover art with an optional fallback image and a music-note placeholder. */
@Composable
fun Artwork(model: Any?, modifier: Modifier, shape: Shape = RoundedCornerShape(6.dp), fallback: Any? = null) {
    var src by remember(model) { mutableStateOf(model?.let { if (it is File) it.absolutePath else it }) }
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.fillMaxSize(0.4f))
        val s = src
        if (s != null && s.toString().isNotEmpty()) {
            AsyncImage(
                model = s,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { if (fallback != null && src != fallback) src = fallback },
            )
        }
    }
}

@Composable
fun SongArt(song: Song, modifier: Modifier, shape: Shape = RoundedCornerShape(6.dp), large: Boolean = false) {
    val local = Library.byId(song.id)?.cover
    Artwork(local ?: (if (large) song.thumbLarge else song.thumb).ifEmpty { null }, modifier, shape, fallback = song.thumb.ifEmpty { null })
}

/** Right-click menu shared by every song. */
fun songMenuItems(song: Song, playlistId: String? = null): List<ContextMenuItem> = buildList {
    add(ContextMenuItem("Play next") { Player.playNext(song); Ui.toast("Playing next") })
    if (Video.hasVideo(song)) add(ContextMenuItem("Watch video") { Video.watch(song) })
    add(ContextMenuItem(if (Store.isLiked(song.id)) "Remove from Liked Songs" else "Like") { Store.toggleLike(song) })
    add(ContextMenuItem("Add to playlist…") { Ui.addToPlaylist = listOf(song) })
    if (song.artist.isNotBlank()) add(ContextMenuItem("Go to artist: ${primaryArtist(song.artist)}") { Ui.openArtist(song.artist) })
    if (song.source != "file") {
        if (Library.byId(song.id) == null) add(ContextMenuItem("Download") { Downloads.enqueue(song) })
        add(ContextMenuItem("Share · Audify code / QR") { Ui.shareSong(song) })
    }
    Library.byId(song.id)?.let { t -> add(ContextMenuItem("Remove download") { Player.removeFromQueue(song.id); Library.delete(t) }) }
    if (playlistId != null) add(ContextMenuItem("Remove from this playlist") { Store.removeFromPlaylist(playlistId, song.id) })
}

@Composable
fun DownloadAction(song: Song) {
    if (song.source == "file") return
    val jobs by Downloads.jobs.collectAsState()
    val tracks by Library.tracks.collectAsState()
    val state = jobs[song.id]?.state
    when {
        tracks.any { it.key == song.id } -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        state is DlState.Running || state == DlState.Queued -> {
            val pct = (state as? DlState.Running)?.percent ?: -1f
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                if (pct in 0f..100f) CircularProgressIndicator(progress = { pct / 100f }, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                else CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                IconButton(onClick = { Downloads.cancel(song.id) }) { Icon(Icons.Rounded.Close, "Cancel", Modifier.size(12.dp)) }
            }
        }
        else -> IconButton(onClick = { Downloads.enqueue(song) }) {
            Icon(
                Icons.Rounded.Download, "Download",
                tint = if (state is DlState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** A song in a list: number, cover, title/artist, source, like, download, length, menu. */
@Composable
fun SongRow(song: Song, onClick: () -> Unit, index: Int? = null, playlistId: String? = null, showDownload: Boolean = true) {
    val isCurrent = Player.current?.id == song.id
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val liked by Store.liked.collectAsState()
    val isLiked = liked.any { it.id == song.id }
    ContextMenuArea(items = { songMenuItems(song, playlistId) }) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (hovered) Color.White.copy(alpha = 0.07f) else Color.Transparent)
                .hoverable(hover)
                .combinedClickable(onClick = onClick, onDoubleClick = onClick, onLongClick = { Ui.addToPlaylist = listOf(song) })
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (index != null) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    if (hovered) Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(18.dp))
                    else Text("${index + 1}", style = MaterialTheme.typography.bodyMedium,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
            }
            SongArt(song, Modifier.size(44.dp), RoundedCornerShape(4.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, style = MaterialTheme.typography.bodyLarge,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artist.ifBlank { "Unknown artist" }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = if (song.artist.isNotBlank()) Modifier.clickable { Ui.openArtist(song.artist) } else Modifier,
                )
            }
            if (!song.isYouTube) {
                Text(song.sourceLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp))
            }
            if (hovered || isLiked) {
                IconButton(onClick = { Store.toggleLike(song) }) {
                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like",
                        tint = if (isLiked) Pink else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            } else Spacer(Modifier.width(48.dp))
            if (showDownload) DownloadAction(song)
            Text(
                if (song.durationSec > 0) fmtSec(song.durationSec) else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End, modifier = Modifier.width(48.dp),
            )
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreHoriz, "More", tint = if (hovered) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    songMenuItems(song, playlistId).forEach { item ->
                        DropdownMenuItem(text = { Text(item.label) }, onClick = { menu = false; item.onClick() })
                    }
                }
            }
        }
    }
}

/** Square card with a play button on hover (for rows on Home). */
@Composable
fun SongCard(song: Song, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    ContextMenuArea(items = { songMenuItems(song) }) {
        Column(
            Modifier.width(176.dp).clip(RoundedCornerShape(8.dp))
                .background(if (hovered) Color.White.copy(alpha = 0.07f) else Color.Transparent)
                .hoverable(hover)
                .combinedClickable(onClick = onClick, onLongClick = { Ui.addToPlaylist = listOf(song) })
                .padding(10.dp),
        ) {
            Box {
                SongArt(song, Modifier.size(156.dp), RoundedCornerShape(6.dp))
                if (hovered) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                        GradientPlayButton(44.dp, playing = Player.current?.id == song.id && Player.isPlaying, onClick = onClick)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Card for playlists / albums. */
@Composable
fun CoverCard(title: String, subtitle: String, onClick: () -> Unit, cover: @Composable () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(176.dp).clip(RoundedCornerShape(8.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.07f) else Color.Transparent)
            .hoverable(hover).clickable(onClick = onClick).padding(10.dp),
    ) {
        cover()
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SectionHeader(title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 28.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        action?.invoke()
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun GradientPlayButton(size: Dp, playing: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(BrandBrush).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun IconTile(icon: ImageVector, size: Dp, brush: Brush? = null, shape: Shape = RoundedCornerShape(6.dp)) {
    Box(
        Modifier.size(size).clip(shape).then(if (brush != null) Modifier.background(brush) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.42f)) }
}

private val COVER_GRADIENTS = listOf(
    listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)), listOf(Color(0xFF0EA5E9), Color(0xFF4F46E5)),
    listOf(Color(0xFFF97316), Color(0xFFE11D48)), listOf(Color(0xFF10B981), Color(0xFF0F766E)),
    listOf(Color(0xFFF59E0B), Color(0xFFB45309)), listOf(Color(0xFF64748B), Color(0xFF1E293B)),
)

/** Custom image, a 2×2 mosaic of its songs, the first song's art, or a gradient. */
@Composable
fun PlaylistCover(p: Playlist, size: Dp, shape: Shape = RoundedCornerShape(6.dp)) {
    if (p.cover != null) return Artwork(File(p.cover), Modifier.size(size), shape)
    val songs = p.songs.filter { it.title != "Loading…" }.distinctBy { it.id }
    when {
        songs.size >= 4 -> Column(Modifier.size(size).clip(shape)) {
            for (row in 0..1) Row(Modifier.weight(1f)) {
                for (col in 0..1) SongArt(songs[row * 2 + col], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            }
        }
        songs.isNotEmpty() -> SongArt(songs.first(), Modifier.size(size), shape)
        else -> {
            val colors = COVER_GRADIENTS[(p.name.hashCode() and 0x7fffffff) % COVER_GRADIENTS.size]
            Box(Modifier.size(size).clip(shape).background(Brush.linearGradient(colors)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.QueueMusic, null, tint = Color.White, modifier = Modifier.size(size * 0.4f))
            }
        }
    }
}

@Composable
fun RemoteCover(r: RemotePlaylist, size: Dp) {
    if (r.thumb != null) Artwork(r.thumb, Modifier.size(size), RoundedCornerShape(6.dp))
    else PlaylistCover(Playlist(r.id, r.title, emptyList()), size)
}

@Composable
fun Avatar(size: Dp, modifier: Modifier = Modifier) {
    val path = Profile.avatar
    if (path != null) {
        Artwork(File(path), modifier.size(size), CircleShape)
    } else {
        Box(modifier.size(size).clip(CircleShape).background(BrandBrush), contentAlignment = Alignment.Center) {
            Text(Profile.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold,
                style = if (size >= 80.dp) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) Color.White else MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurface)
    }
}

fun statusText(s: DlState.Running): String = when {
    s.line.contains("Convert") -> "Converting…"
    s.percent in 0f..99.9f -> "Downloading ${s.percent.toInt()}%"
    s.percent >= 100f -> "Processing…"
    else -> s.line.ifBlank { "Starting…" }
}

fun fmtMs(ms: Long): String = fmtSec((ms / 1000).toInt())
fun fmtSec(s: Int): String = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
