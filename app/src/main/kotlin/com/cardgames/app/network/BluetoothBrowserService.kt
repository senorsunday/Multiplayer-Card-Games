package com.cardgames.app.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import com.cardgames.core.protocol.BluetoothPackets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The door for browsers at a Bluetooth table (see [BluetoothPackets]). It has its own announcement, because
 * a browser lists only devices that announce a service id, and shows them by the phone's Bluetooth name;
 * the table's main announcement has no room for either.
 *
 * It is an extra: if this phone can't offer it, Android guests can still join, so problems are only logged.
 */
@SuppressLint("MissingPermission")
internal class BluetoothBrowserService(
    private val context: Context,
    /** A browser has said its first words: authenticate it and read from it. */
    private val onLink: (StreamLink) -> Unit
) {
    private inner class Guest(val device: BluetoothDevice) {
        /** One notification at a time: the next may follow once Android reports this one sent. */
        val sent = Semaphore(0)
        @Volatile var gone = false
        val link = PacketLink(
            maxPacket = { maxPacket(device) },
            transmit = ::transmit,
            onClose = {
                guests.remove(device.address, this)
                if (!gone) runCatching { server?.cancelConnection(device) }
            }
        )

        private val greeted = AtomicBoolean(false)

        fun receive(packet: ByteArray) {
            link.receive(packet)
            // The guest speaks first: a browser may miss notifications sent before it is ready for them.
            if (greeted.compareAndSet(false, true)) onLink(link)
        }

        private fun transmit(packet: ByteArray): Boolean {
            sent.drainPermits()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(SEND_TIMEOUT_S)
            // Android refuses while it is still busy with another guest's packet.
            while (!notify(device, packet)) {
                if (gone || System.nanoTime() > deadline) return false
                Thread.sleep(BUSY_RETRY_MS)
            }
            return sent.tryAcquire(SEND_TIMEOUT_S, TimeUnit.SECONDS) && !gone
        }
    }

    private val guests = ConcurrentHashMap<String, Guest>()
    /** The packet size each connected device agreed on, by address. */
    private val packetSizes = ConcurrentHashMap<String, Int>()
    private val lock = Any()
    private var stopped = false
    @Volatile private var server: BluetoothGattServer? = null
    private var announcing: AdvertiseCallback? = null

    private val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private val toHost = BluetoothGattCharacteristic(
        UUID.fromString(BluetoothPackets.TO_HOST),
        BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE,
        BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE
    )
    private val toGuest = BluetoothGattCharacteristic(
        UUID.fromString(BluetoothPackets.TO_GUEST),
        BluetoothGattCharacteristic.PROPERTY_NOTIFY,
        0
    ).apply {
        addDescriptor(
            BluetoothGattDescriptor(
                NOTIFY_SWITCH,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
            )
        )
    }

    fun start(): Unit = synchronized(lock) {
        if (stopped) return
        runCatching {
            val opened = manager?.openGattServer(context, callback) ?: return problem("no GATT server")
            server = opened
            val service = BluetoothGattService(UUID.fromString(BluetoothPackets.SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY)
            service.addCharacteristic(toHost)
            service.addCharacteristic(toGuest)
            if (!opened.addService(service)) problem("the service was refused")
        }.onFailure { problem(it.message) }
        Unit
    }

    fun stop() {
        synchronized(lock) {
            if (stopped) return
            stopped = true
            announcing?.let { runCatching { manager?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) } }
            announcing = null
        }
        guests.values.toList().forEach { it.link.close() }
        runCatching { server?.close() }
        server = null
    }

    /** Some phones can't announce a long Bluetooth name. Then the table goes without one, so it is still found. */
    private fun announce(withName: Boolean = true): Unit = synchronized(lock) {
        if (stopped || announcing != null) return
        val advertiser = manager?.adapter?.bluetoothLeAdvertiser ?: return problem("can't announce")
        val result = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) {
                if (!withName || errorCode != ADVERTISE_FAILED_DATA_TOO_LARGE) return problem("announcement failed ($errorCode)")
                synchronized(lock) { if (announcing === this) announcing = null }
                announce(withName = false)
            }
        }
        announcing = result
        runCatching {
            advertiser.startAdvertising(
                AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                    .setConnectable(true)
                    .build(),
                AdvertiseData.Builder().addServiceUuid(ParcelUuid.fromString(BluetoothPackets.SERVICE)).build(),
                AdvertiseData.Builder().setIncludeDeviceName(withName).build(),
                result
            )
        }.onFailure { problem(it.message) }
        Unit
    }

    private fun problem(what: String?) {
        Log.w("BluetoothBrowserService", "Browsers can't join this Bluetooth table: $what")
    }

    private fun maxPacket(device: BluetoothDevice): Int =
        packetSizes[device.address] ?: BluetoothPackets.MIN_PACKET

    private fun notify(device: BluetoothDevice, packet: ByteArray): Boolean = runCatching {
        val open = server ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            open.notifyCharacteristicChanged(device, toGuest, false, packet) == BluetoothStatusCodes.SUCCESS
        } else {
            notifyBeforeAndroid13(open, device, packet)
        }
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun notifyBeforeAndroid13(open: BluetoothGattServer, device: BluetoothDevice, packet: ByteArray): Boolean =
        // The packet travels in the characteristic, which all guests share.
        synchronized(toGuest) {
            toGuest.value = packet
            open.notifyCharacteristicChanged(device, toGuest, false)
        }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (status == BluetoothGatt.GATT_SUCCESS) announce() else problem("the service failed ($status)")
        }

        // Also reports devices that have nothing to do with the table, such as a watch: only one that
        // turns notifications on becomes a guest.
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState != BluetoothProfile.STATE_DISCONNECTED) return
            packetSizes.remove(device.address)
            leave(device)
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            packetSizes[device.address] = (mtu - ATT_HEADER_BYTES).coerceIn(BluetoothPackets.MIN_PACKET, BluetoothPackets.MAX_PACKET)
        }

        override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic) {
            val size = maxPacket(device)
            val value = byteArrayOf((size shr 8).toByte(), size.toByte())
            answer(device, requestId, characteristic.uuid == toHost.uuid && offset in 0..value.size, offset, value.drop(offset.coerceIn(0, value.size)).toByteArray())
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?
        ) {
            val guest = guests[device.address]
            val fits = guest != null && characteristic.uuid == toHost.uuid && !preparedWrite && offset == 0 && value != null
            if (fits) guest!!.receive(value!!)
            if (responseNeeded) answer(device, requestId, fits)
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val on = guests.containsKey(device.address)
            answer(device, requestId, offset == 0, offset, if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?
        ) {
            val fits = descriptor.uuid == NOTIFY_SWITCH && !preparedWrite && offset == 0 && value != null
            if (fits) {
                leave(device)
                if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) guests[device.address] = Guest(device)
            }
            if (responseNeeded) answer(device, requestId, fits)
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            guests[device.address]?.let { if (status == BluetoothGatt.GATT_SUCCESS) it.sent.release() else it.link.close() }
        }
    }

    /** [device] stopped listening or disconnected, so there is no connection of its own left to end. */
    private fun leave(device: BluetoothDevice) {
        val guest = guests.remove(device.address) ?: return
        guest.gone = true
        guest.sent.release()
        guest.link.close()
    }

    private fun answer(device: BluetoothDevice, requestId: Int, ok: Boolean, offset: Int = 0, value: ByteArray? = null) {
        val status = if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
        runCatching { server?.sendResponse(device, requestId, status, offset, value) }
    }

    private companion object {
        /** The standard descriptor that a guest writes to turn notifications on. */
        val NOTIFY_SWITCH: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val ATT_HEADER_BYTES = 3
        const val SEND_TIMEOUT_S = 10L
        const val BUSY_RETRY_MS = 5L
    }
}
