package io.github.ta3hrj.elm.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import io.github.ta3hrj.elm.core.Channel
import io.github.ta3hrj.elm.core.tx
import io.github.ta3hrj.elm.desktop.AppState
import io.github.ta3hrj.elm.desktop.MultiView
import io.github.ta3hrj.elm.desktop.Pane
import io.github.ta3hrj.elm.desktop.player.PlayerAction
import io.github.ta3hrj.elm.desktop.player.VideoPlayer
import io.github.ta3hrj.elm.desktop.player.Vlc
import io.github.ta3hrj.elm.desktop.player.VlcOptions

/** Several live channels at once; sound from the selected window. */
@Composable
fun MultiViewScreen(state: AppState) {
    val factory = Vlc.factory ?: return
    val mv = state.multiview ?: return
    // The pane being given a channel; -1 = a new pane.
    var picking by remember { mutableStateOf<Int?>(null) }
    val limit = state.content?.account?.maxConnections
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { state.multiview = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Kapat", "Close")) }
            Text(tx("Çoklu ekran", "Multi-view"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(16.dp))
            Text(
                tx("Her pencere ayrı bağlantı kullanır", "Each window uses its own connection") +
                    (limit?.let { tx(" (hesabınızın sınırı: $it)", " (your account allows $it)") } ?: "") +
                    tx(". Tıklanan pencerenin sesi gelir; çift tıklama tam ekran açar.", ". Sound comes from the window you click; a double click opens it full screen."),
                style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f), maxLines = 2,
            )
            if (!mv.full) OutlinedButton(onClick = { picking = -1 }) { Text(tx("Pencere ekle", "Add a window")) }
        }
        val cols = MultiView.columns(mv.panes.size)
        Column(Modifier.weight(1f).fillMaxWidth()) {
            for (row in mv.panes.chunked(cols)) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    for (pane in row) {
                        key(pane.id) {
                            val index = mv.panes.indexOf(pane)
                            PaneTile(
                                state, factory, pane,
                                selected = index == mv.selected,
                                audible = index == mv.audible,
                                kept = mv.audioPaneId == pane.id,
                                onPick = { picking = pane.id },
                                modifier = Modifier.weight(1f).fillMaxHeight().padding(1.dp),
                            )
                        }
                    }
                    if (row.size < cols) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    picking?.let { target ->
        ChannelPicker(state, onDismiss = { picking = null }) { ch ->
            picking = null
            state.multiview = state.multiview?.let { if (target == -1) it.add(ch) else it.replace(target, ch) }
            state.noteRecent(ch)
        }
    }
}

@Composable
private fun PaneTile(
    state: AppState,
    factory: uk.co.caprica.vlcj.factory.MediaPlayerFactory,
    pane: Pane,
    selected: Boolean,
    audible: Boolean,
    kept: Boolean,
    onPick: () -> Unit,
    modifier: Modifier,
) {
    fun select() {
        state.multiview = state.multiview?.select(pane.id)
    }
    fun full() {
        val ch = pane.channel ?: return
        state.playChannel(ch, state.visibleChannels())
    }
    val player = remember(pane.id) {
        VideoPlayer(
            factory,
            onAction = { if (it == PlayerAction.TOGGLE_FULLSCREEN) full() },
            onFinished = {},
            onFailed = {},
            onClick = { select() },
        )
    }
    DisposableEffect(player) { onDispose { player.release() } }
    fun start() {
        val ch = pane.channel ?: return
        val p = state.playlist ?: return
        player.play(ch.streamUrl, VlcOptions.forMedia(state.catalog.userAgent(p, ch), state.settings.networkCacheMs, true, 0, state.settings.hardwareDecoding))
    }
    LaunchedEffect(pane.channel?.streamUrl) { start() }
    LaunchedEffect(audible) { player.setMuted(!audible) }
    val status = player.status
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().background(if (selected) Accent.copy(alpha = 0.35f) else Panel).clickable { select() }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (if (audible) "🔊 " else "") + (pane.channel?.name ?: tx("Kanal seçilmedi", "No channel")) +
                    when {
                        status.error != null -> " · " + tx("açılamadı (bağlantı sınırı?)", "failed (connection limit?)")
                        pane.channel != null && !status.playing -> " · " + tx("yükleniyor…", "loading…")
                        else -> ""
                    },
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (status.error != null) TextButton(onClick = { start() }) { Text(tx("Yeniden dene", "Retry")) }
            TextButton(onClick = onPick) { Text(tx("Kanal", "Channel")) }
            if (pane.channel != null) TextButton(onClick = { full() }) { Text(tx("Tam ekran", "Full screen")) }
            TextButton(onClick = { state.multiview = state.multiview?.keepAudio(if (kept) null else pane.id) }) {
                Text(if (kept) tx("Ses: seçili", "Sound: selected") else tx("Sesi sabitle", "Keep sound"))
            }
            TextButton(onClick = { state.multiview = state.multiview?.remove(pane.id) }) { Text("✕") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (pane.channel == null) {
                Box(Modifier.fillMaxSize().clickable { onPick() }, contentAlignment = Alignment.Center) {
                    Text(tx("Kanal seçmek için tıklayın", "Click to choose a channel"), color = Muted)
                }
            } else {
                SwingPanel(background = Color.Black, factory = { player.component }, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/** A channel from the live list, searchable. A window of its own, so it shows above the video. */
@Composable
fun ChannelPicker(state: AppState, onDismiss: () -> Unit, onPick: (Channel) -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = remember(state.content) { state.visibleChannels() }
    val shown = remember(all, query) { AppState.filter(all, query) { it.name }.take(500) }
    DialogWindow(onCloseRequest = onDismiss, title = tx("Kanal seç", "Choose a channel"), state = rememberDialogState(size = DpSize(520.dp, 640.dp))) {
        ElmTheme {
            Surface(Modifier.fillMaxSize(), color = Background) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, label = { Text(tx("Ara", "Search")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyColumn(Modifier.weight(1f)) {
                        items(shown, key = { it.streamUrl + it.name }) { ch ->
                            Row(Modifier.fillMaxWidth().clickable { onPick(ch) }.padding(vertical = 6.dp, horizontal = 4.dp)) {
                                Text(ch.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ch.group, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(180.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text(tx("Vazgeç", "Cancel")) }
                    }
                }
            }
        }
    }
}
