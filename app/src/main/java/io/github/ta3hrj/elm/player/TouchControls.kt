package io.github.ta3hrj.elm.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.ta3hrj.elm.core.tx

/** What the on-screen buttons of the live player do; each is the same action as the remote's key. */
internal class LiveTouchActions(
    val back: () -> Unit,
    val previousChannel: () -> Unit,
    val channelList: () -> Unit,
    val options: () -> Unit,
    /** -1: the channel above in the list (Up on the remote), +1: the one below. */
    val zap: (Int) -> Unit,
    /** -1: 10 seconds back in the live buffer, +1: 10 seconds forward. */
    val seek: (Int) -> Unit,
    val playPause: () -> Unit,
)

/**
 * The live player's buttons on phones and tablets: a tap on the picture shows them, they go away by themselves.
 * Only the buttons take touches; a touch beside them reaches the player's gestures (swipes, double tap).
 * [title] (number and name) and [now] (what is on) stand in for the info bar, which would lie under the buttons.
 */
@Composable
internal fun LiveTouchControls(title: String, now: String, paused: Boolean, actions: LiveTouchActions) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Upright phone: the channel buttons go below the middle row, which fills the width.
        val narrow = maxWidth < 600.dp
        TopBar(actions.back, title, now) {
            RoundButton(Icons.Filled.History, tx("Önceki kanal", "Previous channel"), onClick = actions.previousChannel)
            RoundButton(Icons.AutoMirrored.Filled.FormatListBulleted, tx("Kanal listesi", "Channel list"), onClick = actions.channelList)
            RoundButton(Icons.Filled.MoreVert, tx("Seçenekler", "Options"), onClick = actions.options)
        }
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(Icons.Filled.Replay10, tx("10 sn geri", "Back 10 seconds"), size = 56.dp) { actions.seek(-1) }
            RoundButton(
                if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                if (paused) tx("Devam", "Play") else tx("Duraklat", "Pause"),
                size = 72.dp,
                onClick = actions.playPause,
            )
            RoundButton(Icons.Filled.Forward10, tx("10 sn ileri", "Forward 10 seconds"), size = 56.dp) { actions.seek(+1) }
        }
        Column(
            Modifier
                .align(if (narrow) Alignment.BottomEnd else Alignment.CenterEnd)
                .systemBarsPadding()
                .padding(end = 16.dp, bottom = if (narrow) 24.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            RoundButton(Icons.Filled.KeyboardArrowUp, tx("Üstteki kanal", "Channel above"), size = 56.dp) { actions.zap(-1) }
            RoundButton(Icons.Filled.KeyboardArrowDown, tx("Alttaki kanal", "Channel below"), size = 56.dp) { actions.zap(+1) }
        }
    }
}

/** Films and episodes keep the player's own controls; this adds back and the options above them. */
@Composable
internal fun MediaTouchControls(back: () -> Unit, options: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        TopBar(back, title = "", now = "") {
            RoundButton(Icons.Filled.MoreVert, tx("Seçenekler", "Options"), onClick = options)
        }
    }
}

@Composable
private fun TopBar(back: () -> Unit, title: String, now: String, actions: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
            .systemBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RoundButton(Icons.AutoMirrored.Filled.ArrowBack, tx("Geri", "Back"), onClick = back)
        Column(Modifier.weight(1f)) {
            if (title.isNotEmpty()) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now.isNotEmpty()) {
                Text(now, color = Color(0xFFB8C2D0), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, size: Dp = 48.dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0x99101620))
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}
