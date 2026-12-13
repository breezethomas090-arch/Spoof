package audify

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun rememberPosition(): State<Long> {
    val s = remember { mutableLongStateOf(Player.position) }
    LaunchedEffect(Unit) { while (true) { s.longValue = Player.position; delay(250) } }
    return s
}

@Composable
fun ShuffleButton() {
    val mode = Player.shuffleMode
    IconButton(onClick = {
        Ui.toast(when (Player.cycleShuffle()) {
            Player.ShuffleMode.OFF -> "Shuffle off"
            Player.ShuffleMode.NORMAL -> "Shuffle on"
            Player.ShuffleMode.SMART -> "Smart Shuffle on: adding songs you might like"
        })
    }) {
        Box {
            Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (mode == Player.ShuffleMode.OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            if (mode == Player.ShuffleMode.SMART) Text("✦", color = Pink, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-7).dp))
        }
    }
}

@Composable
fun RepeatButton() {
    IconButton(onClick = { Player.cycleRepeat() }) {
        Icon(if (Player.repeatMode == 2) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
            tint = if (Player.repeatMode == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun SeekBar(modifier: Modifier = Modifier) {
    val pos by rememberPosition()
    val dur = Player.duration
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val max = dur.toFloat().coerceAtLeast(1f)
    val shown = if (dragging) dragValue else pos.toFloat().coerceIn(0f, max)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(fmtMs(shown.toLong()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = shown, onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { Player.seekTo(dragValue.toLong()); dragging = false },
            valueRange = 0f..max, modifier = Modifier.weight(1f).padding(horizontal = 8.dp).height(20.dp),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.2f)),
        )
        Text(fmtMs(dur), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Spotify-style bar along the bottom of the window. */
@Composable
fun PlayerBar() {
    val song = Player.current
    val liked by Store.liked.collectAsState()
    Row(Modifier.fillMaxWidth().height(88.dp).background(Color.Black).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // Left: what's playing
        Row(Modifier.weight(0.3f), verticalAlignment = Alignment.CenterVertically) {
            if (song != null) {
                SongArt(song, Modifier.size(56.dp).clickable { Ui.showPlayer = true }, RoundedCornerShape(4.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { Ui.showPlayer = true })
                    Text(Player.error ?: song.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (Player.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { Ui.openArtist(song.artist) })
                    if (song.id in Player.smartAdded) Text("✦ Smart Shuffle pick", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                val isLiked = liked.any { it.id == song.id }
                IconButton(onClick = { Store.toggleLike(song) }) {
                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like", tint = if (isLiked) Pink else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
        }
        // Middle: controls + seek bar
        Column(Modifier.weight(0.4f), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShuffleButton()
                IconButton(onClick = { Player.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(28.dp)) }
                Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White).clickable { Player.toggle() }, contentAlignment = Alignment.Center) {
                    if (Player.isBuffering) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.dp)
                    else Icon(if (Player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", tint = Color.Black, modifier = Modifier.size(26.dp))
                }
                IconButton(onClick = { Player.next() }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(28.dp)) }
                RepeatButton()
            }
            SeekBar(Modifier.fillMaxWidth())
        }
        // Right: DJ, EQ, volume, expand
        Row(Modifier.weight(0.3f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (Dj.active) Dj.switchItUp() else Dj.start() }) {
                Text("DJ", fontWeight = FontWeight.Black, color = if (Dj.active) Pink else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = {
                if (Video.enabled && Ui.showPlayer) Video.changeEnabled(false) else { Video.changeEnabled(true); Ui.showPlayer = true }
            }, enabled = Video.hasVideo(song)) {
                Icon(Icons.Rounded.OndemandVideo, "Video", tint = if (Video.enabled && Video.hasVideo(song)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { Ui.showEq = true }) {
                Icon(Icons.Rounded.Equalizer, "Equalizer", tint = if (AudioFx.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { Player.changeVolume(if (Player.volume > 0f) 0f else 0.8f) }) {
                Icon(if (Player.volume == 0f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, "Volume", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(value = Player.volume, onValueChange = { Player.changeVolume(it) }, modifier = Modifier.width(110.dp),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.2f)))
            IconButton(onClick = { Ui.showPlayer = !Ui.showPlayer }, enabled = song != null) {
                Icon(if (Ui.showPlayer) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull, "Now playing view", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Drag the cover right for the next song, left for the previous one. */
@Composable
private fun Modifier.dragToSkip(): Modifier {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    return this
        .graphicsLayer { translationX = offset.value }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    when {
                        offset.value > 120f -> Player.next()
                        offset.value < -120f -> Player.previous()
                    }
                    scope.launch { offset.animateTo(0f, spring()) }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
            ) { change, dx -> change.consume(); scope.launch { offset.snapTo(offset.value + dx) } }
        }
}

/** Full-window "Now playing" view with big art, lyrics-style DJ panel and the queue. */
@Composable
fun NowPlayingView() {
    val song = Player.current ?: return
    val tintTarget by rememberArtColor(song.thumbLarge.ifEmpty { song.thumb })
    val tint by animateColorAsState(tintTarget, label = "np")
    Row(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint, Color.Black))).padding(32.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = { Ui.showPlayer = false }) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(32.dp)) }
                Spacer(Modifier.weight(1f))
                if (Video.hasVideo(song)) SongVideoSwitch()
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { Ui.fullscreen = true }) { Icon(Icons.Rounded.Fullscreen, "Full screen") }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        songMenuItems(song).forEach { item -> DropdownMenuItem(text = { Text(item.label) }, onClick = { menu = false; item.onClick() }) }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (Video.enabled && Video.hasVideo(song) && !Ui.fullscreen)
                    VideoSurface(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .shadow(30.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)))
                else SongArt(song, Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true).dragToSkip().shadow(30.dp, RoundedCornerShape(12.dp)), RoundedCornerShape(12.dp), large = true)
            }
            Spacer(Modifier.height(24.dp))
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Text(song.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { Ui.openArtist(song.artist) })
                if (song.id in Player.smartAdded) Text("✦ Smart Shuffle pick", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (Dj.active || Dj.building) DjPanel()
                Spacer(Modifier.height(12.dp))
                SeekBar(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ShuffleButton()
                    IconButton(onClick = { Player.previous() }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(36.dp)) }
                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                        GradientPlayButton(72.dp, Player.isPlaying) { Player.toggle() }
                        if (Player.isBuffering) CircularProgressIndicator(Modifier.size(72.dp), color = Color.White, strokeWidth = 2.dp)
                    }
                    IconButton(onClick = { Player.next() }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(36.dp)) }
                    RepeatButton()
                }
            }
        }
        Spacer(Modifier.width(32.dp))
        // Up next
        Column(Modifier.width(360.dp).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(16.dp)) {
            Text("Up next", style = MaterialTheme.typography.titleLarge)
            if (Player.smartLoading) Text("Smart Shuffle is finding songs…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            val next = Player.upNext
            if (next.isEmpty()) Text("Nothing queued", color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn {
                itemsIndexed(next.take(50)) { _, s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SongArt(s, Modifier.size(40.dp), RoundedCornerShape(4.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((if (s.id in Player.smartAdded) "✦ " else "") + s.artist, style = MaterialTheme.typography.bodySmall,
                                color = if (s.id in Player.smartAdded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DjPanel() {
    Surface(color = Color.White.copy(alpha = 0.08f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(BrandBrush), contentAlignment = Alignment.Center) {
                Text("DJ", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(Dj.sectionTitle ?: "Audify DJ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text((if (Dj.speaking) "🔊 " else "") + (Dj.line ?: ""), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (Dj.building) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else TextButton(onClick = { Dj.switchItUp() }) { Text("Switch it up") }
            IconButton(onClick = { Dj.stop() }) { Icon(Icons.Rounded.Close, "Stop DJ", Modifier.size(18.dp)) }
        }
    }
}
