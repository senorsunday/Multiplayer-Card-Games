package com.cardgames.core.crypto

/**
 * Shows a signaling relay that whoever joins a room as a peer ID owns it: peer IDs are Ed25519 public keys.
 * The relay lets only them take the place of an older connection that no longer answers, as after a phone
 * changed network. The room is part of it, so a proof is worth nothing in another room.
 */
object RelayPlaceProof {
    /** The signature in hex, or null without a usable [privateKeyHex]. */
    fun create(roomCode: String, peerId: String, privateKeyHex: String?): String? =
        privateKeyHex?.takeIf { it.isNotBlank() }?.let { key ->
            runCatching { Ed25519.sign(message(roomCode, peerId), key.hexToBytes()).toHex() }.getOrNull()
        }

    /** Must match `provesPeerID` in signaling-server/server.go. */
    private fun message(roomCode: String, peerId: String): ByteArray = "MCG-PLACE-V1|$roomCode|$peerId".encodeToByteArray()
}
