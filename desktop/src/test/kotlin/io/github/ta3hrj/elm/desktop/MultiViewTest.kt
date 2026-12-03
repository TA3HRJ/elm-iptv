package io.github.ta3hrj.elm.desktop

import io.github.ta3hrj.elm.core.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiViewTest {
    private fun ch(n: Int) = Channel("C$n", "G", "http://c$n")

    @Test
    fun `up to four windows, sound follows the selection unless kept`() {
        var mv = MultiView().add(ch(1)).add(ch(2)).add(null)
        assertEquals(3, mv.panes.size)
        assertEquals(2, mv.selected)
        assertEquals(2, mv.audible)
        mv = mv.add(ch(4))
        assertTrue(mv.full)
        assertSame(mv, mv.add(ch(5)))
        val second = mv.panes[1].id
        mv = mv.select(second).keepAudio(second).select(mv.panes[0].id)
        assertEquals(0, mv.selected)
        assertEquals(1, mv.audible)
        mv = mv.replace(mv.panes[2].id, ch(3))
        assertEquals("C3", mv.panes[2].channel?.name)
        assertEquals(listOf(1, 2), MultiView.columns(1).let { listOf(it, MultiView.columns(3)) })
    }

    @Test
    fun `removing windows keeps the selection and ids, the last one closes it`() {
        var mv = MultiView().add(ch(1)).add(ch(2)).add(ch(3))
        val ids = mv.panes.map { it.id }
        mv = mv.keepAudio(ids[1]).remove(ids[1])!!
        assertNull(mv.audioPaneId)
        assertEquals(listOf(ids[0], ids[2]), mv.panes.map { it.id })
        assertEquals(1, mv.selected) // was the third, now the second
        mv = mv.add(ch(4))
        assertTrue(mv.panes.last().id !in ids)
        mv = mv.remove(mv.panes[0].id)!!.remove(mv.panes[1].id)!!
        assertEquals(1, mv.panes.size)
        assertEquals(0, mv.selected)
        assertNull(mv.remove(mv.panes[0].id))
    }
}
