package io.github.ta3hrj.elm.desktop.data

import io.github.ta3hrj.elm.core.tx
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * A profile besides the main one: its own favorites, lists, history, watch later and progress. A kids profile
 * never sees locked or adult categories and, when categories were chosen, only those (null = every category).
 */
@Serializable
data class Profile(
    val id: Long,
    val name: String,
    val color: Int = DEFAULT_COLOR,
    val kids: Boolean = false,
    val allowedLive: List<String>? = null,
    val allowedMovies: List<String>? = null,
    val allowedSeries: List<String>? = null,
) {
    val displayName: String get() = name.ifBlank { tx("Ana profil", "Main profile") }

    companion object {
        const val MAIN_ID = 1L
        const val DEFAULT_COLOR = -11557889 // 0xFF4FA3FF, as on the TV
        val MAIN = Profile(MAIN_ID, "")
        val COLORS = listOf(DEFAULT_COLOR, 0xFFFF8A65.toInt(), 0xFF81C784.toInt(), 0xFFBA68C8.toInt(), 0xFFFFD54F.toInt(), 0xFF4DD0E1.toInt())
    }
}

/** What belongs to one profile, by playlist id. The main profile keeps these at the top of [AppData]. */
@Serializable
data class Personal(
    val favorites: Map<Long, List<String>> = emptyMap(),
    val recent: Map<Long, List<String>> = emptyMap(),
    val lists: Map<Long, List<OwnList>> = emptyMap(),
    val watchlist: Map<Long, List<WatchItem>> = emptyMap(),
    val resume: Map<String, Long> = emptyMap(),
) {
    fun favoritesOf(playlistId: Long): List<String> = favorites[playlistId].orEmpty()
    fun recentOf(playlistId: Long): List<String> = recent[playlistId].orEmpty()
    fun listsOf(playlistId: Long): List<OwnList> = lists[playlistId].orEmpty()
    fun watchlistOf(playlistId: Long): List<WatchItem> = watchlist[playlistId].orEmpty()

    fun withoutPlaylist(id: Long) = copy(favorites = favorites - id, recent = recent - id, lists = lists - id, watchlist = watchlist - id)
}

/**
 * The parental PIN, the same as the TV's: a salted SHA-256 hash only, and after [FREE_ATTEMPTS] wrong PINs
 * every try waits, from 30 seconds doubling to 15 minutes (the wait survives a restart).
 */
object Pin {
    const val LENGTH = 4
    const val FREE_ATTEMPTS = 5
    const val FIRST_WAIT_MS = 30_000L
    const val MAX_WAIT_MS = 15 * 60_000L

    fun isSet(s: DesktopSettings) = s.pinHash.isNotEmpty()

    fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    fun set(s: DesktopSettings, pin: String): DesktopSettings {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return s.copy(pinSalt = salt, pinHash = hash(salt, pin), pinFails = 0, pinLockedUntil = 0)
    }

    fun clear(s: DesktopSettings): DesktopSettings = s.copy(pinSalt = "", pinHash = "", pinFails = 0, pinLockedUntil = 0)

    fun waitMs(s: DesktopSettings, now: Long): Long = (s.pinLockedUntil - now).coerceAtLeast(0)

    data class Check(val ok: Boolean, val settings: DesktopSettings)

    /** Checks [pin]; while a wait runs every PIN counts as wrong. No PIN set: always right. */
    fun check(s: DesktopSettings, pin: String, now: Long): Check {
        if (!isSet(s)) return Check(true, s)
        if (waitMs(s, now) > 0) return Check(false, s)
        if (hash(s.pinSalt, pin) == s.pinHash) return Check(true, s.copy(pinFails = 0, pinLockedUntil = 0))
        val fails = s.pinFails + 1
        val until = if (fails >= FREE_ATTEMPTS) now + (FIRST_WAIT_MS shl (fails - FREE_ATTEMPTS).coerceAtMost(5)).coerceAtMost(MAX_WAIT_MS) else s.pinLockedUntil
        return Check(false, s.copy(pinFails = fails, pinLockedUntil = until))
    }
}
