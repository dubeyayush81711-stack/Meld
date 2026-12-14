// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue rule Ayush asked for on 14 Dec: his own listening first, related to the song playing, a real share of
 *  famous songs, never a repeat, never a language he did not pick. */
class QueueSeedTest {

    private val now = 1_767_000_000_000L
    private fun t(id: String, artist: String, title: String = "Song $id") = Track(id, title, artist, null, 200, null, null)

    private fun cand(track: Track, lang: String? = "hindi", fame: Float = 0f, play: QueueSeed.Play? = null) =
        QueueSeed.Cand(track, lang, fame, play)

    private fun play(track: Track, plays: Int, done: Int, skips: Int, agoMs: Long = 2L * 24 * 3600 * 1000) =
        QueueSeed.Play(track.id, track.title, track.artist, "hindi", plays, done, skips, now - agoMs)

    private val seed = t("seed", "Arijit Singh", "Kesariya")

    @Test
    fun nothingRepeatsAndTheSeedNeverComesBack() {
        val pool = listOf(cand(seed), cand(t("a", "X")), cand(t("b", "Y")), cand(t("a", "X")))
        val picks = QueueSeed.plan(pool, seed, "hindi", heard = setOf("b"), want = 10, nowMs = now)
        assertEquals(listOf("a"), picks.map { it.track.id })
    }

    @Test
    fun aLanguageHeDidNotPickNeverEntersTheQueue() {
        val pool = listOf(cand(t("hi", "A")), cand(t("pa", "B"), lang = "punjabi"), cand(t("en", "C"), lang = "international"))
        val picks = QueueSeed.plan(pool, seed, "hindi", want = 10, nowMs = now)
        assertEquals(listOf("hi"), picks.map { it.track.id })
    }

    @Test
    fun aRealShareOfTheQueueIsFamous() {
        val pool = ArrayList<QueueSeed.Cand>()
        repeat(20) { pool.add(cand(t("f$it", "Famous $it"), fame = 0.8f)) }
        repeat(60) { pool.add(cand(t("n$it", "Unknown $it"), fame = 0.05f)) }
        val picks = QueueSeed.plan(pool, seed, "hindi", want = 20, nowMs = now)
        val famous = picks.count { it.track.id.startsWith("f") }
        assertTrue("at least 35% famous, was $famous of ${picks.size}", famous >= 7)
        // and they are mixed through the queue, not dumped at the end
        assertTrue("famous song inside the first five", picks.take(5).any { it.track.id.startsWith("f") })
    }

    @Test
    fun aSongHeFinishesAndReplaysBeatsOneHeNeverPlayed() {
        val played = t("played", "Same Artist")
        val cold = t("cold", "Same Artist")
        val pool = listOf(cand(cold), cand(played, play = play(played, plays = 6, done = 5, skips = 0)))
        val picks = QueueSeed.plan(pool, seed, "hindi", want = 2, nowMs = now)
        assertEquals("the song he keeps finishing comes first", "played", picks.first().track.id)
    }

    @Test
    fun aSongHeKeepsSkippingFallsBehindOneHeFinishes() {
        val skipped = t("skipped", "A")
        val finished = t("finished", "B")
        val pool = listOf(cand(skipped, play = play(skipped, plays = 5, done = 0, skips = 5)), cand(finished, play = play(finished, plays = 5, done = 5, skips = 0)))
        val picks = QueueSeed.plan(pool, seed, "hindi", want = 2, nowMs = now)
        assertEquals("finished", picks.first().track.id)
    }

    @Test
    fun noArtistTakesOverTheQueue() {
        val pool = ArrayList<QueueSeed.Cand>()
        repeat(12) { pool.add(cand(t("k$it", "Karan Aujla"))) }
        listOf("Diljit Dosanjh", "AP Dhillon", "Shubh", "Jubin Nautiyal", "Arijit Singh", "Sidhu Moose Wala").forEach { a ->
            repeat(3) { pool.add(cand(t(a.take(2) + it, a))) }
        }
        val picks = QueueSeed.plan(pool, seed, "hindi", want = 20, nowMs = now)
        assertEquals("twenty slots are filled when the pool has them", 20, picks.size)
        val artists = picks.map { it.track.artist }
        for (i in 2 until artists.size) {
            assertTrue("no artist three picks running at $i", !(artists[i] == artists[i - 1] && artists[i] == artists[i - 2]))
        }
        assertTrue("at most three songs per artist", artists.groupingBy { it }.eachCount().values.all { it <= 3 })
    }

    @Test
    fun oneArtistAloneNeverTakesThreeSlotsRunning() {
        // a pool of one artist: two slots, then the rule wins over filling the queue with the same voice
        val pool = (0 until 12).map { cand(t("k$it", "Karan Aujla")) }
        assertEquals(2, QueueSeed.plan(pool, seed, "hindi", want = 10, nowMs = now).size)
    }

    @Test
    fun aThinHistoryStillFillsTheQueueFromTheCatalogue() {
        val pool = (0 until 8).map { cand(t("c$it", "Artist $it"), fame = if (it < 3) 0.9f else 0.1f) }
        val picks = QueueSeed.plan(pool, seed, "hindi", want = 6, nowMs = now)
        assertEquals("the queue is not short just because history is", 6, picks.size)
    }

    @Test
    fun anEmptyPoolGivesNothingRatherThanInventingSongs() {
        assertTrue(QueueSeed.plan(emptyList(), seed, "hindi", want = 10, nowMs = now).isEmpty())
    }

    @Test
    fun theSameUploadOfTheSameSongEntersOnce() {
        // two different ids, same song: a duplicate upload is still the same song
        val a = Track("u1", "Kesariya (Official Video)", "Arijit Singh", null, 200, null, null)
        val b = Track("u2", "Kesariya", "Arijit Singh", null, 200, null, null)
        val picks = QueueSeed.plan(listOf(cand(a), cand(b)), seed, "hindi", want = 10, nowMs = now)
        assertEquals(1, picks.size)
    }

    @Test
    fun historyWeightRewardsFinishingAndDecaysWithTime() {
        val fresh = QueueSeed.Play("x", "t", "a", "hindi", plays = 4, completions = 4, skips = 0, lastPlayedMs = now - 3600_000L)
        val old = fresh.copy(lastPlayedMs = now - 60L * 24 * 3600 * 1000)
        val skipped = fresh.copy(completions = 0, skips = 4)
        assertTrue("a finished song counts", QueueSeed.historyWeight(fresh, now) > 0.5)
        assertTrue("an old listen counts less", QueueSeed.historyWeight(old, now) < QueueSeed.historyWeight(fresh, now))
        assertTrue("skipping counts against a song", QueueSeed.historyWeight(skipped, now) == 0.0)
        assertTrue("never played is zero", QueueSeed.historyWeight(null, now) == 0.0)
    }
}
