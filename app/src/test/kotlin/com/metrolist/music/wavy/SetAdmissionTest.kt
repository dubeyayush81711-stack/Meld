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

    private fun ids(n: Int) = tracks.take(n).map { it.id }.toSet()

    @Test fun partyUsesMeasuredUpperBandAndBirthdayPrefersPlaylistMembers() {
        val party = SetAdmission.select(tracks, answer.copy(occasion = "Club night"), emptySet(), emptySet(), profiles, emptyMap())
        assertEquals(3, party.tier)
        assertEquals(4, party.cues.size)
        assertEquals(tracks.last(), party.cues.first().track)
        assertFalse(party.cues.any { it.track in tracks.take(4) })
        val birthday = SetAdmission.select(tracks, answer.copy(occasion = "Birthday"), emptySet(), emptySet(), profiles,
            mapOf(("hindi" to "birthday") to ids(4)))
        // a birthday playlist is real evidence, so it is honoured even for a song the audio would not call energetic
        assertEquals(2, birthday.tier)
        assertEquals(8, birthday.cues.size)
        assertEquals(tracks[3], birthday.cues.first().track)
    }

    @Test fun weddingIsProvenByItsPlaylistAndFallsBackToThePlaylistNotToNothing() {
        val wedding = answer.copy(occasion = "Sangeet")
        val members = mapOf(("hindi" to "wedding") to ids(3))
        val strict = SetAdmission.select(tracks, wedding, emptySet(), emptySet(), profiles, members)
        assertEquals(3, strict.tier)
        assertEquals(tracks.take(3), strict.cues.map { it.track })
        // the audio never arrives: the playlist that names the wedding is still real evidence, so the set is not empty
        val listed = SetAdmission.select(tracks, wedding, emptySet(), emptySet(), emptyMap(), members)
        assertEquals(2, listed.tier)
        assertEquals(3, listed.cues.size)
        // with two of the three already played nothing honest is left, and the note says which gate was short
        val short = SetAdmission.select(tracks, wedding, emptySet(), setOf(tracks[0].id, tracks[1].id), profiles, members)
        assertTrue(short.cues.isEmpty())
        assertEquals(0, short.tier)
        assertTrue(short.note.contains("wedding"))
        // no wedding playlist at all is not a wedding set, whatever the audio says
        assertTrue(SetAdmission.select(tracks, wedding, emptySet(), emptySet(), profiles, emptyMap()).cues.isEmpty())
    }

    @Test fun energeticMoodAcceptsAPartyPlaylistWhenNoAudioWasMeasured() {
        val party = SetAdmission.select(tracks, answer.copy(occasion = "Club night"), emptySet(), emptySet(), emptyMap(),
            mapOf(("hindi" to "party") to ids(4)))
        assertEquals(2, party.tier)
        assertEquals(4, party.cues.size)
    }

    @Test fun chosenKindsAreAUnionSoPartyAndWeddingTogetherStillFills() {
        val kinds = setOf("hindi|party", "hindi|wedding")
        val members = mapOf(("hindi" to "party") to ids(6), ("hindi" to "wedding") to ids(2))
        // the party playlist and the measured audio are used together, so the set says which evidence it rests on
        val strict = SetAdmission.select(tracks, answer.copy(occasion = "Club night"), kinds, emptySet(), profiles, members)
        assertEquals(2, strict.tier)
        assertEquals(8, strict.cues.size)
        // with no audio at all the playlist that names the kind is still enough, and both kinds are honoured
        val listed = SetAdmission.select(tracks, answer.copy(occasion = "Club night"), kinds, emptySet(), emptyMap(), members)
        assertEquals(2, listed.tier)
        assertEquals(6, listed.cues.size)
        assertEquals(setOf(tracks[0], tracks[1]), listed.cues.take(2).map { it.track }.toSet())
    }

    @Test fun aWeddingOccasionWithNoWeddingPlaylistSaysSoInsteadOfReturningTwoSongs() {
        val wedding = answer.copy(occasion = "Sangeet")
        val result = SetAdmission.select(tracks, wedding, setOf("hindi|party"), emptySet(), profiles,
            mapOf(("hindi" to "party") to ids(6), ("hindi" to "wedding") to emptySet()))
        assertTrue(result.cues.isEmpty())
        assertTrue(result.note, result.note.contains("wedding playlist"))
        assertTrue(result.note, result.note.contains("A set needs at least 3 songs"))
    }

    @Test fun survivorsDropPlayedSongsAndKeepTheGuestList() {
        val withGuest = answer.copy(artists = setOf("Artist 3"))
        assertEquals(listOf(tracks[2]), SetAdmission.survivors(tracks, withGuest, emptySet()))
        assertEquals(7, SetAdmission.survivors(tracks, answer, setOf(tracks[0].id)).size)
    }

    @Test fun pcmProducesRelativeEnergyWithoutPretendingSilenceHasAMood() {
        val rate = 8000
        fun tone(gain: Double) = FloatArray(rate * 6) { (sin(it * 2 * PI * 330 / rate) * gain).toFloat() }
        assertNull(SetAdmission.profile(FloatArray(rate * 6), rate))
        assertTrue(SetAdmission.profile(tone(0.30), rate)!!.energy > SetAdmission.profile(tone(0.10), rate)!!.energy)
    }
}
