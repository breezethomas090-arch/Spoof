package audify

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade
import kotlin.concurrent.thread

fun main() {
    Prefs.quality // load settings
    Store.init()
    Profile.init()
    AudioFx.init()
    VideoLib.init()
    Ui.setupDone = Prefs.setupDone && YtDlp.ready
    thread(isDaemon = true, name = "startup") {
        Library.refresh()
        // Keep yt-dlp fresh: check every 3 days
        if (Ui.setupDone && System.currentTimeMillis() - Prefs.lastUpdateCheck > 3L * 24 * 60 * 60 * 1000) runCatching { YtDlp.update() }
    }
    application {
        val state = remember { WindowState(size = DpSize(1300.dp, 840.dp)) }
        var before by remember { mutableStateOf(WindowPlacement.Floating) }
        LaunchedEffect(Ui.fullscreen) {
            if (Ui.fullscreen) { if (state.placement != WindowPlacement.Fullscreen) before = state.placement; state.placement = WindowPlacement.Fullscreen }
            else if (state.placement == WindowPlacement.Fullscreen) state.placement = before
        }
        Window(
            onCloseRequest = ::exitApplication,
            state = state,
            title = Player.current?.let { "${it.title} · ${it.artist}" } ?: "Audify",
            icon = painterResource("audify.png"),
            onKeyEvent = { e ->
                // Space = play/pause (when you're not typing), media keys, Esc = back
                if (e.type != KeyEventType.KeyDown) return@Window false
                when (e.key) {
                    Key.Spacebar, Key.MediaPlayPause -> { Player.toggle(); true }
                    Key.MediaNext -> { Player.next(); true }
                    Key.MediaPrevious -> { Player.previous(); true }
                    Key.Escape -> { if (Ui.fullscreen) Ui.fullscreen = false else if (Ui.showPlayer) Ui.showPlayer = false else Ui.back(); true }
                    Key.F, Key.F11 -> if (Player.current != null && (Ui.showPlayer || Ui.fullscreen || e.key == Key.F11)) { Ui.fullscreen = !Ui.fullscreen; true } else false
                    Key.DirectionLeft -> if (Ui.showPlayer || Ui.fullscreen) { Player.seekTo(Player.position - 5000); true } else false
                    Key.DirectionRight -> if (Ui.showPlayer || Ui.fullscreen) { Player.seekTo(Player.position + 5000); true } else false
                    else -> false
                }
            },
        ) {
            setSingletonImageLoaderFactory { ctx -> ImageLoader.Builder(ctx).crossfade(true).build() }
            AudifyTheme {
                Surface(color = Color.Black) {
                    if (!Ui.setupDone) SetupScreen() else AppLayout()
                }
            }
        }
    }
}

@Composable
private fun AppLayout() {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).padding(8.dp)) {
                Sidebar()
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Panel)) {
                    val d = Ui.detail
                    if (Ui.section == Section.VIDEO) VideoContent()
                    else if (d != null) DetailPage(d)
                    else when (Ui.tab) {
                        0 -> HomePage()
                        1 -> SearchPage()
                        else -> LibraryPage()
                    }
                }
            }
            PlayerBar()
        }

        AnimatedVisibility(Ui.showPlayer && Player.current != null, enter = slideInVertically { it }, exit = slideOutVertically { it },
            modifier = Modifier.padding(bottom = 88.dp)) { if (VideoLib.isVideo(Player.current)) WatchView() else NowPlayingView() }

        if (Ui.fullscreen && Player.current != null) FullscreenVideo()

        // Messages and progress
        AnimatedVisibility(Ui.message != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp)) {
            Surface(shape = RoundedCornerShape(8.dp), color = Color.White) {
                Text(Ui.message ?: "", color = Color.Black, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
            }
        }
        val imp = Ui.importing
        val busy = Ui.busy
        if (imp != null || busy != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.align(Alignment.Center)) {
                Column(Modifier.padding(24.dp).width(300.dp)) {
                    Text(if (imp != null) "Importing playlist" else busy ?: "", style = MaterialTheme.typography.titleMedium)
                    if (imp != null) Text(imp.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Spacer(Modifier.height(16.dp))
                    if (imp != null && imp.total > 0) {
                        LinearProgressIndicator(progress = { imp.done.toFloat() / imp.total }, modifier = Modifier.fillMaxWidth())
                        Text("Finding songs: ${imp.done} of ${imp.total}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    } else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }

    Ui.addToPlaylist?.let { AddToPlaylistDialog(it) }
    Ui.newPlaylistFor?.let { songs ->
        NameDialog("New playlist", "", "Create", onDismiss = { Ui.newPlaylistFor = null }) { name ->
            val p = Store.createPlaylist(name, songs)
            Ui.newPlaylistFor = null
            if (songs.isNotEmpty()) Ui.toast("Added to ${p.name}")
            Ui.detail = Detail.PlaylistView(p.id)
        }
    }
    Ui.share?.let { ShareDialog(it) }
    if (Ui.showSettings) SettingsDialog()
    if (Ui.showEq) EqDialog()
    if (Ui.showCodeDialog) CodeDialog()
    if (Ui.showSpotifyDialog) ImportDialog(spotify = true)
    if (Ui.showYtDialog) ImportDialog(spotify = false)
}

@Composable
private fun Sidebar() {
    val playlists by Store.playlists.collectAsState()
    val liked by Store.liked.collectAsState()
    val tracks by Library.tracks.collectAsState()
    val jobs by Downloads.jobs.collectAsState()
    Column(Modifier.width(280.dp).fillMaxHeight()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel).padding(12.dp)) {
            Wordmark(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 12.dp))
            SectionSwitch()
            Spacer(Modifier.height(8.dp))
            if (Ui.section == Section.VIDEO) VideoSidebarNav() else {
            NavItem(Icons.Rounded.Home, "Home", Ui.tab == 0 && Ui.detail == null) { Ui.tab = 0; Ui.detail = null }
            NavItem(Icons.Rounded.Search, "Search", Ui.tab == 1 && Ui.detail == null) { Ui.tab = 1; Ui.detail = null }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (Ui.section == Section.VIDEO) {
            Column(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(Panel).padding(12.dp)) {
                VideoSidebarLibrary(Modifier.weight(1f))
                ProfileRow()
            }
            return@Column
        }
        Column(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(Panel).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NavItem(Icons.Rounded.LibraryMusic, "Your Library", Ui.tab == 2 && Ui.detail == null, Modifier.weight(1f)) { Ui.tab = 2; Ui.detail = null }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.Add, "Create") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("New playlist") }, onClick = { menu = false; Ui.newPlaylistFor = emptyList() })
                        DropdownMenuItem(text = { Text("Import from Spotify") }, onClick = { menu = false; Ui.showSpotifyDialog = true })
                        DropdownMenuItem(text = { Text("Import from YouTube Music") }, onClick = { menu = false; Ui.showYtDialog = true })
                        DropdownMenuItem(text = { Text("Open video file…") }, onClick = { menu = false; Video.openFiles() })
                        DropdownMenuItem(text = { Text("Open an Audify code…") }, onClick = { menu = false; Ui.showCodeDialog = true })
                    }
                }
            }
            if (jobs.isNotEmpty()) Text("Downloading ${jobs.size}…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp, bottom = 4.dp).clickable { Ui.tab = 2; Ui.detail = null })
            LazyColumn(Modifier.weight(1f)) {
                item { SideRow({ IconTile(Icons.Rounded.Favorite, 44.dp, BrandBrush) }, "Liked Songs", "Playlist · ${liked.size} songs", Ui.detail == Detail.Liked) { Ui.detail = null; Ui.detail = Detail.Liked } }
                item { SideRow({ IconTile(Icons.Rounded.DownloadDone, 44.dp, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF0F766E)))) }, "Downloads", "${tracks.size} songs", Ui.detail == Detail.Downloaded) { Ui.detail = null; Ui.detail = Detail.Downloaded } }
                items(playlists, key = { it.id }) { p ->
                    SideRow({ PlaylistCover(p, 44.dp) }, p.name, "Playlist · ${p.owner ?: Profile.name}", (Ui.detail as? Detail.PlaylistView)?.id == p.id) {
                        Ui.detail = null; Ui.detail = Detail.PlaylistView(p.id)
                    }
                }
            }
            ProfileRow()
        }
    }
}

@Composable
private fun ProfileRow() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).clickable { Ui.section = Section.MUSIC; Ui.detail = Detail.Account }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(32.dp)
            Spacer(Modifier.width(10.dp))
            Text(Profile.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { Ui.showCodeDialog = true }) { Icon(Icons.Rounded.QrCode, "Audify code", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        IconButton(onClick = { Ui.showSettings = true }) { Icon(Icons.Rounded.Settings, "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SideRow(tile: @Composable () -> Unit, title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (selected) Color.White.copy(alpha = 0.1f) else Color.Transparent)
            .clickable(onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tile()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (selected) MaterialTheme.colorScheme.primary else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
