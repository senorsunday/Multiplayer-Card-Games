package com.cardgames.core.crypto

import com.cardgames.core.platform.Digests

/** The code two people read out to each other to check that their devices reached one another directly. */
object SafetyCode {
    /**
     * Six digits (`XXX-XXX`) worked out from both devices' peer IDs and connection keys. Either device may be
     * [idA]. The app and the browser version both use this, so their codes always agree.
     */
    fun of(idA: String, pubA: String, idB: String, pubB: String): String {
        val (firstId, firstPub, secondId, secondPub) =
            if (idA <= idB) listOf(idA, pubA, idB, pubB) else listOf(idB, pubB, idA, pubA)
        val separator = byteArrayOf(0)
        val hash = Digests.sha256(
            "MCG-SAS-V1:".encodeToByteArray() + firstId.encodeToByteArray() + separator +
                firstPub.encodeToByteArray() + separator + secondId.encodeToByteArray() + separator +
                secondPub.encodeToByteArray()
        )
        val number = (((hash[0].toInt() and 0x7F) shl 24) or ((hash[1].toInt() and 0xFF) shl 16) or
            ((hash[2].toInt() and 0xFF) shl 8) or (hash[3].toInt() and 0xFF)) % 1_000_000
        // Not a formatter: the digits must be the same in every language.
        val digits = number.toString().padStart(6, '0')
        return "${digits.substring(0, 3)}-${digits.substring(3)}"
    }
}
