package com.cardgames.core.crypto

import kotlin.test.Test
import kotlin.test.assertEquals

/** Runs on the JVM (the app) and in WebAssembly (the browser version), which must agree on every code. */
class SafetyCodeTest {
    private val host = "aa".repeat(32)
    private val guest = "0b".repeat(32)

    /** Frozen: an older version of either app computes these same codes. */
    @Test
    fun codesStayTheSameOnEveryPlatform() {
        assertEquals("254-432", SafetyCode.of(host, "hostKey", guest, "guestKey"))
        assertEquals("004-392", SafetyCode.of(host, "hostKey", guest, "guestKey1"))
    }

    @Test
    fun bothEndsWorkOutTheSameCode() {
        assertEquals(SafetyCode.of(host, "hostKey", guest, "guestKey"), SafetyCode.of(guest, "guestKey", host, "hostKey"))
    }
}
