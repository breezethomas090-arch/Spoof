package com.audify.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

private data class TabSpec(val label: String, val icon: ImageVector)

@Composable
fun AppRoot() {
    if (!Ui.setupDone) {
        SetupScreen()
        return
    }
    val ctx = LocalContext.current
    val jobs by Downloads.jobs.collectAsStateWithLifecycle()
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { if (Ui.openCode(ctx, it)) Ui.showCodeDialog = false }
    }
    val tabs = listOf(
        TabSpec("Home", Icons.Rounded.Home),
        TabSpec("Search", Icons.Rounded.Search),
        TabSpec("Your Library", AppIcons.Library),
        TabSpec("Create", Icons.Rounded.Add),
    )

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column(Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f), Color.Black)))) {
                    if (PlayerConn.current != null) MiniPlayer()
                    NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                        if (Ui.section == Section.VIDEO) {
                            listOf(TabSpec("Home", Icons.Rounded.Home), TabSpec("Search", Icons.Rounded.Search), TabSpec("Your videos", VIcons.Video)).forEachIndexed { i, t ->
                                val vjobs = VideoLib.jobs.collectAsStateWithLifecycle().value
                                NavigationBarItem(
                                    selected = VideoState.tab == i,
                                    onClick = { VideoState.tab = i },
                                    icon = {
                                        if (i == 2 && vjobs.isNotEmpty()) BadgedBox(badge = { Badge { Text("${vjobs.size}") } }) { Icon(t.icon, contentDescription = null) }
                                        else Icon(t.icon, contentDescription = null)
                                    },
                                    label = { Text(t.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = Color.White, selectedTextColor = Color.White,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        indicatorColor = Color.Transparent,
                                    ),
                                )
                            }
                        } else tabs.forEachIndexed { i, t ->
                            NavigationBarItem(
                                selected = i < 3 && Ui.tab == i && Ui.detail == null,
                                onClick = {
                                    if (i == 3) {
                                        Ui.newPlaylistFor = emptyList()
                                    } else {
                                        Ui.tab = i
                                        Ui.detail = null
                                    }
                                },
                                icon = {
                                    if (i == 2 && jobs.isNotEmpty()) {
                                        BadgedBox(badge = { Badge { Text("${jobs.size}") } }) { Icon(t.icon, contentDescription = null) }
                                    } else {
                                        Icon(t.icon, contentDescription = null)
                                    }
                                },
                                label = { Text(t.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.White,
                                    selectedTextColor = Color.White,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }
            },
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
                val d = Ui.detail
                if (d == null || Ui.section == Section.VIDEO) {
                    SectionSwitch(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth())
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (Ui.section == Section.VIDEO) {
                        VideoContent()
                    } else if (d != null) {
                        DetailScreen(d)
                    } else {
                        when (Ui.tab) {
                            0 -> HomeScreen()
                            1 -> SearchScreen()
                            else -> LibraryScreen()
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = Ui.showPlayer && PlayerConn.current != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            if (VideoLib.isVideoItem(PlayerConn.current)) WatchScreen() else NowPlayingScreen()
        }

        // Spotify import progress
        val imp = Ui.importing
        AnimatedVisibility(visible = imp != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.padding(32.dp)) {
                Column(Modifier.padding(24.dp).width(260.dp)) {
                    Text("Importing playlist", style = MaterialTheme.typography.titleMedium)
                    Text(imp?.name ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Spacer(Modifier.height(16.dp))
                    if (imp != null && imp.total > 0) {
                        LinearProgressIndicator(progress = { imp.done.toFloat() / imp.total }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text("Finding songs: ${imp.done} of ${imp.total}", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }

        // "Opening…" overlay while a code is being looked up
        AnimatedVisibility(visible = Ui.busy != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Row(Modifier.padding(horizontal = 24.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(Ui.busy ?: "")
                }
            }
        }
    }

    BackHandler(enabled = Ui.showPlayer || (Ui.detail != null && Ui.section == Section.MUSIC)) {
        if (Ui.fullscreen) Ui.fullscreen = false else if (Ui.showPlayer) Ui.showPlayer = false else Ui.back()
    }
    LaunchedEffect(Ui.showPlayer) { if (!Ui.showPlayer) Ui.fullscreen = false }

    Ui.menu?.let { SongMenuSheet(it) }
    Ui.addToPlaylist?.let { AddToPlaylistSheet(it) }
    Ui.newPlaylistFor?.let { songs ->
        NameDialog("New playlist", "", "Create", onDismiss = { Ui.newPlaylistFor = null }) { name ->
            val p = Store.createPlaylist(name, songs)
            Ui.newPlaylistFor = null
            if (songs.isNotEmpty()) Ui.toast(ctx, "Added to ${p.name}")
            Ui.tab = 2
            Ui.detail = Detail.PlaylistView(p.id)
        }
    }
    Ui.share?.let { ShareDialog(it) }
    if (Ui.showSpotifyDialog) SpotifyImportDialog()
    if (Ui.showYtDialog) YtMusicImportDialog()
    if (Ui.showSettings) SettingsDialog()
    if (Ui.showEq) EqualizerSheet()
    if (Ui.showCodeDialog) {
        CodeDialog(onScan = {
            scanner.launch(
                ScanOptions()
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt("Scan an Audify QR code")
                    .setBeepEnabled(false)
                    .setOrientationLocked(false)
            )
        })
    }
}
