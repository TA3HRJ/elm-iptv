package io.github.ta3hrj.elm.desktop

import io.github.ta3hrj.elm.core.Channel

/** One window of the multi-view; [id] stays the same while it lives, so its player does too. */
data class Pane(val id: Int, val channel: Channel?)

/**
 * Up to [MAX] channels side by side. Sound comes from the selected window, or from the one it was kept on.
 */
data class MultiView(
    val panes: List<Pane> = emptyList(),
    val selected: Int = 0,
    /** The pane id the sound stays on; null = it follows the selection. */
    val audioPaneId: Int? = null,
    private val nextId: Int = 1,
) {
    val full: Boolean get() = panes.size >= MAX

    /** Index of the window that is heard. */
    val audible: Int get() = audioPaneId?.let { id -> panes.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: selected

    fun add(channel: Channel?): MultiView =
        if (full) this else copy(panes = panes + Pane(nextId, channel), selected = panes.size, nextId = nextId + 1)

    fun replace(paneId: Int, channel: Channel): MultiView = copy(panes = panes.map { if (it.id == paneId) it.copy(channel = channel) else it })

    /** Null when the last window goes. */
    fun remove(paneId: Int): MultiView? {
        val index = panes.indexOfFirst { it.id == paneId }
        if (index < 0) return this
        val rest = panes.filterIndexed { i, _ -> i != index }
        if (rest.isEmpty()) return null
        val sel = when {
            selected > index -> selected - 1
            selected == index -> index.coerceAtMost(rest.size - 1)
            else -> selected
        }
        return copy(panes = rest, selected = sel, audioPaneId = audioPaneId.takeIf { it != paneId })
    }

    fun select(paneId: Int): MultiView = panes.indexOfFirst { it.id == paneId }.let { if (it < 0) this else copy(selected = it) }

    /** Keeps the sound on [paneId], or (null) lets it follow the selection again. */
    fun keepAudio(paneId: Int?): MultiView = copy(audioPaneId = paneId)

    companion object {
        const val MAX = 4
        fun columns(count: Int): Int = if (count <= 1) 1 else 2
    }
}
