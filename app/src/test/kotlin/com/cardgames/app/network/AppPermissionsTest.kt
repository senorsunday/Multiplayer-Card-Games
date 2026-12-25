package com.cardgames.app.network

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.BLUETOOTH_ADVERTISE
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.CAMERA
import android.Manifest.permission.NEARBY_WIFI_DEVICES
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import com.cardgames.core.model.JoinInviteCodec.JoinChannel
import com.cardgames.core.model.JoinInviteCodec.JoinInvite
import com.cardgames.core.model.PlayMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPermissionsTest {
    private val android11 = 30
    private val android12 = 31
    private val android13 = 33
    private val bluetooth = listOf(BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE, BLUETOOTH_CONNECT)

    @Test
    fun eachAndroidVersionIsAskedOnlyForWhatItKnows() {
        assertEquals(listOf(ACCESS_FINE_LOCATION), AppPermissions.lobbyScanPermissionsForSdk(android11))
        assertEquals((bluetooth + ACCESS_FINE_LOCATION + ACCESS_COARSE_LOCATION).toSet(), AppPermissions.lobbyScanPermissionsForSdk(android12).toSet())
        // From Android 13 finding nearby devices no longer needs the player's location.
        assertEquals((bluetooth + NEARBY_WIFI_DEVICES).toSet(), AppPermissions.lobbyScanPermissionsForSdk(android13).toSet())
        assertEquals(emptyList<String>(), AppPermissions.notificationPermissionsForSdk(android12))
        assertEquals(listOf(POST_NOTIFICATIONS), AppPermissions.notificationPermissionsForSdk(android13))
    }

    @Test
    fun onlyLocalRadioAndHostingModesNeedPermission() {
        val expected = mapOf(
            PlayMode.NEARBY_P2P to AppPermissions.nearbyPermissionsForSdk(android13),
            PlayMode.BLUETOOTH_P2P to bluetooth,
            PlayMode.LAN_TCP_P2P to listOf(NEARBY_WIFI_DEVICES),
            PlayMode.LOCAL_WEB_HOST to listOf(POST_NOTIFICATIONS)
        )
        for (mode in PlayMode.entries) {
            assertEquals(mode.name, expected[mode].orEmpty(), AppPermissions.requiredPermissionsForPlayMode(mode, android13))
        }
        val byChannel = mapOf(
            TransportChannelKind.OFFLINE_NEARBY to PlayMode.NEARBY_P2P,
            TransportChannelKind.BLUETOOTH to PlayMode.BLUETOOTH_P2P,
            TransportChannelKind.LOCAL_LAN to PlayMode.LAN_TCP_P2P,
            TransportChannelKind.LOCAL_WEB_HOST to PlayMode.LOCAL_WEB_HOST
        )
        for (channel in TransportChannelKind.entries) {
            assertEquals(channel.name, byChannel[channel]?.let(expected::getValue).orEmpty(), AppPermissions.requiredPermissionsForChannel(channel, android13))
        }
    }

    @Test
    fun anInviteAsksOnlyWhenJoiningMustSearchForTheHost() {
        fun needed(invite: JoinInvite) = AppPermissions.requiredPermissionsForJoinInvite(invite, android13)
        val lan = JoinInvite(channel = JoinChannel.LOCAL_LAN)
        assertEquals(listOf(NEARBY_WIFI_DEVICES), needed(lan))
        assertEquals("a known address connects directly", emptyList<String>(), needed(lan.copy(lanHost = "192.168.1.5", lanPort = 4000)))
        assertEquals("an address without a port must be found", listOf(NEARBY_WIFI_DEVICES), needed(lan.copy(lanHost = "192.168.1.5", lanPort = 0)))
        assertEquals("a turn code needs no radio", emptyList<String>(), needed(lan.copy(turnCode = "T1")))
        assertTrue(needed(JoinInvite(channel = JoinChannel.OFFLINE_NEARBY)).containsAll(bluetooth))
        assertEquals(bluetooth, needed(JoinInvite(channel = JoinChannel.BLUETOOTH)))
        assertEquals(emptyList<String>(), needed(JoinInvite(channel = JoinChannel.ULTRASONIC_AUDIO)))
    }

    @Test
    fun preciseLocationIsAlwaysRequestedTogetherWithApproximate() {
        fun request(vararg missing: String) = AppPermissions.runtimeRequestFor(missing.toList())
        assertArrayEquals(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), request(ACCESS_FINE_LOCATION))
        assertArrayEquals(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION), request(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
        assertArrayEquals(arrayOf(CAMERA), request(CAMERA))
    }

    @Test
    fun missingPermissionsAreNamedOnceEach() {
        assertEquals("Bluetooth / Nearby Devices", AppPermissions.describeMissingPermissions(bluetooth))
        assertEquals("Camera & Microphone", AppPermissions.describeMissingPermissions(listOf(CAMERA, RECORD_AUDIO)))
        assertEquals("Required permission", AppPermissions.describeMissingPermissions(listOf("com.example.OTHER")))
        val all = bluetooth + listOf(NEARBY_WIFI_DEVICES, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, POST_NOTIFICATIONS, CAMERA, RECORD_AUDIO)
        assertEquals(6, AppPermissions.describeMissingPermissions(all).split(" & ").filterNot { it.startsWith("Bluetooth discovery") }.size)
    }
}
