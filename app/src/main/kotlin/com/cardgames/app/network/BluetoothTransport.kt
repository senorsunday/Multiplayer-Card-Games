package com.cardgames.app.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.annotation.RequiresApi
import com.cardgames.core.protocol.BluetoothPackets
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bluetooth play through Android's own Bluetooth LE, without Google Play services.
 *
 * The host opens an L2CAP channel and announces its number with the room code ([BluetoothBeacon]).
 * Guests scan for the code and connect. The channel is an "insecure" one, which only means Android
 * shows no pairing prompt: [AuthenticatedStreamPeers] authenticates both sides and encrypts everything.
 * Browsers can't open such a channel, so [BluetoothBrowserService] lets them in through GATT.
 *
 * L2CAP channels need Android 10. Callers check [isSupported] and hold the permissions in
 * [AppPermissions.bluetoothPermissionsForSdk] first.
 */
@SuppressLint("MissingPermission")
@RequiresApi(Build.VERSION_CODES.Q)
class BluetoothTransport(
    private val context: Context,
    override val localPeerId: String,
    private val displayName: String,
    localPrivateKeyHex: String
) : PeerTransport, HostLink {

    companion object {
        /** Phones commonly hold about seven Bluetooth LE connections at once. */
        const val MAX_PEERS = 7
        const val OFF_NOTICE = "Bluetooth is off. Turn it on and try again."
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val FIND_TIMEOUT_MS = 20_000L
        private const val LOST_AFTER_MS = 15_000L
        /** Each try looks for the table for up to [FIND_TIMEOUT_MS], so these take about ten minutes. */
        private const val MAX_RECONNECTS = 20
        private const val RECONNECT_DELAY_MS = 1_000L
        private const val MAX_RECONNECT_DELAY_MS = 10_000L

        fun isSupported(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
                adapter(context) != null

        private fun adapter(context: Context): BluetoothAdapter? =
            (context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    private class SocketLink(private val socket: BluetoothSocket) : StreamLink {
        override val input: InputStream get() = socket.inputStream
        override val output: OutputStream get() = socket.outputStream
        override fun close() = socket.close()
    }

    private val adapter = adapter(context)
    private val peers = AuthenticatedStreamPeers(localPeerId, localPrivateKeyHex, BluetoothPackets.DOMAIN, MAX_PEERS)
    private val workers = Executors.newCachedThreadPool { r -> Thread(r, "bluetooth-play").apply { isDaemon = true } }
    private val timers = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "bluetooth-timer").apply { isDaemon = true } }
    private val stopped = AtomicBoolean(false)
    private val scanLock = Any()

    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var browsers: BluetoothBrowserService? = null
    @Volatile private var advertising: AdvertiseCallback? = null
    private var scan: ScanCallback? = null
    @Volatile private var dialing: BluetoothSocket? = null
    @Volatile private var hostPeerId: String? = null
    @Volatile private var reconnected: (() -> Unit)? = null
    private val reconnects = AtomicInteger(0)
    private val lostHost = LostSignal()

    private fun off(): Boolean = adapter?.isEnabled != true

    private fun runWorker(task: () -> Unit) {
        // Refused only once stopAll has shut the pool down, when there is nothing left to do.
        runCatching { workers.execute(task) }
    }

    // ---- Hosting ----

    fun startHosting(roomCode: String, presetId: String?, onStarted: () -> Unit, onError: (String) -> Unit) {
        if (off()) return onError(OFF_NOTICE)
        val radio = adapter ?: return onError(OFF_NOTICE)
        val advertiser = radio.bluetoothLeAdvertiser
            ?: return onError("This phone can join Bluetooth tables but can't host one.")
        runWorker {
            val opened = runCatching { radio.listenUsingInsecureL2capChannel() }.getOrElse {
                if (!stopped.get()) onError("Couldn't open a Bluetooth channel: ${it.message ?: "unknown error"}")
                return@runWorker
            }
            server = opened
            val table = BluetoothBeacon.encodeTable(opened.psm, roomCode)
            if (stopped.get() || table == null) {
                runCatching { opened.close() }
                if (table == null) onError("Room code $roomCode can't be announced over Bluetooth.")
                return@runWorker
            }
            val callback = object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                    if (!stopped.get()) onStarted()
                }

                override fun onStartFailure(errorCode: Int) {
                    if (stopped.get()) return
                    stopAll()
                    onError("Couldn't announce the table over Bluetooth ($errorCode).")
                }
            }
            advertising = callback
            val started = runCatching {
                advertiser.startAdvertising(
                    AdvertiseSettings.Builder()
                        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                        .setConnectable(true)
                        .build(),
                    AdvertiseData.Builder().addServiceData(ParcelUuid(BluetoothBeacon.TABLE_UUID), table).build(),
                    AdvertiseData.Builder()
                        .addServiceData(
                            ParcelUuid(BluetoothBeacon.DETAILS_UUID),
                            BluetoothBeacon.encodeDetails(displayName, presetId)
                        )
                        .build(),
                    callback
                )
            }
            if (stopped.get()) {
                // A stop that ran before the announcement started couldn't withdraw it.
                runCatching { advertiser.stopAdvertising(callback) }
                return@runWorker
            }
            started.onFailure {
                stopAll()
                onError("Couldn't announce the table over Bluetooth: ${it.message ?: "unknown error"}")
                return@runWorker
            }
            val door = BluetoothBrowserService(context.applicationContext) { link -> runWorker { peers.serve(link) } }
            browsers = door
            door.start()
            if (stopped.get()) door.stop()
            while (!stopped.get()) {
                val socket = runCatching { opened.accept() }.getOrElse {
                    // Bluetooth was turned off, most likely: guests can't come back to this channel.
                    if (!stopped.get()) {
                        stopAll()
                        onError(if (off()) OFF_NOTICE else "Bluetooth hosting stopped: ${it.message ?: "unknown error"}")
                    }
                    return@runWorker
                }
                runWorker { peers.serve(SocketLink(socket)) }
            }
        }
    }

    // ---- Finding tables ----

    data class FoundTable(val roomCode: String, val hostName: String, val presetId: String?)

    /** Reports tables as they appear and disappear, until [stopScanning]. */
    fun startDiscovery(
        presetIds: Collection<String>,
        onFound: (FoundTable) -> Unit,
        onLost: (roomCode: String) -> Unit,
        onError: (String) -> Unit
    ) {
        val lastSeen = ConcurrentHashMap<String, Long>()
        val reported = ConcurrentHashMap<String, FoundTable>()
        val started = startScan(onError) { _, table, details ->
            lastSeen[table.roomCode] = System.nanoTime()
            // The scan answer can arrive after the announcement: report again once the name is known.
            val known = reported[table.roomCode]
            if (known == null || details != null) {
                val decoded = BluetoothBeacon.decodeDetails(details, presetIds)
                val found = FoundTable(table.roomCode, decoded.hostName, decoded.presetId)
                if (reported.put(table.roomCode, found) != found) onFound(found)
            }
        }
        if (!started) return
        runCatching {
            timers.scheduleWithFixedDelay({
                val oldest = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(LOST_AFTER_MS)
                for ((code, seen) in lastSeen) {
                    if (seen - oldest < 0 && lastSeen.remove(code, seen)) {
                        reported.remove(code)
                        onLost(code)
                    }
                }
            }, LOST_AFTER_MS, LOST_AFTER_MS / 3, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * Scans unfiltered and picks tables out here: some phones' hardware filters don't match service data
     * under a 128-bit id. Returns false after reporting why it couldn't start.
     */
    private fun startScan(
        onError: (String) -> Unit,
        onTable: (BluetoothDevice, BluetoothBeacon.Table, details: ByteArray?) -> Unit
    ): Boolean {
        val scanner = adapter?.bluetoothLeScanner
        if (off() || scanner == null) {
            onError(OFF_NOTICE)
            return false
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                val table = BluetoothBeacon.decodeTable(record.getServiceData(ParcelUuid(BluetoothBeacon.TABLE_UUID))) ?: return
                onTable(result.device, table, record.getServiceData(ParcelUuid(BluetoothBeacon.DETAILS_UUID)))
            }

            override fun onScanFailed(errorCode: Int) {
                if (!stopped.get()) onError("Bluetooth scan failed ($errorCode). Wait a moment and try again.")
            }
        }
        return synchronized(scanLock) {
            if (stopped.get()) return false
            stopScanLocked()
            runCatching {
                scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
                scan = callback
            }.onFailure { onError("Couldn't scan over Bluetooth: ${it.message ?: "unknown error"}") }.isSuccess
        }
    }

    private fun stopScanLocked() {
        val current = scan ?: return
        scan = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(current) }
    }

    fun stopScanning() = synchronized(scanLock) { stopScanLocked() }

    // ---- Joining ----

    /** Finds the table with [roomCode] and connects to it; one of the callbacks runs once. */
    fun join(roomCode: String, onConnected: (hostPeerId: String) -> Unit, onError: (String) -> Unit) {
        val code = BluetoothBeacon.cleanRoomCode(roomCode)
        val answered = AtomicBoolean(false)
        findAndConnect(
            code,
            onConnected = { id -> if (answered.compareAndSet(false, true)) onConnected(id) },
            onFailed = { reason ->
                if (answered.compareAndSet(false, true)) {
                    onError(reason)
                } else if (!stopped.get()) {
                    onError("Lost the Bluetooth connection to the host.")
                }
            }
        )
    }

    private fun findAndConnect(code: String, onConnected: (String) -> Unit, onFailed: (String) -> Unit) {
        val settled = AtomicBoolean(false)
        val started = startScan(
            onError = { if (settled.compareAndSet(false, true)) onFailed(it) }
        ) { device, table, _ ->
            if (table.roomCode == code && settled.compareAndSet(false, true)) {
                runWorker {
                    stopScanning() // Connecting while scanning is slow and often fails.
                    connect(device, table.channel, code, onConnected, onFailed)
                }
            }
        }
        if (!started) return
        runCatching {
            timers.schedule({
                if (settled.compareAndSet(false, true)) {
                    stopScanning()
                    onFailed(notFoundNotice(code))
                }
            }, FIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun notFoundNotice(code: String): String {
        val location = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) " Location must also be on for this phone to scan." else ""
        return "No Bluetooth table with code $code found. Move closer to the host and check Bluetooth is on there.$location"
    }

    private fun connect(
        device: BluetoothDevice,
        channel: Int,
        code: String,
        onConnected: (String) -> Unit,
        onFailed: (String) -> Unit
    ) {
        var connected = false
        try {
            val socket = device.createInsecureL2capChannel(channel)
            dialing = socket
            val timeout = timers.schedule({ runCatching { socket.close() } }, CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            try {
                if (stopped.get()) return
                socket.connect()
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            } finally {
                timeout.cancel(false)
                dialing = null
            }
            peers.serve(SocketLink(socket), expectedPeerId = hostPeerId) { id ->
                connected = true
                hostPeerId = id // Only this host may answer when reconnecting.
                reconnects.set(0)
                onConnected(id)
            }
        } catch (_: Exception) {
            // Reported below, unless this was a stop.
        }
        if (stopped.get()) return
        if (connected) reconnect(code, onFailed) else onFailed("Couldn't connect to the Bluetooth table. Move closer and try again.")
    }

    /** The host's Bluetooth address changes over time, so coming back means scanning for the code again. */
    private fun reconnect(code: String, onGaveUp: (String) -> Unit) {
        val attempt = reconnects.incrementAndGet()
        if (attempt > MAX_RECONNECTS) {
            lostHost.lost()
            return onGaveUp("Lost the Bluetooth connection to the host.")
        }
        runCatching {
            timers.schedule({
                findAndConnect(
                    code,
                    onConnected = { reconnected?.invoke() },
                    // After a second drop this reports only a final failure; before it, try again.
                    onFailed = { if (!stopped.get()) reconnect(code, onGaveUp) }
                )
            }, (RECONNECT_DELAY_MS * attempt).coerceAtMost(MAX_RECONNECT_DELAY_MS), TimeUnit.MILLISECONDS)
        }
    }

    // ---- PeerTransport ----

    override fun sendToPeer(targetPeerId: String, message: TableMessage) = peers.send(targetPeerId, message)

    override fun broadcast(message: TableMessage) = peers.broadcast(message)

    override fun setMessageListener(listener: (String, TableMessage) -> Unit) {
        peers.onMessage = listener
    }

    override fun setConnectionLifecycleListener(onPeerDisconnected: (String) -> Unit, onReconnected: () -> Unit) {
        peers.onDisconnected = onPeerDisconnected
        reconnected = onReconnected
    }

    override fun setLostListener(listener: () -> Unit) = lostHost.listen(listener)

    override val guestsReachOnlyHost: Boolean get() = true

    override fun connectedPeerIds(): Set<String> = peers.peerIds()

    fun stopAll() {
        if (!stopped.compareAndSet(false, true)) return
        stopScanning()
        advertising?.let { runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) } }
        advertising = null
        browsers?.stop()
        runCatching { server?.close() }
        runCatching { dialing?.close() }
        peers.stop()
        timers.shutdownNow()
        workers.shutdown()
    }
}
