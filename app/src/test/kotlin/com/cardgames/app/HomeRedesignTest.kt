package com.cardgames.app

import androidx.compose.ui.unit.dp
import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.*
import com.cardgames.app.ui.AppStringsCatalog
import com.cardgames.app.ui.CatalogSorting
import com.cardgames.app.ui.DeckPreviewCache
import com.cardgames.app.ui.handFitScale
import com.cardgames.core.catalog.CatalogBrowser
import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.RegionalSuitSkin
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class HomeRedesignTest {

    @Test
    fun homeTabNavigationAndBrowseFiltersPersistAcrossNavigation() {
        val tmpDir = Files.createTempDirectory("mcg_home_tabs_test").toFile()
        try {
            val vm = AppViewModel(repository = LocalPersistenceRepository(tmpDir))
            assertEquals(AppScreen.Home, vm.uiState.value.screen)
            assertEquals(HomeTab.PLAY, vm.uiState.value.activeTab)

            // Tapping a family hub opens Browse pre-filtered to that family
            vm.openBrowseWithFamily("trick-taking")
            assertEquals(HomeTab.BROWSE, vm.uiState.value.activeTab)
            assertEquals("trick-taking", vm.uiState.value.browseFilter.selectedFamilyId)
            assertEquals(1, vm.uiState.value.browseFilter.facetFilterCount)

            // Updating sort and other filters persists when entering a Lobby and navigating back
            vm.updateBrowseFilter {
                it.copy(
                    sortOrder = CatalogSortOrder.SHORTEST,
                    selectedDifficulty = "Easy"
                )
            }
            assertEquals(2, vm.uiState.value.browseFilter.facetFilterCount)

            val hearts = vm.registry.getPreset("hearts")!!
            vm.openLobby(hearts, hearts.defaultRuleset)
            assertTrue(vm.uiState.value.screen is AppScreen.Lobby)

            vm.navigateHome()
            assertEquals(AppScreen.Home, vm.uiState.value.screen)
            assertEquals(HomeTab.BROWSE, vm.uiState.value.activeTab)
            assertEquals("trick-taking", vm.uiState.value.browseFilter.selectedFamilyId)
            assertEquals(CatalogSortOrder.SHORTEST, vm.uiState.value.browseFilter.sortOrder)

            // Clearing filters preserves the user's chosen sort order
            vm.clearBrowseFilters()
            assertFalse(vm.uiState.value.browseFilter.hasActiveFilters)
            assertEquals(CatalogSortOrder.SHORTEST, vm.uiState.value.browseFilter.sortOrder)

            // Lobby-fit jump activates fitLobbyOnly and switches to Browse
            vm.openBrowseForLobby()
            assertEquals(HomeTab.BROWSE, vm.uiState.value.activeTab)
            assertTrue(vm.uiState.value.browseFilter.fitLobbyOnly)

            // openProfileAndSettings routes to the Profile tab inside Home
            vm.openProfileAndSettings()
            assertEquals(AppScreen.Home, vm.uiState.value.screen)
            assertEquals(HomeTab.PROFILE, vm.uiState.value.activeTab)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun lobbiesTabDiscoversAndJoinsTablesAcrossLanNearbyAndInternet() {
        val tmpDir = Files.createTempDirectory("mcg_lobbies_test").toFile()
        try {
            var activeListener: LobbyDiscoveryListener? = null
            var stopped = false
            val fakeCoordinator = object : LobbyDiscoveryCoordinator {
                override fun startDiscovery(
                    profile: PlayerProfile,
                    settings: NetworkSettings,
                    listener: LobbyDiscoveryListener,
                    forceRefreshOnlineRooms: Boolean
                ) {
                    stopped = false
                    activeListener = listener
                    listener.onChannelStatus(TransportChannelKind.LOCAL_LAN, "Scanning Wi-Fi...")
                    listener.onChannelStatus(TransportChannelKind.OFFLINE_NEARBY, "Scanning Nearby...")
                    listener.onLobbyDiscovered(
                        DiscoveredLobby(
                            id = "lan:MCG|Alice|hearts|4",
                            channel = TransportChannelKind.LOCAL_LAN,
                            hostName = "Alice",
                            presetId = "hearts",
                            lanHost = "192.168.1.42",
                            lanPort = 41234,
                            maxPlayers = 4,
                            discoveredAtMs = 100L
                        )
                    )
                    listener.onLobbyDiscovered(
                        DiscoveredLobby(
                            id = "nearby:ep-7",
                            channel = TransportChannelKind.OFFLINE_NEARBY,
                            hostName = "Bob",
                            presetId = "scopa",
                            nearbyEndpointId = "ep-7",
                            maxPlayers = 2,
                            discoveredAtMs = 200L
                        )
                    )
                    listener.onInternetRoomsReplaced(
                        listOf(
                            DiscoveredLobby(
                                id = "internet:K9P4M2",
                                channel = TransportChannelKind.INTERNET_WEBRTC,
                                hostName = "Cara",
                                presetId = "spades",
                                roomCode = "K9P4M2",
                                currentPlayers = 2,
                                maxPlayers = 4,
                                discoveredAtMs = 300L
                            )
                        )
                    )
                }

                override fun refreshInternetRooms(settings: NetworkSettings, listener: LobbyDiscoveryListener) = Unit

                override fun stopDiscovery() {
                    stopped = true
                }
            }

            val vm = AppViewModel(
                repository = LocalPersistenceRepository(tmpDir),
                discoveryCoordinator = fakeCoordinator
            )

            // Default setting: Wi-Fi & Bluetooth auto-scan is OFF by default
            assertFalse(vm.uiState.value.networkSettings.autoScanWifiAndBluetooth)
            vm.selectTab(HomeTab.LOBBIES)
            assertFalse(vm.uiState.value.isScanningLobbies)
            assertTrue(vm.uiState.value.discoveredLobbies.isEmpty())

            // Manual Scan starts discovery across all 3 transports
            vm.refreshLobbyDiscovery()
            assertTrue(vm.uiState.value.isScanningLobbies)
            assertEquals(3, vm.uiState.value.discoveredLobbies.size)
            assertEquals(
                setOf(
                    TransportChannelKind.LOCAL_LAN,
                    TransportChannelKind.OFFLINE_NEARBY,
                    TransportChannelKind.INTERNET_WEBRTC
                ),
                vm.uiState.value.discoveredLobbies.map { it.channel }.toSet()
            )

            // Losing a LAN service removes only that entry
            activeListener!!.onLobbyLost("lan:MCG|Alice|hearts|4")
            assertEquals(2, vm.uiState.value.discoveredLobbies.size)

            // Filtering by Nearby works cleanly
            vm.setLobbyChannelFilter(TransportChannelKind.OFFLINE_NEARBY)
            assertEquals(TransportChannelKind.OFFLINE_NEARBY, vm.uiState.value.lobbyChannelFilter)

            // Joining a discovered Nearby lobby stops scanning and opens the target game's Lobby in NEARBY_P2P mode
            val bobLobby = vm.uiState.value.discoveredLobbies.first { it.hostName == "Bob" }
            vm.joinDiscoveredLobby(bobLobby)
            assertTrue(stopped)
            assertFalse(vm.uiState.value.isScanningLobbies)
            val lobbyScreen = vm.uiState.value.screen as? AppScreen.Lobby
            assertNotNull(lobbyScreen)
            assertEquals("scopa", lobbyScreen!!.preset.id)
            assertEquals(PlayMode.NEARBY_P2P, lobbyScreen.initialPlayMode)
            assertTrue(vm.uiState.value.roomState.isActive)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun beaconCodecAndPublicRoomsJsonParseCleanly() {
        val encoded = LobbyBeaconCodec.encode("Sam", "hanafuda-koi-koi", 2)
        assertTrue(encoded.length <= 60)
        val parsed = LobbyBeaconCodec.parse(encoded)!!
        assertEquals("Sam", parsed.hostName)
        assertEquals("hanafuda-koi-koi", parsed.presetId)
        assertEquals(2, parsed.maxPlayers)

        assertNull("Not a table of ours", LobbyBeaconCodec.parse("Jordan's printer"))
        val label = LobbyBeaconCodec.encode("Jordan with a name much longer than an announcement has room for", "hanafuda-koi-koi", 2, "ABC234")
        val renamed = LobbyBeaconCodec.parse("$label (2)".also { assertTrue(it.length <= 63) })!!
        assertEquals("Android renames a second announcement", "ABC234", renamed.roomCode)
        assertEquals(4, LobbyBeaconCodec.parse(LobbyBeaconCodec.encode("Jordan", "hearts", 4) + " (3)")!!.maxPlayers)

        assertEquals(
            "https://multiplayer-card-games-signaling.fly.dev/rooms",
            NetworkSettings().publicRoomsEndpointUrl()
        )

        val json = """
            {"rooms":[{"room":"A7K9P2","presetId":"hearts","hostName":"Maya","players":2,"maxPeers":4,"topology":"mesh"}]}
        """.trimIndent()
        val rooms = RemoteRelayTransport.parsePublicRoomsJson(json)
        assertEquals(1, rooms.size)
        assertEquals("A7K9P2", rooms.single().roomCode)
        assertEquals("hearts", rooms.single().presetId)
        assertEquals("Maya", rooms.single().hostName)
        assertEquals(2, rooms.single().currentPlayers)
        assertEquals(4, rooms.single().maxPlayers)
    }

    @Test
    fun catalogSortingHandlesPopularAToZShortestAndEasiest() {
        val registry = DefaultFamilyRegistry.create()
        val browser = CatalogBrowser(registry)
        val cards = browser.browse(
            filter = CatalogFilter(),
            favoritePresetIds = setOf("scopa")
        )
        assertTrue(cards.size >= 100)

        val popular = CatalogSorting.sort(cards, CatalogSortOrder.POPULAR, recentPresetIds = listOf("spades"))
        assertEquals("scopa", popular.first().preset.id) // favorites first
        assertEquals("spades", popular[1].preset.id) // recents next

        val az = CatalogSorting.sort(cards, CatalogSortOrder.A_TO_Z)
        val azTitles = az.map { it.preset.displayName.lowercase() }
        assertEquals(azTitles.sorted(), azTitles)

        val shortest = CatalogSorting.sort(cards, CatalogSortOrder.SHORTEST)
        val maxMins = shortest.map { it.preset.estimatedDuration.maxMinutes }
        assertEquals(maxMins.sorted(), maxMins)

        val easiest = CatalogSorting.sort(cards, CatalogSortOrder.EASIEST)
        val diffOrdinals = easiest.map { it.preset.difficultyLevel.ordinal }
        assertEquals(diffOrdinals.sorted(), diffOrdinals)
    }

    @Test
    fun deckPreviewCacheResolvesValidVisualsForAllPresets() {
        val registry = DefaultFamilyRegistry.create()
        val uniqueDecks = registry.allPresets().map { it.defaultRuleset.deckSystemId }.distinct()
        assertTrue(uniqueDecks.size >= 10)
        for (deckId in uniqueDecks) {
            val system = DeckSystems.get(deckId)
            val (first, second) = DeckPreviewCache.visualPair(deckId, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT)
            assertTrue("Missing cornerRank for $deckId", first.cornerRank.isNotBlank())
            assertTrue("Missing suitGlyph for $deckId", first.suitGlyph.isNotBlank())
            assertTrue("Missing cornerRank for secondary card of $deckId", second.cornerRank.isNotBlank())
            assertNotNull(system)
        }
    }

    @Test
    fun allFourteenLocalesProvideNonBlankHomeAndLobbiesStrings() {
        val locales = CatalogLocalizationRegistry.supportedLocales
        assertEquals(14, locales.size)
        for (locale in locales) {
            val s = AppStringsCatalog.forLocale(locale.code)
            assertTrue("${locale.code} navPlay", s.navPlay.isNotBlank())
            assertTrue("${locale.code} navBrowse", s.navBrowse.isNotBlank())
            assertTrue("${locale.code} navLobbies", s.navLobbies.isNotBlank())
            assertTrue("${locale.code} navProfile", s.navProfile.isNotBlank())
            assertTrue("${locale.code} sameWifi", s.sameWifi.isNotBlank())
            assertTrue("${locale.code} nearbyOffline", s.nearbyOffline.isNotBlank())
            assertTrue("${locale.code} internetRooms", s.internetRooms.isNotBlank())
            assertTrue("${locale.code} openTables", s.openTables.isNotBlank())
            assertTrue("${locale.code} hostedByFormat", s.hostedByFormat.contains("%s"))
            assertTrue("${locale.code} listPublicly", s.listPublicly.isNotBlank())
            assertTrue("${locale.code} seeAllFormat", s.seeAllFormat.contains("%d"))
            assertTrue("${locale.code} welcomeBackFormat", s.welcomeBackFormat.contains("%s"))
        }
    }

    @Test
    fun theGameSomeoneSearchesForComesBeforeMorePopularOnes() {
        val found = CatalogBrowser(DefaultFamilyRegistry.create()).browse(CatalogFilter(query = "Speed"))
        assertEquals("Speed / Spit", CatalogSorting.sort(found, CatalogSortOrder.POPULAR).first().preset.displayName)
        // A chosen order isn't second-guessed.
        val byName = CatalogSorting.sort(found, CatalogSortOrder.A_TO_Z).map { it.preset.displayName.lowercase() }
        assertEquals(byName.sorted(), byName)
    }

    @Test
    fun aHandShrinksOnlyWhenThatShowsAllOfIt() {
        assertEquals("it fits already", 1f, handFitScale(1256.dp, 90.dp, 5), 0f)
        val laptop = handFitScale(1256.dp, 91.dp, 13)
        assertTrue("$laptop", laptop < 1f && (91.dp * laptop) * 13 + 8.dp * 12 <= 1256.5.dp)
        assertEquals("a phone scrolls either way", 1f, handFitScale(366.dp, 72.dp, 13), 0f)
        assertEquals(1f, handFitScale(366.dp, 72.dp, 0), 0f)
    }
}
