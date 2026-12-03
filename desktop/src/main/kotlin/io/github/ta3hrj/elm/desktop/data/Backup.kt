package io.github.ta3hrj.elm.desktop.data

import io.github.ta3hrj.elm.core.PlaylistException
import io.github.ta3hrj.elm.core.tx
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** The backup needs its password before it can be restored. */
class BackupPasswordNeeded : Exception(tx("Bu yedek parolayla korunuyor.", "This backup is protected by a password."))

/**
 * Backups in the TV app's format ("elm-iptv-backup", version 2): a backup made on the TV or phone restores
 * here and the other way round. Playlists with their logins, favorites, own lists, watch later, hidden and
 * locked categories, hidden channels, guide matches, the PIN and the settings both apps have. Restoring adds
 * what is missing and never removes anything. Only the TV's main profile is read.
 */
object Backup {
    const val FORMAT = "elm-iptv-backup"

    fun build(data: AppData, now: Long = System.currentTimeMillis()): String {
        val s = data.settings
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", 2)
            put("createdAt", now)
            put("createdBy", "desktop")
            putJsonArray("playlists") {
                for (p in data.playlists) addJsonObject {
                    put("name", p.name)
                    put("type", p.type)
                    put("url", if (p.isXtream) p.server else p.url)
                    put("username", p.username.ifBlank { null })
                    put("password", p.password.ifBlank { null })
                    put("userAgent", p.userAgent?.ifBlank { null })
                    put("liveFormat", p.liveFormat)
                    put("epgUrl", p.guideUrl.ifBlank { null })
                    put("guideShiftMinutes", p.guideShiftMinutes)
                    putJsonArray("favorites") { data.favoritesOf(p.id).forEach { add(it) } }
                    putJsonArray("favoriteLists") {
                        for (l in data.listsOf(p.id)) addJsonObject {
                            put("name", l.name)
                            putJsonArray("channels") { l.channels.forEach { add(it) } }
                        }
                    }
                    putJsonArray("watchlist") {
                        for (w in data.watchlistOf(p.id)) addJsonObject { put("kind", w.kind); put("providerId", w.providerId) }
                    }
                    putJsonArray("groupFlags") {
                        val hidden = data.hiddenGroupsOf(p.id)
                        val locked = data.lockedGroupsOf(p.id)
                        for (name in (hidden + locked).distinct()) addJsonObject {
                            put("scope", "live")
                            put("name", name)
                            put("locked", name in locked)
                            put("hidden", name in hidden)
                        }
                    }
                    putJsonArray("hiddenChannels") {
                        for (url in data.hiddenChannelsOf(p.id)) addJsonObject { put("streamUrl", url); put("name", "") }
                    }
                    putJsonArray("epgOverrides") {
                        for ((url, key) in data.guideLinksOf(p.id)) addJsonObject { put("streamUrl", url); put("epgKey", key) }
                    }
                }
            }
            putJsonObject("settings") {
                if (s.pinHash.isNotEmpty()) {
                    put("pin_salt", s.pinSalt)
                    put("pin_hash", s.pinHash)
                }
                put("language", when (s.language) { "tr" -> "TURKISH"; "en" -> "ENGLISH"; else -> "SYSTEM" })
                put("channel_order", when (s.channelSort) { DesktopSettings.SORT_NUMBER -> "NUMBER"; DesktopSettings.SORT_NAME -> "NAME"; else -> "PLAYLIST" })
                put("group_order", if (s.groupSort == DesktopSettings.SORT_NAME) "NAME" else "PLAYLIST")
                put("idle_hours", s.idleHours)
                put("audio_delay_ms", s.audioDelayMs)
                put("adult_lock", s.adultLock)
                put("protect_settings", s.protectSettings)
            }
        }
        return pretty.encodeToString(JsonObject.serializer(), root)
    }

    /** What a restore did: the new data and how many playlists were added. */
    data class Restored(val data: AppData, val added: Int)

    /**
     * Merges the backup [text] into [data].
     * @throws BackupPasswordNeeded for an encrypted backup without [password]
     * @throws PlaylistException for a wrong password or a file that is not a backup
     */
    fun restore(text: String, data: AppData, password: String? = null): Restored {
        val plain = when {
            !BackupCrypto.isEncrypted(text) -> text
            password.isNullOrEmpty() -> throw BackupPasswordNeeded()
            else -> BackupCrypto.decrypt(text, password)
        }
        val root = runCatching { Json.parseToJsonElement(plain).jsonObject }.getOrNull()
        if (root == null || root.str("format") != FORMAT) {
            throw PlaylistException(tx("Bu dosya bir ELM IPTV yedeği değil.", "This file is not an ELM IPTV backup."))
        }
        var d = data
        var added = 0
        for (e in root.array("playlists")) {
            val o = e.jsonObject
            val type = o.str("type") ?: continue
            if (type != SavedPlaylist.TYPE_M3U && type != SavedPlaylist.TYPE_XTREAM) continue
            val url = o.str("url").orEmpty()
            val user = o.str("username").orEmpty()
            val xtream = type == SavedPlaylist.TYPE_XTREAM
            val match = d.playlists.firstOrNull {
                it.type == type && (if (xtream) it.server == url && it.username == user else it.url == url)
            }
            val id = match?.id ?: run {
                val newId = (d.playlists.maxOfOrNull { it.id } ?: 0L) + 1
                val p = SavedPlaylist(
                    id = newId,
                    name = o.str("name")?.ifBlank { null } ?: url,
                    type = type,
                    url = if (xtream) "" else url,
                    server = if (xtream) url else "",
                    username = user,
                    password = o.str("password").orEmpty(),
                    userAgent = o.str("userAgent"),
                    guideUrl = o.str("epgUrl").orEmpty(),
                    liveFormat = o.str("liveFormat") ?: "ts",
                    guideShiftMinutes = o.int("guideShiftMinutes") ?: 0,
                )
                added++
                d = d.copy(playlists = d.playlists + p)
                newId
            }
            val favorites = o.array("favorites").mapNotNull { it.jsonPrimitive.contentOrNull }
            val flags = o.array("groupFlags").map { it.jsonObject }.filter { (it.str("scope") ?: "live") == "live" }
            val hidden = o.array("hiddenChannels").mapNotNull { it.jsonObject.str("streamUrl") }
            val links = o.array("epgOverrides").mapNotNull { x -> x.jsonObject.str("streamUrl")?.let { it to x.jsonObject.str("epgKey").orEmpty() } }
            val watch = o.array("watchlist").mapNotNull { x ->
                val w = x.jsonObject
                val kind = w.str("kind") ?: return@mapNotNull null
                val pid = w.str("providerId") ?: return@mapNotNull null
                WatchItem(kind, pid)
            }
            var lists = d.listsOf(id)
            for (x in o.array("favoriteLists")) {
                val l = x.jsonObject
                val name = l.str("name")?.ifBlank { null } ?: continue
                val urls = l.array("channels").mapNotNull { it.jsonPrimitive.contentOrNull }
                val existing = lists.firstOrNull { it.name == name }
                lists = if (existing == null) lists + OwnList(name, urls.distinct())
                else lists.map { if (it.name == name) it.copy(channels = (it.channels + urls).distinct()) else it }
            }
            d = d.copy(
                favorites = d.favorites + (id to (d.favoritesOf(id) + favorites).distinct()),
                hiddenGroups = d.hiddenGroups + (id to (d.hiddenGroupsOf(id) + flags.filter { it.bool("hidden") }.mapNotNull { it.str("name") }).distinct()),
                lockedGroups = d.lockedGroups + (id to (d.lockedGroupsOf(id) + flags.filter { it.bool("locked") }.mapNotNull { it.str("name") }).distinct()),
                hiddenChannels = d.hiddenChannels + (id to (d.hiddenChannelsOf(id) + hidden).distinct()),
                guideLinks = d.guideLinks + (id to d.guideLinksOf(id) + links),
                watchlist = d.watchlist + (id to (d.watchlistOf(id) + watch).distinct()),
                lists = d.lists + (id to lists),
            )
        }
        root["settings"]?.let { it as? JsonObject }?.let { st ->
            var s = d.settings
            val salt = st.str("pin_salt")
            val hash = st.str("pin_hash")
            if (!salt.isNullOrEmpty() && !hash.isNullOrEmpty()) s = s.copy(pinSalt = salt, pinHash = hash, pinFails = 0, pinLockedUntil = 0)
            when (st.str("language")) {
                "TURKISH" -> s = s.copy(language = "tr")
                "ENGLISH" -> s = s.copy(language = "en")
                "SYSTEM" -> s = s.copy(language = "system")
            }
            when (st.str("channel_order")) {
                "PLAYLIST" -> s = s.copy(channelSort = DesktopSettings.SORT_LIST)
                "NUMBER" -> s = s.copy(channelSort = DesktopSettings.SORT_NUMBER)
                "NAME" -> s = s.copy(channelSort = DesktopSettings.SORT_NAME)
            }
            when (st.str("group_order")) {
                "PLAYLIST" -> s = s.copy(groupSort = DesktopSettings.SORT_LIST)
                "NAME" -> s = s.copy(groupSort = DesktopSettings.SORT_NAME)
            }
            st.int("idle_hours")?.let { s = s.copy(idleHours = it) }
            st.int("audio_delay_ms")?.let { s = s.copy(audioDelayMs = it) }
            st.boolOrNull("adult_lock")?.let { s = s.copy(adultLock = it) }
            st.boolOrNull("protect_settings")?.let { s = s.copy(protectSettings = it) }
            if (d.settings.activePlaylistId == 0L && d.playlists.isNotEmpty()) s = s.copy(activePlaylistId = d.playlists.first().id)
            d = d.copy(settings = s)
        }
        return Restored(d, added)
    }

    private val pretty = Json { prettyPrint = true }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.boolOrNull(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.bool(key: String): Boolean = boolOrNull(key) ?: false
    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
}

/**
 * Optional password for backup files (they hold the playlists' logins), the same as the TV app's:
 * AES-256-GCM with a key from PBKDF2-HMAC-SHA1; salt, IV and iteration count travel in the file.
 */
object BackupCrypto {
    const val FORMAT = "elm-iptv-backup-encrypted"
    private const val ITERATIONS = 400_000
    private const val KDF = "PBKDF2WithHmacSHA1"

    fun isEncrypted(text: String): Boolean = runCatching {
        (Json.parseToJsonElement(text).jsonObject["format"] as? JsonPrimitive)?.content == FORMAT
    }.getOrElse { false }

    fun encrypt(plain: String, password: String, iterations: Int = ITERATIONS): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val o = buildJsonObject {
            put("format", FORMAT)
            put("version", 1)
            put("kdf", KDF)
            put("iterations", iterations)
            put("salt", b64(salt))
            put("iv", b64(iv))
            put("data", b64(data))
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), o)
    }

    fun decrypt(text: String, password: String): String {
        val o = Json.parseToJsonElement(text).jsonObject
        fun field(key: String) = o[key]?.jsonPrimitive?.content ?: throw PlaylistException(tx("Yedek dosyası bozuk.", "The backup file is damaged."))
        val iterations = o["iterations"]?.jsonPrimitive?.intOrNull ?: ITERATIONS
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, unb64(field("salt")), iterations), GCMParameterSpec(128, unb64(field("iv"))))
        return try {
            cipher.doFinal(unb64(field("data"))).toString(Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw PlaylistException(tx("Yedek parolası yanlış.", "Wrong backup password."))
        }
    }

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    private fun b64(bytes: ByteArray) = java.util.Base64.getEncoder().encodeToString(bytes)
    private fun unb64(text: String) = java.util.Base64.getDecoder().decode(text)
}
