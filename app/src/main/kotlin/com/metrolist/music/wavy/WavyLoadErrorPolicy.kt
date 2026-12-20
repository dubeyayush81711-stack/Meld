// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * One wrong answer from a CDN edge is not a song that does not exist.
 *
 * His phone reported "2005 ERROR_CODE_IO_FILE_NOT_FOUND" thirteen seconds into a track whose URL served perfectly from
 * here, and the earlier malformed-container failures were reads dying partway through a file that is fine in full. The
 * default policy does not retry a 404 at all, so a single bad response ends the song. This retries a dropped read, a
 * 404, a 410, a 403 and any 5xx a couple of times before the player gives up, and leaves every other decision to the
 * default policy.
 */
class WavyLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(3) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val code = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val worthAnotherTry = code == null || code == 403 || code == 404 || code == 410 || code >= 500
        if (!worthAnotherTry || loadErrorInfo.errorCount > 2) {
            // The decision is written down: a failure row now says whether this policy retried or handed the song over.
            // Without it a mid-song stop could not be told apart from a stop the policy never saw (20 Dec).
            WavyLog.w("WavyLoad", "giving up attempt=" + loadErrorInfo.errorCount + " code=" + (code ?: -1))
            return super.getRetryDelayMsFor(loadErrorInfo)
        }
        val wait = 400L * loadErrorInfo.errorCount
        WavyLog.w("WavyLoad", "retry attempt=" + loadErrorInfo.errorCount + " code=" + (code ?: -1) + " wait=" + wait + "ms")
        return wait
    }
}
