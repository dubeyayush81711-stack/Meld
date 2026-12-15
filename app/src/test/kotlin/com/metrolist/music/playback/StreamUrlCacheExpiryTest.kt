package com.wavy.music.playback

import com.wavy.music.wavy.PlaybackRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * His log on 15 Dec (realme RMP2102, build 0.9.0) showed every track dying in a loop:
 *
 *   WavyUrl: stale url media=tMgEYaclnQ0 route=1/4 client=- at=0ms of -9223372036854775807ms left=0s
 *
 * The lifetime of a freshly resolved URL was unknown, and unknown was stored as "expires now", so the cache threw the
 * URL away the instant it was stored, the player failed, and the re-resolve loop ran past its own budget forever.
 * These tests pin the rule that fixes it: an expiry we cannot read is not an expiry, and a track gets three routes.
 */
class StreamUrlCacheExpiryTest {
    private var now = 1_700_000_000_000L

    private fun cache() = StreamUrlCache(maxEntries = 8, currentTimeMillis = { now })

    private fun put(
        c: StreamUrlCache,
        url: String = "https://rr1.example.test/videoplayback?id=abc",
        secs: Int = 0,
    ) = c.put(
        mediaId = "m1",
        url = url,
        requestHeaders = emptyMap(),
        clientName = "web",
        expiresInSeconds = secs,
    )

    @Test
    fun aUrlWithNoLifetimeIsNeverStale() {
        val c = cache()
        put(c, secs = 0)
        assertNotNull("a URL with no lifetime given must still be usable", c.get("m1"))
        assertEquals("unknown lifetime must read as unknown, not as zero", -1L, c.remainingSeconds("m1"))
        // six hours later nothing said it expires, so it is still usable
        now += 6 * 60 * 60 * 1000L
        assertNotNull(c.get("m1"))
        assertEquals(-1L, c.remainingSeconds("m1"))
    }

    @Test
    fun theSentinelFromHisLogIsNotAnExpiry() {
        val c = cache()
        // the value that came back on his phone, and its Int-sized relatives: all of them mean "no lifetime known"
        put(c, secs = Int.MIN_VALUE)
        assertNotNull(c.get("m1"))
        assertEquals(-1L, c.remainingSeconds("m1"))
    }

    @Test
    fun aKnownFutureLifetimeIsKept() {
        val c = cache()
        put(c, secs = 3600)
        assertEquals(3600L, c.remainingSeconds("m1"))
        assertNotNull(c.get("m1"))
        now += 3_601_000L
        assertNull("a lifetime that really lapsed must be dropped", c.get("m1"))
    }

    @Test
    fun aKnownLifetimeInsideTheRefreshWindowIsRefreshedEarly() {
        val c = cache()
        put(c, secs = 90)
        // the pre-emptive timer only acts on a lifetime it can read, and this one is inside its window
        val left = c.remainingSeconds("m1")
        assertEquals(90L, left)
        assertTrue(left in 1..120)
    }

    @Test
    fun theUrlsOwnExpiryIsUsedWhenTheResolverGivesNone() {
        val c = cache()
        val expireAt = now / 1000L + 900L
        put(c, url = "https://rr1.example.test/videoplayback?id=abc&expire=$expireAt", secs = 0)
        assertEquals(900L, c.remainingSeconds("m1"))
        assertNotNull(c.get("m1"))
    }

    @Test
    fun aPastExpiryOnAFreshUrlIsNotTreatedAsExpired() {
        val c = cache()
        val expireAt = now / 1000L - 100L
        put(c, url = "https://rr1.example.test/videoplayback?id=abc&expire=$expireAt", secs = 0)
        assertEquals("an expire we cannot trust must read as unknown", -1L, c.remainingSeconds("m1"))
        assertNotNull("a URL we were just handed is played, not discarded", c.get("m1"))
    }

    @Test
    fun aTrackGetsTwoRoutesAndNoMore() {
        assertTrue("route 1 re-resolves YouTube", PlaybackRules.staleRouteAllowed(1))
        assertTrue("route 2 asks the second source, so JioSaavn can actually run", PlaybackRules.staleRouteAllowed(2))
        assertFalse("a third route must be refused: re-resolve, then the second source, then the next track", PlaybackRules.staleRouteAllowed(3))
        assertFalse("route 4 must be refused, so route=5/4 can never happen", PlaybackRules.staleRouteAllowed(4))
        assertFalse(PlaybackRules.staleRouteAllowed(5))
        assertFalse(PlaybackRules.staleRouteAllowed(0))
        assertTrue("route 2 is the second source, not another YouTube try", PlaybackRules.isSecondSourceRoute(2))
        assertFalse(PlaybackRules.isSecondSourceRoute(1))
    }
}
