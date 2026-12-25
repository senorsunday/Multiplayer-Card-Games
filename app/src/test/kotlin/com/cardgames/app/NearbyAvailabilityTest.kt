package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.GooglePlayServices
import com.cardgames.app.network.LocalDiscoveryPermissionChecker
import com.cardgames.app.network.LocalRadios
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.ui.discoveryChannels
import com.cardgames.app.ui.joinableChannels
import com.cardgames.app.ui.offeredOnThisDevice
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.model.JoinInviteCodec.JoinChannel
import com.cardgames.core.model.JoinInviteCodec.JoinInvite
import com.cardgames.core.model.PlayMode
import com.cardgames.core.multiplayer.ConnectionKind
import com.google.android.gms.common.ConnectionResult
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Nearby runs on Google Play services, so a device without it must not be offered Nearby anywhere. */
class NearbyAvailabilityTest {
    private val dir: File = Files.createTempDirectory("nearby-availability").toFile()

    private class FakeChecker(var nearby: Boolean, var wifi: Boolean = true, var bluetooth: Boolean = false) : LocalDiscoveryPermissionChecker {
        override fun hasWifiDiscoveryPermission() = wifi
        override fun hasNearbyPermission() = true
        override fun availableRadios() = LocalRadios(nearby = nearby, bluetooth = bluetooth)
    }

    private fun viewModel(checker: LocalDiscoveryPermissionChecker) =
        AppViewModel(repository = LocalPersistenceRepository(dir), permissionChecker = checker)

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun onlyMissingDisabledOrInvalidPlayServicesCountAsAbsent() {
        for (absent in listOf(ConnectionResult.SERVICE_MISSING, ConnectionResult.SERVICE_DISABLED, ConnectionResult.SERVICE_INVALID)) {
            assertFalse(GooglePlayServices.isPresent(absent))
        }
        for (present in listOf(ConnectionResult.SUCCESS, ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED, ConnectionResult.SERVICE_UPDATING)) {
            assertTrue(GooglePlayServices.isPresent(present))
        }
    }

    @Test
    fun nearbyIsLeftOutOfEveryListOfChoices() {
        val all = LocalRadios()
        val noNearby = LocalRadios(nearby = false)
        val nearby = TransportChannelKind.OFFLINE_NEARBY
        assertEquals(joinableChannels(all) - nearby, joinableChannels(noNearby))
        assertEquals(discoveryChannels(all) - nearby, discoveryChannels(noNearby))
        assertTrue(nearby in joinableChannels(all) && nearby in discoveryChannels(all))

        val modes = listOf(PlayMode.SOLO_AI, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P)
        assertEquals(modes, modes.offeredOnThisDevice(all))
        assertEquals(listOf(PlayMode.SOLO_AI, PlayMode.LAN_TCP_P2P), modes.offeredOnThisDevice(noNearby))

        val checker = FakeChecker(nearby = true)
        val vm = viewModel(checker)
        val preset = vm.registry.getPreset("spades")!!
        val withNearby = vm.seatConnectionChoices(preset)
        assertTrue(ConnectionKind.NEARBY in withNearby)
        checker.nearby = false
        vm.refreshAvailableRadios()
        assertEquals(withNearby - ConnectionKind.NEARBY, vm.seatConnectionChoices(preset))
    }

    @Test
    fun scanningAsksOnlyForWifiPermissionsWithoutNearbyOrBluetooth() {
        for (sdk in listOf(29, 31, 33)) {
            assertEquals(
                AppPermissions.wifiDiscoveryPermissionsForSdk(sdk),
                AppPermissions.lobbyScanPermissionsForSdk(sdk, LocalRadios(nearby = false, bluetooth = false))
            )
        }
        assertTrue(android.Manifest.permission.BLUETOOTH_SCAN in AppPermissions.lobbyScanPermissionsForSdk(33))
    }

    @Test
    fun aGrantedBluetoothPermissionAloneDoesNotStartAScanWithoutNearbyOrBluetooth() {
        val vm = viewModel(FakeChecker(nearby = false, wifi = false))
        vm.refreshLobbyDiscovery()
        assertFalse(vm.uiState.value.isScanningLobbies)
    }

    @Test
    fun aNearbyInviteIsRefusedWithAReasonAndAsksForNoPermission() {
        val invite = JoinInvite(channel = JoinChannel.OFFLINE_NEARBY, hostName = "Sam", roomCode = "ABC234")
        assertTrue(AppPermissions.requiredPermissionsForJoinInvite(invite, 33, LocalRadios(nearby = false)).isEmpty())
        assertFalse(AppPermissions.requiredPermissionsForJoinInvite(invite, 33).isEmpty())

        val vm = viewModel(FakeChecker(nearby = false))
        assertNull(vm.applyJoinInvite(invite))
        assertEquals(NEARBY_UNAVAILABLE_NOTICE, vm.uiState.value.pendingInviteNotice)
    }

    @Test
    fun bluetoothStandsInForNearbyWithoutPlayServicesAndIsHiddenWhereUnsupported() {
        val deGoogled = LocalRadios(nearby = false, bluetooth = true)
        val bluetooth = TransportChannelKind.BLUETOOTH
        assertTrue(bluetooth in joinableChannels(deGoogled) && bluetooth in discoveryChannels(deGoogled))
        assertFalse(bluetooth in joinableChannels(LocalRadios(bluetooth = false)))
        assertEquals(emptyList<PlayMode>(), listOf(PlayMode.BLUETOOTH_P2P).offeredOnThisDevice(LocalRadios(bluetooth = false)))

        val checker = FakeChecker(nearby = false, wifi = false, bluetooth = true)
        val vm = viewModel(checker)
        assertTrue(ConnectionKind.BLUETOOTH in vm.seatConnectionChoices(vm.registry.getPreset("spades")!!))
        assertTrue(checker.canScanOver(bluetooth))
        checker.bluetooth = false
        vm.refreshAvailableRadios()
        assertFalse(ConnectionKind.BLUETOOTH in vm.seatConnectionChoices(vm.registry.getPreset("spades")!!))
        assertFalse(checker.canScanOver(bluetooth))
    }

    @Test
    fun aBluetoothInviteSurvivesTheCodeAndIsRefusedWhereUnsupported() {
        val sent = JoinInvite(channel = JoinChannel.BLUETOOTH, hostName = "Sam", roomCode = "ABC234")
        val invite = JoinInviteCodec.decode(JoinInviteCodec.encode(sent))
        assertEquals(JoinChannel.BLUETOOTH, invite.channel)
        assertEquals("ABC234", invite.roomCode)
        assertTrue(android.Manifest.permission.BLUETOOTH_CONNECT in AppPermissions.requiredPermissionsForJoinInvite(invite, 33))
        assertTrue(AppPermissions.requiredPermissionsForJoinInvite(invite, 33, LocalRadios(bluetooth = false)).isEmpty())

        val vm = viewModel(FakeChecker(nearby = true, bluetooth = false))
        assertNull(vm.applyJoinInvite(invite))
        assertEquals(BLUETOOTH_UNAVAILABLE_NOTICE, vm.uiState.value.pendingInviteNotice)
    }

    @Test
    fun losingPlayServicesClearsANearbyChoiceAndGettingItBackOffersNearbyAgain() {
        val checker = FakeChecker(nearby = true)
        val vm = viewModel(checker)
        vm.setLobbyChannelFilter(TransportChannelKind.OFFLINE_NEARBY)
        vm.selectJoinTransport(TransportChannelKind.OFFLINE_NEARBY)

        checker.nearby = false
        vm.refreshAvailableRadios()
        assertFalse(vm.uiState.value.radios.nearby)
        assertNull(vm.uiState.value.lobbyChannelFilter)
        assertEquals(TransportChannelKind.INTERNET_WEBRTC, vm.uiState.value.joinTransportKind)

        checker.nearby = true
        vm.refreshAvailableRadios()
        assertTrue(vm.uiState.value.radios.nearby)
    }
}
