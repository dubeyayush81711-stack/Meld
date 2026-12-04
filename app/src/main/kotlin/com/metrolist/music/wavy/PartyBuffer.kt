package com.metrolist.music.wavy

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/** True while this phone is inside a Party room. Outside a room nothing here changes how playback buffers. */
object PartyBuffer { @Volatile var inRoom = false }

/**
 * Same buffering as before (start at 0.75 s, 5 s after a stall), except inside a Party room where, after a stall, a phone waits for 9 s of audio
 * before it resumes. A weak phone or network then pauses once and comes back stable, instead of stop-and-go pieces that the room hears as breaks.
 */
@OptIn(UnstableApi::class)
class PartyAwareLoadControl : DefaultLoadControl() {
    // DefaultLoadControl() starts at 2.5 s and resumes after a stall at 5 s; the app has always started at 0.75 s, so that stays
    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val ok = super.shouldStartPlayback(parameters)
        if (!parameters.rebuffering) return ok || parameters.bufferedDurationUs >= 750_000L
        if (!ok || !PartyBuffer.inRoom) return ok
        return parameters.bufferedDurationUs >= 9_000_000L
    }
}
