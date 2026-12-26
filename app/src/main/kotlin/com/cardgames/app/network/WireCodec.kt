package com.cardgames.app.network

import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec

/**
 * Binary Protocol Buffers v3 wire codec for encoding [TableMessage] across Nearby Connections,
 * LAN TCP sockets, DirectPeerLink, and RemoteRelayTransport (Issue #26).
 */
object WireCodec {
    const val MAX_WIRE_MESSAGE_BYTES = 2 * 1024 * 1024

    fun encode(message: TableMessage): ByteArray = TableMessageProtobufCodec.encode(message)

    fun decode(bytes: ByteArray): TableMessage {
        require(bytes.isNotEmpty() && bytes.size <= MAX_WIRE_MESSAGE_BYTES) {
            "Wire message size out of bounds (${bytes.size} bytes)"
        }
        return TableMessageProtobufCodec.decode(bytes)
    }
}
