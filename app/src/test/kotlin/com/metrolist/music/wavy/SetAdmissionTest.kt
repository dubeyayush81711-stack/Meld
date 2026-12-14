package com.wavy.music.wavy

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SetAdmissionTest {
    private val tracks = (1..8).map { i -> Track("track_$i", "तुम ही हो $i", "Artist $i, Arijit Singh", null, 200, null, null) }
    private val answer = SetFilter.Answer(setOf("hindi"), emptySet(), "", "")
    private val profiles = tracks.mapIndexed { i, t -> t.id to SetAdmission.Profile(110.0, 0.06 + i * 0.033, 0.30) }.toMap()
    init { LangGuard.rememberChart("hindi", tracks) }

    @Test fun partyUsesMeasuredUpperBandAndBirthdayPrefersPlaylistMembers() {
        val party = SetAdmission.select(tracks, answer.copy(occasion = "Club night"), emptySet(), emptySet(), profiles, emptyMap())
        assertEquals(tracks.takeLast(4).reversed(), party.map { it.track })
        val birthday = SetAdmission.select(tracks, answer.copy(occasion = "Birthday"), emptySet(), emptySet(), profiles,
            mapOf(("hindi" to "birthday") to setOf(party.last().track.id)))
        assertEquals(party.size, birthday.size)
        assertEquals(party.last().track, birthday.first().track)
    }

    @Test fun weddingRequiresMembershipAndMeasuredAudioAndNeverReturnsOneOrTwo() {
        val wedding = answer.copy(occasion = "Sangeet")
        val members = mapOf(("hindi" to "wedding") to tracks.take(3).map { it.id }.toSet())
        assertEquals(tracks.take(3), SetAdmission.select(tracks, wedding, emptySet(), emptySet(), profiles, members).map { it.track })
        assertTrue(SetAdmission.select(tracks, wedding, emptySet(), setOf(tracks.first().id), profiles, members).isEmpty())
        assertTrue(SetAdmission.select(tracks, wedding, emptySet(), emptySet(), emptyMap(), members).isEmpty())
    }

    @Test fun pcmProducesRelativeEnergyWithoutPretendingSilenceHasAMood() {
        val rate = 8000
        fun tone(gain: Double) = FloatArray(rate * 6) { (sin(it * 2 * PI * 330 / rate) * gain).toFloat() }
        assertNull(SetAdmission.profile(FloatArray(rate * 6), rate))
        assertTrue(SetAdmission.profile(tone(0.30), rate)!!.energy > SetAdmission.profile(tone(0.10), rate)!!.energy)
    }
}
