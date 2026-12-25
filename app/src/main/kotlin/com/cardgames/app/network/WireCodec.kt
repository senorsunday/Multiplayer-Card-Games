package com.cardgames.app.network

import com.cardgames.core.crypto.*
import com.cardgames.core.model.*
import com.cardgames.core.protocol.HostHandoffAuth
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Binary Protocol Buffers v3 wire codec for encoding [TableMessage] across Nearby Connections,
 * LAN TCP sockets, DirectPeerLink, and RemoteRelayTransport (Issue #26).
 *
 * Automatically decodes legacy JSON payloads (starting with `{`) for backward compatibility.
 */
object WireCodec {
    fun encode(message: TableMessage): ByteArray = TableMessageProtobufCodec.encode(message)

    fun encodeLegacyJson(message: TableMessage): ByteArray {
        val obj = JSONObject()
        when (message) {
            is TableMessage.LobbySync -> {
                obj.put("t", "lobby_sync")
                obj.put("matchId", message.matchId)
                obj.put("hostPeerId", message.hostPeerId)
                obj.put("rulesetCode", message.rulesetCode)
                obj.put("playTempo", message.playTempo.name)
                obj.put("fairPlayMode", message.fairPlayMode.name)
                obj.put("seats", JSONArray().apply {
                    for (s in message.seats) {
                        put(JSONObject().apply {
                            put("idx", s.seatIndex)
                            put("peerId", s.peerId)
                            put("name", s.displayName)
                            put("ai", s.isAi)
                            put("tier", s.aiDifficultyTier)
                            s.aiRunnerPeerId?.let { put("runner", it) }
                            s.partnershipId?.let { put("partner", it) }
                            put("sitOut", s.sittingOut)
                            put("chips", s.playChips)
                        })
                    }
                })
                obj.put("spectators", JSONArray().apply {
                    for (sp in message.spectators) {
                        put(JSONObject().apply {
                            put("peerId", sp.peerId)
                            put("name", sp.displayName)
                        })
                    }
                })
                if (message.initialDealSeed != 0L) {
                    obj.put("initialDealSeed", message.initialDealSeed)
                }
            }
            is TableMessage.ShufflePass -> {
                obj.put("t", "shuffle_pass")
                obj.put("dealId", message.dealId)
                obj.put("step", message.stepIndex)
                obj.put("deck", JSONArray(message.deckHex))
            }
            is TableMessage.LockSlotsPass -> {
                obj.put("t", "lock_slots")
                obj.put("dealId", message.dealId)
                obj.put("step", message.stepIndex)
                obj.put("locked", JSONArray(message.lockedHex))
            }
            is TableMessage.PrivateSlotKeyShare -> {
                obj.put("t", "priv_key")
                obj.put("dealId", message.dealId)
                obj.put("slot", message.slotId)
                obj.put("key", message.keyHex)
            }
            is TableMessage.PublicSlotKeyReveal -> {
                obj.put("t", "pub_key")
                obj.put("dealId", message.dealId)
                obj.put("slot", message.slotId)
                obj.put("key", message.keyHex)
            }
            is TableMessage.PassCardKeyShare -> {
                obj.put("t", "pass_key")
                obj.put("dealId", message.dealId)
                obj.put("slot", message.slotId)
                obj.put("to", message.recipientPeerId)
                obj.put("key", message.keyHex)
            }
            is TableMessage.ResignUndrawnKeys -> {
                obj.put("t", "resign_keys")
                obj.put("dealId", message.dealId)
                obj.put("keys", JSONObject().apply {
                    for ((k, v) in message.keysHex) put(k.toString(), v)
                })
            }
            is TableMessage.CommitBroadcast -> {
                obj.put("t", "commit")
                obj.put("dealId", message.commit.dealId)
                obj.put("phaseId", message.commit.phaseId)
                obj.put("peerId", message.commit.peerId)
                obj.put("hash", message.commit.commitHashHex)
                obj.put("sig", message.commit.signatureHex)
            }
            is TableMessage.RevealBroadcast -> {
                obj.put("t", "reveal")
                obj.put("dealId", message.reveal.dealId)
                obj.put("phaseId", message.reveal.phaseId)
                obj.put("peerId", message.reveal.peerId)
                obj.put("choice", message.reveal.choice)
                obj.put("nonce", message.reveal.nonceHex)
                obj.put("sig", message.reveal.signatureHex)
            }
            is TableMessage.HostCommitBroadcast -> {
                obj.put("t", "host_commit")
                obj.put("dealId", message.commitment.dealId)
                obj.put("hostKey", message.commitment.hostPublicKeyHex)
                obj.put("hash", message.commitment.deckHashHex)
                obj.put("sig", message.commitment.signatureHex)
            }
            is TableMessage.HostPrivateHandGrant -> {
                obj.put("t", "host_hand")
                obj.put("dealId", message.dealId)
                obj.put("to", message.targetPeerId)
                obj.put("cards", JSONObject().apply {
                    for ((slot, cardId) in message.slotToCardId) put(slot.toString(), cardId)
                })
            }
            is TableMessage.HostPublicCardReveal -> {
                obj.put("t", "host_pub")
                obj.put("dealId", message.dealId)
                obj.put("slot", message.slotId)
                obj.put("cardId", message.cardId)
            }
            is TableMessage.HostAuditBroadcast -> {
                obj.put("t", "host_audit")
                obj.put("dealId", message.auditReveal.dealId)
                obj.put("order", JSONArray(message.auditReveal.deckOrder))
                obj.put("nonce", message.auditReveal.dealNonceHex)
                obj.put("sig", message.auditReveal.signatureHex)
            }
            is TableMessage.RaceClaimMessage -> {
                obj.put("t", "race_claim")
                obj.put("dealId", message.claim.dealId)
                obj.put("raceId", message.claim.raceId)
                obj.put("peerId", message.claim.peerId)
                obj.put("ts", message.claim.clientTimestampMs)
                obj.put("sig", message.claim.signatureHex)
            }
            is TableMessage.RaceVerdictBroadcast -> {
                obj.put("t", "race_verdict")
                obj.put("dealId", message.verdict.dealId)
                obj.put("raceId", message.verdict.raceId)
                obj.put("winner", message.verdict.winnerPeerId)
                obj.put("seq", message.verdict.hostSequence)
                obj.put("hostKey", message.verdict.hostPublicKeyHex)
                obj.put("sig", message.verdict.hostSignatureHex)
            }
            is TableMessage.HouseRuleProposal -> {
                obj.put("t", "hr_prop")
                obj.put("id", message.proposalId)
                obj.put("key", message.key)
                obj.put("val", message.value)
                obj.put("by", message.proposedByPeerId)
                if (message.signatureHex.isNotEmpty()) obj.put("sig", message.signatureHex)
                if (message.matchId.isNotEmpty()) obj.put("m", message.matchId)
            }
            is TableMessage.HouseRuleVote -> {
                obj.put("t", "hr_vote")
                obj.put("id", message.proposalId)
                obj.put("by", message.voterPeerId)
                obj.put("ok", message.approve)
                if (message.signatureHex.isNotEmpty()) obj.put("sig", message.signatureHex)
                if (message.proposalDigestHex.isNotEmpty()) obj.put("d", message.proposalDigestHex)
                if (message.revision != 0) obj.put("rev", message.revision)
            }
            is TableMessage.PeerHello -> {
                obj.put("t", "peer_hello")
                obj.put("room", message.roomCode)
                obj.put("peerId", message.peerId)
                obj.put("name", message.displayName)
                obj.put("spec", message.isSpectator)
                obj.put("ballots", message.signsBallots)
                obj.put("browser", message.isBrowserGuest)
                obj.put("handover", message.followsHandover)
            }
            is TableMessage.SeatMove -> {
                obj.put("t", "seat_move")
                obj.put("matchId", message.matchId)
                obj.put("seq", message.sequenceNumber)
                obj.put("seat", message.seatIndex)
                obj.put("act", message.encodedAction)
            }
            is TableMessage.PeerReady -> {
                obj.put("t", "peer_ready")
                obj.put("room", message.roomCode)
                obj.put("peerId", message.peerId)
                obj.put("ready", message.ready)
                obj.put("seat", message.claimedSeatIndex)
            }
            is TableMessage.LobbyRulesPreview -> {
                obj.put("t", "lobby_preview")
                obj.put("room", message.roomCode)
                obj.put("presetId", message.presetId)
                obj.put("rulesetCode", message.rulesetCode)
                obj.put("seatCount", message.seatCount)
            }
            is TableMessage.ResyncRequest -> {
                obj.put("t", "resync_req")
                obj.put("matchId", message.matchId)
                obj.put("peerId", message.peerId)
                obj.put("name", message.displayName)
            }
            is TableMessage.ResyncState -> {
                // The JSON form has no score ledger, bags, loans, pre-deal scores, or Compendium state:
                // refuse a state it would lose them from (the Protobuf form carries them all).
                require(
                    message.dealScoreLedger.isEmpty() &&
                        message.spadesBagsByTeam.values.all { it == 0 } &&
                        message.loans.isEmpty &&
                        message.dealStartScoresBySeat.isEmpty() &&
                        message.compendiumState == null &&
                        message.gameCarry.isEmpty()
                ) {
                    "This table state needs the binary wire format"
                }
                obj.put("t", "resync_state")
                obj.put("matchId", message.matchId)
                obj.put("presetId", message.presetId)
                obj.put("rulesetCode", message.rulesetCode)
                obj.put("dealNumber", message.dealNumber)
                obj.put("dealSeed", message.dealSeed)
                obj.put("actions", JSONArray(message.actionHistory))
                obj.put("scores", JSONObject().apply {
                    for ((k, v) in message.cumulativeScores) put(k.toString(), v)
                })
                obj.put("seats", JSONArray().apply {
                    for (s in message.seats) {
                        put(JSONObject().apply {
                            put("idx", s.seatIndex)
                            put("peerId", s.peerId)
                            put("name", s.displayName)
                            put("ai", s.isAi)
                            put("tier", s.aiDifficultyTier)
                            s.aiRunnerPeerId?.let { put("runner", it) }
                            s.partnershipId?.let { put("partner", it) }
                            put("sitOut", s.sittingOut)
                            put("chips", s.playChips)
                        })
                    }
                })
                obj.put("spectators", JSONArray().apply {
                    for (sp in message.spectators) {
                        put(JSONObject().apply {
                            put("peerId", sp.peerId)
                            put("name", sp.displayName)
                        })
                    }
                })
                obj.put("botHeld", JSONArray(message.botHeldSeats.sorted()))
            }
            is TableMessage.SeatBotTakeover -> {
                obj.put("t", "bot_takeover")
                obj.put("matchId", message.matchId)
                obj.put("seat", message.seatIndex)
                obj.put("hold", message.botHolding)
            }
            is TableMessage.SeatView -> {
                obj.put("t", "seat_view")
                obj.put("matchId", message.matchId)
                obj.put("seat", message.seatIndex)
                obj.put("deal", message.dealNumber)
                obj.put("position", message.position)
                obj.put("view", java.util.Base64.getEncoder().encodeToString(message.view))
            }
            is TableMessage.TableHandover ->
                throw IllegalArgumentException("A table handover needs the binary wire format")
            is TableMessage.HostMigration -> {
                obj.put("t", "host_migration")
                obj.put("matchId", message.matchId)
                obj.put("newHost", message.newHostPeerId)
                obj.put("term", message.term)
                obj.put("grantedBy", message.grantedByPeerId)
                obj.put("sig", message.signatureHex)
                obj.put("replaced", JSONArray(message.replacedHostPeerIds))
            }
            // Newer than the JSON form, which exists only for apps from before protobuf.
            is TableMessage.PartyUpdate, is TableMessage.PartyState -> error("Party messages have no JSON form")
        }
        return obj.toString().toByteArray(Charsets.UTF_8)
    }

    const val MAX_WIRE_MESSAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_JSON_SEATS = 64
    private const val MAX_JSON_DECK_ITEMS = 1024
    private const val MAX_JSON_ACTIONS = 2_000

    fun decode(bytes: ByteArray): TableMessage {
        require(bytes.isNotEmpty() && bytes.size <= MAX_WIRE_MESSAGE_BYTES) {
            "Wire message size out of bounds (${bytes.size} bytes)"
        }
        // Standard legacy JSON payloads start with '{'. Try protobuf first otherwise so a protobuf
        // LobbySync whose tag byte 0x0A ('\n') is followed by 123-byte length 0x7B ('{') is never
        // misclassified as whitespace-prefixed JSON.
        if ((bytes[0].toInt() and 0xFF) == '{'.code) {
            return decodeLegacyJson(bytes)
        }
        val protoAttempt = runCatching { TableMessageProtobufCodec.decode(bytes) }
        if (protoAttempt.isSuccess) {
            return protoAttempt.getOrThrow()
        }
        val firstNonWs = bytes.firstOrNull { b ->
            val c = b.toInt() and 0xFF
            c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code
        }
        if (firstNonWs != null && (firstNonWs.toInt() and 0xFF) == '{'.code) {
            return decodeLegacyJson(bytes)
        }
        throw protoAttempt.exceptionOrNull()!!
    }

    fun decodeLegacyJson(bytes: ByteArray): TableMessage {
        require(bytes.size <= MAX_WIRE_MESSAGE_BYTES) { "Legacy JSON message exceeds limit" }
        val obj = JSONObject(bytes.toString(Charsets.UTF_8))
        return when (val t = obj.getString("t")) {
            "lobby_sync" -> {
                val seatsArr = obj.getJSONArray("seats")
                val seatCount = minOf(seatsArr.length(), MAX_JSON_SEATS)
                val seats = (0 until seatCount).map { i ->
                    val s = seatsArr.getJSONObject(i)
                    Seat(
                        seatIndex = s.getInt("idx"),
                        peerId = s.getString("peerId"),
                        displayName = s.getString("name"),
                        isAi = s.optBoolean("ai", false),
                        aiDifficultyTier = s.optInt("tier", 5),
                        aiRunnerPeerId = s.optString("runner").takeIf { it.isNotEmpty() },
                        partnershipId = s.optString("partner").takeIf { it.isNotEmpty() },
                        sittingOut = s.optBoolean("sitOut", false),
                        playChips = s.optLong("chips", 0L)
                    )
                }
                val specArr = obj.optJSONArray("spectators")
                val spectators = if (specArr == null) emptyList() else (0 until minOf(specArr.length(), MAX_JSON_SEATS)).map { i ->
                    val sp = specArr.getJSONObject(i)
                    Spectator(sp.getString("peerId"), sp.getString("name"))
                }
                TableMessage.LobbySync(
                    matchId = obj.getString("matchId"),
                    hostPeerId = obj.getString("hostPeerId"),
                    rulesetCode = obj.getString("rulesetCode"),
                    playTempo = PlayTempo.valueOf(obj.getString("playTempo")),
                    fairPlayMode = FairPlayMode.valueOf(obj.getString("fairPlayMode")),
                    seats = seats,
                    spectators = spectators,
                    initialDealSeed = obj.optLong("initialDealSeed", 0L)
                )
            }
            "shuffle_pass" -> TableMessage.ShufflePass(obj.getString("dealId"), obj.getInt("step"), obj.getJSONArray("deck").toBoundedStringList(MAX_JSON_DECK_ITEMS))
            "lock_slots" -> TableMessage.LockSlotsPass(obj.getString("dealId"), obj.getInt("step"), obj.getJSONArray("locked").toBoundedStringList(MAX_JSON_DECK_ITEMS))
            "priv_key" -> TableMessage.PrivateSlotKeyShare(obj.getString("dealId"), obj.getInt("slot"), obj.getString("key"))
            "pub_key" -> TableMessage.PublicSlotKeyReveal(obj.getString("dealId"), obj.getInt("slot"), obj.getString("key"))
            "pass_key" -> TableMessage.PassCardKeyShare(obj.getString("dealId"), obj.getInt("slot"), obj.getString("to"), obj.getString("key"))
            "resign_keys" -> {
                val m = obj.getJSONObject("keys")
                val map = m.keys().asSequence().take(MAX_JSON_DECK_ITEMS).associate { it.toInt() to m.getString(it) }
                TableMessage.ResignUndrawnKeys(obj.getString("dealId"), map)
            }
            "commit" -> TableMessage.CommitBroadcast(SignedCommit(obj.getString("dealId"), obj.getString("phaseId"), obj.getString("peerId"), obj.getString("hash"), obj.getString("sig")))
            "reveal" -> TableMessage.RevealBroadcast(SignedReveal(obj.getString("dealId"), obj.getString("phaseId"), obj.getString("peerId"), obj.getString("choice"), obj.getString("nonce"), obj.getString("sig")))
            "host_commit" -> TableMessage.HostCommitBroadcast(HostDealCommitment(obj.getString("dealId"), obj.getString("hostKey"), obj.getString("hash"), obj.getString("sig")))
            "host_hand" -> {
                val m = obj.getJSONObject("cards")
                val map = m.keys().asSequence().take(MAX_JSON_DECK_ITEMS).associate { it.toInt() to m.getInt(it) }
                TableMessage.HostPrivateHandGrant(obj.getString("dealId"), obj.getString("to"), map)
            }
            "host_pub" -> TableMessage.HostPublicCardReveal(obj.getString("dealId"), obj.getInt("slot"), obj.getInt("cardId"))
            "host_audit" -> {
                val arr = obj.getJSONArray("order")
                val list = (0 until minOf(arr.length(), MAX_JSON_DECK_ITEMS)).map { arr.getInt(it) }
                TableMessage.HostAuditBroadcast(HostDealAuditReveal(obj.getString("dealId"), list, obj.getString("nonce"), obj.getString("sig")))
            }
            "race_claim" -> TableMessage.RaceClaimMessage(RaceClaim(obj.getString("dealId"), obj.getString("raceId"), obj.getString("peerId"), obj.getLong("ts"), obj.getString("sig")))
            "race_verdict" -> TableMessage.RaceVerdictBroadcast(RaceVerdict(obj.getString("dealId"), obj.getString("raceId"), obj.getString("winner"), obj.getLong("seq"), obj.getString("hostKey"), obj.getString("sig")))
            "hr_prop" -> TableMessage.HouseRuleProposal(
                obj.getString("id"),
                obj.getString("key"),
                obj.getString("val"),
                obj.getString("by"),
                obj.optString("sig", ""),
                obj.optString("m", "")
            )
            "hr_vote" -> TableMessage.HouseRuleVote(
                obj.getString("id"),
                obj.getString("by"),
                obj.getBoolean("ok"),
                obj.optString("sig", ""),
                obj.optString("d", ""),
                obj.optInt("rev", 0)
            )
            "peer_hello" -> TableMessage.PeerHello(obj.getString("room"), obj.getString("peerId"), obj.getString("name"), obj.optBoolean("spec", false),
                obj.optBoolean("ballots", false), obj.optBoolean("browser", false), obj.optBoolean("handover", false))
            "seat_move" -> TableMessage.SeatMove(obj.getString("matchId"), obj.getInt("seq"), obj.getInt("seat"), obj.getString("act"))
            "peer_ready" -> TableMessage.PeerReady(obj.getString("room"), obj.getString("peerId"), obj.getBoolean("ready"), obj.optInt("seat", -1))
            "lobby_preview" -> TableMessage.LobbyRulesPreview(obj.getString("room"), obj.getString("presetId"), obj.getString("rulesetCode"), obj.getInt("seatCount"))
            "resync_req" -> TableMessage.ResyncRequest(obj.getString("matchId"), obj.getString("peerId"), obj.getString("name"))
            "resync_state" -> {
                val scoresObj = obj.optJSONObject("scores")
                val scores = if (scoresObj == null) emptyMap() else scoresObj.keys().asSequence().take(MAX_JSON_SEATS).associate { it.toInt() to scoresObj.getInt(it) }
                val seatsArr = obj.optJSONArray("seats")
                val seats = if (seatsArr == null) emptyList() else (0 until minOf(seatsArr.length(), MAX_JSON_SEATS)).map { i ->
                    val s = seatsArr.getJSONObject(i)
                    Seat(s.getInt("idx"), s.getString("peerId"), s.getString("name"), s.optBoolean("ai", false), s.optInt("tier", 5), s.optString("runner").takeIf { it.isNotEmpty() }, partnershipId = s.optString("partner").takeIf { it.isNotEmpty() }, sittingOut = s.optBoolean("sitOut", false), playChips = s.optLong("chips", 0L))
                }
                val specArr = obj.optJSONArray("spectators")
                val specs = if (specArr == null) emptyList() else (0 until minOf(specArr.length(), MAX_JSON_SEATS)).map { i ->
                    val sp = specArr.getJSONObject(i)
                    Spectator(sp.getString("peerId"), sp.getString("name"))
                }
                val botArr = obj.optJSONArray("botHeld")
                val botHeld = if (botArr == null) emptySet() else (0 until minOf(botArr.length(), MAX_JSON_SEATS)).map { botArr.getInt(it) }.toSet()
                TableMessage.ResyncState(
                    matchId = obj.getString("matchId"),
                    presetId = obj.getString("presetId"),
                    rulesetCode = obj.getString("rulesetCode"),
                    dealNumber = obj.getInt("dealNumber"),
                    dealSeed = obj.getLong("dealSeed"),
                    actionHistory = obj.optJSONArray("actions")?.let { arr ->
                        // A truncated history cannot be replayed to the current state: reject rather than restore it partially.
                        require(arr.length() <= MAX_JSON_ACTIONS) { "Resync action history exceeds $MAX_JSON_ACTIONS actions" }
                        arr.toBoundedStringList(MAX_JSON_ACTIONS)
                    }.orEmpty(),
                    cumulativeScores = scores,
                    seats = seats,
                    spectators = specs,
                    botHeldSeats = botHeld
                )
            }
            "bot_takeover" -> TableMessage.SeatBotTakeover(obj.getString("matchId"), obj.getInt("seat"), obj.getBoolean("hold"))
            "seat_view" -> TableMessage.SeatView(
                obj.getString("matchId"),
                obj.getInt("seat"),
                obj.getInt("deal"),
                obj.getInt("position"),
                java.util.Base64.getDecoder().decode(obj.getString("view"))
            )
            "host_migration" -> TableMessage.HostMigration(obj.getString("matchId"), obj.getString("newHost"), obj.getInt("term"),
                obj.optString("grantedBy", ""), obj.optString("sig", ""),
                obj.optJSONArray("replaced")?.let { arr ->
                    (0 until minOf(arr.length(), HostHandoffAuth.MAX_REPLACED_HOSTS)).map { arr.getString(it) }
                }.orEmpty())
            else -> throw IllegalArgumentException("Unknown wire message type: $t")
        }
    }

    private fun JSONArray.toBoundedStringList(maxItems: Int): List<String> =
        (0 until minOf(length(), maxItems)).map { getString(it) }
}
