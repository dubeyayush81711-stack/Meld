package com.metrolist.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Test

class HumanErrTest {
    private val off = "No connection. Check your internet and try again."
    @Test fun noInternet() = assertEquals(off, humanErr(java.net.UnknownHostException("Unable to resolve host")))
    @Test fun readTimedOut() = assertEquals(off, humanErr(java.net.SocketTimeoutException("Read timed out")))
    @Test fun connectionReset() = assertEquals(off, humanErr(java.net.SocketException("Connection reset")))
    @Test fun tlsDrop() = assertEquals(off, humanErr(javax.net.ssl.SSLException("Software caused connection abort")))
    @Test fun streamEnded() = assertEquals(off, humanErr(java.io.IOException("unexpected end of stream")))
    @Test fun serverRuleKeptApart() = assertEquals("The host has locked this.", humanErr(ApiError("locked by host", 400)))
    @Test fun unknownIsGeneric() = assertEquals("Something went wrong. Please try again.", humanErr(ApiError("boom", 500)))
}
