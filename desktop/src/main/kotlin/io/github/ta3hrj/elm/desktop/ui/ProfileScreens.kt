package io.github.ta3hrj.elm.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ta3hrj.elm.core.tx
import io.github.ta3hrj.elm.desktop.AppState
import io.github.ta3hrj.elm.desktop.data.Pin
import io.github.ta3hrj.elm.desktop.data.Profile

/** Four digits. [onPin] returns null when right (the dialog closes) or what to say. */
@Composable
fun PinDialog(title: String, onDismiss: () -> Unit, onPin: (String) -> String?) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit() {
        error = onPin(pin)
        pin = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    pin,
                    { v -> pin = v.filter { it.isDigit() }.take(Pin.LENGTH); if (pin.length == Pin.LENGTH) submit() },
                    label = { Text(tx("PIN (4 rakam)", "PIN (4 digits)")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { submit() }, enabled = pin.length == Pin.LENGTH) { Text(tx("Tamam", "OK")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tx("Vazgeç", "Cancel")) } },
    )
}

/** The app-wide PIN question, when something asked for it. */
@Composable
fun PinRequestDialog(state: AppState) {
    val then = state.pinRequest ?: return
    PinDialog(tx("PIN girin", "Enter the PIN"), onDismiss = { state.pinRequest = null }) { pin ->
        state.enterPin(pin).also {
            if (it == null) {
                state.pinRequest = null
                then()
            }
        }
    }
}

@Composable
fun ProfileBadge(profile: Profile, size: Int = 36) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(profile.color)), contentAlignment = Alignment.Center) {
        Text(profile.displayName.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

/** The profile at the top of the side bar: a click lists the profiles to switch to. */
@Composable
fun ProfileSwitcher(state: AppState) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ProfileBadge(state.profile)
            Text(
                if (state.profiles().size > 1) state.profile.displayName else "ELM",
                style = MaterialTheme.typography.labelSmall, color = Accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(72.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (p in state.profiles()) {
                DropdownMenuItem(
                    leadingIcon = { ProfileBadge(p, 24) },
                    text = { Text((if (p.id == state.profile.id) "✓ " else "") + p.displayName + if (p.kids) tx(" (çocuk)", " (kids)") else "") },
                    onClick = {
                        open = false
                        if (state.needsPinToSwitch(p)) state.askPin { state.switchProfile(p) } else state.switchProfile(p)
                    },
                )
            }
            if (Pin.isSet(state.settings) && state.unlocked) {
                DropdownMenuItem(text = { Text(tx("🔒 Şimdi kilitle", "🔒 Lock now")) }, onClick = { open = false; state.lockNow() })
            }
            DropdownMenuItem(text = { Text(tx("Profilleri yönet…", "Manage profiles…")) }, onClick = {
                open = false
                state.navigate(io.github.ta3hrj.elm.desktop.Screen.Settings)
            })
        }
    }
}

/** "Who is watching?" when the app starts (Settings → Profiles → ask on start). */
@Composable
fun ProfileChooser(state: AppState) {
    if (!state.choosingProfile) return
    AlertDialog(
        onDismissRequest = { state.choosingProfile = false },
        title = { Text(tx("Kim izliyor?", "Who is watching?")) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (p in state.profiles()) {
                    Column(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                            if (state.needsPinToSwitch(p)) state.askPin { state.switchProfile(p) } else state.switchProfile(p)
                        }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ProfileBadge(p, 56)
                        Spacer(Modifier.height(6.dp))
                        Text(p.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = {},
    )
}

/** Settings: the PIN, what it protects, and the profiles. */
@Composable
fun LockAndProfileSettings(state: AppState) {
    val s = state.settings
    var settingPin by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Profile?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tx("Ebeveyn kilidi", "Parental lock"), style = MaterialTheme.typography.titleMedium)
        Text(
            tx(
                "PIN ile kategoriler kilitlenebilir (kategoriye sağ tıklayın); kilitli kategoriler PIN girilene kadar kapalı kalır. Aynı PIN TV'den gelen yedekte de çalışır.",
                "With a PIN, categories can be locked (right-click a category); locked categories stay closed until the PIN is entered. A PIN from a TV backup works here too.",
            ),
            style = MaterialTheme.typography.bodySmall, color = Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (Pin.isSet(s)) {
                OutlinedButton(onClick = { state.askPin { settingPin = true } }) { Text(tx("PIN'i değiştir", "Change the PIN")) }
                OutlinedButton(onClick = { state.askPin { state.clearPin() } }) { Text(tx("PIN'i kaldır", "Remove the PIN")) }
                if (state.unlocked) OutlinedButton(onClick = { state.lockNow() }) { Text(tx("Şimdi kilitle", "Lock now")) }
            } else {
                Button(onClick = { settingPin = true }) { Text(tx("PIN belirle", "Set a PIN")) }
            }
        }
        if (Pin.isSet(s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = s.adultLock, onCheckedChange = { v -> state.askPin { state.updateSettings { it.copy(adultLock = v) } } })
                Spacer(Modifier.width(8.dp))
                Text(tx("Yetişkin kategorileri PIN ile açılsın (gizli değilse)", "Adult categories open with the PIN (when not hidden)"))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = s.protectSettings, onCheckedChange = { v -> state.askPin { state.updateSettings { it.copy(protectSettings = v) } } })
                Spacer(Modifier.width(8.dp))
                Text(tx("Ayarlar ve Listeler PIN istesin", "Settings and Playlists ask for the PIN"))
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(tx("Profiller", "Profiles"), style = MaterialTheme.typography.titleMedium)
        Text(
            tx(
                "Her profilin kendi favorileri, listeleri, son izlenenleri, sonra izlenecekleri ve kaldığı yerleri vardır. Çocuk profili kilitli ve yetişkin kategorileri hiç görmez; isterseniz yalnızca seçtiğiniz kategorileri görür.",
                "Each profile has its own favorites, lists, recently watched, watch later and progress. A kids profile never sees locked or adult categories and, if you like, only the categories you choose.",
            ),
            style = MaterialTheme.typography.bodySmall, color = Muted,
        )
        for (p in state.profiles()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileBadge(p, 28)
                Text(p.displayName + (if (p.kids) tx(" (çocuk)", " (kids)") else "") + (if (p.id == state.profile.id) tx("  · etkin", "  · active") else ""), modifier = Modifier.width(260.dp))
                if (p.id != Profile.MAIN_ID) {
                    TextButton(onClick = { editing = p }) { Text(tx("Düzenle", "Edit")) }
                    TextButton(onClick = { state.deleteProfile(p) }) { Text(tx("Sil", "Delete")) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { editing = Profile(0, "", Profile.COLORS[state.profiles().size % Profile.COLORS.size]) }) { Text(tx("Profil ekle", "Add a profile")) }
            if (state.profiles().size > 1) {
                Switch(checked = s.askProfileOnStart, onCheckedChange = { v -> state.updateSettings { it.copy(askProfileOnStart = v) } })
                Text(tx("Açılışta profil sor", "Ask for the profile on start"))
            }
        }
    }
    if (settingPin) {
        NewPinDialog(onDismiss = { settingPin = false }) { pin ->
            state.setPin(pin)
            settingPin = false
        }
    }
    editing?.let { p -> ProfileEditor(state, p) { editing = null } }
}

@Composable
private fun NewPinDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val ok = first.length == Pin.LENGTH && first == second
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tx("Yeni PIN", "New PIN")) },
        text = {
            Column {
                for ((value, label, set) in listOf(
                    Triple(first, tx("PIN (4 rakam)", "PIN (4 digits)")) { v: String -> first = v },
                    Triple(second, tx("Tekrar", "Again")) { v: String -> second = v },
                )) {
                    OutlinedTextField(
                        value, { v -> set(v.filter { it.isDigit() }.take(Pin.LENGTH)) }, label = { Text(label) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
                if (second.length == Pin.LENGTH && first != second) Text(tx("İki PIN aynı değil.", "The two PINs differ."), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(first) }, enabled = ok) { Text(tx("Kaydet", "Save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tx("Vazgeç", "Cancel")) } },
    )
}

/** Name, colour, kids and (for kids) the allowed live categories. */
@Composable
private fun ProfileEditor(state: AppState, initial: Profile, onDone: () -> Unit) {
    var p by remember { mutableStateOf(initial) }
    val categories = remember(state.content) { state.content?.live.orEmpty().map { it.group }.distinct().sorted() }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (initial.id == 0L) tx("Yeni profil", "New profile") else tx("Profili düzenle", "Edit profile")) },
        text = {
            Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(p.name, { p = p.copy(name = it) }, label = { Text(tx("Ad", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in Profile.COLORS) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(Color(c)).clickable { p = p.copy(color = c) },
                            contentAlignment = Alignment.Center,
                        ) { if (p.color == c) Text("✓", color = Color.White) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = p.kids, onCheckedChange = { p = p.copy(kids = it) })
                    Spacer(Modifier.width(8.dp))
                    Text(tx("Çocuk profili", "Kids profile"))
                }
                if (p.kids) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = p.allowedLive == null, onClick = { p = p.copy(allowedLive = null) }, label = { Text(tx("Tüm kategoriler", "All categories")) })
                        FilterChip(selected = p.allowedLive != null, onClick = { p = p.copy(allowedLive = p.allowedLive ?: emptyList()) }, label = { Text(tx("Yalnızca seçilenler", "Only the chosen ones")) })
                    }
                    p.allowedLive?.let { allowed ->
                        if (categories.isEmpty()) Text(tx("Önce bir listenin yüklenmesi gerekir.", "A playlist has to load first."), color = Muted)
                        LazyColumn(Modifier.height(240.dp)) {
                            items(categories) { c ->
                                Row(Modifier.fillMaxWidth().clickable { p = p.copy(allowedLive = if (c in allowed) allowed - c else allowed + c) }, verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = c in allowed, onCheckedChange = null)
                                    Text(c, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (!Pin.isSet(state.settings)) {
                        Text(tx("Çocuk profilinden çıkışın PIN istemesi için bir PIN belirleyin.", "Set a PIN so that leaving the kids profile asks for it."), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { state.saveProfile(p.copy(name = p.name.trim())); onDone() }, enabled = p.name.isNotBlank()) { Text(tx("Kaydet", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(tx("Vazgeç", "Cancel")) } },
    )
}
