package app.tasbih.memorize

import app.tasbih.memorize.remote.MemorizeItemDto
import app.tasbih.memorize.remote.MemorizeMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MemorizeMergeTest {
    private fun local(updatedAt: Long, dirty: Boolean) =
        MemorizeItemEntity("a", "Аль-Мульк 1–5", 25, 1, null, 1, updatedAt, null, dirty)

    private fun remote(updatedAt: Long, deletedAt: Long? = null) =
        MemorizeItemDto("a", "Аль-Мульк 1–10", 40, 2, null, 1, updatedAt, deletedAt)

    @Test fun newerRemoteWins() {
        val m = MemorizeMerge.merge(local(10, dirty = true), remote(20))!!
        assertEquals("Аль-Мульк 1–10", m.label)
        assertFalse(m.dirty)
    }

    @Test fun newerLocalIsKept() {
        assertNull(MemorizeMerge.merge(local(30, dirty = true), remote(20)))
    }

    @Test fun unknownRemoteIsAdded() {
        assertEquals(40, MemorizeMerge.merge(null, remote(5))!!.repetitions)
    }

    @Test fun remoteDeletionArrives() {
        assertEquals(20L, MemorizeMerge.merge(local(10, dirty = false), remote(20, deletedAt = 20))!!.deletedAt)
    }
}
