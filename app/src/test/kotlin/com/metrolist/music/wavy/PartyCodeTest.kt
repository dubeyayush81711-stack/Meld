package com.metrolist.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartyCodeTest {
    @Test fun plainCode() = assertEquals("K7M2QX", partyCodeFrom("k7m2qx"))
    @Test fun wavyLink() = assertEquals("K7M2QX", partyCodeFrom("wavy-room:K7M2QX"))
    @Test fun otherQrIsWrong() { assertNull(partyCodeFrom("https://example.com/pay?x=1")); assertNull(partyCodeFrom("upi://pay?pa=a@b")); assertNull(partyCodeFrom("")) }
    @Test fun badLengthOrLetters() { assertNull(partyCodeFrom("ABC")); assertNull(partyCodeFrom("ABCDEFG")); assertNull(partyCodeFrom("ABCD0I")) }
}
