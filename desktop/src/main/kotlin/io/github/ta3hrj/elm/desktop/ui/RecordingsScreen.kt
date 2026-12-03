package io.github.ta3hrj.elm.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import io.github.ta3hrj.elm.core.tx
import io.github.ta3hrj.elm.desktop.AppState
import io.github.ta3hrj.elm.desktop.data.Recording
import io.github.ta3hrj.elm.desktop.data.Reminder
import java.text.SimpleDateFormat
import java.util.Date

/** Recordings (planned, running, finished) and the reminders that are waiting. */
@Composable
fun RecordingsScreen(state: AppState) {
    var deleting by remember { mutableStateOf<Recording?>(null) }
    val recordings = state.data.recordings
    val active = recordings.filter { it.active }.sortedBy { it.start }
    val finished = recordings.filter { !it.active }.sortedByDescending { it.start }
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tx("Kayıtlar", "Recordings"), style = MaterialTheme.typography.headlineSmall)
        val dir = state.recordingsDir()
        val free = runCatching { generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace }.getOrNull()
        Text(
            tx("Klasör: ", "Folder: ") + dir.path + (free?.let { tx("  ·  boş: ", "  ·  free: ") + size(it) } ?: ""),
            color = Muted, style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { state.openRecordingsFolder() }) { Text(tx("Klasörü aç", "Open the folder")) }
            OutlinedButton(onClick = {
                chooseFolder(dir)?.let { chosen -> state.updateSettings { it.copy(recordingsDir = chosen.path) } }
            }) { Text(tx("Klasörü değiştir…", "Change the folder…")) }
        }
        Text(
            tx(
                "Rehberde bir programa tıklayıp Kaydet'e basın, ya da bir kanala sağ tıklayıp Şimdi kaydet'i seçin. Planlanan kayıtlar için uygulama o saatte açık olmalı. Kayıt sağlayıcıdan ayrı bir bağlantı kullanır; hesabınız tek bağlantıya izin veriyorsa kayıt sırasında izleme takılabilir.",
                "Click a programme in the guide and press Record, or right-click a channel and choose Record now. For planned recordings the app must be open at the time. A recording uses its own connection to the provider; if your account allows only one, watching may stall while it records.",
            ),
            color = Muted, style = MaterialTheme.typography.bodySmall,
        )
        Section(tx("Planlanan ve süren", "Planned and running"))
        if (active.isEmpty()) Text(tx("Yok.", "None."), color = Muted)
        for (r in active) RecordingRow(state, r) {
            val running = r.state == Recording.RECORDING
            OutlinedButton(onClick = { state.stopRecording(r) }) { Text(if (running) tx("Durdur", "Stop") else tx("İptal", "Cancel")) }
        }
        Section(tx("Bitenler", "Finished"))
        if (finished.isEmpty()) Text(tx("Henüz kayıt yok.", "No recordings yet."), color = Muted)
        for (r in finished) RecordingRow(state, r) {
            if (r.state == Recording.DONE || (r.bytes > 0 && java.io.File(r.file).isFile)) Button(onClick = { state.playRecording(r) }) { Text(tx("İzle", "Play")) }
            TextButton(onClick = { deleting = r }) { Text(tx("Sil", "Delete")) }
        }
        Section(tx("Hatırlatmalar", "Reminders"))
        val reminders = state.data.reminders
        if (reminders.isEmpty()) Text(tx("Rehberde gelecek bir programa tıklayıp Hatırlat'a basın.", "Click a coming programme in the guide and press Remind."), color = Muted)
        for (r in reminders) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${r.channelName}  ·  ${when_(r.start)}", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { state.removeReminder(r) }) { Text(tx("Kaldır", "Remove")) }
            }
        }
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tx("Kaydı sil", "Delete the recording")) },
            text = {
                Text(
                    if (r.file.isNotEmpty() && java.io.File(r.file).isFile) tx("\"${r.title}\" dosyasıyla birlikte kalıcı olarak silinsin mi? Bu geri alınamaz.", "Delete \"${r.title}\" and its file for good? This cannot be undone.")
                    else tx("\"${r.title}\" listeden kaldırılsın mı?", "Remove \"${r.title}\" from the list?"),
                )
            },
            confirmButton = { Button(onClick = { state.deleteRecording(r, withFile = true); deleting = null }) { Text(tx("Sil", "Delete")) } },
            dismissButton = {
                Row {
                    if (r.file.isNotEmpty() && java.io.File(r.file).isFile) {
                        TextButton(onClick = { state.deleteRecording(r, withFile = false); deleting = null }) { Text(tx("Yalnızca listeden kaldır", "Only remove from the list")) }
                    }
                    TextButton(onClick = { deleting = null }) { Text(tx("Vazgeç", "Cancel")) }
                }
            },
        )
    }
}

@Composable
private fun RecordingRow(state: AppState, r: Recording, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val bytes = state.recordingBytes[r.id] ?: r.bytes
            val status = when (r.state) {
                Recording.SCHEDULED -> tx("Planlandı", "Planned")
                Recording.RECORDING -> tx("● Kaydediliyor", "● Recording") + "  " + size(bytes)
                Recording.DONE -> tx("Bitti", "Done") + "  " + size(bytes)
                Recording.CANCELLED -> tx("İptal edildi", "Cancelled")
                else -> tx("Olmadı", "Failed")
            }
            Text(
                "${r.channelName}  ·  ${when_(r.start)}–${hhmm(r.stop)}  ·  $status" + (r.error?.let { "  ·  $it" } ?: ""),
                color = if (r.state == Recording.RECORDING) Color(0xFFFF6B6B) else Muted,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(6.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
}

private fun when_(time: Long): String = SimpleDateFormat("dd.MM HH:mm").format(Date(time))

fun size(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "${bytes / 1024} KB"
}

private fun chooseFolder(start: java.io.File): java.io.File? {
    val chooser = javax.swing.JFileChooser(start.takeIf { it.isDirectory } ?: start.parentFile)
    chooser.fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
    chooser.dialogTitle = tx("Kayıt klasörü", "Recordings folder")
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** "Starts in a minute": a small window above everything, the player too. */
@Composable
fun ReminderWindow(state: AppState, r: Reminder) {
    DialogWindow(
        onCloseRequest = { state.dismissReminder() },
        state = rememberDialogState(size = DpSize(440.dp, 230.dp)),
        title = tx("Hatırlatma", "Reminder"),
        alwaysOnTop = true,
    ) {
        ElmTheme {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Background) {
                Column(Modifier.fillMaxSize().padding(20.dp)) {
                    Text("⏰ " + r.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Text(tx("${r.channelName} kanalında ${hhmm(r.start)}'de başlıyor.", "Starts at ${hhmm(r.start)} on ${r.channelName}."), color = Muted)
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { state.playReminder(r) }) { Text(tx("İzle", "Watch")) }
                        OutlinedButton(onClick = { state.dismissReminder() }) { Text(tx("Kapat", "Close")) }
                    }
                }
            }
        }
    }
}

