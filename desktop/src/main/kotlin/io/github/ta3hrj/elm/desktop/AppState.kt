package io.github.ta3hrj.elm.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ta3hrj.elm.core.AdultContent
import io.github.ta3hrj.elm.core.Catchup
import io.github.ta3hrj.elm.core.Channel
import io.github.ta3hrj.elm.core.EpgProgramme
import io.github.ta3hrj.elm.core.Lang
import io.github.ta3hrj.elm.core.SearchText
import io.github.ta3hrj.elm.core.VodItem
import io.github.ta3hrj.elm.core.VodKind
import io.github.ta3hrj.elm.core.tx
import io.github.ta3hrj.elm.desktop.data.AppData
import io.github.ta3hrj.elm.desktop.data.Catalog
import io.github.ta3hrj.elm.desktop.data.DesktopSettings
import io.github.ta3hrj.elm.desktop.data.Guide
import io.github.ta3hrj.elm.desktop.data.PlaylistContent
import io.github.ta3hrj.elm.desktop.data.SavedPlaylist
import io.github.ta3hrj.elm.desktop.data.Storage
import io.github.ta3hrj.elm.desktop.data.Updates
import kotlinx.coroutines.CoroutineScope
import io.github.ta3hrj.elm.desktop.data.OwnList
import io.github.ta3hrj.elm.desktop.data.WatchItem
import io.github.ta3hrj.elm.desktop.data.Reminder
import io.github.ta3hrj.elm.desktop.data.Recording
import io.github.ta3hrj.elm.desktop.data.SchedulePlan
import io.github.ta3hrj.elm.core.StreamRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { Live, Guide, Movies, Series, Search, Recordings, Playlists, Settings }

/** A list of channels the user picks from: a category, the favorites, the recently watched or all. */
sealed class ChannelGroup(val title: String) {
    class Favorites : ChannelGroup(tx("★ Favoriler", "★ Favorites"))
    class Recent : ChannelGroup(tx("Son izlenenler", "Recently watched"))
    class All : ChannelGroup(tx("Tüm kanallar", "All channels"))
    class Category(val name: String) : ChannelGroup(name)
    /** One of the user's own channel lists. */
    class Own(val name: String) : ChannelGroup("☰ $name")

    val key: String get() = when (this) {
        is Favorites -> "#fav"
        is Recent -> "#recent"
        is All -> "#all"
        is Category -> name
        is Own -> "#list:$name"
    }
}

/** What the player screen shows: a live channel (with its list for zapping) or a film / episode / archive. */
data class PlayRequest(
    val title: String,
    val url: String,
    val userAgent: String,
    val live: Boolean,
    /** Live: the list to zap through and where the channel is in it. */
    val channels: List<Channel> = emptyList(),
    val index: Int = 0,
    /** Films and episodes: where to continue from, saved under [resumeKey]. */
    val resumeKey: String? = null,
    val startMs: Long = 0,
    val subtitle: String? = null,
)

/**
 * The desktop app's state: the user's data, the active playlist's content and guide, and what is loading.
 * Compose reads the fields directly; work runs on [scope] and writes them back.
 */
class AppState(
    private val storage: Storage,
    val catalog: Catalog,
    private val scope: CoroutineScope,
    /** Null: this build does not look for new versions. */
    val updates: Updates? = null,
) {
    var data by mutableStateOf(storage.load())
        private set
    var screen by mutableStateOf(Screen.Live)
    var content by mutableStateOf<PlaylistContent?>(null)
        private set
    var guide by mutableStateOf(Guide.EMPTY)
        private set
    /** The guide as downloaded: [guide] is this with the hand-made matches and the time shift. */
    private var baseGuide = Guide.EMPTY
    var movies by mutableStateOf<List<VodItem>?>(null)
        private set
    var series by mutableStateOf<List<VodItem>?>(null)
        private set
    /** What is loading now (shown in the status bar), or null. */
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var playing by mutableStateOf<PlayRequest?>(null)
    /** A newer version on the update server that the user has not put off ("Later"), or null. */
    var newVersion by mutableStateOf<String?>(null)
        private set
    var checkingUpdates by mutableStateOf(false)
        private set
    /** A reminder that is showing now ("starts in a minute"), or null. */
    var dueReminder by mutableStateOf<Reminder?>(null)
        private set
    /** Bytes saved so far by running recordings (id → bytes), updated about once a second. */
    val recordingBytes = androidx.compose.runtime.mutableStateMapOf<Long, Long>()
    private val recordingStops = HashMap<Long, java.util.concurrent.atomic.AtomicBoolean>()

    private var loadJob: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val saver = Dispatchers.IO.limitedParallelism(1)

    val settings: DesktopSettings get() = data.settings
    val playlist: SavedPlaylist?
        get() = data.playlists.firstOrNull { it.id == data.settings.activePlaylistId } ?: data.playlists.firstOrNull()

    init {
        applyLanguage(data.settings.language)
    }

    fun start() {
        playlist?.let { load(it, refresh = false) }
        val now = System.currentTimeMillis()
        update { d ->
            d.copy(
                reminders = SchedulePlan.freshReminders(d.reminders, now),
                recordings = SchedulePlan.afterRestart(d.recordings, now) { java.io.File(it).length() },
            )
        }
        scope.launch {
            while (true) {
                tickSchedule(System.currentTimeMillis())
                delay(5_000)
            }
        }
        if (updates?.enabled == true) {
            scope.launch {
                // Once a day, also when the app stays open for days.
                while (true) {
                    if (Updates.due(settings, System.currentTimeMillis())) checkUpdates(manual = false)
                    delay(60 * 60 * 1000L)
                }
            }
        }
    }

    private fun update(transform: (AppData) -> AppData) {
        val next = transform(data)
        data = next
        scope.launch(saver) { runCatching { storage.save(next) }.onFailure { message = tx("Kaydedilemedi: ", "Could not save: ") + it.message } }
    }

    // ---- Playlists ----

    fun addOrUpdatePlaylist(p: SavedPlaylist) {
        val id = if (p.id == 0L) (data.playlists.maxOfOrNull { it.id } ?: 0L) + 1 else p.id
        val saved = p.copy(id = id)
        update { d ->
            val list = if (d.playlists.any { it.id == id }) d.playlists.map { if (it.id == id) saved else it } else d.playlists + saved
            d.copy(playlists = list, settings = d.settings.copy(activePlaylistId = id))
        }
        catalog.forget(saved)
        load(saved, refresh = true)
    }

    fun removePlaylist(p: SavedPlaylist) {
        catalog.forget(p)
        update { d ->
            d.copy(
                playlists = d.playlists.filter { it.id != p.id },
                favorites = d.favorites - p.id, recent = d.recent - p.id,
                hiddenChannels = d.hiddenChannels - p.id, hiddenGroups = d.hiddenGroups - p.id, lockedGroups = d.lockedGroups - p.id,
                lists = d.lists - p.id, watchlist = d.watchlist - p.id, guideLinks = d.guideLinks - p.id,
            )
        }
        content = null
        guide = Guide.EMPTY
        playlist?.let { load(it, refresh = false) }
    }

    fun selectPlaylist(p: SavedPlaylist) {
        update { it.copy(settings = it.settings.copy(activePlaylistId = p.id)) }
        load(p, refresh = false)
    }

    fun refresh() = playlist?.let { load(it, refresh = true) }

    private fun load(p: SavedPlaylist, refresh: Boolean) {
        loadJob?.cancel()
        movies = null
        series = null
        if (!refresh) {
            content = null
            guide = Guide.EMPTY
        }
        loadJob = scope.launch {
            try {
                busy = tx("Liste yükleniyor…", "Loading the playlist…")
                val c = catalog.content(p, refresh)
                content = c
                busy = tx("Rehber yükleniyor…", "Loading the guide…")
                baseGuide = runCatching { catalog.guide(p, c, refresh) }.getOrElse {
                    message = tx("Rehber indirilemedi: ", "Guide download failed: ") + it.message
                    Guide.EMPTY
                }
                reloadGuide()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: e.javaClass.simpleName
            } finally {
                busy = null
            }
        }
    }

    fun loadVod(kind: VodKind, refresh: Boolean = false) {
        val p = playlist ?: return
        val c = content ?: return
        if (!refresh && (if (kind == VodKind.MOVIE) movies else series) != null) return
        scope.launch {
            busy = if (kind == VodKind.MOVIE) tx("Filmler yükleniyor…", "Loading films…") else tx("Diziler yükleniyor…", "Loading series…")
            try {
                val items = catalog.vod(p, kind, c, refresh)
                if (kind == VodKind.MOVIE) movies = items else series = items
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: e.javaClass.simpleName
                if (kind == VodKind.MOVIE) movies = emptyList() else series = emptyList()
            } finally {
                busy = null
            }
        }
    }

    // ---- Channels ----

    /** Live channels the user may see: adult categories (when the setting says so) and what they hid are left out. */
    fun visibleChannels(): List<Channel> {
        val live = content?.live.orEmpty()
        val p = playlist?.id ?: 0
        return visible(live, data.hiddenChannelsOf(p).toSet(), data.hiddenGroupsOf(p).toSet(), settings.hideAdult)
    }

    fun groups(): List<ChannelGroup> {
        val names = sortGroups(visibleChannels().map { it.group }.distinct(), settings.groupSort)
        val own = ownLists().map { ChannelGroup.Own(it.name) }
        return listOf(ChannelGroup.Favorites()) + own + listOf(ChannelGroup.Recent(), ChannelGroup.All()) + names.map { ChannelGroup.Category(it) }
    }

    /** Categories and "All channels" in the chosen order; favorites and recent keep their own. */
    private fun sorted(channels: List<Channel>): List<Channel> = sortChannels(channels, settings.channelSort)

    // ---- Own channel lists ----

    fun ownLists(): List<OwnList> = data.listsOf(playlist?.id ?: 0)

    /** Adds [channel] to the list [name], making the list if there is none by that name. */
    fun addToList(name: String, channel: Channel) = editLists { lists ->
        val clean = name.trim().ifEmpty { return@editLists lists }
        if (lists.none { it.name == clean }) lists + OwnList(clean, listOf(channel.streamUrl))
        else lists.map { if (it.name == clean) it.copy(channels = (it.channels + channel.streamUrl).distinct()) else it }
    }

    fun removeFromList(name: String, channel: Channel) =
        editLists { lists -> lists.map { if (it.name == name) it.copy(channels = it.channels - channel.streamUrl) else it } }

    fun renameList(old: String, new: String) = editLists { lists ->
        val clean = new.trim()
        if (clean.isEmpty() || lists.any { it.name == clean }) lists else lists.map { if (it.name == old) it.copy(name = clean) else it }
    }

    fun deleteList(name: String) = editLists { lists -> lists.filter { it.name != name } }

    /** Moves [channel] one place up (-1) or down (+1) in the favorites or an own list ([listName] null = favorites). */
    fun moveInList(listName: String?, channel: Channel, step: Int) {
        val p = playlist?.id ?: return
        fun move(urls: List<String>): List<String> {
            val i = urls.indexOf(channel.streamUrl)
            val j = i + step
            if (i < 0 || j !in urls.indices) return urls
            return urls.toMutableList().also { java.util.Collections.swap(it, i, j) }
        }
        if (listName == null) update { d -> d.copy(favorites = d.favorites + (p to move(d.favoritesOf(p)))) }
        else editLists { lists -> lists.map { if (it.name == listName) it.copy(channels = move(it.channels)) else it } }
    }

    private fun editLists(transform: (List<OwnList>) -> List<OwnList>) {
        val p = playlist?.id ?: return
        update { d -> d.copy(lists = d.lists + (p to transform(d.listsOf(p)))) }
    }

    // ---- Watch later ----

    private fun VodItem.watchItem() = WatchItem(if (kind == VodKind.MOVIE) "movie" else "series", providerId)

    fun isWatchLater(item: VodItem) = item.watchItem() in data.watchlistOf(playlist?.id ?: 0)

    fun toggleWatchLater(item: VodItem) {
        val p = playlist?.id ?: return
        val w = item.watchItem()
        update { d ->
            val list = d.watchlistOf(p)
            d.copy(watchlist = d.watchlist + (p to if (w in list) list - w else listOf(w) + list))
        }
    }

    /** Films or series of [items] on the watch-later list, newest first. */
    fun watchLater(items: List<VodItem>): List<VodItem> {
        val byId = items.associateBy { it.watchItem() }
        return data.watchlistOf(playlist?.id ?: 0).mapNotNull { byId[it] }
    }

    // ---- Guide matching by hand ----

    /** The guide channel [channel] is matched to by hand: a key, "" for "no guide", or null (automatic). */
    fun guideLinkOf(channel: Channel): String? = data.guideLinksOf(playlist?.id ?: 0)[channel.streamUrl]

    /** Matches [channel] to the guide channel [key] ("" = no guide, null = automatic again). */
    fun setGuideLink(channel: Channel, key: String?) {
        val p = playlist?.id ?: return
        update { d ->
            val links = d.guideLinksOf(p)
            d.copy(guideLinks = d.guideLinks + (p to if (key == null) links - channel.streamUrl else links + (channel.streamUrl to key)))
        }
        reloadGuide()
    }

    // ---- Reminders ----

    fun hasReminder(channel: Channel, p: EpgProgramme): Boolean =
        data.reminders.any { it.playlistId == playlist?.id && it.streamUrl == channel.streamUrl && it.start == p.start }

    fun toggleReminder(channel: Channel, p: EpgProgramme) {
        val id = playlist?.id ?: return
        val on = hasReminder(channel, p)
        update { d ->
            d.copy(
                reminders = if (on) d.reminders.filterNot { it.playlistId == id && it.streamUrl == channel.streamUrl && it.start == p.start }
                else (d.reminders + Reminder(id, channel.streamUrl, channel.name, p.title, p.start, p.stop)).sortedBy { it.start },
            )
        }
        message = if (on) tx("Hatırlatma kaldırıldı.", "Reminder removed.") else tx("Program başlamadan 1 dakika önce hatırlatılacak.", "You will be reminded a minute before it starts.")
    }

    fun removeReminder(r: Reminder) = update { d -> d.copy(reminders = d.reminders - r) }

    fun dismissReminder() {
        dueReminder = null
    }

    /** Opens the reminded channel (switching to its playlist when another one is open). */
    fun playReminder(r: Reminder) {
        dueReminder = null
        if (playlist?.id != r.playlistId) data.playlists.firstOrNull { it.id == r.playlistId }?.let { selectPlaylist(it) } ?: return
        val channel = content?.live?.firstOrNull { it.streamUrl == r.streamUrl } ?: Channel(r.channelName, "", r.streamUrl)
        playChannel(channel, listOf(channel))
    }

    private fun tickSchedule(now: Long) {
        SchedulePlan.dueReminders(data.reminders, now).lastOrNull()?.let { r ->
            update { d -> d.copy(reminders = d.reminders.filter { it.start - SchedulePlan.REMINDER_LEAD_MS > now }) }
            dueReminder = r
            runCatching { java.awt.Toolkit.getDefaultToolkit().beep() }
        }
        SchedulePlan.dueRecordings(data.recordings, now).forEach { beginRecording(it, now) }
    }

    // ---- Recordings ----

    fun recordingsDir(): java.io.File = settings.recordingsDir.ifBlank { null }?.let { java.io.File(it) } ?: SchedulePlan.defaultDir()

    /** The planned or running recording of this programme, if any. */
    fun recordingOf(channel: Channel, p: EpgProgramme): Recording? =
        data.recordings.firstOrNull { it.active && it.playlistId == playlist?.id && it.streamUrl == channel.streamUrl && it.start == p.start }

    fun recordProgramme(channel: Channel, p: EpgProgramme) = scheduleRecording(channel, p.title, p.start, p.stop)

    /** Records what is on now (until the programme ends, or an hour without guide data). */
    fun recordNow(channel: Channel) {
        val now = System.currentTimeMillis()
        val p = guide.now(channel.streamUrl, now)
        scheduleRecording(channel, p?.title ?: channel.name, now, p?.stop?.coerceAtLeast(now + 5 * 60_000L) ?: (now + SchedulePlan.NOW_MINUTES * 60_000L))
    }

    private fun scheduleRecording(channel: Channel, title: String, start: Long, stop: Long) {
        val p = playlist ?: return
        val end = SchedulePlan.cappedStop(start, stop)
        if (SchedulePlan.overlaps(data.recordings, channel.streamUrl, start, end)) {
            message = tx("Bu kanalda o saatte zaten bir kayıt var.", "There is already a recording of this channel at that time.")
            return
        }
        val id = (data.recordings.maxOfOrNull { it.id } ?: 0L) + 1
        val r = Recording(id, p.id, channel.streamUrl, channel.name, title, start, end, userAgent = catalog.userAgent(p, channel))
        update { d -> d.copy(recordings = d.recordings + r) }
        message = if (start <= System.currentTimeMillis() + SchedulePlan.START_MARGIN_MS) tx("Kayıt başladı: ", "Recording started: ") + title
        else tx("Kayıt planlandı (uygulama o sırada açık olmalı): ", "Recording planned (the app must be open then): ") + title
        tickSchedule(System.currentTimeMillis())
    }

    private fun editRecording(id: Long, transform: (Recording) -> Recording) =
        update { d -> d.copy(recordings = d.recordings.map { if (it.id == id) transform(it) else it }) }

    private fun beginRecording(r: Recording, now: Long) {
        val dir = recordingsDir()
        val file = java.io.File(dir, SchedulePlan.fileName(r, now))
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        recordingStops[r.id] = stop
        editRecording(r.id) { it.copy(state = Recording.RECORDING, file = file.path) }
        recordingBytes[r.id] = 0
        scope.launch {
            var lastShown = 0L
            val result = withContext(Dispatchers.IO) {
                try {
                    dir.mkdirs()
                    java.io.FileOutputStream(file).buffered(256 * 1024).use { out ->
                        StreamRecorder(catalog.http).record(r.streamUrl, r.userAgent.ifBlank { Catalog.DEFAULT_USER_AGENT }, out, r.stop + SchedulePlan.END_MARGIN_MS, { stop.get() }) { bytes ->
                            val t = System.currentTimeMillis()
                            if (t - lastShown >= 1_000) {
                                lastShown = t
                                scope.launch { recordingBytes[r.id] = bytes }
                            }
                        }
                    }
                } catch (e: Exception) {
                    StreamRecorder.Result(file.length(), e.message ?: e.javaClass.simpleName)
                }
            }
            recordingStops.remove(r.id)
            recordingBytes.remove(r.id)
            val size = file.length()
            editRecording(r.id) {
                if (it.state == Recording.CANCELLED) it.copy(bytes = size)
                else it.copy(state = if (size > 0) Recording.DONE else Recording.FAILED, bytes = size, error = result.error)
            }
            if (size == 0L) runCatching { file.delete() }
        }
    }

    /** Stops a running recording (keeping what it saved) or cancels a planned one. */
    fun stopRecording(r: Recording) {
        val running = recordingStops[r.id]
        if (running != null) {
            running.set(true)
            editRecording(r.id) { it.copy(error = tx("Elle durduruldu.", "Stopped by hand.")) }
        } else if (r.state == Recording.SCHEDULED) {
            editRecording(r.id) { it.copy(state = Recording.CANCELLED) }
        }
    }

    /** Running recordings, for asking before the app closes. */
    fun runningRecordings(): Int = recordingStops.size

    fun stopAllRecordings() = recordingStops.values.forEach { it.set(true) }

    /** Removes a finished recording from the list, and its file when [withFile]. */
    fun deleteRecording(r: Recording, withFile: Boolean) {
        if (r.active) return
        if (withFile && r.file.isNotEmpty()) runCatching { java.io.File(r.file).delete() }
        update { d -> d.copy(recordings = d.recordings.filter { it.id != r.id }) }
    }

    fun playRecording(r: Recording) {
        val file = java.io.File(r.file)
        if (!file.isFile) {
            message = tx("Kayıt dosyası bulunamadı: ", "Recording file not found: ") + r.file
            return
        }
        playing = PlayRequest(title = r.title, url = file.absolutePath, userAgent = "", live = false, resumeKey = file.absolutePath, startMs = data.resume[file.absolutePath] ?: 0)
    }

    fun openRecordingsFolder() {
        val dir = recordingsDir()
        dir.mkdirs()
        runCatching { java.awt.Desktop.getDesktop().open(dir) }.onFailure { message = dir.path }
    }

    // ---- Hiding ----

    fun hideChannel(channel: Channel) = editHidden(channels = { it + channel.streamUrl })
    fun showChannel(streamUrl: String) = editHidden(channels = { it - streamUrl })
    fun hideGroup(name: String) = editHidden(groups = { it + name })
    fun showGroup(name: String) = editHidden(groups = { it - name })

    /** Hidden channels of the active playlist that are still in it (name and address). */
    fun hiddenChannels(): List<Channel> {
        val hidden = data.hiddenChannelsOf(playlist?.id ?: 0).toSet()
        return content?.live.orEmpty().filter { it.streamUrl in hidden }
    }

    fun hiddenGroups(): List<String> = data.hiddenGroupsOf(playlist?.id ?: 0)

    private fun editHidden(channels: (List<String>) -> List<String> = { it }, groups: (List<String>) -> List<String> = { it }) {
        val p = playlist?.id ?: return
        update { d ->
            d.copy(
                hiddenChannels = d.hiddenChannels + (p to channels(d.hiddenChannelsOf(p)).distinct()),
                hiddenGroups = d.hiddenGroups + (p to groups(d.hiddenGroupsOf(p)).distinct()),
            )
        }
    }

    /** Programmes whose title contains [query] on the channels the user may see, from now on and still running. */
    fun searchProgrammes(query: String, now: Long): List<Pair<Channel, EpgProgramme>> {
        val channels = visibleChannels().associateBy { it.streamUrl }
        return guide.search(channels.keys.toList(), query, now).mapNotNull { (url, p) -> channels[url]?.let { it to p } }
    }

    fun channels(group: ChannelGroup, query: String = ""): List<Channel> {
        val visible = visibleChannels()
        val p = playlist?.id ?: 0
        val list = when (group) {
            is ChannelGroup.Favorites -> byUrl(visible, data.favoritesOf(p))
            is ChannelGroup.Recent -> byUrl(visible, data.recentOf(p))
            is ChannelGroup.All -> sorted(visible)
            is ChannelGroup.Category -> sorted(visible.filter { it.group == group.name })
            is ChannelGroup.Own -> byUrl(visible, ownLists().firstOrNull { it.name == group.name }?.channels.orEmpty())
        }
        return filter(list, query) { it.name }
    }

    private fun byUrl(channels: List<Channel>, urls: List<String>): List<Channel> {
        val byUrl = channels.associateBy { it.streamUrl }
        return urls.mapNotNull { byUrl[it] }
    }

    fun isFavorite(channel: Channel) = channel.streamUrl in data.favoritesOf(playlist?.id ?: 0)

    fun toggleFavorite(channel: Channel) {
        val p = playlist?.id ?: return
        update { d ->
            val list = d.favoritesOf(p)
            val next = if (channel.streamUrl in list) list - channel.streamUrl else list + channel.streamUrl
            d.copy(favorites = d.favorites + (p to next))
        }
    }

    fun playChannel(channel: Channel, list: List<Channel>) {
        val p = playlist ?: return
        val index = list.indexOfFirst { it.streamUrl == channel.streamUrl }.coerceAtLeast(0)
        noteRecent(channel)
        playing = PlayRequest(
            title = channel.name,
            url = channel.streamUrl,
            userAgent = catalog.userAgent(p, channel),
            live = true,
            channels = list.ifEmpty { listOf(channel) },
            index = index,
        )
    }

    fun noteRecent(channel: Channel) {
        val p = playlist?.id ?: return
        update { d -> d.copy(recent = d.recent + (p to (listOf(channel.streamUrl) + (d.recentOf(p) - channel.streamUrl)).take(RECENT_MAX))) }
    }

    /** A past programme from the archive, when the channel has one and the programme is still in it. */
    fun archiveUrl(channel: Channel, programme: EpgProgramme, now: Long = System.currentTimeMillis()): String? {
        if (!Catchup.isAvailable(channel.catchupDays, channel.catchupType, programme.start, now)) return null
        return Catchup.archiveUrl(channel.streamUrl, channel.catchupType, channel.catchupSource, programme.start, programme.stop, now, content?.account?.serverTimezone)
    }

    fun playArchive(channel: Channel, programme: EpgProgramme) {
        val p = playlist ?: return
        val url = archiveUrl(channel, programme) ?: return
        playing = PlayRequest(title = programme.title, subtitle = channel.name, url = url, userAgent = catalog.userAgent(p, channel), live = false)
    }

    // ---- Films and series ----

    fun playMovie(item: VodItem) {
        val p = playlist ?: return
        val url = catalog.movieUrl(p, item)
        playing = PlayRequest(title = item.name, url = url, userAgent = catalog.userAgent(p), live = false, resumeKey = url, startMs = data.resume[url] ?: 0)
    }

    fun playEpisode(series: VodItem, episode: io.github.ta3hrj.elm.core.Episode) {
        val p = playlist ?: return
        val url = catalog.episodeUrl(p, episode)
        playing = PlayRequest(
            title = episode.title,
            subtitle = series.name + tx(" · Sezon ${episode.season}, Bölüm ${episode.number}", " · Season ${episode.season}, Episode ${episode.number}"),
            url = url,
            userAgent = catalog.userAgent(p),
            live = false,
            resumeKey = url,
            startMs = data.resume[url] ?: 0,
        )
    }

    /** Remembers where a film stopped; near the end it counts as watched and starts from the beginning next time. */
    fun saveResume(key: String, positionMs: Long, lengthMs: Long) {
        val finished = lengthMs > 0 && positionMs > lengthMs - 120_000
        update { d ->
            val resume = if (finished || positionMs < 30_000) d.resume - key else d.resume + (key to positionMs)
            d.copy(resume = if (resume.size > RESUME_MAX) resume.entries.toList().takeLast(RESUME_MAX).associate { it.toPair() } else resume)
        }
    }

    suspend fun seriesInfo(item: VodItem) = withContext(Dispatchers.IO) {
        catalog.seriesInfo(playlist ?: error("no playlist"), item, content ?: error("no content"))
    }

    suspend fun movieInfo(item: VodItem) = withContext(Dispatchers.IO) { playlist?.let { catalog.movieInfo(it, item) } }

    fun vodCategories(items: List<VodItem>): List<String> {
        val names = items.map { it.category }.distinct()
        return if (settings.hideAdult) names.filter { !AdultContent.isAdultCategory(it) } else names
    }

    // ---- New versions ----

    /** Asks the update server; [manual] (the Settings button) also says when there is nothing new. */
    fun checkUpdates(manual: Boolean) {
        val updates = updates?.takeIf { it.enabled && !checkingUpdates } ?: return
        checkingUpdates = true
        scope.launch {
            val result = updates.check()
            checkingUpdates = false
            val now = System.currentTimeMillis()
            if (result != Updates.Check.Unreachable) update { it.copy(settings = it.settings.copy(updateCheckedAt = now)) }
            when (result) {
                is Updates.Check.Newer ->
                    newVersion = result.version.takeIf { manual || Updates.show(settings, it, now) }
                Updates.Check.UpToDate -> {
                    newVersion = null
                    if (manual) message = tx("ELM IPTV güncel ($appVersion).", "ELM IPTV is up to date ($appVersion).")
                }
                Updates.Check.Unreachable ->
                    if (manual) message = tx("Güncelleme sunucusuna ulaşılamadı.", "Could not reach the update server.")
            }
        }
    }

    /** "Later": the notice goes away and this version is not shown again for a few days. */
    fun postponeUpdate() {
        val version = newVersion ?: return
        newVersion = null
        updateSettings { it.copy(updatePostponedVersion = version, updatePostponedAt = System.currentTimeMillis()) }
    }

    // ---- Backup ----

    /** Writes a backup (encrypted with [password] when one is given) in the TV app's format. */
    fun exportBackup(file: java.io.File, password: String?) {
        val snapshot = data
        scope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    val plain = io.github.ta3hrj.elm.desktop.data.Backup.build(snapshot)
                    val text = if (password.isNullOrEmpty()) plain else io.github.ta3hrj.elm.desktop.data.BackupCrypto.encrypt(plain, password)
                    withContext(Dispatchers.IO) { file.writeText(text) }
                }
            }.onSuccess { message = tx("Yedek kaydedildi: ", "Backup saved: ") + file.path }
                .onFailure { message = tx("Yedek kaydedilemedi: ", "Could not save the backup: ") + it.message }
        }
    }

    /**
     * Adds what the backup has to what is here and returns a sentence saying what happened.
     * @throws io.github.ta3hrj.elm.desktop.data.BackupPasswordNeeded when the file needs its password
     */
    suspend fun restoreBackup(text: String, password: String?): String {
        val restored = withContext(Dispatchers.Default) { io.github.ta3hrj.elm.desktop.data.Backup.restore(text, data, password) }
        val before = playlist?.id
        update { restored.data }
        applyLanguage(settings.language)
        val p = playlist
        if (p != null && (p.id != before || content == null)) load(p, refresh = false) else if (p != null) reloadGuide()
        return tx("Geri yüklendi: ${restored.added} yeni liste.", "Restored: ${restored.added} new playlists.")
    }

    /** The guide again, after guide matches changed (from the downloaded guide in memory). */
    fun reloadGuide() {
        val p = playlist ?: return
        guide = baseGuide.withLinks(data.guideLinksOf(p.id)).shifted(p.guideShiftMinutes * 60_000L)
    }

    fun openErrorLog() {
        val file = storage.errorLog
        if (!file.isFile) {
            message = tx("Kayıtlı hata yok.", "No errors recorded.")
            return
        }
        runCatching { java.awt.Desktop.getDesktop().open(file) }.onFailure { message = file.path }
    }

    fun openReleasePage() {
        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(Updates.RELEASES_URL)) }
            .onFailure { message = Updates.RELEASES_URL }
    }

    // ---- Settings ----

    fun updateSettings(transform: (DesktopSettings) -> DesktopSettings) {
        val before = settings
        update { it.copy(settings = transform(it.settings)) }
        if (before.language != settings.language) applyLanguage(settings.language)
    }

    fun clearCaches() {
        catalogClear()
        message = tx("Önbellek temizlendi.", "Cache cleared.")
    }

    private fun catalogClear() {
        storage.clearCaches()
        refresh()
    }

    private fun applyLanguage(language: String) {
        Lang.apply(
            when (language) {
                "tr" -> Lang.Choice.TURKISH
                "en" -> Lang.Choice.ENGLISH
                else -> Lang.Choice.SYSTEM
            },
        )
    }

    companion object {
        const val RECENT_MAX = 30

        /** Names in alphabetical order, Turkish letters in their place. */
        val NAME_ORDER: Comparator<String> = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("tr")).let { c ->
            Comparator { a, b -> c.compare(a, b) }
        }

        /** [live] without hidden channels, hidden categories and (when [hideAdult]) adult categories. */
        fun visible(live: List<Channel>, hiddenChannels: Set<String>, hiddenGroups: Set<String>, hideAdult: Boolean): List<Channel> =
            live.filter {
                it.streamUrl !in hiddenChannels && it.group !in hiddenGroups &&
                    !(hideAdult && AdultContent.isAdultCategory(it.group))
            }

        fun sortChannels(channels: List<Channel>, sort: String): List<Channel> = when (sort) {
            DesktopSettings.SORT_NAME -> channels.sortedWith(compareBy(NAME_ORDER) { it.name })
            // Channels without a number go after the numbered ones, in list order.
            DesktopSettings.SORT_NUMBER -> channels.sortedBy { it.number ?: Int.MAX_VALUE }
            else -> channels
        }

        fun sortGroups(names: List<String>, sort: String): List<String> =
            if (sort == DesktopSettings.SORT_NAME) names.sortedWith(NAME_ORDER) else names
        const val RESUME_MAX = 500

        /** Case- and accent-free search, the same as on the TV ("cocuk" finds "ÇOCUK"). */
        fun <T> filter(items: List<T>, query: String, name: (T) -> String): List<T> {
            val q = SearchText.normalize(query)
            if (q.isEmpty()) return items
            return items.filter { SearchText.normalize(name(it)).contains(q) }
        }
    }
}
