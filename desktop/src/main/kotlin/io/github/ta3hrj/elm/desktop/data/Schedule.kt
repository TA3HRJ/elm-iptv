package io.github.ta3hrj.elm.desktop.data

import io.github.ta3hrj.elm.core.tx
import kotlinx.serialization.Serializable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

/** "Remind me": a programme that is about to start, shown one minute before. */
@Serializable
data class Reminder(
    val playlistId: Long,
    val streamUrl: String,
    val channelName: String,
    val title: String,
    val start: Long,
    val stop: Long,
)

/** A recording: planned, running or finished. The stream is saved as it comes (a .ts file). */
@Serializable
data class Recording(
    val id: Long,
    val playlistId: Long,
    val streamUrl: String,
    val channelName: String,
    val title: String,
    val start: Long,
    val stop: Long,
    val userAgent: String = "",
    val state: String = SCHEDULED,
    val file: String = "",
    val bytes: Long = 0,
    val error: String? = null,
) {
    val active: Boolean get() = state == SCHEDULED || state == RECORDING

    companion object {
        const val SCHEDULED = "scheduled"
        const val RECORDING = "recording"
        const val DONE = "done"
        const val FAILED = "failed"
        const val CANCELLED = "cancelled"
    }
}

/** When reminders fire and recordings start, as on the TV. */
object SchedulePlan {
    /** A reminder shows this long before the programme starts. */
    const val REMINDER_LEAD_MS = 60_000L
    /** Reminders this long past their start are dropped without showing (the app was closed). */
    const val REMINDER_STALE_MS = 5 * 60_000L
    /** Recordings start a little early and end a little late: guide times are rarely exact. */
    const val START_MARGIN_MS = 60_000L
    const val END_MARGIN_MS = 2 * 60_000L
    const val MAX_MINUTES = 180
    /** "Record now" without guide data. */
    const val NOW_MINUTES = 60

    fun dueReminders(list: List<Reminder>, now: Long): List<Reminder> =
        list.filter { it.start - REMINDER_LEAD_MS <= now && now < it.start + REMINDER_STALE_MS }

    fun freshReminders(list: List<Reminder>, now: Long): List<Reminder> = list.filter { now < it.start + REMINDER_STALE_MS }

    fun dueRecordings(list: List<Recording>, now: Long): List<Recording> =
        list.filter { it.state == Recording.SCHEDULED && it.start - START_MARGIN_MS <= now && now < it.stop + END_MARGIN_MS }

    /**
     * After the app starts: recordings that were running when it closed keep what they saved (or failed if
     * nothing), and planned ones whose time passed while it was closed are missed.
     */
    fun afterRestart(list: List<Recording>, now: Long, sizeOf: (String) -> Long): List<Recording> = list.map {
        when {
            it.state == Recording.RECORDING -> {
                val size = if (it.file.isEmpty()) 0 else sizeOf(it.file)
                it.copy(
                    state = if (size > 0) Recording.DONE else Recording.FAILED,
                    bytes = size,
                    error = tx("Uygulama kapandığı için yarıda kaldı.", "Cut short because the app was closed."),
                )
            }
            it.state == Recording.SCHEDULED && it.stop + END_MARGIN_MS <= now ->
                it.copy(state = Recording.FAILED, error = tx("Kaçırıldı: o sırada uygulama kapalıydı.", "Missed: the app was closed at the time."))
            else -> it
        }
    }

    /** Another planned or running recording of the same channel at the same time. */
    fun overlaps(list: List<Recording>, streamUrl: String, start: Long, stop: Long): Boolean =
        list.any { it.active && it.streamUrl == streamUrl && it.start < stop && start < it.stop }

    /** The recording's end, at most [MAX_MINUTES] after its start. */
    fun cappedStop(start: Long, stop: Long): Long = stop.coerceAtMost(start + MAX_MINUTES * 60_000L).coerceAtLeast(start + 60_000L)

    fun fileName(r: Recording, now: Long): String {
        fun safe(text: String) = text.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "").trim().take(40).ifEmpty { "kayit" }
        return "${safe(r.channelName)}_${safe(r.title)}_${SimpleDateFormat("yyyyMMdd-HHmm").format(Date(now))}.ts"
    }

    /** Where recordings go unless the user chose a folder: Videos/ELM IPTV in the home folder. */
    fun defaultDir(home: String = System.getProperty("user.home")): File = File(File(home, "Videos"), "ELM IPTV")
}
