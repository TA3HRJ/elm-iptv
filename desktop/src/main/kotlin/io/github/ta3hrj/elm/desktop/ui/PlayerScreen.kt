package io.github.ta3hrj.elm.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import io.github.ta3hrj.elm.core.tx
import io.github.ta3hrj.elm.desktop.AppState
import io.github.ta3hrj.elm.desktop.PlayRequest
import io.github.ta3hrj.elm.desktop.player.PlayerAction
import io.github.ta3hrj.elm.desktop.player.PlayerKeys
import io.github.ta3hrj.elm.desktop.player.ReconnectPolicy
import io.github.ta3hrj.elm.desktop.player.Track
import io.github.ta3hrj.elm.desktop.player.Vlc
import io.github.ta3hrj.elm.desktop.player.VideoPlayer
import io.github.ta3hrj.elm.desktop.player.VlcOptions
import io.github.ta3hrj.elm.desktop.player.formatTime
import io.github.ta3hrj.elm.desktop.player.AUDIO_DELAY_MAX_MS
import io.github.ta3hrj.elm.desktop.player.AUDIO_DELAY_STEP_MS
import io.github.ta3hrj.elm.desktop.player.IdleWatch
import io.github.ta3hrj.elm.desktop.player.PLAYBACK_SPEEDS
import io.github.ta3hrj.elm.desktop.player.PictureMode
import io.github.ta3hrj.elm.desktop.player.audioDelayLabel
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(state: AppState, request: PlayRequest, window: WindowState) {
    val factory = Vlc.factory ?: return
    val scope = rememberCoroutineScope()
    var index by remember(request) { mutableIntStateOf(request.index) }
    var previous by remember(request) { mutableIntStateOf(-1) }
    var panelOpen by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val reconnect = remember(request) { ReconnectPolicy() }
    var retryJob by remember { mutableStateOf<Job?>(null) }
    val placementBefore = remember { window.placement }
    val fullscreen = window.placement == WindowPlacement.Fullscreen
    val channel = if (request.live) request.channels.getOrNull(index) else null
    // Sleep timer: when the player closes by itself (0 = off).
    var sleepAt by remember { mutableLongStateOf(0L) }
    // "Are you still there?"
    var lastInputAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var askedAt by remember { mutableLongStateOf(0L) }
    var idleStopped by remember { mutableStateOf(false) }
    fun touched() {
        lastInputAt = System.currentTimeMillis()
    }

    lateinit var player: VideoPlayer
    fun start() {
        val p = state.playlist
        // Read now, not when this screen was first drawn: the callbacks below outlive that moment.
        val current = if (request.live) request.channels.getOrNull(index) else null
        val url = current?.streamUrl ?: request.url
        val ua = if (current != null && p != null) state.catalog.userAgent(p, current) else request.userAgent
        player.play(url, VlcOptions.forMedia(ua, state.settings.networkCacheMs, request.live, if (current == null) request.startMs else 0, state.settings.hardwareDecoding))
    }

    fun close() {
        if (window.placement == WindowPlacement.Fullscreen) window.placement = placementBefore
        state.playing = null
    }

    fun zap(to: Int) {
        val list = request.channels
        if (list.size < 2) return
        previous = index
        index = (to + list.size) % list.size
        list.getOrNull(index)?.let { state.noteRecent(it) }
    }

    fun resumeAfterIdle() {
        idleStopped = false
        note = null
        if (request.live) start() else player.togglePause()
    }

    fun act(action: PlayerAction) {
        touched()
        when (action) {
            PlayerAction.TOGGLE_PAUSE -> if (idleStopped) resumeAfterIdle() else player.togglePause()
            PlayerAction.TOGGLE_FULLSCREEN -> window.placement = if (window.placement == WindowPlacement.Fullscreen) placementBefore.takeIf { it != WindowPlacement.Fullscreen } ?: WindowPlacement.Floating else WindowPlacement.Fullscreen
            PlayerAction.EXIT -> if (window.placement == WindowPlacement.Fullscreen) window.placement = placementBefore.takeIf { it != WindowPlacement.Fullscreen } ?: WindowPlacement.Floating else close()
            PlayerAction.NEXT_CHANNEL -> if (request.live) zap(index + 1)
            PlayerAction.PREVIOUS_CHANNEL -> if (request.live) zap(index - 1)
            PlayerAction.LAST_CHANNEL -> if (request.live && previous >= 0) zap(previous)
            PlayerAction.SEEK_BACK -> player.seekBy(-10_000)
            PlayerAction.SEEK_FORWARD -> player.seekBy(10_000)
            PlayerAction.VOLUME_UP -> setVolume(state, player, player.status.volume + 5)
            PlayerAction.VOLUME_DOWN -> setVolume(state, player, player.status.volume - 5)
            PlayerAction.MUTE -> player.toggleMute()
            PlayerAction.CHANNEL_LIST -> if (request.live) panelOpen = !panelOpen
        }
    }

    player = remember(request) {
        VideoPlayer(
            factory,
            onAction = { act(it) },
            onFinished = {
                if (request.live) {
                    // A live stream does not end: the connection dropped. Try again a few times.
                    retryJob?.cancel()
                    val delayMs = reconnect.nextDelayMs()
                    if (delayMs == null) note = tx("Yayın kesildi.", "The stream stopped.") else retryJob = scope.launch {
                        note = tx("Yeniden bağlanılıyor…", "Reconnecting…")
                        delay(delayMs)
                        start()
                    }
                } else {
                    request.resumeKey?.let { state.saveResume(it, player.status.lengthMs, player.status.lengthMs) }
                    close()
                }
            },
            onFailed = {
                if (request.live) {
                    retryJob?.cancel()
                    val delayMs = reconnect.nextDelayMs() ?: return@VideoPlayer
                    retryJob = scope.launch { delay(delayMs); start() }
                }
            },
            onInput = { touched() },
        ).also {
            it.audioDelayMs = state.settings.audioDelayMs
            it.pictureMode = PictureMode.of(state.settings.pictureMode)
        }
    }
    LaunchedEffect(sleepAt) {
        if (sleepAt == 0L) return@LaunchedEffect
        delay((sleepAt - System.currentTimeMillis() - 60_000).coerceAtLeast(0))
        note = tx("Uyku zamanlayıcısı: 1 dakika sonra kapanacak", "Sleep timer: closing in 1 minute")
        delay((sleepAt - System.currentTimeMillis()).coerceAtLeast(0))
        state.message = tx("Uyku zamanlayıcısı oynatmayı kapattı.", "The sleep timer closed the player.")
        close()
    }
    LaunchedEffect(request, state.settings.idleHours) {
        val watch = IdleWatch(state.settings.idleHours * 3_600_000L)
        while (true) {
            delay(5_000)
            val now = System.currentTimeMillis()
            // Playing again some other way (another channel from the list): watch again.
            if (idleStopped && player.status.playing) idleStopped = false
            if (askedAt == 0L && !idleStopped && watch.shouldAsk(lastInputAt, now, player.status.playing)) askedAt = now
            if (askedAt != 0L && watch.secondsLeft(askedAt, now) == 0) {
                askedAt = 0L
                idleStopped = true
                // Live: the connection is closed (it costs the provider a slot); films keep their place.
                if (request.live) { retryJob?.cancel(); player.stop() } else player.pause()
                note = tx("Uzun süre işlem yapılmadığı için durduruldu. Devam: Boşluk veya ▶", "Stopped after a long time without use. Resume: Space or ▶")
            }
        }
    }
    if (askedAt != 0L) {
        StillThereDialog(askedAt, IdleWatch(state.settings.idleHours * 3_600_000L)) {
            askedAt = 0L
            touched()
        }
    }
    val status = player.status
    LaunchedEffect(status.playing) {
        if (status.playing) {
            reconnect.onPlaying()
            note = null
        }
    }
    LaunchedEffect(request, index) {
        retryJob?.cancel()
        player.setVolume(state.settings.volume)
        start()
    }
    DisposableEffect(request) {
        onDispose {
            retryJob?.cancel()
            request.resumeKey?.let { key -> runCatching { state.saveResume(key, player.timeMs(), player.status.lengthMs) } }
            player.release()
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxSize().background(Color.Black)
            // Any mouse use on the controls counts as someone being there.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        touched()
                    }
                }
            }
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val awt = event.nativeKeyEvent as? java.awt.event.KeyEvent ?: return@onKeyEvent false
                PlayerKeys.action(awt.keyCode, awt.modifiersEx)?.let { act(it); true } ?: false
            },
    ) {
        if (!fullscreen) {
            Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tx("Geri (Esc)", "Back (Esc)")) }
                Column(Modifier.weight(1f)) {
                    val title = channel?.let { listOfNotNull(it.number, it.name).joinToString("  ") } ?: request.title
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = channel?.let { c ->
                        val now = System.currentTimeMillis()
                        listOfNotNull(
                            state.guide.now(c.streamUrl, now)?.let { "${hhmm(it.start)} ${it.title}" },
                            state.guide.next(c.streamUrl, now)?.let { tx("Sonra: ", "Next: ") + "${hhmm(it.start)} ${it.title}" },
                        ).joinToString("   ·   ").ifEmpty { c.group }
                    } ?: request.subtitle
                    sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                (note ?: status.error)?.let { Text(it, color = Color(0xFFFFC857), style = MaterialTheme.typography.bodySmall) }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                SwingPanel(background = Color.Black, factory = { player.component }, modifier = Modifier.fillMaxSize())
            }
            if (panelOpen && request.live && !fullscreen) {
                SidePanel(Modifier.width(300.dp)) {
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
                    LazyColumn(state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                        itemsIndexed(request.channels, key = { _, c -> c.streamUrl }) { i, c ->
                            GroupRow(listOfNotNull(c.number, c.name).joinToString("  "), null, selected = i == index) { zap(i) }
                        }
                    }
                }
            }
        }
        if (!fullscreen) {
            Controls(
                state, request, player, status, ::act,
                onPanel = { panelOpen = !panelOpen },
                sleepAt = sleepAt,
                onSleep = { minutes ->
                    sleepAt = if (minutes == 0) 0L else System.currentTimeMillis() + minutes * 60_000L
                    if (minutes == 0) note = null
                },
            )
        }
    }
}

/** "Are you still there?" in a window of its own, so it shows above the video. */
@Composable
private fun StillThereDialog(askedAt: Long, watch: IdleWatch, onAnswer: () -> Unit) {
    var left by remember(askedAt) { mutableIntStateOf(watch.secondsLeft(askedAt, System.currentTimeMillis())) }
    LaunchedEffect(askedAt) {
        while (true) {
            left = watch.secondsLeft(askedAt, System.currentTimeMillis())
            delay(1_000)
        }
    }
    DialogWindow(
        onCloseRequest = onAnswer,
        state = rememberDialogState(size = androidx.compose.ui.unit.DpSize(420.dp, 220.dp)),
        title = "ELM IPTV",
        alwaysOnTop = true,
        onPreviewKeyEvent = { if (it.type == KeyEventType.KeyDown) { onAnswer(); true } else false },
    ) {
        ElmTheme {
            Column(Modifier.fillMaxSize().padding(24.dp)) {
                Text(tx("Orada mısınız?", "Are you still there?"), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.padding(6.dp))
                Text(
                    tx("Yayın %d:%02d sonra durdurulacak.", "The stream stops in %d:%02d.").format(left / 60, left % 60),
                    color = Muted,
                )
                Spacer(Modifier.weight(1f))
                Button(onClick = onAnswer) { Text(tx("İzlemeye devam", "Keep watching")) }
            }
        }
    }
}

private fun setVolume(state: AppState, player: VideoPlayer, volume: Int) {
    val v = volume.coerceIn(0, 150)
    player.setVolume(v)
    state.updateSettings { it.copy(volume = v) }
}

@Composable
private fun Controls(
    state: AppState,
    request: PlayRequest,
    player: VideoPlayer,
    status: io.github.ta3hrj.elm.desktop.player.PlayerStatus,
    act: (PlayerAction) -> Unit,
    onPanel: () -> Unit,
    sleepAt: Long,
    onSleep: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (!request.live && status.lengthMs > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(status.timeMs), style = MaterialTheme.typography.labelSmall, color = Muted)
                Slider(
                    value = (status.timeMs.toFloat() / status.lengthMs).coerceIn(0f, 1f),
                    onValueChange = { player.seekTo((it * status.lengthMs).toLong()) },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(formatTime(status.lengthMs), style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (request.live) IconButton(onClick = { act(PlayerAction.PREVIOUS_CHANNEL) }) { Icon(Icons.Filled.SkipPrevious, tx("Önceki kanal", "Previous channel")) }
            IconButton(onClick = { act(PlayerAction.TOGGLE_PAUSE) }) {
                Icon(if (status.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, tx("Duraklat / oynat", "Pause / play"))
            }
            if (request.live) IconButton(onClick = { act(PlayerAction.NEXT_CHANNEL) }) { Icon(Icons.Filled.SkipNext, tx("Sonraki kanal", "Next channel")) }
            if (status.buffering in 0.1f..99.9f) Text(tx("Yükleniyor %${status.buffering.toInt()}", "Loading ${status.buffering.toInt()}%"), color = Muted, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            TrackMenu(Icons.Filled.Audiotrack, tx("Ses", "Audio"), { player.audioTracks() }, { player.audioTrack() }, player::setAudioTrack)
            TrackMenu(Icons.Filled.Subtitles, tx("Altyazı", "Subtitles"), { player.subtitleTracks() }, { player.subtitleTrack() }, player::setSubtitleTrack)
            IconButton(onClick = { act(PlayerAction.MUTE) }) {
                Icon(if (status.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, tx("Sessiz (M)", "Mute (M)"))
            }
            Slider(
                value = status.volume / 150f,
                onValueChange = { setVolume(state, player, (it * 150).toInt()) },
                modifier = Modifier.width(120.dp),
            )
            OptionsMenu(state, request, player, sleepAt, onSleep)
            if (request.live) IconButton(onClick = onPanel) { Icon(Icons.AutoMirrored.Filled.List, tx("Kanal listesi (L)", "Channel list (L)")) }
            IconButton(onClick = { act(PlayerAction.TOGGLE_FULLSCREEN) }) { Icon(Icons.Filled.Fullscreen, tx("Tam ekran (F)", "Full screen (F)")) }
        }
    }
}

/** Picture, speed (films), sound delay and the sleep timer, as in the TV's Menu. */
@Composable
private fun OptionsMenu(state: AppState, request: PlayRequest, player: VideoPlayer, sleepAt: Long, onSleep: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var delayMs by remember { mutableIntStateOf(player.audioDelayMs) }
    var mode by remember { mutableStateOf(player.pictureMode) }
    var speed by remember(request) { mutableStateOf(player.rate) }
    fun check(on: Boolean) = if (on) "✓ " else "   "
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.Tune, tx("Seçenekler", "Options")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuHeader(tx("Görüntü", "Picture"))
            for ((m, label) in listOf(PictureMode.FIT to tx("Sığdır", "Fit"), PictureMode.FILL to tx("Doldur (kırp)", "Fill (crop)"), PictureMode.STRETCH to tx("Uzat", "Stretch"))) {
                DropdownMenuItem(text = { Text(check(mode == m) + label) }, onClick = {
                    mode = m
                    player.pictureMode = m
                    state.updateSettings { it.copy(pictureMode = m.key) }
                })
            }
            if (!request.live) {
                HorizontalDivider()
                MenuHeader(tx("Oynatma hızı", "Playback speed"))
                for (s in PLAYBACK_SPEEDS) {
                    DropdownMenuItem(text = { Text(check(speed == s) + if (s == 1f) tx("Normal", "Normal") else "${s}x") }, onClick = {
                        speed = s
                        player.rate = s
                    })
                }
            }
            HorizontalDivider()
            MenuHeader(tx("Ses gecikmesi: ", "Sound delay: ") + audioDelayLabel(delayMs))
            fun setDelay(ms: Int) {
                delayMs = ms.coerceIn(-AUDIO_DELAY_MAX_MS, AUDIO_DELAY_MAX_MS)
                player.audioDelayMs = delayMs
                state.updateSettings { it.copy(audioDelayMs = delayMs) }
            }
            DropdownMenuItem(text = { Text(tx("   Ses erken: −$AUDIO_DELAY_STEP_MS ms", "   Sound earlier: −$AUDIO_DELAY_STEP_MS ms")) }, onClick = { setDelay(delayMs - AUDIO_DELAY_STEP_MS) })
            DropdownMenuItem(text = { Text(tx("   Ses geç: +$AUDIO_DELAY_STEP_MS ms", "   Sound later: +$AUDIO_DELAY_STEP_MS ms")) }, onClick = { setDelay(delayMs + AUDIO_DELAY_STEP_MS) })
            if (delayMs != 0) DropdownMenuItem(text = { Text(tx("   Sıfırla", "   Reset")) }, onClick = { setDelay(0) })
            HorizontalDivider()
            val left = if (sleepAt > 0) ((sleepAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1) else 0
            MenuHeader(tx("Uyku zamanlayıcısı", "Sleep timer") + if (sleepAt > 0) tx(" ($left dk kaldı)", " ($left min left)") else "")
            for (minutes in listOf(0, 15, 30, 45, 60, 90, 120)) {
                val label = if (minutes == 0) tx("Kapalı", "Off") else tx("$minutes dk", "$minutes min")
                DropdownMenuItem(text = { Text(check(minutes == 0 && sleepAt == 0L) + label) }, onClick = { onSleep(minutes); open = false })
            }
        }
    }
}

@Composable
private fun MenuHeader(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
private fun TrackMenu(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tracks: () -> List<Track>, current: () -> Int, select: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(icon, label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val list = runCatching { tracks() }.getOrDefault(emptyList())
            val selected = runCatching { current() }.getOrDefault(-1)
            if (list.isEmpty()) DropdownMenuItem(text = { Text(tx("Seçenek yok", "None available")) }, onClick = { open = false })
            for (t in list) {
                DropdownMenuItem(text = { Text((if (t.id == selected) "✓ " else "   ") + t.name) }, onClick = { select(t.id); open = false })
            }
        }
    }
}
