package com.cardgames.app.network

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.engine.TableCalloutCatalog
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.QuickCallout
import com.cardgames.core.table.ShownCallout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class CardWebLobbySnapshot(
    val hostDisplayName: String,
    val gameTitle: String,
    val presetId: String,
    val fairPlayLabel: String,
    val seats: List<Seat>,
    val hostLanguageCode: String = "en"
)

data class CardWebJoinResult(
    val ok: Boolean,
    val error: String? = null,
    val token: String? = null,
    val seatIndex: Int? = null,
    val displayName: String? = null
)

data class CardWebActionResult(
    val ok: Boolean,
    val error: String? = null
)

/**
 * Authoritative bridge connecting [LocalWebHostServer] HTTP endpoints to [com.cardgames.app.AppViewModel].
 */
interface CardWebHostBridge {
    fun currentStateVersion(): Long
    fun currentLobbySnapshot(): CardWebLobbySnapshot
    fun currentTableSnapshotForSeat(seatIndex: Int): TableUiSnapshot?
    fun joinBrowserPlayer(displayName: String, existingToken: String?): CardWebJoinResult

    /**
     * As [joinBrowserPlayer], told whether the table PIN was checked for this request. A request let
     * past the PIN by its reconnect token may only get that token's Seat back: if the Seat moved on
     * meanwhile, it must not get a fresh Seat instead.
     */
    fun joinBrowserPlayer(displayName: String, existingToken: String?, pinVerified: Boolean): CardWebJoinResult =
        joinBrowserPlayer(displayName, existingToken)
    fun resolveSeatForToken(token: String): Pair<Int, String>?

    /**
     * The token's Seat and that Seat's table, read together: a Seat that switches connections
     * between the two reads can't hand this token the next Player's view. Null when the token
     * holds no Seat.
     */
    fun seatAndTableForToken(token: String): Pair<Pair<Int, String>, TableUiSnapshot?>? =
        resolveSeatForToken(token)?.let { seat -> seat to currentTableSnapshotForSeat(seat.first) }

    /**
     * True when [token] belongs to a Seat kept for its browser Player while it plays over another
     * connection: the token grants nothing now, but the browser should keep it for the Seat's return.
     */
    fun isParkedToken(token: String): Boolean = false

    /** [seatAndTableForToken] and [isParkedToken] read together, so a switch can't land in between. */
    fun seatTableOrParked(token: String): Pair<Pair<Pair<Int, String>, TableUiSnapshot?>?, Boolean> {
        val seated = seatAndTableForToken(token)
        return seated to (seated == null && isParkedToken(token))
    }
    fun submitBrowserPlayCards(token: String, cardIds: List<Int>): CardWebActionResult
    fun submitBrowserAction(token: String, actionId: String): CardWebActionResult

    /**
     * What Players at the table have just called out. They don't count as a new [currentStateVersion],
     * because the table is the same: a card picked before one is still the card picked.
     */
    fun currentCallouts(): List<ShownCallout> = emptyList()
    fun submitBrowserCallout(token: String, callout: QuickCallout): CardWebActionResult = CardWebActionResult(false)
}

/**
 * Lightweight, zero-dependency embedded HTTP/1.1 + long-poll server letting nearby players on the
 * same local Wi-Fi join and play Multiplayer Card Games directly in any phone/tablet/laptop browser
 * with zero app install.
 */
class LocalWebHostServer(
    private val indexHtmlProvider: () -> ByteArray,
    private val bridge: CardWebHostBridge,
    val joinPin: String? = null,
    /** Serves the full browser version under [PLAY_PATH]: the kept copy, or a redirect to the published site. */
    private val webBuildSource: WebBuildSource? = null
) {
    private val executor = ThreadPoolExecutor(
        0,
        MAX_WORKER_THREADS,
        30L,
        TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue()
    )
    private val versionLock = ReentrantLock()
    private val versionChanged = versionLock.newCondition()
    private val pinFailureLock = Any()
    private val joinGateLock = Any()
    private val failedPinAttempts = mutableMapOf<String, Pair<Int, Long>>()
    /** At most this many `/play/` file responses at once, out of the worker pool. */
    private val staticDownloads = java.util.concurrent.Semaphore(MAX_STATIC_DOWNLOADS)
    /**
     * Closes a static response's socket when it runs past its write deadline. One per server run,
     * made on first use and shut down by [stop], so start/stop cycles don't leave threads behind.
     */
    private var writeWatchdog: java.util.concurrent.ScheduledExecutorService? = null
    private val writeWatchdogLock = Any()

    /** Schedules [task] on this run's watchdog; null once the server has stopped. */
    private fun scheduleWriteDeadline(task: () -> Unit): java.util.concurrent.ScheduledFuture<*>? = synchronized(writeWatchdogLock) {
        if (!running) return null
        val dog = writeWatchdog ?: java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "mcg-web-write-deadline").apply { isDaemon = true }
        }.also { writeWatchdog = it }
        runCatching { dog.schedule(task, STATIC_WRITE_DEADLINE_MS, TimeUnit.MILLISECONDS) }.getOrNull()
    }
    private val activeClientSockets = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Socket, Boolean>())
    private val startGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private val activeLongPolls = java.util.concurrent.atomic.AtomicInteger(0)
    /** Successful joins keyed by "remoteIp|joinRequestId", so a retried join attempt recovers its seat. */
    private val completedJoinAttempts = object : LinkedHashMap<String, CardWebJoinResult>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CardWebJoinResult>?): Boolean =
            size > MAX_TRACKED_JOIN_ATTEMPTS
    }
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var running = false

    val isRunning: Boolean get() = running && serverSocket?.isClosed == false
    val port: Int get() = serverSocket?.localPort ?: -1

    private fun isPinLockedOut(remoteIp: String, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(pinFailureLock) {
        val (fails, lockedUntil) = failedPinAttempts[remoteIp] ?: return false
        if (lockedUntil > nowMs) return true
        if (lockedUntil > 0L && lockedUntil <= nowMs) {
            failedPinAttempts.remove(remoteIp)
        }
        return fails >= MAX_FAILED_PIN_ATTEMPTS && lockedUntil > nowMs
    }

    private fun recordFailedPin(remoteIp: String, nowMs: Long = System.currentTimeMillis()) = synchronized(pinFailureLock) {
        if (!failedPinAttempts.containsKey(remoteIp) && failedPinAttempts.size >= MAX_TRACKED_PIN_IPS) {
            failedPinAttempts.entries.removeIf { (_, entry) -> entry.second in 1L..nowMs }
            if (failedPinAttempts.size >= MAX_TRACKED_PIN_IPS) {
                failedPinAttempts.keys.firstOrNull()?.let { failedPinAttempts.remove(it) }
            }
        }
        val prev = failedPinAttempts[remoteIp]?.first ?: 0
        val next = prev + 1
        val lockUntil = if (next >= MAX_FAILED_PIN_ATTEMPTS) nowMs + PIN_LOCKOUT_MS else 0L
        failedPinAttempts[remoteIp] = next to lockUntil
    }

    private fun clearFailedPin(remoteIp: String) = synchronized(pinFailureLock) {
        failedPinAttempts.remove(remoteIp)
    }

    fun notifyStateChanged() {
        versionLock.withLock {
            versionChanged.signalAll()
        }
    }

    fun start(
        preferredPort: Int = 8088,
        bindAddress: InetAddress? = null,
        onStarted: (port: Int, urls: List<String>) -> Unit = { _, _ -> },
        onError: (String) -> Unit = {}
    ) {
        if (isRunning) {
            onStarted(port, buildReachableUrls(port))
            return
        }
        val gen = startGeneration.incrementAndGet()
        synchronized(joinGateLock) { running = true }
        try {
            executor.execute {
                var ss: ServerSocket? = null
                try {
                    if (!running || startGeneration.get() != gen) return@execute
                    ss = openServerSocket(preferredPort, bindAddress)
                    // Publish under the lock stop() takes, so a Stop either came first (and this socket is
                    // closed here) or sees it and closes it.
                    val owned = synchronized(joinGateLock) {
                        (running && startGeneration.get() == gen).also { if (it) serverSocket = ss }
                    }
                    if (!owned) {
                        runCatching { ss.close() }
                        return@execute
                    }
                    val boundPort = ss.localPort
                    val urls = when {
                        bindAddress != null && bindAddress.isLoopbackAddress -> listOf("http://127.0.0.1:$boundPort")
                        bindAddress != null && !bindAddress.isAnyLocalAddress -> listOf("http://${bindAddress.hostAddress}:$boundPort")
                        else -> buildReachableUrls(boundPort)
                    }
                    onStarted(boundPort, urls)
                    while (running && startGeneration.get() == gen && !ss.isClosed) {
                        val client = try {
                            ss.accept()
                        } catch (_: Exception) {
                            break
                        }
                        try {
                            executor.execute { handleClient(client) }
                        } catch (_: java.util.concurrent.RejectedExecutionException) {
                            runCatching { client.close() }
                        }
                    }
                } catch (e: Exception) {
                    runCatching { ss?.close() }
                    if (running && startGeneration.get() == gen) {
                        synchronized(joinGateLock) { running = false }
                        onError(e.message ?: "Could not start local web server")
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            synchronized(joinGateLock) { running = false }
            onError("Local web host worker pool saturated")
        }
    }

    fun stop() {
        startGeneration.incrementAndGet()
        // Synchronize with /api/join admission so no in-flight join can issue a token after stop() returns.
        val socketToClose = synchronized(joinGateLock) {
            running = false
            completedJoinAttempts.clear()
            serverSocket.also { serverSocket = null }
        }
        notifyStateChanged()
        synchronized(writeWatchdogLock) {
            writeWatchdog?.shutdownNow()
            writeWatchdog = null
        }
        runCatching { socketToClose?.close() }
        val clients = activeClientSockets.toList()
        activeClientSockets.clear()
        for (c in clients) {
            runCatching { c.close() }
        }
        synchronized(pinFailureLock) { failedPinAttempts.clear() }
    }

    private fun openServerSocket(preferredPort: Int, bindAddress: InetAddress?): ServerSocket {
        val candidates = if (preferredPort == 0) listOf(0) else listOf(preferredPort, preferredPort + 1, 8089, 8888, 0)
        var lastError: Exception? = null
        for (p in candidates) {
            try {
                return if (bindAddress != null) ServerSocket(p, 32, bindAddress) else ServerSocket(p)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("No available port for LocalWebHostServer")
    }

    private fun handleClient(socket: Socket) {
        activeClientSockets.add(socket)
        try {
            if (!running) {
                runCatching { socket.close() }
                return
            }
            socket.use { sock ->
                sock.soTimeout = 30_000
                val remoteIp = sock.inetAddress?.hostAddress ?: ""
                val out = sock.getOutputStream()
                // Enforce the local Wi-Fi / loopback boundary at the transport layer.
                if (remoteIp.isBlank() || !isStrictLocalIpOrLoopback(remoteIp)) {
                    writeJson(out, 403, JSONObject().put("ok", false).put("error", "Local network access only"))
                    return
                }
                // One elapsed deadline for the request line, headers and body, so a client trickling bytes
                // cannot hold a worker indefinitely (the long-poll budget applies only after parsing).
                val readDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(REQUEST_READ_DEADLINE_MS)
                val inp = BufferedInputStream(DeadlineInputStream(sock, sock.getInputStream(), readDeadlineNs))

                val requestLine = readLineCrlf(inp) ?: return
                val parts = requestLine.trim().split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]

                val headers = mutableMapOf<String, String>()
                var headerCount = 0
                while (headerCount < MAX_HEADER_COUNT) {
                    val line = readLineCrlf(inp) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                    headerCount++
                }

                // Defend against DNS rebinding attacks: reject non-local Host headers
                val hostHeader = headers["host"]
                if (hostHeader != null && !isAllowedLocalHostHeader(hostHeader)) {
                    writeJson(out, 403, JSONObject().put("ok", false).put("error", "Forbidden host"))
                    return
                }

                val rawContentLength = headers["content-length"]
                val contentLength = if (rawContentLength == null) {
                    0
                } else {
                    val parsed = rawContentLength.toIntOrNull()
                    if (parsed == null || parsed < 0) {
                        writeJson(out, 400, JSONObject().put("ok", false).put("error", "Invalid Content-Length"))
                        return
                    }
                    if (parsed > MAX_BODY_BYTES) {
                        writeJson(out, 413, JSONObject().put("ok", false).put("error", "Payload too large"))
                        return
                    }
                    parsed
                }
                val bodyBytes = if (contentLength > 0) readExact(inp, contentLength) else ByteArray(0)
                val bodyStr = String(bodyBytes, StandardCharsets.UTF_8)

                val qIdx = rawTarget.indexOf('?')
                val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
                val query = if (qIdx >= 0) parseQuery(rawTarget.substring(qIdx + 1)) else emptyMap()

                // Defend against cross-site request forgery (CSRF) on /api/* endpoints
                val originHeader = headers["origin"]
                if (path.startsWith("/api/") && originHeader != null && !isSameOriginAsHost(originHeader, hostHeader, port)) {
                    writeJson(out, 403, JSONObject().put("ok", false).put("error", "Cross-origin request forbidden"))
                    return
                }

                when {
                    method == "GET" && (path == "/" || path == "/index.html") -> {
                        writeResponse(out, 200, "OK", "text/html; charset=utf-8", withHostTexts(indexHtmlProvider()))
                    }
                    method == "GET" && path == "/api/health" -> {
                        writeJson(out, 200, JSONObject().put("ok", true).put("version", bridge.currentStateVersion()))
                    }
                    method == "POST" && path == "/api/join" -> {
                        val json = runCatching { JSONObject(bodyStr) }.getOrNull() ?: JSONObject()
                        val name = json.optString("name", "").trim()
                        val existingToken = json.optString("token", "").ifBlank { null }
                        val submittedPin = json.optString("pin", "").trim()
                        val joinRequestId = json.optString("joinRequestId", "").trim()
                            .takeIf { id -> id.length in 16..64 && id.all { it.isLetterOrDigit() || it == '-' } }
                        val attemptKey = joinRequestId?.let { "$remoteIp|$it" }
                        val res = synchronized(joinGateLock) {
                            if (!running) {
                                writeJson(out, 503, JSONObject().put("ok", false).put("error", "Host session stopped"))
                                return
                            }
                            // A retry of an attempt that already reserved a seat (e.g. the response was lost)
                            // gets the same reservation back instead of consuming another seat.
                            val previous = attemptKey?.let { completedJoinAttempts[it] }
                            val previousToken = previous?.token
                            if (previous != null && previousToken != null && bridge.resolveSeatForToken(previousToken) != null) {
                                return@synchronized previous
                            }
                            val isReconnectingValidToken = !existingToken.isNullOrBlank() && bridge.resolveSeatForToken(existingToken) != null
                            val pinWaived = !joinPin.isNullOrBlank() && isReconnectingValidToken
                            if (!joinPin.isNullOrBlank() && !isReconnectingValidToken) {
                                if (isPinLockedOut(remoteIp)) {
                                    writeJson(out, 429, JSONObject().put("ok", false).put("error", "Too many failed PIN attempts. Wait 60 seconds and try again."))
                                    return
                                }
                                if (!constantTimeEquals(submittedPin, joinPin)) {
                                    recordFailedPin(remoteIp)
                                    writeJson(out, 403, JSONObject().put("ok", false).put("error", "Invalid or missing 4-digit table PIN"))
                                    return
                                }
                                clearFailedPin(remoteIp)
                            }
                            bridge.joinBrowserPlayer(name, existingToken, pinVerified = !pinWaived).also { joined ->
                                if (joined.ok && attemptKey != null) completedJoinAttempts[attemptKey] = joined
                            }
                        }
                        if (res.ok) {
                            notifyStateChanged()
                            writeJson(
                                out,
                                200,
                                JSONObject()
                                    .put("ok", true)
                                    .put("token", res.token)
                                    .put("seatIndex", res.seatIndex)
                                    .put("displayName", res.displayName)
                            )
                        } else {
                            writeJson(out, 409, JSONObject().put("ok", false).put("error", res.error ?: "Unable to join"))
                        }
                    }
                    method == "GET" && path == "/api/state" -> {
                        val token = headers["x-mcg-token"]?.trim()?.takeIf { it.isNotEmpty() } ?: query["token"].orEmpty()
                        val since = query["since"]?.toLongOrNull() ?: -1L
                        // The latest callout the page knows of.
                        val heard = query["heard"]?.toLongOrNull() ?: Long.MAX_VALUE
                        val waitMs = (query["waitMs"]?.toLongOrNull() ?: 0L).coerceIn(0L, 20_000L)
                        val canLongPoll = joinPin.isNullOrBlank() || (token.isNotBlank() && bridge.resolveSeatForToken(token) != null)
                        if (canLongPoll && waitMs > 0L && since >= 0L && !hasNews(since, heard)) {
                            // Reserve worker threads for /api/join, /api/play, and /api/action by bounding concurrent long polls.
                            if (activeLongPolls.incrementAndGet() <= MAX_CONCURRENT_LONG_POLLS) {
                                try {
                                    waitForNews(since, heard, waitMs)
                                } finally {
                                    activeLongPolls.decrementAndGet()
                                }
                            } else {
                                activeLongPolls.decrementAndGet()
                            }
                        }
                        writeJson(out, 200, buildStateJson(token))
                    }
                    method == "POST" && path == "/api/play" -> {
                        val json = runCatching { JSONObject(bodyStr) }.getOrNull() ?: JSONObject()
                        val token = headers["x-mcg-token"]?.trim()?.takeIf { it.isNotEmpty() } ?: json.optString("token", "")
                        val idsArr = json.optJSONArray("cardIds") ?: JSONArray()
                        val count = minOf(idsArr.length(), MAX_PLAY_CARD_IDS)
                        val rawCardIds = (0 until count).mapNotNull { i ->
                            idsArr.optInt(i, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
                        }
                        // A face-down card is named by its slot, which a new deal fills with another card:
                        // refuse a slot pick made on an older table, and let the browser refresh its hand.
                        val pickedVersion = if (json.has("version")) json.optLong("version", -1L) else null
                        val hasSlotPick = rawCardIds.any { it < 0 }
                        fun pickIsCurrent() = pickedVersion != null && pickedVersion == bridge.currentStateVersion()
                        // Resolve slots only on the table the pick was made on, and check again after
                        // resolving, so a change in between can't turn a slot into another card.
                        val resolved = if (!hasSlotPick) rawCardIds
                        else if (pickIsCurrent()) resolveFaceDownAliases(token, rawCardIds).takeIf { pickIsCurrent() }
                        else null
                        val res = if (resolved == null) {
                            CardWebActionResult(false, "The table changed. Pick your card again.")
                        } else {
                            bridge.submitBrowserPlayCards(token, resolved)
                        }
                        if (res.ok) notifyStateChanged()
                        writeJson(
                            out,
                            if (res.ok) 200 else 400,
                            JSONObject().put("ok", res.ok).apply {
                                res.error?.let { put("error", it) }
                            }
                        )
                    }
                    method == "POST" && path == "/api/action" -> {
                        val json = runCatching { JSONObject(bodyStr) }.getOrNull() ?: JSONObject()
                        val token = headers["x-mcg-token"]?.trim()?.takeIf { it.isNotEmpty() } ?: json.optString("token", "")
                        val actionId = json.optString("actionId", "").trim()
                        val res = bridge.submitBrowserAction(token, actionId)
                        if (res.ok) notifyStateChanged()
                        writeJson(
                            out,
                            if (res.ok) 200 else 400,
                            JSONObject().put("ok", res.ok).apply {
                                res.error?.let { put("error", it) }
                            }
                        )
                    }
                    method == "POST" && path == "/api/callout" -> {
                        val json = runCatching { JSONObject(bodyStr) }.getOrNull() ?: JSONObject()
                        val token = headers["x-mcg-token"]?.trim()?.takeIf { it.isNotEmpty() } ?: json.optString("token", "")
                        val callout = QuickCallout.of(json.optInt("number", 0))
                        val res = if (callout == null) CardWebActionResult(false, "Invalid action") else bridge.submitBrowserCallout(token, callout)
                        if (res.ok) notifyStateChanged()
                        writeJson(
                            out,
                            if (res.ok) 200 else 400,
                            JSONObject().put("ok", res.ok).apply {
                                res.error?.let { put("error", it) }
                            }
                        )
                    }
                    (method == "GET" || method == "HEAD") && (path == PLAY_PATH.trimEnd('/') || path.startsWith(PLAY_PATH)) -> {
                        serveWebBuild(sock, out, method == "HEAD", path, if (qIdx >= 0) rawTarget.substring(qIdx) else "")
                    }
                    else -> {
                        writeJson(out, 404, JSONObject().put("ok", false).put("error", "Not found"))
                    }
                }
            }
        } catch (_: java.io.IOException) {
            // Client went away or missed the request read deadline; the socket is already closed.
        } catch (e: RuntimeException) {
            // A request that can't be answered ends only its own connection: on Android, an exception that
            // leaves a worker thread would close the whole app. The page asks again.
            runCatching { android.util.Log.w("LocalWebHostServer", "A browser's request failed", e) }
        } finally {
            activeClientSockets.remove(socket)
        }
    }

    /**
     * `/play/…` is the full browser version. With a kept copy on the device it is served from there, so
     * guests can load it with no internet; otherwise the guest is redirected to the same path on the
     * published site. The query (for example a join code) is kept, and browsers keep the `#fragment`.
     */
    private fun serveWebBuild(socket: Socket, out: java.io.OutputStream, headOnly: Boolean, path: String, rawQuery: String) {
        if (path == PLAY_PATH.trimEnd('/')) {
            writeRedirect(out, 301, PLAY_PATH + rawQuery)
            return
        }
        val decoded = runCatching { URLDecoder.decode(path.removePrefix(PLAY_PATH), "UTF-8") }.getOrNull()
        // `g<n>/…` names the kept copy's generation: a page and the scripts it loads come from one release.
        val generation = decoded?.let { GENERATION_PREFIX.find(it) }?.groupValues?.get(1)
        val relative = if (generation != null) decoded?.substringAfter('/') else decoded
        val lookup = relative?.let { if (it.isEmpty() || it.endsWith("/")) it + "index.html" else it }
        if (lookup == null || !OfflineWebBuildManifest.isSafeRelativePath(lookup)) {
            writeJson(out, 404, JSONObject().put("ok", false).put("error", "Not found"), headOnly)
            return
        }
        val safeQuery = rawQuery.takeIf { q -> q.length <= 2048 && q.none { it.isWhitespace() || it.isISOControl() } }.orEmpty()
        val source = webBuildSource
        if (source == null || !source.isKept()) {
            val base = source?.publishedUrl ?: PUBLISHED_WEB_BUILD_URL
            writeRedirect(out, 302, base + relative + safeQuery)
            return
        }
        val current = source.currentGeneration()
        if (generation == null && current != null) {
            // Pin this load to the current release; the browser keeps any #fragment across the redirect.
            writeRedirect(out, 302, PLAY_PATH + "g$current/" + relative + safeQuery)
            return
        }
        if (generation != null && generation != current && source.resolve("index.html", generation) == null) {
            if (lookup.endsWith(".html")) {
                // That release is gone (two updates ago): start the page again on the current one.
                writeRedirect(out, 302, PLAY_PATH + relative + safeQuery)
            } else {
                // A script or asset for a page of that release: another release's file would mix two
                // builds in one page, so refuse it and let the page's own error handler offer a reload.
                writeJson(out, 410, JSONObject().put("ok", false).put("error", "That release was replaced; reload the page"), headOnly)
            }
            return
        }
        val resource = source.resolve(lookup, generation)
        if (resource == null) {
            writeJson(out, 404, JSONObject().put("ok", false).put("error", "Not found"), headOnly)
            return
        }
        fun header(length: Long) = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${resource.contentType}\r\n")
            append("Content-Length: $length\r\n")
            append("Cache-Control: no-cache\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        if (headOnly) {
            out.write(header(resource.length))
            out.flush()
            return
        }
        // Anyone on the Wi-Fi can ask for these files, so bound them: only a few at once (joins and
        // moves keep their workers), and a client that stops reading is cut off at a deadline.
        if (!staticDownloads.tryAcquire()) {
            writeJson(out, 503, JSONObject().put("ok", false).put("error", "Busy, try again"))
            return
        }
        val watchdog = scheduleWriteDeadline { runCatching { socket.close() } }
        if (watchdog == null) {
            // Stopping: give the permit back and don't start a write nobody would cut off.
            staticDownloads.release()
            return
        }
        try {
            // Open the file first and take the length from that handle: if the kept copy is replaced
            // or erased meanwhile, this response still sends one whole file, the one it announced.
            // acquire() resolves and opens together, so a swap between the two can't cause a 404.
            val opened = source.acquire(lookup, generation)
            if (opened == null) {
                writeJson(out, 404, JSONObject().put("ok", false).put("error", "Not found"))
                return
            }
            opened.use { input ->
                val length = input.channel.size()
                out.write(header(length))
                var remaining = length
                val buf = ByteArray(64 * 1024)
                while (remaining > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
            }
            out.flush()
        } finally {
            watchdog.cancel(false)
            staticDownloads.release()
        }
    }

    private fun writeRedirect(out: java.io.OutputStream, status: Int, location: String) {
        val header = buildString {
            append("HTTP/1.1 $status ${if (status == 301) "Moved Permanently" else "Found"}\r\n")
            append("Location: $location\r\n")
            append("Content-Length: 0\r\n")
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(header)
        out.flush()
    }

    private fun buildStateJson(token: String): JSONObject {
        val version = bridge.currentStateVersion()
        val heard = latestCalloutId()
        val lobby = bridge.currentLobbySnapshot()
        val (seated, parked) = if (token.isNotBlank()) bridge.seatTableOrParked(token) else (null to false)
        val seatInfo = seated?.first
        val pinRequired = !joinPin.isNullOrBlank()
        val revealLobbyNames = !pinRequired || seatInfo != null
        val tableSnap = if (seated != null) seated.second else bridge.currentTableSnapshotForSeat(0)

        val root = JSONObject()
            .put("version", version)
            .put("heard", heard)
            .put("phase", if (tableSnap == null) "LOBBY" else if (tableSnap.dealComplete) "DEAL_COMPLETE" else "ACTIVE")
            .put("seatIndex", seatInfo?.first ?: JSONObject.NULL)
            .put("playerName", seatInfo?.second ?: JSONObject.NULL)
            // No view and no moves, but the browser keeps its token so the Seat can come back to it.
            .put("parked", parked)
            .put(
                "lobby",
                JSONObject()
                    .put("hostDisplayName", if (revealLobbyNames) lobby.hostDisplayName else inHostLanguage("Table Host"))
                    .put("gameTitle", lobby.gameTitle)
                    .put("presetId", lobby.presetId)
                    .put("fairPlayLabel", lobby.fairPlayLabel)
                    .put("language", lobby.hostLanguageCode)
                    .put("pinRequired", pinRequired)
                    .put("seats", JSONArray().apply {
                        for (s in lobby.seats) {
                            put(
                                JSONObject()
                                    .put("seatIndex", s.seatIndex)
                                    .put("displayName", if (revealLobbyNames && (s.isAi || s.peerId.isNotBlank())) s.displayName
                                        else inHostLanguage(if (revealLobbyNames) s.displayName else "Seat ${s.seatIndex + 1}"))
                                    .put("isAi", s.isAi)
                                    .put("occupied", s.isAi || s.peerId.isNotBlank())
                            )
                        }
                    })
            )

        if (tableSnap != null) {
            val pinRequired = !joinPin.isNullOrBlank()
            val revealMatchDetails = !pinRequired || seatInfo != null
            val isMyTurn = seatInfo != null && tableSnap.activeSeatIndex == seatInfo.first && !tableSnap.dealComplete
            // The seat snapshot already says whether this seat may play now (e.g. Speed lets either seat
            // play out of turn), so do not require turn ownership again.
            val canPlayCardsNow = seatInfo != null && !tableSnap.dealComplete && tableSnap.canPlayCardsNow
            root.put(
                "match",
                JSONObject()
                    .put("matchId", if (revealMatchDetails) tableSnap.matchId else "")
                    .put("gameTitle", tableSnap.preset.displayName)
                    .put("dealNumber", if (revealMatchDetails) tableSnap.dealNumber else 0)
                    .put("activeSeatIndex", if (revealMatchDetails) tableSnap.activeSeatIndex else JSONObject.NULL)
                    .put("viewingSeatIndex", if (seatInfo != null) tableSnap.viewingSeatIndex else JSONObject.NULL)
                    .put("isMyTurn", isMyTurn)
                    .put("canPlayCardsNow", canPlayCardsNow)
                    .put("pickSizes", JSONArray(if (seatInfo != null) tableSnap.cardPick.sizes.sorted() else emptyList<Int>()))
                    .put("pickOneRank", seatInfo != null && tableSnap.cardPick.oneRank)
                    .put("playActionLabel", if (revealMatchDetails) tableSnap.playActionLabel else "")
                    .put("statusBanner", if (revealMatchDetails) tableSnap.statusBanner else inHostLanguage("Enter table PIN to join"))
                    .put("dealComplete", if (revealMatchDetails) tableSnap.dealComplete else false)
                    .put("activeTrumpSuit", if (revealMatchDetails) (tableSnap.activeTrumpSuit ?: JSONObject.NULL) else JSONObject.NULL)
                    .put("currentPotChips", if (revealMatchDetails) (tableSnap.currentPotChips ?: JSONObject.NULL) else JSONObject.NULL)
                    .put("seats", JSONArray().apply {
                        if (revealMatchDetails) {
                            for (s in tableSnap.seats) {
                                put(
                                    JSONObject()
                                        .put("seatIndex", s.seatIndex)
                                        .put("displayName", s.displayName)
                                        .put("isAi", s.isAi)
                                        .put("score", tableSnap.cumulativeScores[s.seatIndex] ?: 0)
                                        .put("chips", tableSnap.seatChipStacks[s.seatIndex] ?: 0L)
                                        .put("active", s.seatIndex == tableSnap.activeSeatIndex)
                                )
                            }
                        }
                    })
                    .put("tableCards", if (revealMatchDetails) cardsToJson(tableSnap.tableCards) else JSONArray())
                    // Face-up cards in front of each seat (Stud up-cards, melds, Open Hands). The snapshot is already
                    // built for this seat, so it holds only what this Player may see.
                    .put("visibleSeatCards", JSONArray().apply {
                        if (seatInfo != null) {
                            for (vis in tableSnap.visibleSeatCards) {
                                if (vis.cards.isEmpty()) continue
                                put(
                                    JSONObject()
                                        .put("seatIndex", vis.seatIndex)
                                        .put("displayName", vis.displayName)
                                        .put("statusNote", vis.statusNote ?: "")
                                        .put("cards", cardsToJson(vis.cards))
                                )
                            }
                        }
                    })
                    .put("handCards", if (seatInfo != null) handCardsToJson(tableSnap) else JSONArray())
                    .put(
                        "legalCardIds",
                        if (seatInfo != null) JSONArray(browserLegalCardIds(tableSnap)) else JSONArray()
                    )
                    .put("actionButtons", JSONArray().apply {
                        if (seatInfo != null) {
                            for (btn in tableSnap.actionButtons) {
                                put(
                                    JSONObject()
                                        .put("id", btn.id)
                                        .put("label", btn.label)
                                        .put("emphasized", btn.emphasized)
                                )
                            }
                        }
                    })
                    .put("callouts", JSONArray().apply {
                        if (revealMatchDetails) {
                            for (said in bridge.currentCallouts()) {
                                val name = tableSnap.seats.firstOrNull { it.seatIndex == said.seatIndex }?.displayName ?: continue
                                put(JSONObject().put("id", said.id).put("text", said.callout.saidBy(name)))
                            }
                        }
                    })
                    .put("calloutButtons", JSONArray().apply {
                        if (seatInfo != null) {
                            for (callout in TableCalloutCatalog.calloutsFor(tableSnap.preset, PlayMode.LOCAL_WEB_HOST)) {
                                put(JSONObject().put("number", callout.number).put("label", callout.label))
                            }
                        }
                    })
                    .put("recentLog", if (revealMatchDetails) JSONArray(tableSnap.recentLog.takeLast(8)) else JSONArray())
            )
        }
        return root
    }

    private fun cardsToJson(cards: List<Card>): JSONArray = JSONArray().apply {
        for (c in cards) {
            put(
                JSONObject()
                    .put("id", c.id)
                    .put("code", c.code)
                    .put("rank", browserRankLabel(c))
                    .put("suit", c.suit)
                    .put("label", c.displayName)
            )
        }
    }

    /**
     * Serializes the seat's hand. Face-down positions (e.g. a War stack's top card or unrevealed Golf
     * slots) become card-back placeholders without identity fields, referenced by an opaque alias
     * (`-(index + 1)`) that [resolveFaceDownAliases] maps back when the browser selects one.
     */
    private fun handCardsToJson(snap: TableUiSnapshot): JSONArray {
        val faceUp = cardsToJson(snap.handCards)
        return JSONArray().apply {
            for (i in snap.handCards.indices) {
                if (i in snap.faceDownHandIndices) {
                    put(
                        JSONObject()
                            .put("id", faceDownAlias(i))
                            .put("code", "")
                            .put("rank", "?")
                            .put("suit", "")
                            .put("label", inHostLanguage("Face-down card"))
                            .put("faceDown", true)
                    )
                } else {
                    put(faceUp.get(i))
                }
            }
        }
    }

    private fun browserLegalCardIds(snap: TableUiSnapshot): List<Int> {
        val aliasById = snap.handCards.withIndex()
            .filter { it.index in snap.faceDownHandIndices }
            .associate { it.value.id to faceDownAlias(it.index) }
        return snap.legalCardIds.map { id -> aliasById[id] ?: id }
    }

    /** Maps face-down aliases from the browser back to the seat's real card IDs. */
    private fun resolveFaceDownAliases(token: String, cardIds: List<Int>): List<Int> {
        if (cardIds.none { it < 0 }) return cardIds
        val snap = token.takeIf { it.isNotBlank() }?.let { bridge.seatAndTableForToken(it)?.second }
            ?: return cardIds.filter { it >= 0 }
        return cardIds.mapNotNull { id ->
            if (id >= 0) {
                id
            } else {
                val index = -id - 1
                if (index in snap.faceDownHandIndices) snap.handCards.getOrNull(index)?.id else null
            }
        }
    }

    private fun faceDownAlias(handIndex: Int): Int = -(handIndex + 1)

    /** Re-arms the socket timeout before each read so the whole request must arrive by [deadlineNs]. */
    private class DeadlineInputStream(
        private val socket: Socket,
        private val inner: InputStream,
        private val deadlineNs: Long
    ) : InputStream() {
        private fun arm() {
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime())
            if (remainingMs <= 0L) throw java.net.SocketTimeoutException("Request read deadline exceeded")
            socket.soTimeout = remainingMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

        override fun read(): Int {
            arm()
            return inner.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            arm()
            return inner.read(b, off, len)
        }
    }

    private fun latestCalloutId(): Long = bridge.currentCallouts().lastOrNull()?.id ?: 0L

    private fun hasNews(since: Long, heard: Long): Boolean = bridge.currentStateVersion() > since || latestCalloutId() > heard

    private fun waitForNews(since: Long, heard: Long, waitMs: Long) {
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs)
        versionLock.withLock {
            while (running && !hasNews(since, heard)) {
                val remaining = deadlineNs - System.nanoTime()
                if (remaining <= 0L) break
                runCatching { versionChanged.awaitNanos(remaining) }
            }
        }
    }

    /** A line this server or its host wrote in English, in the language the host plays in. */
    private fun inHostLanguage(line: String): String =
        GameplayLocalization.status(line, bridge.currentLobbySnapshot().hostLanguageCode)

    /** The browser page with its own texts in the host's language, like the table it shows. */
    private fun withHostTexts(page: ByteArray): ByteArray {
        val html = String(page, StandardCharsets.UTF_8)
        if (!html.contains(PAGE_TEXTS_SLOT)) return page
        val language = CatalogLocalizationRegistry.resolveEffectiveLocale(bridge.currentLobbySnapshot().hostLanguageCode)
        val texts = JSONObject()
        for (key in GameplayLocalization.loadedSections("en")["hostPage"].orEmpty().keys) {
            texts.put(key, GameplayLocalization.text("hostPage", key, language.code))
        }
        texts.put("lang", language.bcp47Tag).put("dir", if (language.isRtl) "rtl" else "ltr")
        // "<" can't end the page's script when it is escaped.
        return html.replace(PAGE_TEXTS_SLOT, texts.toString().replace("<", "\\u003c")).toByteArray(StandardCharsets.UTF_8)
    }

    private fun writeJson(out: java.io.OutputStream, status: Int, obj: JSONObject, headOnly: Boolean = false) {
        if (obj.has("error")) obj.put("error", inHostLanguage(obj.getString("error")))
        val bytes = obj.toString().toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            413 -> "Payload Too Large"
            429 -> "Too Many Requests"
            503 -> "Service Unavailable"
            else -> "Error"
        }
        writeResponse(out, status, reason, "application/json; charset=utf-8", bytes, headOnly)
    }

    private fun writeResponse(
        out: java.io.OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        /** A HEAD answer: the same status and headers (Content-Length included), no body. */
        headOnly: Boolean = false
    ) {
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; frame-ancestors 'none'\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(header)
        if (body.isNotEmpty() && !headOnly) out.write(body)
        out.flush()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))

    private fun readLineCrlf(inp: InputStream): String? {
        val out = ByteArrayOutputStream(128)
        var prev = -1
        while (true) {
            val b = inp.read()
            if (b == -1) return if (out.size() == 0) null else out.toString("UTF-8")
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.UTF_8)
            }
            if (out.size() >= MAX_LINE_BYTES) return null
            out.write(b)
            prev = b
        }
    }

    private fun readExact(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = inp.read(buf, offset, count - offset)
            if (n <= 0) break
            offset += n
        }
        // A body shorter than its Content-Length is refused, even when the bytes so far parse.
        if (offset != count) throw java.io.EOFException("Request body ended before its Content-Length")
        return buf
    }

    private fun parseQuery(raw: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        var count = 0
        for (pair in raw.split('&')) {
            if (count >= 32) break
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
            val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
            map[k] = v
            count++
        }
        return map
    }

    companion object {
        /** Where the full browser version is served, next to the lightweight page at `/`. */
        const val PLAY_PATH = "/play/"
        /** Where the page at `/` takes its texts from. */
        private const val PAGE_TEXTS_SLOT = "/*TEXTS*/{}"
        private val GENERATION_PREFIX = Regex("^g([0-9]{1,9})/")
        private const val MAX_WORKER_THREADS = 32
        private const val MAX_CONCURRENT_LONG_POLLS = 20
        private const val MAX_HEADER_COUNT = 64
        private const val MAX_LINE_BYTES = 8 * 1024
        private const val MAX_BODY_BYTES = 256 * 1024
        const val MAX_FAILED_PIN_ATTEMPTS = 5
        private const val PIN_LOCKOUT_MS = 60_000L
        private const val MAX_TRACKED_PIN_IPS = 256
        private const val MAX_PLAY_CARD_IDS = 128
        private const val MAX_TRACKED_JOIN_ATTEMPTS = 64
        private const val REQUEST_READ_DEADLINE_MS = 15_000L
        /** Long enough for the ~16 MB browser version over slow Wi-Fi, short enough to free a stuck worker. */
        private const val STATIC_WRITE_DEADLINE_MS = 120_000L
        private const val MAX_STATIC_DOWNLOADS = 8

        /**
         * The short rank the browser prints on a card face. Returns only the rank or special token
         * (without repeating the suit letter, which the browser renders separately as a suit glyph).
         */
        internal fun browserRankLabel(c: Card): String {
            when (c.attr("action")) {
                "WILD" -> return "W"
                "WILD_DRAW_4" -> return "W+4"
                "SKIP" -> return "⊘"
                "REVERSE" -> return "⇄"
                "DRAW_2" -> return "+2"
            }
            when (c.attr("special")) {
                "START_ONE" -> return "1"
                "RELAY" -> return "H"
                "WILD_HALF" -> return "Ph"
                "DRAGON" -> return "Dr"
            }
            if (c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.HANAFUDA_48) return c.code.removePrefix("M")
            if (c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.MAHJONG_CARD_136) {
                return c.attr("honor")?.take(2) ?: c.rank.toString()
            }
            if (c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.MICRO_COURT_15) return c.code
            if (c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.MICRO_COURIER_16 ||
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.KABUFUDA_40 ||
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.FOUR_COLOR_ACTION_108 ||
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.FIVE_SYMBOL_54
            ) {
                return c.rank.toString()
            }
            if (c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.FOUR_SUIT_ROOK_57) {
                return if (c.suit == "CROWN") "★" else c.rank.toString()
            }
            return when {
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.TAROCK_54 && c.suit == "EXCUSE" -> "Sküs"
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.TAROCK_54 && c.suit == "TRUMP" -> when (c.rank) {
                    1 -> "I"; 21 -> "XXI"; else -> "T${c.rank}"
                }
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.TAROCK_54 -> when (c.rank) {
                    1 -> "A"; 11 -> "J"; 12 -> "Kn"; 13 -> "Q"; 14 -> "K"; else -> c.rank.toString()
                }
                c.suit == "TRUMP" -> "T${c.rank}"
                c.suit == "EXCUSE" -> "★0"
                c.suit == "JOKER" -> c.code.ifBlank { "JK" }
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.TAROT_78 -> when (c.rank) {
                    1 -> "A"; 11 -> "J"; 12 -> "Cv"; 13 -> "Q"; 14 -> "K"; else -> c.rank.toString()
                }
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.LATIN_40 -> when (c.rank) {
                    1 -> "A"; 8 -> "Kn"; 9 -> "Cv"; 10 -> "K"; else -> c.rank.toString()
                }
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.LATIN_48 -> when (c.rank) {
                    1 -> "A"; 10 -> "Kn"; 11 -> "Cv"; 12 -> "K"; else -> c.rank.toString()
                }
                c.deckSystemId == com.cardgames.core.deck.DeckSystemIds.SWISS_36 -> when (c.rank) {
                    11 -> "U"; 12 -> "O"; 13 -> "K"; 14 -> "A"; else -> c.rank.toString()
                }
                else -> when (c.rank) {
                    11 -> "J"; 12 -> "Q"; 13 -> "K"; 14 -> "A"; else -> c.rank.toString()
                }
            }
        }

        internal fun isStrictLocalIpOrLoopback(rawHost: String): Boolean {
            val trimmed = rawHost.trim().lowercase()
            if (trimmed.isEmpty()) return false
            val hostOnly = when {
                // Bracketed HTTP authority (`[fd00::1]:8080`); drop any IPv6 zone (`%25wlan0`).
                trimmed.startsWith("[") -> {
                    if (!trimmed.contains("]")) return false
                    trimmed.substringAfter("[").substringBefore("]").substringBefore('%')
                }
                // Bare IPv6 literal (e.g. a resolved NSD address `fd00::12` or `fe80::1%wlan0`).
                trimmed.count { it == ':' } > 1 -> trimmed.substringBefore('%')
                // IPv4 or hostname, optionally followed by `:port`.
                else -> trimmed.substringBefore(":")
            }
            if (hostOnly == "localhost" || hostOnly == "::1") return true
            if (isValidLocalIpv4(hostOnly)) return true
            if (hostOnly.contains(':') &&
                (hostOnly.startsWith("fe80:") || hostOnly.startsWith("fc") || hostOnly.startsWith("fd")) &&
                hostOnly.all { it in '0'..'9' || it in 'a'..'f' || it == ':' }
            ) {
                return true
            }
            return false
        }

        private fun isValidLocalIpv4(host: String): Boolean {
            val octets = host.split('.')
            if (octets.size != 4) return false
            val parsed = IntArray(4)
            for (i in 0..3) {
                val part = octets[i]
                if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return false
                val v = part.toIntOrNull() ?: return false
                if (v !in 0..255) return false
                parsed[i] = v
            }
            return parsed[0] == 127 ||
                parsed[0] == 10 ||
                (parsed[0] == 192 && parsed[1] == 168) ||
                (parsed[0] == 169 && parsed[1] == 254) ||
                (parsed[0] == 172 && parsed[1] in 16..31)
        }

        internal fun isAllowedLocalHostHeader(rawHost: String): Boolean {
            val trimmed = rawHost.trim().lowercase()
            if (trimmed.isEmpty() || trimmed.contains('@') || trimmed.any { it.isWhitespace() }) return false
            if (isStrictLocalIpOrLoopback(trimmed)) return true
            val hostOnly = if (trimmed.startsWith("[")) return false else trimmed.substringBefore(":")
            if (hostOnly.endsWith(".local") && hostOnly.length > 6 &&
                hostOnly.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' }
            ) {
                return true
            }
            return false
        }

        internal fun isSameOriginAsHost(originHeader: String, hostHeader: String?, serverPort: Int = -1): Boolean {
            val origin = originHeader.trim()
            if (origin.isEmpty() || origin.equals("null", ignoreCase = true)) return false
            val uri = runCatching { java.net.URI(origin) }.getOrNull() ?: return false
            if (!uri.scheme.equals("http", ignoreCase = true)) return false
            if (uri.userInfo != null) return false
            val originHost = uri.host?.lowercase() ?: return false
            if (!isAllowedLocalHostHeader(originHost)) return false
            val effectivePort = if (uri.port > 0) uri.port else 80
            if (hostHeader.isNullOrBlank()) {
                return serverPort > 0 && effectivePort == serverPort
            }
            val normalizedHostHeader = hostHeader.trim().lowercase()
            val expectedAuthority = if (uri.port > 0 && uri.port != 80) "$originHost:${uri.port}" else originHost
            return normalizedHostHeader == expectedAuthority ||
                (uri.port == 80 && normalizedHostHeader == "$originHost:80")
        }

        /**
         * Resolves a local Wi-Fi/private LAN IPv4 address (preferring Wi-Fi/wlan/eth interfaces)
         * so Browser Host binds strictly to a local interface rather than wildcard 0.0.0.0.
         * Falls back to `127.0.0.1` when no private LAN interface is active.
         */
        fun resolvePreferredLanBindAddress(): InetAddress {
            val candidates = mutableListOf<Pair<Int, InetAddress>>()
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                for (iface in ifaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    val n = iface.name.lowercase()
                    // Skip cellular interfaces (rmnet/ccmni/pdp/wwan)
                    if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("wwan")) continue
                    val priority = when {
                        n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("en") -> 0
                        n.startsWith("eth") -> 1
                        else -> 2
                    }
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (isStrictLocalIpOrLoopback(host)) {
                                candidates += priority to addr
                            }
                        }
                    }
                }
            }
            return candidates.minByOrNull { it.first }?.second ?: InetAddress.getByName("127.0.0.1")
        }

        fun buildReachableUrls(port: Int): List<String> {
            val urls = linkedSetOf<String>()
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                for (iface in ifaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    val n = iface.name.lowercase()
                    if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("wwan")) continue
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (isStrictLocalIpOrLoopback(host)) {
                                urls += "http://$host:$port"
                            }
                        }
                    }
                }
            }
            if (urls.isEmpty()) {
                urls += "http://127.0.0.1:$port"
            }
            return urls.toList()
        }
    }
}
