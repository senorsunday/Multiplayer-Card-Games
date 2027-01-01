package com.cardgames.core.protocol

import com.cardgames.core.platform.ByteArrayOutputStream
import com.cardgames.core.crypto.*
import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.storage.AcceptedTurnReplyGuard
import com.cardgames.core.storage.CompendiumRestoreState
import com.cardgames.core.storage.HostedSeat
import com.cardgames.core.storage.HostedTable
import com.cardgames.core.storage.PausedMatchSnapshot
import com.cardgames.core.table.QuickCallout

/**
 * Pure-Kotlin standard Protocol Buffers v3 binary wire writer and reader (Issue #26).
 * Conforms strictly to the Protobuf v3 wire specification (varint, zigzag sint32/sint64,
 * length-delimited strings/bytes/submessages, packed repeated integers, and unknown-field skipping)
 * matching `core/src/commonMain/proto/mcg_wire.proto` with zero extra APK dependency footprint.
 */
object ProtoWire {
    const val WIRE_VARINT = 0
    const val WIRE_FIXED64 = 1
    const val WIRE_LENGTH_DELIMITED = 2
    const val WIRE_FIXED32 = 5

    fun encodeZigZag32(n: Int): Long = ((n shl 1) xor (n shr 31)).toLong() and 0xFFFF_FFFFL
    fun decodeZigZag32(n: Long): Int = ((n ushr 1).toInt()) xor (-(n and 1L).toInt())

    fun encodeZigZag64(n: Long): Long = (n shl 1) xor (n shr 63)
    fun decodeZigZag64(n: Long): Long = (n ushr 1) xor -(n and 1L)
}

class ProtoWriter {
    private val out = ByteArrayOutputStream(64)

    fun writeTag(fieldNumber: Int, wireType: Int) {
        writeRawVarint64(((fieldNumber shl 3) or wireType).toLong())
    }

    fun writeRawVarint64(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    fun writeInt32(fieldNumber: Int, value: Int, writeDefault: Boolean = false) {
        if (value == 0 && !writeDefault) return
        writeTag(fieldNumber, ProtoWire.WIRE_VARINT)
        writeRawVarint64(value.toLong())
    }

    fun writeSInt32(fieldNumber: Int, value: Int, writeDefault: Boolean = false) {
        if (value == 0 && !writeDefault) return
        writeTag(fieldNumber, ProtoWire.WIRE_VARINT)
        writeRawVarint64(ProtoWire.encodeZigZag32(value))
    }

    fun writeInt64(fieldNumber: Int, value: Long, writeDefault: Boolean = false) {
        if (value == 0L && !writeDefault) return
        writeTag(fieldNumber, ProtoWire.WIRE_VARINT)
        writeRawVarint64(value)
    }

    fun writeSInt64(fieldNumber: Int, value: Long, writeDefault: Boolean = false) {
        if (value == 0L && !writeDefault) return
        writeTag(fieldNumber, ProtoWire.WIRE_VARINT)
        writeRawVarint64(ProtoWire.encodeZigZag64(value))
    }

    fun writeBool(fieldNumber: Int, value: Boolean, writeDefault: Boolean = false) {
        if (!value && !writeDefault) return
        writeTag(fieldNumber, ProtoWire.WIRE_VARINT)
        out.write(if (value) 1 else 0)
    }

    fun writeString(fieldNumber: Int, value: String, writeDefault: Boolean = false) {
        if (value.isEmpty() && !writeDefault) return
        val bytes = value.encodeToByteArray()
        writeBytes(fieldNumber, bytes, writeDefault = true)
    }

    fun writeBytes(fieldNumber: Int, bytes: ByteArray, writeDefault: Boolean = false) {
        if (bytes.isEmpty() && !writeDefault) return
        writeTag(fieldNumber, ProtoWire.WIRE_LENGTH_DELIMITED)
        writeRawVarint64(bytes.size.toLong())
        out.write(bytes)
    }

    /** Writes [bytes] as they are, with no tag or length. */
    fun writeRaw(bytes: ByteArray) = out.write(bytes)

    fun writeMessage(fieldNumber: Int, block: ProtoWriter.() -> Unit) {
        val child = ProtoWriter()
        child.block()
        val payload = child.toByteArray()
        writeTag(fieldNumber, ProtoWire.WIRE_LENGTH_DELIMITED)
        writeRawVarint64(payload.size.toLong())
        out.write(payload)
    }

    fun writePackedInt32(fieldNumber: Int, values: List<Int>) {
        if (values.isEmpty()) return
        val packed = ProtoWriter()
        for (v in values) packed.writeRawVarint64(v.toLong())
        writeBytes(fieldNumber, packed.toByteArray(), writeDefault = true)
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

class ProtoReader(
    private val data: ByteArray,
    private var pos: Int = 0,
    private val limit: Int = data.size,
    private val depth: Int = 0
) {
    companion object {
        private const val MAX_RECURSION_DEPTH = 32
    }

    fun hasMore(): Boolean = pos < limit

    fun readTag(): Int {
        if (pos >= limit) return 0
        return readRawVarint64().toInt()
    }

    fun readRawVarint64(): Long {
        var shift = 0
        var result = 0L
        while (shift < 64) {
            if (pos >= limit) throw IllegalArgumentException("Truncated protobuf varint")
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalArgumentException("Malformed protobuf varint (>10 bytes)")
    }

    fun readInt32(): Int = readRawVarint64().toInt()
    fun readSInt32(): Int = ProtoWire.decodeZigZag32(readRawVarint64())
    fun readInt64(): Long = readRawVarint64()
    fun readSInt64(): Long = ProtoWire.decodeZigZag64(readRawVarint64())
    fun readBool(): Boolean = readRawVarint64() != 0L

    fun readBytes(): ByteArray {
        val rawLen = readRawVarint64()
        if (rawLen < 0L || rawLen > (limit - pos).toLong()) {
            throw IllegalArgumentException("Invalid protobuf length-delimited field length: $rawLen")
        }
        val len = rawLen.toInt()
        val slice = data.copyOfRange(pos, pos + len)
        pos += len
        return slice
    }

    fun readString(): String = readBytes().decodeToString()

    fun readSubReader(): ProtoReader {
        if (depth >= MAX_RECURSION_DEPTH) {
            throw IllegalArgumentException("Protobuf nesting depth exceeds limit ($MAX_RECURSION_DEPTH)")
        }
        val rawLen = readRawVarint64()
        if (rawLen < 0L || rawLen > (limit - pos).toLong()) {
            throw IllegalArgumentException("Invalid protobuf submessage length: $rawLen")
        }
        val len = rawLen.toInt()
        val sub = ProtoReader(data, pos, pos + len, depth + 1)
        pos += len
        return sub
    }

    fun readPackedInt32(dest: MutableList<Int>, maxItems: Int = 4096) {
        val sub = readSubReader()
        while (sub.hasMore()) {
            val v = sub.readInt32()
            if (dest.size < maxItems) {
                dest += v
            }
        }
    }

    fun skipField(wireType: Int) {
        when (wireType) {
            ProtoWire.WIRE_VARINT -> readRawVarint64()
            ProtoWire.WIRE_FIXED64 -> {
                if (8 > limit - pos) throw IllegalArgumentException("Truncated fixed64 field")
                pos += 8
            }
            ProtoWire.WIRE_LENGTH_DELIMITED -> {
                val rawLen = readRawVarint64()
                if (rawLen < 0L || rawLen > (limit - pos).toLong()) {
                    throw IllegalArgumentException("Truncated length-delimited field")
                }
                pos += rawLen.toInt()
            }
            ProtoWire.WIRE_FIXED32 -> {
                if (4 > limit - pos) throw IllegalArgumentException("Truncated fixed32 field")
                pos += 4
            }
            else -> throw IllegalArgumentException("Unsupported protobuf wire type: $wireType")
        }
    }
}

/**
 * Standard Protobuf v3 codec for all 19 [TableMessage] variants matching `mcg_wire.proto`.
 */
object TableMessageProtobufCodec {

    fun encode(message: TableMessage): ByteArray = ProtoWriter().apply {
        when (message) {
            is TableMessage.LobbySync -> writeMessage(1) {
                writeString(1, message.matchId)
                writeString(2, message.hostPeerId)
                writeString(3, message.rulesetCode)
                writeInt32(4, message.playTempo.ordinal)
                writeInt32(5, message.fairPlayMode.ordinal)
                for (seat in message.seats) {
                    writeMessage(6) { writeSeat(seat) }
                }
                for (spec in message.spectators) {
                    writeMessage(7) {
                        writeString(1, spec.peerId)
                        writeString(2, spec.displayName)
                    }
                }
                writeSInt64(8, message.initialDealSeed)
            }
            is TableMessage.ShufflePass -> writeMessage(2) {
                writeString(1, message.dealId)
                writeInt32(2, message.stepIndex)
                for (hex in message.deckHex) writeString(3, hex, writeDefault = true)
            }
            is TableMessage.LockSlotsPass -> writeMessage(3) {
                writeString(1, message.dealId)
                writeInt32(2, message.stepIndex)
                for (hex in message.lockedHex) writeString(3, hex, writeDefault = true)
            }
            is TableMessage.PrivateSlotKeyShare -> writeMessage(4) {
                writeString(1, message.dealId)
                writeInt32(2, message.slotId)
                writeString(3, message.keyHex)
            }
            is TableMessage.PublicSlotKeyReveal -> writeMessage(5) {
                writeString(1, message.dealId)
                writeInt32(2, message.slotId)
                writeString(3, message.keyHex)
            }
            is TableMessage.PassCardKeyShare -> writeMessage(6) {
                writeString(1, message.dealId)
                writeInt32(2, message.slotId)
                writeString(3, message.recipientPeerId)
                writeString(4, message.keyHex)
            }
            is TableMessage.ResignUndrawnKeys -> writeMessage(7) {
                writeString(1, message.dealId)
                for ((k, v) in message.keysHex) {
                    writeMessage(2) {
                        writeInt32(1, k, writeDefault = true)
                        writeString(2, v)
                    }
                }
            }
            is TableMessage.CommitBroadcast -> writeMessage(8) {
                writeString(1, message.commit.dealId)
                writeString(2, message.commit.phaseId)
                writeString(3, message.commit.peerId)
                writeString(4, message.commit.commitHashHex)
                writeString(5, message.commit.signatureHex)
            }
            is TableMessage.RevealBroadcast -> writeMessage(9) {
                writeString(1, message.reveal.dealId)
                writeString(2, message.reveal.phaseId)
                writeString(3, message.reveal.peerId)
                writeString(4, message.reveal.choice)
                writeString(5, message.reveal.nonceHex)
                writeString(6, message.reveal.signatureHex)
            }
            is TableMessage.HostCommitBroadcast -> writeMessage(10) {
                writeString(1, message.commitment.dealId)
                writeString(2, message.commitment.hostPublicKeyHex)
                writeString(3, message.commitment.deckHashHex)
                writeString(4, message.commitment.signatureHex)
            }
            is TableMessage.HostPrivateHandGrant -> writeMessage(11) {
                writeString(1, message.dealId)
                writeString(2, message.targetPeerId)
                for ((slot, cardId) in message.slotToCardId) {
                    writeMessage(3) {
                        writeInt32(1, slot, writeDefault = true)
                        writeInt32(2, cardId, writeDefault = true)
                    }
                }
            }
            is TableMessage.HostPublicCardReveal -> writeMessage(12) {
                writeString(1, message.dealId)
                writeInt32(2, message.slotId)
                writeInt32(3, message.cardId)
            }
            is TableMessage.HostAuditBroadcast -> writeMessage(13) {
                writeString(1, message.auditReveal.dealId)
                writePackedInt32(2, message.auditReveal.deckOrder)
                writeString(3, message.auditReveal.dealNonceHex)
                writeString(4, message.auditReveal.signatureHex)
            }
            is TableMessage.RaceClaimMessage -> writeMessage(14) {
                writeString(1, message.claim.dealId)
                writeString(2, message.claim.raceId)
                writeString(3, message.claim.peerId)
                writeInt64(4, message.claim.clientTimestampMs)
                writeString(5, message.claim.signatureHex)
            }
            is TableMessage.RaceVerdictBroadcast -> writeMessage(15) {
                writeString(1, message.verdict.dealId)
                writeString(2, message.verdict.raceId)
                writeString(3, message.verdict.winnerPeerId)
                writeInt64(4, message.verdict.hostSequence)
                writeString(5, message.verdict.hostPublicKeyHex)
                writeString(6, message.verdict.hostSignatureHex)
            }
            is TableMessage.HouseRuleProposal -> writeMessage(16) {
                writeString(1, message.proposalId)
                writeString(2, message.key)
                writeString(3, message.value)
                writeString(4, message.proposedByPeerId)
                writeString(5, message.signatureHex)
                writeString(6, message.matchId)
            }
            is TableMessage.HouseRuleVote -> writeMessage(17) {
                writeString(1, message.proposalId)
                writeString(2, message.voterPeerId)
                writeBool(3, message.approve)
                writeString(4, message.signatureHex)
                writeString(5, message.proposalDigestHex)
                writeInt32(6, message.revision)
            }
            is TableMessage.PeerHello -> writeMessage(18) {
                writeString(1, message.roomCode)
                writeString(2, message.peerId)
                writeString(3, message.displayName)
                writeBool(4, message.isSpectator)
                writeBool(5, message.signsBallots)
                writeBool(6, message.isBrowserGuest)
            }
            is TableMessage.SeatMove -> writeMessage(19) {
                writeString(1, message.matchId)
                writeInt32(2, message.sequenceNumber)
                writeInt32(3, message.seatIndex)
                writeString(4, message.encodedAction)
            }
            is TableMessage.PeerReady -> writeMessage(20) {
                writeString(1, message.roomCode)
                writeString(2, message.peerId)
                writeBool(3, message.ready)
                writeSInt32(4, message.claimedSeatIndex, writeDefault = true)
            }
            is TableMessage.LobbyRulesPreview -> writeMessage(21) {
                writeString(1, message.roomCode)
                writeString(2, message.presetId)
                writeString(3, message.rulesetCode)
                writeInt32(4, message.seatCount)
            }
            is TableMessage.ResyncRequest -> writeMessage(22) {
                writeString(1, message.matchId)
                writeString(2, message.peerId)
                writeString(3, message.displayName)
            }
            is TableMessage.ResyncState -> writeMessage(23) { writeResyncState(message) }
            is TableMessage.SeatBotTakeover -> writeMessage(24) {
                writeString(1, message.matchId)
                writeInt32(2, message.seatIndex, writeDefault = true)
                writeBool(3, message.botHolding)
            }
            is TableMessage.HostMigration -> writeMessage(25) { writeHostMigration(message) }
            is TableMessage.SeatView -> writeMessage(26) {
                writeString(1, message.matchId)
                writeSInt32(2, message.seatIndex, writeDefault = true)
                writeInt32(3, message.dealNumber, writeDefault = true)
                writeInt32(4, message.position, writeDefault = true)
                writeBytes(5, message.view, writeDefault = true)
            }
            is TableMessage.TableHandover -> writeMessage(28) {
                writeString(1, message.matchId)
                writeString(2, message.handoverId)
                message.state?.let { writeMessage(3) { writeResyncState(it) } }
                writeString(4, message.pendingRulesetCode)
                writeString(5, message.fingerprint)
                message.handoff?.let { writeMessage(6) { writeHostMigration(it) } }
            }
            is TableMessage.PartyUpdate -> writeMessage(27) {
                writeString(1, message.displayName)
                writeString(2, message.tableRoomCode)
                writeString(3, message.presetId)
                writeBool(4, message.leaving)
            }
            is TableMessage.PartyState -> writeMessage(29) {
                message.playerNames.take(MAX_PARTY_PLAYERS).forEach { writeString(1, it, writeDefault = true) }
                writeSInt32(2, message.hostIndex, writeDefault = true)
                writeSInt32(3, message.yourIndex, writeDefault = true)
                writeString(4, message.tableRoomCode)
                writeString(5, message.presetId)
                message.playerIds.take(MAX_PARTY_PLAYERS).forEach { writeString(6, it, writeDefault = true) }
            }
            is TableMessage.Callout -> writeMessage(30) {
                writeString(1, message.matchId)
                writeInt32(2, message.seatIndex, writeDefault = true)
                writeInt32(3, message.callout.number)
            }
        }
    }.toByteArray()

    fun decode(bytes: ByteArray): TableMessage {
        val r = ProtoReader(bytes)
        var result: TableMessage? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            if (wire != ProtoWire.WIRE_LENGTH_DELIMITED) {
                r.skipField(wire)
                continue
            }
            val sub = r.readSubReader()
            result = when (field) {
                1 -> readLobbySync(sub)
                2 -> readShufflePass(sub)
                3 -> readLockSlotsPass(sub)
                4 -> readPrivateSlotKeyShare(sub)
                5 -> readPublicSlotKeyReveal(sub)
                6 -> readPassCardKeyShare(sub)
                7 -> readResignUndrawnKeys(sub)
                8 -> readCommitBroadcast(sub)
                9 -> readRevealBroadcast(sub)
                10 -> readHostCommitBroadcast(sub)
                11 -> readHostPrivateHandGrant(sub)
                12 -> readHostPublicCardReveal(sub)
                13 -> readHostAuditBroadcast(sub)
                14 -> readRaceClaim(sub)
                15 -> readRaceVerdict(sub)
                16 -> readHouseRuleProposal(sub)
                17 -> readHouseRuleVote(sub)
                18 -> readPeerHello(sub)
                19 -> readSeatMove(sub)
                20 -> readPeerReady(sub)
                21 -> readLobbyRulesPreview(sub)
                22 -> readResyncRequest(sub)
                23 -> readResyncState(sub)
                24 -> readSeatBotTakeover(sub)
                25 -> readHostMigration(sub)
                26 -> readSeatView(sub)
                27 -> readPartyUpdate(sub)
                28 -> readTableHandover(sub)
                29 -> readPartyState(sub)
                30 -> readCallout(sub)
                else -> result
            }
        }
        return result ?: throw IllegalArgumentException("Empty or unknown TableMessageEnvelope protobuf")
    }

    private fun ProtoWriter.writeResyncState(message: TableMessage.ResyncState) {
        // The reader refuses a longer history, and replay needs all of it: fail here, at the sender.
        require(message.actionHistory.size <= MAX_PROTO_ACTIONS) {
            "ResyncState action history exceeds maximum of $MAX_PROTO_ACTIONS actions"
        }
        writeString(1, message.matchId)
        writeString(2, message.presetId)
        writeString(3, message.rulesetCode)
        writeInt32(4, message.dealNumber)
        writeSInt64(5, message.dealSeed, writeDefault = true)
        for (act in message.actionHistory) writeString(6, act, writeDefault = true)
        for ((k, v) in message.cumulativeScores) {
            writeMessage(7) {
                writeInt32(1, k, writeDefault = true)
                writeSInt32(2, v, writeDefault = true)
            }
        }
        for (seat in message.seats) writeMessage(8) { writeSeat(seat) }
        for (spec in message.spectators) {
            writeMessage(9) {
                writeString(1, spec.peerId)
                writeString(2, spec.displayName)
            }
        }
        if (message.botHeldSeats.isNotEmpty()) {
            writePackedInt32(10, message.botHeldSeats.sorted())
        }
        // A long Match keeps going past the cap: send the most recent deals, which is what a
        // rejoining table shows. The scores and this deal's moves are always sent whole.
        writeLedger(11, message.dealScoreLedger)
        for ((team, bags) in message.spadesBagsByTeam) {
            writeMessage(12) {
                writeInt32(1, team, writeDefault = true)
                writeInt32(2, bags, writeDefault = true)
            }
        }
        writeLoans(13, message.loans)
        for ((k, v) in message.dealStartScoresBySeat) {
            writeMessage(14) {
                writeInt32(1, k, writeDefault = true)
                writeSInt32(2, v, writeDefault = true)
            }
        }
        message.compendiumState?.let { writeCompendiumState(15, it) }
        writeString(16, message.gameCarry)
        writeInt32(17, message.matchRound)
    }

    /** The latest Deals of a score sheet, as many as a reader takes. */
    internal fun ProtoWriter.writeLedger(field: Int, ledger: List<DealScoreEntry>) {
        for (entry in ledger.takeLast(MAX_PROTO_LEDGER_ENTRIES)) {
            writeMessage(field) {
                writeInt32(1, entry.dealNumber, writeDefault = true)
                for ((k, v) in entry.deltasBySeat) {
                    writeMessage(2) {
                        writeInt32(1, k, writeDefault = true)
                        writeSInt32(2, v, writeDefault = true)
                    }
                }
                for ((k, v) in entry.totalsBySeat) {
                    writeMessage(3) {
                        writeInt32(1, k, writeDefault = true)
                        writeSInt32(2, v, writeDefault = true)
                    }
                }
            }
        }
    }

    private fun ProtoWriter.writeHostMigration(message: TableMessage.HostMigration) {
        writeString(1, message.matchId)
        writeString(2, message.newHostPeerId)
        writeInt32(3, message.term, writeDefault = true)
        writeString(4, message.grantedByPeerId)
        writeString(5, message.signatureHex)
        message.replacedHostPeerIds.take(HostHandoffAuth.MAX_REPLACED_HOSTS).forEach { writeString(6, it, writeDefault = true) }
    }

    internal fun ProtoWriter.writeSeat(seat: Seat) {
        writeInt32(1, seat.seatIndex)
        writeString(2, seat.peerId)
        writeString(3, seat.displayName)
        writeBool(4, seat.isAi)
        writeInt32(5, seat.aiDifficultyTier)
        seat.aiRunnerPeerId?.let { writeString(6, it) }
        seat.partnershipId?.let { writeString(7, it) }
        writeBool(8, seat.sittingOut)
        writeSInt64(9, seat.playChips)
    }

    internal fun readSeat(r: ProtoReader): Seat {
        var seatIndex = 0
        var peerId = ""
        var displayName = ""
        var isAi = false
        var aiDifficultyTier = 5
        var aiRunnerPeerId: String? = null
        var partnershipId: String? = null
        var sittingOut = false
        var playChips = 0L
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> seatIndex = r.readInt32()
                2 -> peerId = r.readString()
                3 -> displayName = r.readString()
                4 -> isAi = r.readBool()
                5 -> aiDifficultyTier = r.readInt32()
                6 -> aiRunnerPeerId = r.readString().takeIf { it.isNotEmpty() }
                7 -> partnershipId = r.readString().takeIf { it.isNotEmpty() }
                8 -> sittingOut = r.readBool()
                9 -> playChips = r.readSInt64()
                else -> r.skipField(tag and 0x07)
            }
        }
        return Seat(
            seatIndex = seatIndex,
            peerId = peerId,
            displayName = displayName,
            isAi = isAi,
            aiDifficultyTier = aiDifficultyTier,
            aiRunnerPeerId = aiRunnerPeerId,
            partnershipId = partnershipId,
            sittingOut = sittingOut,
            playChips = playChips
        )
    }

    private const val MAX_PROTO_SEATS = 64
    private const val MAX_PARTY_PLAYERS = 32
    private const val MAX_PROTO_DECK_ITEMS = 1024
    const val MAX_PROTO_ACTIONS = 16_384
    const val MAX_PROTO_LEDGER_ENTRIES = 256

    /**
     * One loan per entry: borrower Seat (1), lender Seat or -1 for the Bank (2), amount owed (3).
     * Field [fieldNumber] repeats once per loan.
     */
    internal fun ProtoWriter.writeLoans(fieldNumber: Int, loans: com.cardgames.core.storage.LoanBalances) {
        for ((seat, owed) in loans.bankBySeat) if (owed > 0L) writeMessage(fieldNumber) {
            writeInt32(1, seat, writeDefault = true)
            writeSInt32(2, -1, writeDefault = true)
            writeInt64(3, owed, writeDefault = true)
        }
        for ((key, owed) in loans.peerByBorrowerLender) if (owed > 0L) writeMessage(fieldNumber) {
            writeInt32(1, key.first, writeDefault = true)
            writeSInt32(2, key.second, writeDefault = true)
            writeInt64(3, owed, writeDefault = true)
        }
    }

    /** Collects the entries [writeLoans] wrote, capped like the other per-Seat fields. */
    internal class LoanReader {
        private val bank = linkedMapOf<Int, Long>()
        private val peer = linkedMapOf<Pair<Int, Int>, Long>()

        fun read(sub: ProtoReader) {
            var borrower = 0
            // proto3 omits a zero, so a missing lender is Seat 0. The Bank is always written as -1.
            var lender = 0
            var owed = 0L
            while (sub.hasMore()) {
                val st = sub.readTag()
                when (st ushr 3) {
                    1 -> borrower = sub.readInt32()
                    2 -> lender = sub.readSInt32()
                    3 -> owed = sub.readInt64()
                    else -> sub.skipField(st and 0x07)
                }
            }
            if (owed <= 0L || borrower !in 0 until MAX_PROTO_SEATS) return
            if (lender == -1) {
                if (bank.size < MAX_PROTO_SEATS || borrower in bank) bank[borrower] = owed
            } else if (lender in 0 until MAX_PROTO_SEATS && lender != borrower) {
                val key = borrower to lender
                if (peer.size < MAX_PROTO_SEATS * 4 || key in peer) peer[key] = owed
            }
        }

        fun build() = com.cardgames.core.storage.LoanBalances(bank, peer)
    }

    private fun readLobbySync(r: ProtoReader): TableMessage.LobbySync {
        var matchId = ""
        var hostPeerId = ""
        var rulesetCode = ""
        var playTempoOrd = 0
        var fairPlayOrd = 0
        val seats = mutableListOf<Seat>()
        val spectators = mutableListOf<Spectator>()
        var initialDealSeed = 0L
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> hostPeerId = r.readString()
                3 -> rulesetCode = r.readString()
                4 -> playTempoOrd = r.readInt32()
                5 -> fairPlayOrd = r.readInt32()
                6 -> {
                    val sub = r.readSubReader()
                    if (seats.size < MAX_PROTO_SEATS) seats += readSeat(sub)
                }
                7 -> {
                    val sp = r.readSubReader()
                    var pid = ""
                    var name = ""
                    while (sp.hasMore()) {
                        val st = sp.readTag()
                        when (st ushr 3) {
                            1 -> pid = sp.readString()
                            2 -> name = sp.readString()
                            else -> sp.skipField(st and 0x07)
                        }
                    }
                    if (spectators.size < MAX_PROTO_SEATS) spectators += Spectator(pid, name)
                }
                8 -> initialDealSeed = r.readSInt64()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.LobbySync(
            matchId = matchId,
            hostPeerId = hostPeerId,
            rulesetCode = rulesetCode,
            playTempo = PlayTempo.entries.getOrElse(playTempoOrd) { PlayTempo.TURN_BASED },
            fairPlayMode = FairPlayMode.entries.getOrElse(fairPlayOrd) { FairPlayMode.PRIVATE_SHUFFLING },
            seats = seats,
            spectators = spectators,
            initialDealSeed = initialDealSeed
        )
    }

    private fun readShufflePass(r: ProtoReader): TableMessage.ShufflePass {
        var dealId = ""
        var step = 0
        val deck = mutableListOf<String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> step = r.readInt32()
                3 -> {
                    val s = r.readString()
                    if (deck.size < MAX_PROTO_DECK_ITEMS) deck += s
                }
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.ShufflePass(dealId, step, deck)
    }

    private fun readLockSlotsPass(r: ProtoReader): TableMessage.LockSlotsPass {
        var dealId = ""
        var step = 0
        val locked = mutableListOf<String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> step = r.readInt32()
                3 -> {
                    val s = r.readString()
                    if (locked.size < MAX_PROTO_DECK_ITEMS) locked += s
                }
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.LockSlotsPass(dealId, step, locked)
    }

    private fun readPrivateSlotKeyShare(r: ProtoReader): TableMessage.PrivateSlotKeyShare {
        var dealId = ""
        var slot = 0
        var key = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> slot = r.readInt32()
                3 -> key = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PrivateSlotKeyShare(dealId, slot, key)
    }

    private fun readPublicSlotKeyReveal(r: ProtoReader): TableMessage.PublicSlotKeyReveal {
        var dealId = ""
        var slot = 0
        var key = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> slot = r.readInt32()
                3 -> key = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PublicSlotKeyReveal(dealId, slot, key)
    }

    private fun readPassCardKeyShare(r: ProtoReader): TableMessage.PassCardKeyShare {
        var dealId = ""
        var slot = 0
        var recipient = ""
        var key = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> slot = r.readInt32()
                3 -> recipient = r.readString()
                4 -> key = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PassCardKeyShare(dealId, slot, recipient, key)
    }

    private fun readResignUndrawnKeys(r: ProtoReader): TableMessage.ResignUndrawnKeys {
        var dealId = ""
        val keys = linkedMapOf<Int, String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> {
                    val entry = r.readSubReader()
                    var k = 0
                    var v = ""
                    while (entry.hasMore()) {
                        val et = entry.readTag()
                        when (et ushr 3) {
                            1 -> k = entry.readInt32()
                            2 -> v = entry.readString()
                            else -> entry.skipField(et and 0x07)
                        }
                    }
                    if (keys.size < MAX_PROTO_DECK_ITEMS || keys.containsKey(k)) keys[k] = v
                }
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.ResignUndrawnKeys(dealId, keys)
    }

    private fun readCommitBroadcast(r: ProtoReader): TableMessage.CommitBroadcast {
        var dealId = ""
        var phaseId = ""
        var peerId = ""
        var hash = ""
        var sig = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> phaseId = r.readString()
                3 -> peerId = r.readString()
                4 -> hash = r.readString()
                5 -> sig = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.CommitBroadcast(SignedCommit(dealId, phaseId, peerId, hash, sig))
    }

    private fun readRevealBroadcast(r: ProtoReader): TableMessage.RevealBroadcast {
        var dealId = ""
        var phaseId = ""
        var peerId = ""
        var choice = ""
        var nonce = ""
        var sig = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> phaseId = r.readString()
                3 -> peerId = r.readString()
                4 -> choice = r.readString()
                5 -> nonce = r.readString()
                6 -> sig = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.RevealBroadcast(SignedReveal(dealId, phaseId, peerId, choice, nonce, sig))
    }

    private fun readHostCommitBroadcast(r: ProtoReader): TableMessage.HostCommitBroadcast {
        var dealId = ""
        var hostKey = ""
        var hash = ""
        var sig = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> hostKey = r.readString()
                3 -> hash = r.readString()
                4 -> sig = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.HostCommitBroadcast(HostDealCommitment(dealId, hostKey, hash, sig))
    }

    private fun readHostPrivateHandGrant(r: ProtoReader): TableMessage.HostPrivateHandGrant {
        var dealId = ""
        var target = ""
        val cards = linkedMapOf<Int, Int>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> target = r.readString()
                3 -> {
                    val entry = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (entry.hasMore()) {
                        val et = entry.readTag()
                        when (et ushr 3) {
                            1 -> k = entry.readInt32()
                            2 -> v = entry.readInt32()
                            else -> entry.skipField(et and 0x07)
                        }
                    }
                    if (cards.size < MAX_PROTO_DECK_ITEMS || cards.containsKey(k)) cards[k] = v
                }
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.HostPrivateHandGrant(dealId, target, cards)
    }

    private fun readHostPublicCardReveal(r: ProtoReader): TableMessage.HostPublicCardReveal {
        var dealId = ""
        var slot = 0
        var cardId = 0
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> slot = r.readInt32()
                3 -> cardId = r.readInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.HostPublicCardReveal(dealId, slot, cardId)
    }

    private fun readHostAuditBroadcast(r: ProtoReader): TableMessage.HostAuditBroadcast {
        var dealId = ""
        val order = mutableListOf<Int>()
        var nonce = ""
        var sig = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> dealId = r.readString()
                2 -> if (wire == ProtoWire.WIRE_LENGTH_DELIMITED) {
                    r.readPackedInt32(order, MAX_PROTO_DECK_ITEMS)
                } else {
                    val v = r.readInt32()
                    if (order.size < MAX_PROTO_DECK_ITEMS) order += v
                }
                3 -> nonce = r.readString()
                4 -> sig = r.readString()
                else -> r.skipField(wire)
            }
        }
        return TableMessage.HostAuditBroadcast(HostDealAuditReveal(dealId, order, nonce, sig))
    }

    private fun readRaceClaim(r: ProtoReader): TableMessage.RaceClaimMessage {
        var dealId = ""
        var raceId = ""
        var peerId = ""
        var ts = 0L
        var sig = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> raceId = r.readString()
                3 -> peerId = r.readString()
                4 -> ts = r.readInt64()
                5 -> sig = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.RaceClaimMessage(RaceClaim(dealId, raceId, peerId, ts, sig))
    }

    private fun readRaceVerdict(r: ProtoReader): TableMessage.RaceVerdictBroadcast {
        var dealId = ""
        var raceId = ""
        var winner = ""
        var seq = 0L
        var hostKey = ""
        var sig = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> dealId = r.readString()
                2 -> raceId = r.readString()
                3 -> winner = r.readString()
                4 -> seq = r.readInt64()
                5 -> hostKey = r.readString()
                6 -> sig = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.RaceVerdictBroadcast(RaceVerdict(dealId, raceId, winner, seq, hostKey, sig))
    }

    private fun readHouseRuleProposal(r: ProtoReader): TableMessage.HouseRuleProposal {
        var id = ""
        var key = ""
        var value = ""
        var by = ""
        var sig = ""
        var matchId = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> id = r.readString()
                2 -> key = r.readString()
                3 -> value = r.readString()
                4 -> by = r.readString()
                5 -> sig = r.readString()
                6 -> matchId = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.HouseRuleProposal(id, key, value, by, sig, matchId)
    }

    private fun readHouseRuleVote(r: ProtoReader): TableMessage.HouseRuleVote {
        var id = ""
        var by = ""
        var approve = false
        var sig = ""
        var digestHex = ""
        var revision = 0
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> id = r.readString()
                2 -> by = r.readString()
                3 -> approve = r.readBool()
                4 -> sig = r.readString()
                5 -> digestHex = r.readString()
                6 -> revision = r.readInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.HouseRuleVote(id, by, approve, sig, digestHex, revision)
    }

    private fun readPeerHello(r: ProtoReader): TableMessage.PeerHello {
        var room = ""
        var peerId = ""
        var name = ""
        var isSpectator = false
        var signsBallots = false
        var isBrowserGuest = false
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> room = r.readString()
                2 -> peerId = r.readString()
                3 -> name = r.readString()
                4 -> isSpectator = r.readBool()
                5 -> signsBallots = r.readBool()
                6 -> isBrowserGuest = r.readBool()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PeerHello(room, peerId, name, isSpectator, signsBallots, isBrowserGuest)
    }

    private fun readTableHandover(r: ProtoReader): TableMessage.TableHandover {
        var matchId = ""
        var handoverId = ""
        var state: TableMessage.ResyncState? = null
        var pendingRulesetCode = ""
        var fingerprint = ""
        var handoff: TableMessage.HostMigration? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> handoverId = r.readString()
                3 -> state = readResyncState(r.readSubReader())
                4 -> pendingRulesetCode = r.readString()
                5 -> fingerprint = r.readString()
                6 -> handoff = readHostMigration(r.readSubReader())
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.TableHandover(matchId, handoverId, state, pendingRulesetCode, fingerprint, handoff)
    }

    private fun readSeatView(r: ProtoReader): TableMessage.SeatView {
        var matchId = ""
        var seat = 0
        var deal = 0
        var position = 0
        var view = ByteArray(0)
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> seat = r.readSInt32()
                3 -> deal = r.readInt32()
                4 -> position = r.readInt32()
                5 -> view = r.readBytes()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.SeatView(matchId, seat, deal, position, view)
    }

    private fun readPartyUpdate(r: ProtoReader): TableMessage.PartyUpdate {
        var name = ""
        var table = ""
        var preset = ""
        var leaving = false
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> name = r.readString()
                2 -> table = r.readString()
                3 -> preset = r.readString()
                4 -> leaving = r.readBool()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PartyUpdate(name, table, preset, leaving)
    }

    private fun readPartyState(r: ProtoReader): TableMessage.PartyState {
        val names = ArrayList<String>()
        var host = -1
        var you = -1
        var table = ""
        var preset = ""
        val ids = ArrayList<String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> r.readString().let { if (names.size < MAX_PARTY_PLAYERS) names += it }
                2 -> host = r.readSInt32()
                3 -> you = r.readSInt32()
                4 -> table = r.readString()
                5 -> preset = r.readString()
                6 -> r.readString().let { if (ids.size < MAX_PARTY_PLAYERS) ids += it }
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PartyState(names, host, you, table, preset, ids)
    }

    private fun readCallout(r: ProtoReader): TableMessage.Callout {
        var matchId = ""
        var seat = 0
        var number = 0
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> seat = r.readInt32()
                3 -> number = r.readInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        // Receivers skip a message that can't be read, so a newer version's callout is left out.
        return TableMessage.Callout(matchId, seat, requireNotNull(QuickCallout.of(number)) { "Unknown callout $number" })
    }

    private fun readSeatMove(r: ProtoReader): TableMessage.SeatMove {
        var matchId = ""
        var seq = 0
        var seat = 0
        var act = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> seq = r.readInt32()
                3 -> seat = r.readInt32()
                4 -> act = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.SeatMove(matchId, seq, seat, act)
    }

    private fun readPeerReady(r: ProtoReader): TableMessage.PeerReady {
        var room = ""
        var peerId = ""
        var ready = false
        var claimed = -1
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> room = r.readString()
                2 -> peerId = r.readString()
                3 -> ready = r.readBool()
                4 -> claimed = r.readSInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.PeerReady(room, peerId, ready, claimed)
    }

    private fun readLobbyRulesPreview(r: ProtoReader): TableMessage.LobbyRulesPreview {
        var room = ""
        var presetId = ""
        var rulesetCode = ""
        var seatCount = 4
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> room = r.readString()
                2 -> presetId = r.readString()
                3 -> rulesetCode = r.readString()
                4 -> seatCount = r.readInt32()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.LobbyRulesPreview(room, presetId, rulesetCode, seatCount)
    }

    private fun readResyncRequest(r: ProtoReader): TableMessage.ResyncRequest {
        var matchId = ""
        var peerId = ""
        var name = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> peerId = r.readString()
                3 -> name = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.ResyncRequest(matchId, peerId, name)
    }

    internal fun readLedgerEntry(r: ProtoReader): DealScoreEntry {
        var deal = 1
        val deltas = linkedMapOf<Int, Int>()
        val totals = linkedMapOf<Int, Int>()
        fun readScore(scores: MutableMap<Int, Int>) {
            val pair = r.readSubReader()
            var k = 0
            var v = 0
            while (pair.hasMore()) {
                val tag = pair.readTag()
                when (tag ushr 3) {
                    1 -> k = pair.readInt32()
                    2 -> v = pair.readSInt32()
                    else -> pair.skipField(tag and 0x07)
                }
            }
            if (scores.size < MAX_PROTO_SEATS || k in scores) scores[k] = v
        }
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> deal = r.readInt32()
                2 -> readScore(deltas)
                3 -> readScore(totals)
                else -> r.skipField(tag and 0x07)
            }
        }
        return DealScoreEntry(dealNumber = deal, deltasBySeat = deltas, totalsBySeat = totals)
    }

    private fun readResyncState(r: ProtoReader): TableMessage.ResyncState {
        var matchRound = 0
        var matchId = ""
        var presetId = ""
        var rulesetCode = ""
        var dealNumber = 1
        var dealSeed = 0L
        val actions = mutableListOf<String>()
        val scores = linkedMapOf<Int, Int>()
        val seats = mutableListOf<Seat>()
        val spectators = mutableListOf<Spectator>()
        val botHeld = mutableListOf<Int>()
        val ledger = mutableListOf<DealScoreEntry>()
        val bags = linkedMapOf<Int, Int>()
        val loans = LoanReader()
        val dealStartScores = linkedMapOf<Int, Int>()
        var gameCarry = ""
        var compendiumState: CompendiumRestoreState? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            val wire = tag and 0x07
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> presetId = r.readString()
                3 -> rulesetCode = r.readString()
                4 -> dealNumber = r.readInt32()
                5 -> dealSeed = r.readSInt64()
                6 -> {
                    val act = r.readString()
                    require(actions.size < MAX_PROTO_ACTIONS) {
                        "ResyncState action history exceeds maximum of $MAX_PROTO_ACTIONS actions"
                    }
                    actions += act
                }
                7 -> {
                    val sub = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (sub.hasMore()) {
                        val st = sub.readTag()
                        when (st ushr 3) {
                            1 -> k = sub.readInt32()
                            2 -> v = sub.readSInt32()
                            else -> sub.skipField(st and 0x07)
                        }
                    }
                    if (scores.size < MAX_PROTO_SEATS || scores.containsKey(k)) scores[k] = v
                }
                8 -> {
                    val sub = r.readSubReader()
                    if (seats.size < MAX_PROTO_SEATS) seats += readSeat(sub)
                }
                9 -> {
                    val sub = r.readSubReader()
                    var pid = ""
                    var name = ""
                    while (sub.hasMore()) {
                        val st = sub.readTag()
                        when (st ushr 3) {
                            1 -> pid = sub.readString()
                            2 -> name = sub.readString()
                            else -> sub.skipField(st and 0x07)
                        }
                    }
                    if (spectators.size < MAX_PROTO_SEATS) spectators += Spectator(pid, name)
                }
                10 -> if (wire == ProtoWire.WIRE_LENGTH_DELIMITED) {
                    r.readPackedInt32(botHeld, MAX_PROTO_SEATS)
                } else {
                    val v = r.readInt32()
                    if (botHeld.size < MAX_PROTO_SEATS) botHeld += v
                }
                11 -> {
                    require(ledger.size < MAX_PROTO_LEDGER_ENTRIES) {
                        "ResyncState score ledger exceeds maximum of $MAX_PROTO_LEDGER_ENTRIES deals"
                    }
                    ledger += readLedgerEntry(r.readSubReader())
                }
                12 -> {
                    val sub = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (sub.hasMore()) {
                        val st = sub.readTag()
                        when (st ushr 3) {
                            1 -> k = sub.readInt32()
                            2 -> v = sub.readInt32()
                            else -> sub.skipField(st and 0x07)
                        }
                    }
                    if (k in 0..1) bags[k] = v.coerceIn(0, 9)
                }
                13 -> loans.read(r.readSubReader())
                14 -> {
                    val sub = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (sub.hasMore()) {
                        val st = sub.readTag()
                        when (st ushr 3) {
                            1 -> k = sub.readInt32()
                            2 -> v = sub.readSInt32()
                            else -> sub.skipField(st and 0x07)
                        }
                    }
                    if (dealStartScores.size < MAX_PROTO_SEATS || dealStartScores.containsKey(k)) dealStartScores[k] = v
                }
                15 -> compendiumState = readCompendiumState(r.readSubReader())
                16 -> gameCarry = r.readString().take(MAX_GAME_CARRY_CHARS)
                17 -> matchRound = r.readInt32()
                else -> r.skipField(wire)
            }
        }
        return TableMessage.ResyncState(
            matchId = matchId,
            presetId = presetId,
            rulesetCode = rulesetCode,
            dealNumber = dealNumber,
            dealSeed = dealSeed,
            actionHistory = actions,
            cumulativeScores = scores,
            seats = seats,
            spectators = spectators,
            botHeldSeats = botHeld.toSet(),
            dealScoreLedger = ledger,
            spadesBagsByTeam = bags,
            loans = loans.build(),
            dealStartScoresBySeat = dealStartScores,
            compendiumState = compendiumState,
            gameCarry = gameCarry,
            matchRound = matchRound
        )
    }

    /** Generous room for a preset's between-deal state; anything longer is not one of ours. */
    internal const val MAX_GAME_CARRY_CHARS = 4096

    internal fun ProtoWriter.writeCompendiumState(fieldNumber: Int, state: CompendiumRestoreState) {
        writeMessage(fieldNumber) {
            writeInt32(1, state.activeDealerSeat, writeDefault = true)
            writeInt32(2, state.completedDeals, writeDefault = true)
            for ((seat, contracts) in state.availableContractIdsPerDealer) {
                writeMessage(3) {
                    writeInt32(1, seat, writeDefault = true)
                    for (id in contracts) writeString(2, id, writeDefault = true)
                }
            }
        }
    }

    private const val MAX_COMPENDIUM_CONTRACTS_PER_SEAT = 32

    internal fun readCompendiumState(r: ProtoReader): CompendiumRestoreState {
        var activeDealerSeat = 0
        var completedDeals = 0
        val pools = linkedMapOf<Int, List<String>>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> activeDealerSeat = r.readInt32()
                2 -> completedDeals = r.readInt32()
                3 -> {
                    val sub = r.readSubReader()
                    var seat = 0
                    val contracts = mutableListOf<String>()
                    while (sub.hasMore()) {
                        val st = sub.readTag()
                        when (st ushr 3) {
                            1 -> seat = sub.readInt32()
                            2 -> {
                                val id = sub.readString()
                                if (contracts.size < MAX_COMPENDIUM_CONTRACTS_PER_SEAT) contracts += id
                            }
                            else -> sub.skipField(st and 0x07)
                        }
                    }
                    if (pools.size < MAX_PROTO_SEATS || pools.containsKey(seat)) pools[seat] = contracts
                }
                else -> r.skipField(tag and 0x07)
            }
        }
        return CompendiumRestoreState(
            activeDealerSeat = activeDealerSeat,
            completedDeals = completedDeals,
            availableContractIdsPerDealer = pools
        )
    }

    private fun readSeatBotTakeover(r: ProtoReader): TableMessage.SeatBotTakeover {
        var matchId = ""
        var seat = 0
        var holding = false
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> seat = r.readInt32()
                3 -> holding = r.readBool()
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.SeatBotTakeover(matchId, seat, holding)
    }

    private fun readHostMigration(r: ProtoReader): TableMessage.HostMigration {
        var matchId = ""
        var newHostPeerId = ""
        var term = 0
        var grantedBy = ""
        var signature = ""
        val replaced = ArrayList<String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> newHostPeerId = r.readString()
                3 -> term = r.readInt32()
                4 -> grantedBy = r.readString()
                5 -> signature = r.readString()
                6 -> r.readString().let { if (replaced.size < HostHandoffAuth.MAX_REPLACED_HOSTS) replaced += it }
                else -> r.skipField(tag and 0x07)
            }
        }
        return TableMessage.HostMigration(matchId, newHostPeerId, term, grantedBy, signature, replaced)
    }
}

/**
 * Standard Protobuf v3 codec for compact QR/deep-link [InviteLinkPayload] matching `InviteLinkProto`.
 */
object InviteLinkProtobufCodec {
    fun encode(payload: InviteLinkPayload): ByteArray = ProtoWriter().apply {
        writeString(1, payload.roomCode)
        payload.presetId?.let { writeString(2, it) }
        payload.rulesetCode?.let { writeString(3, it) }
        payload.manualSdp?.let { writeString(4, it) }
    }.toByteArray()

    fun decode(bytes: ByteArray): InviteLinkPayload {
        val r = ProtoReader(bytes)
        var roomCode = ""
        var presetId: String? = null
        var rulesetCode: String? = null
        var manualSdp: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> roomCode = r.readString()
                2 -> presetId = r.readString().takeIf { it.isNotBlank() }
                3 -> rulesetCode = r.readString().takeIf { it.isNotBlank() }
                4 -> manualSdp = r.readString().takeIf { it.isNotBlank() }
                else -> r.skipField(tag and 0x07)
            }
        }
        return InviteLinkPayload(roomCode, presetId, rulesetCode, manualSdp)
    }
}

/**
 * Standard Protobuf v3 binary codec for persisting [PausedMatchSnapshot] lists matching `PausedMatchStoreProto`.
 */
object PausedMatchProtobufCodec {
    const val MAX_PAUSED_ACTIONS = 16_384

    fun encodeList(matches: List<PausedMatchSnapshot>): ByteArray = ProtoWriter().apply {
        for (m in matches) {
            require(m.dealActionHistory.size <= MAX_PAUSED_ACTIONS) {
                "Paused match '${m.matchId}' has ${m.dealActionHistory.size} actions, exceeding maximum $MAX_PAUSED_ACTIONS"
            }
            writeMessage(1) {
                writeString(1, m.matchId)
                writeString(2, m.rulesetCode)
                writeString(3, m.familyId)
                writeString(4, m.presetId)
                writeInt32(5, m.fairPlayMode.ordinal)
                writeInt32(6, m.dealNumber)
                writeInt64(8, m.savedAtEpochMs)
                writeInt32(9, m.playMode.ordinal)
                for (seat in m.seats) {
                    writeMessage(10) {
                        with(TableMessageProtobufCodec) { writeSeat(seat) }
                    }
                }
                for ((seatIdx, score) in m.cumulativeScoresBySeat) {
                    writeMessage(11) {
                        writeInt32(1, seatIdx, writeDefault = true)
                        writeSInt32(2, score, writeDefault = true)
                    }
                }
                writeSInt64(12, m.dealSeed)
                for (act in m.dealActionHistory) writeString(13, act, writeDefault = true)
                for (ev in m.recentEvents) writeString(14, ev, writeDefault = true)
                for ((team, bags) in m.spadesBagsByTeam) {
                    writeMessage(15) {
                        writeInt32(1, team, writeDefault = true)
                        writeInt32(2, bags, writeDefault = true)
                    }
                }
                with(TableMessageProtobufCodec) {
                    writeLoans(16, m.loans)
                    for ((seatIdx, score) in m.dealStartScoresBySeat) {
                        writeMessage(17) {
                            writeInt32(1, seatIdx, writeDefault = true)
                            writeSInt32(2, score, writeDefault = true)
                        }
                    }
                    m.compendiumState?.let { writeCompendiumState(18, it) }
                }
                writeInt32(19, m.turnSequenceHighWaterMark)
                writeString(21, m.gameCarry)
                m.acceptedTurnReplyGuard?.let { guard ->
                    writeMessage(20) {
                        writeInt32(1, guard.dealNumber, writeDefault = true)
                        writeInt32(2, guard.actionCount, writeDefault = true)
                        writeInt32(3, guard.seatIndex, writeDefault = true)
                        writeSInt32(4, guard.turnSequence, writeDefault = true)
                    }
                }
                m.hosted?.let { table -> writeMessage(22) { writeHostedTable(table) } }
                with(TableMessageProtobufCodec) { writeLedger(23, m.dealScoreLedger) }
                writeInt32(24, m.matchRound)
                writeString(25, m.pendingRulesetCode)
                writeInt32(26, m.blindLevel - 1)
            }
        }
    }.toByteArray()

    private fun ProtoWriter.writeHostedTable(table: HostedTable) {
        for (seat in table.seats) {
            writeMessage(1) {
                writeInt32(1, seat.seatIndex)
                writeString(2, seat.connection.name)
                writeString(3, seat.playerKey)
                writeBool(4, !seat.isKeyProven)
                writeBool(5, !seat.hasJoined)
                writeBool(6, seat.isAiHolding)
            }
        }
        writeString(2, table.roomCode)
        writeString(3, table.hostToken)
    }

    private fun readHostedTable(r: ProtoReader): HostedTable {
        val seats = mutableListOf<HostedSeat>()
        var roomCode = ""
        var hostToken = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> {
                    val seat = readHostedSeat(r.readSubReader())
                    if (seats.size < MAX_PAUSED_SEATS) seats += seat
                }
                2 -> roomCode = r.readString()
                3 -> hostToken = r.readString()
                else -> r.skipField(tag and 0x07)
            }
        }
        return HostedTable(seats, roomCode, hostToken)
    }

    /** Fails on a connection it doesn't know: guessing one could show a Player's hand to someone else. */
    private fun readHostedSeat(r: ProtoReader): HostedSeat {
        var seatIndex = 0
        var connection = ""
        var playerKey = ""
        var isUnproven = false
        var isWaiting = false
        var isAiHolding = false
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> seatIndex = r.readInt32()
                2 -> connection = r.readString()
                3 -> playerKey = r.readString()
                4 -> isUnproven = r.readBool()
                5 -> isWaiting = r.readBool()
                6 -> isAiHolding = r.readBool()
                else -> r.skipField(tag and 0x07)
            }
        }
        return HostedSeat(
            seatIndex = seatIndex,
            connection = ConnectionKind.valueOf(connection),
            playerKey = playerKey,
            isKeyProven = !isUnproven,
            hasJoined = !isWaiting,
            isAiHolding = isAiHolding
        )
    }

    private const val MAX_PAUSED_MATCHES = 64
    private const val MAX_PAUSED_SEATS = 64
    private const val MAX_PAUSED_EVENTS = 256

    fun decodeList(bytes: ByteArray): List<PausedMatchSnapshot> {
        val r = ProtoReader(bytes)
        val out = mutableListOf<PausedMatchSnapshot>()
        while (r.hasMore()) {
            val tag = r.readTag()
            if ((tag ushr 3) == 1 && (tag and 0x07) == ProtoWire.WIRE_LENGTH_DELIMITED) {
                val sub = r.readSubReader()
                if (out.size < MAX_PAUSED_MATCHES) out += readSnapshot(sub)
            } else {
                r.skipField(tag and 0x07)
            }
        }
        return out.sortedByDescending { it.savedAtEpochMs }
    }

    private fun readSnapshot(r: ProtoReader): PausedMatchSnapshot {
        var matchId = ""
        var rulesetCode = ""
        var familyId = ""
        var presetId = ""
        var fairPlayOrd = 0
        var dealNumber = 0
        var savedAt = 0L
        var playModeOrd = 0
        val seats = mutableListOf<Seat>()
        val cumScores = linkedMapOf<Int, Int>()
        var dealSeed = 0L
        val actionHistory = mutableListOf<String>()
        val recentEvents = mutableListOf<String>()
        val spadesBags = linkedMapOf<Int, Int>()
        val loans = TableMessageProtobufCodec.LoanReader()
        val dealStartScores = linkedMapOf<Int, Int>()
        var compendiumState: CompendiumRestoreState? = null
        var turnSeqHighWater = 0
        var acceptedTurnReplyGuard: AcceptedTurnReplyGuard? = null
        var gameCarry = ""
        var hosted: HostedTable? = null
        val ledger = mutableListOf<DealScoreEntry>()
        var matchRound = 0
        var pendingRulesetCode = ""
        var blindLevel = 1

        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> rulesetCode = r.readString()
                3 -> familyId = r.readString()
                4 -> presetId = r.readString()
                5 -> fairPlayOrd = r.readInt32()
                6 -> dealNumber = r.readInt32()
                8 -> savedAt = r.readInt64()
                9 -> playModeOrd = r.readInt32()
                10 -> {
                    val sub = r.readSubReader()
                    if (seats.size < MAX_PAUSED_SEATS) seats += TableMessageProtobufCodec.readSeat(sub)
                }
                11 -> {
                    val entry = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (entry.hasMore()) {
                        val et = entry.readTag()
                        when (et ushr 3) {
                            1 -> k = entry.readInt32()
                            2 -> v = entry.readSInt32()
                            else -> entry.skipField(et and 0x07)
                        }
                    }
                    if (cumScores.size < MAX_PAUSED_SEATS || cumScores.containsKey(k)) cumScores[k] = v
                }
                12 -> dealSeed = r.readSInt64()
                13 -> {
                    val act = r.readString()
                    require(actionHistory.size < MAX_PAUSED_ACTIONS) {
                        "Paused match action history exceeds maximum of $MAX_PAUSED_ACTIONS actions"
                    }
                    actionHistory += act
                }
                14 -> {
                    val ev = r.readString()
                    if (recentEvents.size < MAX_PAUSED_EVENTS) recentEvents += ev
                }
                15 -> {
                    val entry = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (entry.hasMore()) {
                        val et = entry.readTag()
                        when (et ushr 3) {
                            1 -> k = entry.readInt32()
                            2 -> v = entry.readInt32()
                            else -> entry.skipField(et and 0x07)
                        }
                    }
                    if (k in 0..1) spadesBags[k] = v.coerceIn(0, 9)
                }
                16 -> loans.read(r.readSubReader())
                17 -> {
                    val entry = r.readSubReader()
                    var k = 0
                    var v = 0
                    while (entry.hasMore()) {
                        val et = entry.readTag()
                        when (et ushr 3) {
                            1 -> k = entry.readInt32()
                            2 -> v = entry.readSInt32()
                            else -> entry.skipField(et and 0x07)
                        }
                    }
                    if (dealStartScores.size < MAX_PAUSED_SEATS || dealStartScores.containsKey(k)) dealStartScores[k] = v
                }
                18 -> compendiumState = TableMessageProtobufCodec.readCompendiumState(r.readSubReader())
                21 -> gameCarry = r.readString().take(TableMessageProtobufCodec.MAX_GAME_CARRY_CHARS)
                22 -> hosted = readHostedTable(r.readSubReader())
                23 -> {
                    val entry = TableMessageProtobufCodec.readLedgerEntry(r.readSubReader())
                    if (ledger.size < TableMessageProtobufCodec.MAX_PROTO_LEDGER_ENTRIES) ledger += entry
                }
                24 -> matchRound = r.readInt32()
                25 -> pendingRulesetCode = r.readString()
                26 -> blindLevel = r.readInt32().coerceIn(0, 1000) + 1
                19 -> turnSeqHighWater = r.readInt32().coerceAtLeast(0)
                20 -> {
                    val sub = r.readSubReader()
                    var dealNum = 0
                    var actCount = 0
                    var seatIdx = 0
                    var turnSeq = 0
                    while (sub.hasMore()) {
                        val st = sub.readTag()
                        when (st ushr 3) {
                            1 -> dealNum = sub.readInt32()
                            2 -> actCount = sub.readInt32()
                            3 -> seatIdx = sub.readInt32()
                            4 -> turnSeq = sub.readSInt32()
                            else -> sub.skipField(st and 0x07)
                        }
                    }
                    acceptedTurnReplyGuard = AcceptedTurnReplyGuard(
                        dealNumber = dealNum,
                        actionCount = actCount,
                        seatIndex = seatIdx,
                        turnSequence = turnSeq
                    )
                }
                else -> r.skipField(tag and 0x07)
            }
        }
        return PausedMatchSnapshot(
            matchId = matchId,
            rulesetCode = rulesetCode,
            familyId = familyId,
            presetId = presetId,
            fairPlayMode = FairPlayMode.entries.getOrElse(fairPlayOrd) { FairPlayMode.PRIVATE_SHUFFLING },
            dealNumber = dealNumber,
            savedAtEpochMs = savedAt,
            playMode = PlayMode.entries.getOrElse(playModeOrd) { PlayMode.SOLO_AI },
            seats = seats,
            cumulativeScoresBySeat = cumScores,
            dealSeed = dealSeed,
            dealActionHistory = actionHistory,
            recentEvents = recentEvents,
            spadesBagsByTeam = spadesBags,
            loans = loans.build(),
            dealStartScoresBySeat = dealStartScores,
            compendiumState = compendiumState,
            turnSequenceHighWaterMark = turnSeqHighWater,
            acceptedTurnReplyGuard = acceptedTurnReplyGuard,
            gameCarry = gameCarry,
            dealScoreLedger = ledger,
            matchRound = matchRound,
            hosted = hosted,
            pendingRulesetCode = pendingRulesetCode,
            blindLevel = blindLevel
        )
    }
}
