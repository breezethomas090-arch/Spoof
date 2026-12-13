package audify

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File
import java.text.DateFormat
import java.util.Date

private val videoPaint = Paint()

/** Shows the current video frame, letterboxed. Click = play/pause, double-click = full screen. */
@Composable
fun VideoSurface(modifier: Modifier = Modifier, showHints: Boolean = true) {
    DisposableEffect(Unit) {
        Video.attach()
        onDispose { Video.detach() }
    }
    Box(
        modifier.background(Color.Black).pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { Ui.fullscreen = !Ui.fullscreen }, onTap = { Player.toggle() })
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val img = Video.frame ?: return@Canvas
            val scale = minOf(size.width / img.width, size.height / img.height)
            val w = img.width * scale
            val h = img.height * scale
            val left = (size.width - w) / 2
            val top = (size.height - h) / 2
            drawIntoCanvas {
                it.nativeCanvas.drawImageRect(img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
                    Rect.makeXYWH(left, top, w, h), SamplingMode.LINEAR, videoPaint, true)
            }
        }
        val err = Video.error
        when {
            err != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Rounded.VideocamOff, null, Modifier.size(40.dp), tint = Color.White.copy(alpha = 0.7f))
                Text("Couldn't load the video", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                Text(err, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, maxLines = 3)
                if (showHints) TextButton(onClick = { Video.changeEnabled(false) }) { Text("Show artwork instead") }
            }
            Video.loading || (Video.frame == null && Player.isBuffering) -> CircularProgressIndicator(color = Color.White)
        }
    }
}

/** Song / Video switch, like Spotify's. */
@Composable
fun SongVideoSwitch() {
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.4f)).padding(3.dp)) {
        listOf(false to "Song", true to "Video").forEach { (video, label) ->
            val selected = Video.enabled == video
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.Black else Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) Color.White else Color.Transparent)
                    .clickable { Video.changeEnabled(video) }.padding(horizontal = 18.dp, vertical = 6.dp))
        }
    }
}

/** Full-screen video with controls that fade out when the mouse stops moving. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FullscreenVideo() {
    val song = Player.current ?: return
    var lastMove by remember { mutableStateOf(System.currentTimeMillis()) }
    var showControls by remember { mutableStateOf(true) }
    LaunchedEffect(lastMove, Player.isPlaying) {
        showControls = true
        if (Player.isPlaying) { delay(2500); showControls = false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).onPointerEvent(PointerEventType.Move) { lastMove = System.currentTimeMillis() }) {
        if (Video.enabled && Video.hasVideo(song)) VideoSurface(Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SongArt(song, Modifier.fillMaxHeight(0.6f).aspectRatio(1f), RoundedCornerShape(12.dp), large = true)
        }
        AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart)) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))).padding(24.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
                }
                IconButton(onClick = { Ui.fullscreen = false }) { Icon(Icons.Rounded.FullscreenExit, "Exit full screen", Modifier.size(32.dp)) }
            }
        }
        AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                .padding(horizontal = 32.dp, vertical = 20.dp)) {
                SeekBar(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    ShuffleButton()
                    Spacer(Modifier.width(16.dp))
                    IconButton(onClick = { Player.seekTo(Player.position - 10_000) }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds", Modifier.size(28.dp)) }
                    IconButton(onClick = { Player.previous() }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(36.dp)) }
                    GradientPlayButton(64.dp, Player.isPlaying) { Player.toggle() }
                    IconButton(onClick = { Player.next() }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(36.dp)) }
                    IconButton(onClick = { Player.seekTo(Player.position + 10_000) }) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds", Modifier.size(28.dp)) }
                    Spacer(Modifier.width(16.dp))
                    RepeatButton()
                }
            }
        }
    }
}

/** Library page for videos on this PC (kept downloads in Videos\Audify), plus opening any video file. */
@Composable
fun VideosPage() {
    var files by remember { mutableStateOf(Video.videoFiles()) }
    LaunchedEffect(Unit) { while (true) { delay(5000); files = Video.videoFiles() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            Row(verticalAlignment = Alignment.Bottom) {
                IconTile(Icons.Rounded.VideoLibrary, 180.dp, Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFF7C3AED))))
                Spacer(Modifier.width(24.dp))
                Column {
                    Text("Library", style = MaterialTheme.typography.labelMedium)
                    Text("Videos", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
                    Text("${files.size} videos · Videos\\Audify", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (files.isNotEmpty()) {
                    GradientPlayButton(56.dp, false) { Video.playFiles(files, 0) }
                    Spacer(Modifier.width(16.dp))
                }
                Button(onClick = { Video.openFiles() }) { Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Open video file…") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { Paths.videos.mkdirs(); runCatching { java.awt.Desktop.getDesktop().open(Paths.videos) } }) { Text("Open folder") }
            }
            Spacer(Modifier.height(16.dp))
            Text("Every song from YouTube also has its music video: press the video button in the player, or right-click a song → Watch video.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            if (files.isEmpty()) EmptyState(Icons.Rounded.VideoLibrary, "No saved videos yet",
                "Turn on Settings → Keep video too and downloads also save the music video here. Or open any video file on your PC.")
        }
        itemsIndexed(files, key = { _, f -> f.absolutePath }) { i, f -> VideoRow(f) { Video.playFiles(files, i) } }
    }
}

@Composable
private fun VideoRow(f: File, onClick: () -> Unit) {
    val playing = Player.current?.page == f.absolutePath
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val cover = File(Paths.covers, f.nameWithoutExtension + ".jpg").takeIf { it.exists() }
            ?: Regex("""\[([\w-]{11})]""").find(f.name)?.let { m -> Library.tracks.value.firstOrNull { it.key == m.groupValues[1] }?.cover }
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            if (cover != null) Artwork(cover, Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Movie, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(Video.fileSong(f).title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (playing) MaterialTheme.colorScheme.primary else Color.White)
            Text("${f.extension.uppercase()} · ${"%.0f".format(f.length() / 1048576.0)} MB · ${DateFormat.getDateInstance().format(Date(f.lastModified()))}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
