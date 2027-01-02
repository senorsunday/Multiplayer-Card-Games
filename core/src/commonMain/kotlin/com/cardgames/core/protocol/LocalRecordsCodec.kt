package com.cardgames.core.protocol

import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.DealReplayRecorder
import com.cardgames.core.storage.LocalStatsRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.MatchOutcome
import com.cardgames.core.storage.StatBucket

/** Protobuf codec for the statistics and Deal replays a browser keeps (`LocalStatsProto`, `DealReplayProto`). */
object LocalRecordsCodec {
    private const val MAX_PEERS = 64
    private const val MAX_SHOWN_CARDS = 256

    fun encodeStats(record: LocalStatsRecord): ByteArray = ProtoWriter().apply {
        writeBuckets(1, record.settled.byFamily)
        writeBuckets(2, record.settled.byPreset)
        writeBuckets(3, record.settled.headToHeadByPeerKey)
        writeNames(5, record.settled.namesByPeerKey)
        for (o in record.recent) writeMessage(4) {
            writeString(1, o.matchId)
            writeString(2, o.familyId)
            writeString(3, o.presetId)
            for (key in o.opponentPeerKeys) writeString(4, key, writeDefault = true)
            writeBool(5, o.won)
            writeInt32(6, o.dealsPlayed)
            writeSInt64(7, o.scoreOrPot)
            writeBool(8, o.isFinished)
            writeNames(9, o.opponentNames)
        }
    }.toByteArray()

    fun decodeStats(bytes: ByteArray): LocalStatsRecord {
        val byFamily = linkedMapOf<String, StatBucket>()
        val byPreset = linkedMapOf<String, StatBucket>()
        val headToHead = linkedMapOf<String, StatBucket>()
        val recent = mutableListOf<MatchOutcome>()
        val names = linkedMapOf<String, String>()
        ProtoReader(bytes).forEachField { field, r ->
            when (field) {
                1 -> readBucket(r.readSubReader(), byFamily)
                2 -> readBucket(r.readSubReader(), byPreset)
                3 -> readBucket(r.readSubReader(), headToHead)
                4 -> recent += readOutcome(r.readSubReader())
                5 -> readName(r.readSubReader(), names, LocalStatsRecord.MAX_ENTRIES)
                else -> return@forEachField false
            }
            true
        }
        return LocalStatsRecord(LocalStatsSnapshot(byFamily, byPreset, headToHead, names), recent.takeLast(LocalStatsRecord.MAX_RECENT))
    }

    fun encodeReplay(replay: DealReplayRecord): ByteArray = ProtoWriter().apply {
        writeString(1, replay.dealId)
        writeString(2, replay.matchId)
        writeString(3, replay.familyId)
        writeString(4, replay.presetId)
        writeBool(5, replay.isRealTimeSummaryOnly)
        for (event in DealReplayRecorder.boundedEvents(replay.events)) writeString(6, event, writeDefault = true)
        for ((peer, cards) in replay.shownHandsByPeer) writeMessage(7) {
            writeString(1, peer)
            for (card in cards) writeString(2, card, writeDefault = true)
        }
        for (peer in replay.redactedFoldedPeers) writeString(8, peer, writeDefault = true)
        for ((peer, score) in replay.scoreDeltasByPeer) writeMessage(9) {
            writeString(1, peer)
            writeSInt32(2, score)
        }
        writeInt64(10, replay.completedAtEpochMs)
        writeString(11, replay.auditDeckCommitmentHash.orEmpty())
        writeString(12, replay.deckSystemId.orEmpty())
        writeNames(13, replay.namesByPeer)
    }.toByteArray()

    fun decodeReplay(bytes: ByteArray): DealReplayRecord {
        var replay = DealReplayRecord("", "", "", "", false, emptyList(), emptyMap(), emptySet(), emptyMap(), 0L)
        val events = mutableListOf<String>()
        val shown = linkedMapOf<String, List<String>>()
        val folded = linkedSetOf<String>()
        val scores = linkedMapOf<String, Int>()
        val names = linkedMapOf<String, String>()
        ProtoReader(bytes).forEachField { field, r ->
            when (field) {
                1 -> replay = replay.copy(dealId = r.readString())
                2 -> replay = replay.copy(matchId = r.readString())
                3 -> replay = replay.copy(familyId = r.readString())
                4 -> replay = replay.copy(presetId = r.readString())
                5 -> replay = replay.copy(isRealTimeSummaryOnly = r.readBool())
                6 -> r.readString().let { if (events.size < DealReplayRecorder.MAX_STORED_EVENTS) events += it }
                7 -> readShownHand(r.readSubReader()).let { (peer, cards) -> if (shown.size < MAX_PEERS) shown[peer] = cards }
                8 -> r.readString().let { if (folded.size < MAX_PEERS) folded += it }
                9 -> readScore(r.readSubReader()).let { (peer, score) -> if (scores.size < MAX_PEERS) scores[peer] = score }
                10 -> replay = replay.copy(completedAtEpochMs = r.readInt64())
                11 -> replay = replay.copy(auditDeckCommitmentHash = r.readString())
                12 -> replay = replay.copy(deckSystemId = r.readString())
                13 -> readName(r.readSubReader(), names, MAX_PEERS)
                else -> return@forEachField false
            }
            true
        }
        require(replay.dealId.isNotEmpty() && replay.presetId.isNotEmpty()) { "Not a Deal replay" }
        return replay.copy(events = events, shownHandsByPeer = shown, redactedFoldedPeers = folded, scoreDeltasByPeer = scores, namesByPeer = names)
    }

    /** Hands each field to [read], which answers false for one it doesn't know and hasn't read. */
    private inline fun ProtoReader.forEachField(read: (field: Int, reader: ProtoReader) -> Boolean) {
        while (hasMore()) {
            val tag = readTag()
            if (!read(tag ushr 3, this)) skipField(tag and 0x07)
        }
    }

    private fun ProtoWriter.writeBuckets(field: Int, buckets: Map<String, StatBucket>) {
        for ((key, b) in buckets) writeMessage(field) {
            writeString(1, key)
            writeInt32(2, b.dealsPlayed)
            writeInt32(3, b.matchesWon)
            writeInt32(4, b.matchesLost)
            writeInt32(5, b.currentWinStreak)
            writeInt32(6, b.bestWinStreak)
            writeSInt64(7, b.highestScoreOrPot)
        }
    }

    private fun ProtoWriter.writeNames(field: Int, names: Map<String, String>) {
        for ((key, name) in names) writeMessage(field) {
            writeString(1, key)
            writeString(2, name)
        }
    }

    private fun readName(reader: ProtoReader, into: MutableMap<String, String>, limit: Int) {
        var key = ""
        var name = ""
        reader.forEachField { field, r ->
            when (field) {
                1 -> key = r.readString()
                2 -> name = r.readString()
                else -> return@forEachField false
            }
            true
        }
        if (into.size < limit) into[key] = name
    }

    private fun readBucket(reader: ProtoReader, into: MutableMap<String, StatBucket>) {
        var key = ""
        var bucket = StatBucket()
        reader.forEachField { field, r ->
            when (field) {
                1 -> key = r.readString()
                2 -> bucket = bucket.copy(dealsPlayed = r.readInt32())
                3 -> bucket = bucket.copy(matchesWon = r.readInt32())
                4 -> bucket = bucket.copy(matchesLost = r.readInt32())
                5 -> bucket = bucket.copy(currentWinStreak = r.readInt32())
                6 -> bucket = bucket.copy(bestWinStreak = r.readInt32())
                7 -> bucket = bucket.copy(highestScoreOrPot = r.readSInt64())
                else -> return@forEachField false
            }
            true
        }
        if (into.size < LocalStatsRecord.MAX_ENTRIES) into[key] = bucket
    }

    private fun readOutcome(reader: ProtoReader): MatchOutcome {
        var o = MatchOutcome("", "", "", emptyList(), won = false, dealsPlayed = 0, scoreOrPot = 0L, isFinished = false)
        val opponents = mutableListOf<String>()
        val names = linkedMapOf<String, String>()
        reader.forEachField { field, r ->
            when (field) {
                1 -> o = o.copy(matchId = r.readString())
                2 -> o = o.copy(familyId = r.readString())
                3 -> o = o.copy(presetId = r.readString())
                4 -> r.readString().let { if (opponents.size < LocalStatsRecord.MAX_OPPONENTS) opponents += it }
                5 -> o = o.copy(won = r.readBool())
                6 -> o = o.copy(dealsPlayed = r.readInt32())
                7 -> o = o.copy(scoreOrPot = r.readSInt64())
                8 -> o = o.copy(isFinished = r.readBool())
                9 -> readName(r.readSubReader(), names, LocalStatsRecord.MAX_OPPONENTS)
                else -> return@forEachField false
            }
            true
        }
        return o.copy(opponentPeerKeys = opponents, opponentNames = names)
    }

    private fun readShownHand(reader: ProtoReader): Pair<String, List<String>> {
        var peer = ""
        val cards = mutableListOf<String>()
        reader.forEachField { field, r ->
            when (field) {
                1 -> peer = r.readString()
                2 -> r.readString().let { if (cards.size < MAX_SHOWN_CARDS) cards += it }
                else -> return@forEachField false
            }
            true
        }
        return peer to cards
    }

    private fun readScore(reader: ProtoReader): Pair<String, Int> {
        var peer = ""
        var score = 0
        reader.forEachField { field, r ->
            when (field) {
                1 -> peer = r.readString()
                2 -> score = r.readSInt32()
                else -> return@forEachField false
            }
            true
        }
        return peer to score
    }
}
