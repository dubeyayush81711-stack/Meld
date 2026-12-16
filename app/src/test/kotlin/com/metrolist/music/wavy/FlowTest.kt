package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowTest {
    private fun cue(id: String, artist: String, energy: Int) = SetAdmission.Cue(Track(id, id, artist, null, 200, null, null), energy, "")

    @Test fun tempoClassesClimbAndNeverJump() {
        val cues = listOf(cue("a", "One", 9), cue("b", "Two", 2), cue("c", "Three", 6), cue("d", "Four", 1), cue("e", "Five", 8))
        val bands = Flow.order(cues).map { Flow.band(it.energy) }
        assertEquals(bands.sorted(), bands)
    }

    @Test fun oneArtistNeverRunsMoreThanThreeInARow() {
        val cues = (1..9).map { cue("k$it", "Karan Aujla", 7) } + (1..3).map { cue("s$it", "Shubh", 7) }
        val order = Flow.order(cues)
        var run = 1
        var worst = 1
        for (i in 1 until order.size) {
            run = if (order[i].track.artist == order[i - 1].track.artist) run + 1 else 1
            if (run > worst) worst = run
        }
        assertTrue("longest run $worst", worst <= Flow.RUN)
        assertEquals(cues.size, order.size)
        assertEquals(cues.map { it.track.id }.toSet(), order.map { it.track.id }.toSet())
    }

    @Test fun theBiggestSongInAClassComesFirstAndNothingIsLost() {
        val cues = listOf(cue("small", "A", 5), cue("big", "B", 5), cue("mid", "C", 5))
        val fame = mapOf("big" to 9.0, "mid" to 5.0, "small" to 1.0)
        val order = Flow.order(cues) { fame[it.id] ?: 0.0 }
        assertEquals("big", order.first().track.id)
        assertEquals(3, order.size)
    }

    @Test fun aTwoSongListIsLeftAlone() {
        val cues = listOf(cue("a", "A", 3), cue("b", "B", 9))
        assertEquals(cues, Flow.order(cues))
    }
}
