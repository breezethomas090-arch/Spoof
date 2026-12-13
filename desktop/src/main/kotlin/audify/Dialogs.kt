@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package audify

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.exp
import kotlin.math.ln

// ============================================================== file pickers

fun pickImage(title: String = "Choose an image"): File? {
    val fd = FileDialog(null as Frame?, title, FileDialog.LOAD)
    fd.file = "*.jpg;*.jpeg;*.png;*.bmp;*.gif"
    fd.isVisible = true
    return fd.file?.let { File(fd.directory, it) }
}

fun saveFile(title: String, name: String): File? {
    val fd = FileDialog(null as Frame?, title, FileDialog.SAVE)
    fd.file = name
    fd.isVisible = true
    return fd.file?.let { File(fd.directory, it) }
}

@Composable
private fun DialogCard(width: androidx.compose.ui.unit.Dp = 460.dp, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.width(width)) {
        Column(Modifier.padding(24.dp), content = content)
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, label: String = "Playlist name", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text(label) }) },
        confirmButton = { TextButton(onClick = { onConfirm(name) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AddToPlaylistDialog(songs: List<Song>) {
    val playlists by Store.playlists.collectAsState()
    Dialog(onDismissRequest = { Ui.addToPlaylist = null }) {
        DialogCard(400.dp) {
            Text("Add to playlist", style = MaterialTheme.typography.titleLarge)
            if (songs.size == 1) Text(songs.first().title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { LibRow({ IconTile(Icons.Rounded.Add, 48.dp) }, "New playlist", "") { Ui.addToPlaylist = null; Ui.newPlaylistFor = songs } }
                items(playlists, key = { it.id }) { p ->
                    LibRow({ PlaylistCover(p, 48.dp) }, p.name, "${p.songs.size} songs") {
                        Store.addToPlaylist(p.id, songs); Ui.toast("Added to ${p.name}"); Ui.addToPlaylist = null
                    }
                }
            }
        }
    }
}

// ============================================================== sharing

@Composable
fun ShareDialog(t: ShareTarget) {
    var themeIdx by remember { mutableIntStateOf(0) }
    val theme = QR_THEMES[themeIdx]
    val qr by produceState<BufferedImage?>(null, t.qrContent, themeIdx) {
        value = withContext(Dispatchers.Default) { runCatching { styledQr(t.qrContent, theme) }.getOrNull() }
    }
    Dialog(onDismissRequest = { Ui.share = null }) {
        DialogCard(420.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(t.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Box(Modifier.size(260.dp).clip(RoundedCornerShape(20.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                    val img = qr
                    if (img != null) Image(img.toComposeImageBitmap(), "Audify QR code", Modifier.fillMaxSize())
                    else CircularProgressIndicator(strokeWidth = 2.dp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QR_THEMES.forEachIndexed { i, th ->
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(th.start), Color(th.end))))
                            .then(if (i == themeIdx) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier).clickable { themeIdx = i })
                    }
                }
                Text(theme.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                if (t.code != null) {
                    Spacer(Modifier.height(12.dp))
                    Text("AUDIFY CODE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.code, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { Ui.copy(t.code) }) { Icon(Icons.Rounded.ContentCopy, "Copy code", Modifier.size(18.dp)) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("On a phone: Audify → Home → code icon → type the code or scan the QR.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { Ui.copy(t.shareText) }) { Text("Copy message") }
                    Button(onClick = {
                        val img = qr ?: return@Button
                        saveFile("Save QR code", "Audify - ${t.title.take(40)}.png")?.let { f ->
                            val out = if (f.extension.equals("png", true)) f else File(f.path + ".png")
                            ImageIO.write(img, "png", out); Ui.toast("Saved ${out.name}")
                        }
                    }) { Text("Save QR image") }
                }
            }
        }
    }
}

@Composable
fun CodeDialog() {
    var code by remember { mutableStateOf("") }
    fun submit() { if (code.isNotBlank() && Ui.openCode(code)) Ui.showCodeDialog = false }
    AlertDialog(
        onDismissRequest = { Ui.showCodeDialog = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = { Icon(Icons.Rounded.QrCode, null) },
        title = { Text("Open an Audify code") },
        text = {
            Column {
                Text("Paste an AU- code, a shared playlist link, or a YouTube / Spotify / SoundCloud link. Playlists shared from your phone land in Your Library.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(code, { code = it }, singleLine = true, placeholder = { Text("AU-… or link") },
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    val f = pickImage("Open a QR code picture") ?: return@OutlinedButton
                    val text = decodeQr(f)
                    if (text == null) Ui.toast("No QR code found in that picture") else { code = text; submit() }
                }) { Icon(Icons.Rounded.QrCode, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Read a QR code from a picture…") }
            }
        },
        confirmButton = { TextButton(onClick = { submit() }) { Text("Open") } },
        dismissButton = { TextButton(onClick = { Ui.showCodeDialog = false }) { Text("Cancel") } },
    )
}

// ============================================================== imports

@Composable
fun ImportDialog(spotify: Boolean) {
    var link by remember { mutableStateOf("") }
    val valid = if (spotify) SpotifyImport.isSpotifyLink(link) else YtMusicImport.hasPlaylist(link)
    val close = { if (spotify) Ui.showSpotifyDialog = false else Ui.showYtDialog = false }
    AlertDialog(
        onDismissRequest = close, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = { IconTile(Icons.Rounded.PlaylistAdd, 48.dp, if (spotify) SpotifyBrush else YtMusicBrush) },
        title = { Text(if (spotify) "Import from Spotify" else "Import from YouTube Music") },
        text = {
            Column {
                Text(
                    if (spotify) "In Spotify, right-click a playlist, album or song → Share → Copy link, then paste it here. Audify finds every song."
                    else "In YouTube Music, open a playlist or album, copy its link from the address bar or Share menu, and paste it here.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(link, { link = it }, singleLine = true, isError = link.isNotBlank() && !valid, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (spotify) "https://open.spotify.com/playlist/…" else "https://music.youtube.com/playlist?list=…") })
                Spacer(Modifier.height(8.dp))
                Text(
                    if (spotify) "Public playlists (up to 100 songs), albums and songs. Liked Songs is private, so copy those into a public playlist first."
                    else "Public and unlisted playlists (up to 1,000 songs) and albums. Liked Music is private, so copy it into a playlist first.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { if (spotify) SpotifyImport.start(link.trim()) else YtMusicImport.start(link.trim()); close() }) { Text("Import") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

// ============================================================== settings

@Composable
fun SettingsDialog() {
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(Prefs.quality) }
    var streamQ by remember { mutableStateOf(Prefs.streamQuality) }
    var keep by remember { mutableStateOf(Prefs.keepVideo) }
    var voice by remember { mutableStateOf(Prefs.djVoice) }
    var key by remember { mutableStateOf(Prefs.claudeKey) }
    var showKey by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { Ui.showSettings = false }) {
        DialogCard(560.dp) {
            Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState())) {
                Text("Settings", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                SettingLabel("EQUALIZER")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (AudioFx.enabled) "On · ${AudioFx.presetName}" else "Off", modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { Ui.showSettings = false; Ui.showEq = true }) { Text("Open equalizer") }
                }
                Sep()
                SettingLabel("STREAMING QUALITY")
                StreamQuality.entries.forEach { q -> Choice(q.label, q.detail, q == streamQ) { streamQ = q; Prefs.streamQuality = q; Streams.clear() } }
                Sep()
                SettingLabel("VIDEO QUALITY")
                var vh by remember { mutableStateOf(Prefs.videoHeight) }
                listOf(480 to "480p · lighter on slow PCs and connections", 720 to "720p · HD (recommended)", 1080 to "1080p · Full HD, needs a faster PC").forEach { (h, text) ->
                    Choice(text.substringBefore(" ·"), text.substringAfter("· "), vh == h) { vh = h; Prefs.videoHeight = h }
                }
                Sep()
                SettingLabel("DOWNLOAD QUALITY")
                Quality.entries.forEach { q -> Choice(q.label, q.detail, q == quality) { quality = q; Prefs.quality = q } }
                Toggle("Keep video too", "Also save the MP4 to Videos\\Audify", keep) { keep = it; Prefs.keepVideo = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Downloads are saved in ${Paths.music.absolutePath}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { runCatching { java.awt.Desktop.getDesktop().open(Paths.music) } }) { Text("Open folder") }
                }
                Sep()
                SettingLabel("DJ")
                Toggle("DJ talks out loud", "Uses Windows' built-in voice. Off = lines only show on screen", voice) { voice = it; Prefs.djVoice = it }
                Text("Optional: paste an Anthropic API key and Claude will write what the DJ says. Without one, the DJ uses built-in lines. The key stays on this PC.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(key, { key = it.trim(); Prefs.claudeKey = key }, singleLine = true, label = { Text("Anthropic API key (optional)") },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Sep()
                SettingLabel("YOUTUBE ENGINE")
                Text("If search, streaming or downloads stop working, YouTube has changed something. Updating yt-dlp fixes it. Audify also checks every 3 days.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(enabled = !updating, onClick = {
                        updating = true
                        scope.launch {
                            status = withContext(Dispatchers.IO) { runCatching { YtDlp.update { s -> status = s } }.getOrElse { "Update failed: " + shortError(it) } }
                            Streams.clear(); updating = false
                        }
                    }) { Text("Update yt-dlp") }
                    Spacer(Modifier.width(12.dp))
                    status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(18.dp); Spacer(Modifier.width(8.dp))
                    Text("Audify for Windows", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Button(onClick = { Ui.showSettings = false }) { Text("Done") }
                }
            }
        }
    }
}

@Composable private fun SettingLabel(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 6.dp))
@Composable private fun Sep() = HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun Choice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Toggle(title: String, detail: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}

// ============================================================== equalizer

@Composable
fun EqDialog() {
    Dialog(onDismissRequest = { Ui.showEq = false }) {
        DialogCard(560.dp) {
            Column(Modifier.heightIn(max = 660.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Equalizer", style = MaterialTheme.typography.headlineSmall)
                        Text(if (AudioFx.enabled) AudioFx.presetName else "Off", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = AudioFx.enabled, onCheckedChange = { AudioFx.turnOn(it) })
                }
                Spacer(Modifier.height(16.dp))
                EqCurve(Modifier.fillMaxWidth().height(120.dp))
                Spacer(Modifier.height(16.dp))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioFx.PRESETS.forEach { p -> Pill(p.name, AudioFx.enabled && AudioFx.presetName == p.name) { AudioFx.choosePreset(p) } }
                }
                Spacer(Modifier.height(12.dp))
                AudioFx.FREQS.indices.forEach { i ->
                    EqSlider(AudioFx.LABELS[i], AudioFx.gains[i], -AudioFx.MAX_DB..AudioFx.MAX_DB, "%+.1f dB".format(AudioFx.gains[i])) { AudioFx.setGain(i, it) }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                EqSlider("Bass boost", AudioFx.bassBoost.toFloat(), 0f..1000f, "${AudioFx.bassBoost / 10}%") { AudioFx.setBass(it.toInt()) }
                EqSlider("3D surround", AudioFx.surround.toFloat(), 0f..1000f, "${AudioFx.surround / 10}%") { AudioFx.changeSurround(it.toInt()) }
                EqSlider("Loudness", AudioFx.loudness.toFloat(), 0f..1000f, "+%.1f dB".format(AudioFx.loudness / 100f)) { AudioFx.changeLoudness(it.toInt()) }
                Row(Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { AudioFx.reset() }) { Text("Reset") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { Ui.showEq = false }) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun EqSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun EqCurve(modifier: Modifier) {
    val active = AudioFx.enabled
    @Suppress("UNUSED_VARIABLE") val g = AudioFx.gains
    val lineColor = if (active) Violet else MaterialTheme.colorScheme.outline
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        val w = size.width
        val h = size.height
        val mid = h / 2
        drawLine(grid, Offset(0f, mid), Offset(w, mid), strokeWidth = 2f)
        val path = Path()
        val minL = ln(20f)
        val maxL = ln(20000f)
        for (s in 0..100) {
            val x = w * s / 100
            val db = if (active) AudioFx.gainAt(exp(minL + (maxL - minL) * s / 100)) else 0f
            val y = mid - (db / AudioFx.MAX_DB) * (h / 2 - 8f)
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, lineColor, style = Stroke(width = 5f, cap = StrokeCap.Round))
    }
}

// ============================================================== first launch

/** Audify must download the latest yt-dlp before you can use it. */
@Composable
fun SetupScreen() {
    var attempt by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Getting things ready…") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        error = null
        val r = withContext(Dispatchers.IO) { runCatching { YtDlp.update { s -> status = s } } }
        r.onSuccess { Prefs.setupDone = true; Ui.setupDone = true; Library.refresh() }.onFailure { error = shortError(it) }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF241542), Color.Black))), contentAlignment = Alignment.Center) {
        Column(Modifier.width(460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoMark(84.dp)
            Spacer(Modifier.height(20.dp))
            Text("Welcome to Audify", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(8.dp))
            Text("Audify needs to download the latest version of its YouTube engine (yt-dlp) before you start. This only takes a moment.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            val err = error
            if (err == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth(0.8f))
                Spacer(Modifier.height(12.dp))
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("Setup failed", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Text("Check your internet connection, then try again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                Button(onClick = { attempt++ }) { Text("Try again") }
                if (YtDlp.ready) TextButton(onClick = { Ui.setupDone = true }) { Text("Skip for now") }
            }
        }
    }
}
