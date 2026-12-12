package com.cardgames.web.net

import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec

/**
 * Browser-to-browser direct invite over a WebRTC data channel, with no server of ours in between:
 * the Hub shares an offer code, the guest answers with a reply code. Data channels are encrypted
 * by DTLS. Frames are the same protobuf TableMessages as every other link, base64-encoded.
 */
class RtcLink private constructor(
    private val listener: LinkListener,
    override val linkId: String
) : PeerLink {
    override val kind = ConnectionKind.BROWSER_DIRECT_INVITE
    private var rtcId = ""
    private var open = false

    /** The remote side's id: the guest's identity key once it says hello, until then the link id. */
    var remotePeerId: String = linkId

    override fun connectedPeers(): Set<String> = if (open) setOf(remotePeerId) else emptySet()

    override fun send(peerId: String, message: TableMessage) {
        if (!open) return
        rtcSend(rtcId, kotlin.io.encoding.Base64.Default.encode(TableMessageProtobufCodec.encode(message)))
    }

    /** True once [close] ran: callbacks for this link are dropped. */
    var isClosed = false
        private set

    override fun close() {
        isClosed = true
        if (rtcId.isNotEmpty()) rtcClose(rtcId)
        open = false
    }

    private fun onOpen() {
        open = true
        listener.onPeerConnected(this, remotePeerId)
    }

    private fun onText(text: String) {
        val bytes = runCatching { kotlin.io.encoding.Base64.Default.decode(text) }.getOrNull() ?: return
        val msg = runCatching { TableMessageProtobufCodec.decode(bytes) }.getOrNull() ?: return
        listener.onMessage(this, remotePeerId, msg)
    }

    /**
     * Runs when this attempt ends without its channel ever opening (ICE failed, or it timed out
     * after the reply was applied), so the Hub can retire it and offer a fresh invite.
     */
    var onAttemptFailed: (() -> Unit)? = null

    private fun onClosed() {
        if (open) {
            open = false
            listener.onPeerDisconnected(this, remotePeerId)
        } else if (!isClosed) {
            onAttemptFailed?.invoke()
        }
    }

    /**
     * Hub side: call [completeWithAnswer] with the guest's reply code. [onResult] says whether the
     * reply was applied; the channel opening is reported separately ([onAttemptFailed] if it doesn't).
     */
    fun completeWithAnswer(answerCode: String, onResult: (Boolean) -> Unit) {
        val clean = answerCode.trim().removePrefix(ANSWER_PREFIX)
        rtcComplete(rtcId, clean) { ok ->
            onResult(ok)
            if (ok) rtcLater(OPEN_TIMEOUT_MS) { if (!open && !isClosed) onAttemptFailed?.invoke() }
        }
    }

    companion object {
        const val OFFER_PREFIX = "MCGW1O:"
        const val ANSWER_PREFIX = "MCGW1A:"
        /** How long an applied reply has to open its channel before the attempt counts as failed. */
        private const val OPEN_TIMEOUT_MS = 30_000
        private var counter = 0

        fun createOffer(listener: LinkListener, onOffer: (RtcLink, String?) -> Unit): RtcLink {
            val link = RtcLink(listener, "rtc-${++counter}")
            link.rtcId = rtcCreateOffer(
                { _, offer -> if (!link.isClosed) onOffer(link, offer.takeIf { it.isNotEmpty() }?.let { OFFER_PREFIX + it }) },
                { link.onOpen() },
                { t -> link.onText(t) },
                { link.onClosed() }
            )
            return link
        }

        fun acceptOffer(offerCode: String, listener: LinkListener, onAnswer: (RtcLink, String?) -> Unit): RtcLink {
            val link = RtcLink(listener, "rtc-${++counter}")
            val clean = offerCode.trim().substringAfter(OFFER_PREFIX)
            link.rtcId = rtcAcceptOffer(
                clean,
                { _, answer -> if (!link.isClosed) onAnswer(link, answer.takeIf { it.isNotEmpty() }?.let { ANSWER_PREFIX + it }) },
                { link.onOpen() },
                { t -> link.onText(t) },
                { link.onClosed() }
            )
            return link
        }
    }
}

@JsFun("(onOffer, onOpen, onMessage, onClose) => window.mcgRtc.createOffer((id, o) => onOffer(id, o), () => onOpen(), (t) => onMessage(t), () => onClose())")
private external fun rtcCreateOffer(onOffer: (String, String) -> Unit, onOpen: () -> Unit, onMessage: (String) -> Unit, onClose: () -> Unit): String

@JsFun("(offer, onAnswer, onOpen, onMessage, onClose) => window.mcgRtc.acceptOffer(offer, (id, a) => onAnswer(id, a), () => onOpen(), (t) => onMessage(t), () => onClose())")
private external fun rtcAcceptOffer(offer: String, onAnswer: (String, String) -> Unit, onOpen: () -> Unit, onMessage: (String) -> Unit, onClose: () -> Unit): String

@JsFun("(id, answer, cb) => window.mcgRtc.completeOffer(id, answer, (ok) => cb(ok))")
private external fun rtcComplete(id: String, answer: String, cb: (Boolean) -> Unit)

@JsFun("(id, text) => window.mcgRtc.send(id, text)")
private external fun rtcSend(id: String, text: String): Boolean

@JsFun("(id) => window.mcgRtc.close(id)")
private external fun rtcClose(id: String)

@JsFun("(ms, cb) => { setTimeout(() => cb(), ms); }")
private external fun rtcLater(ms: Int, cb: () -> Unit)
