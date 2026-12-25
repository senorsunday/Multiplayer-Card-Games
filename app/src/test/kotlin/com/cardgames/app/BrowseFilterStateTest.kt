package com.cardgames.app

import com.cardgames.core.catalog.BalanceAxis
import com.cardgames.core.catalog.CatalogBrowser
import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.families.DefaultFamilyRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseFilterStateTest {
    @Test
    fun aBalanceRangeCountsOnlyWhileItNarrowsTheList() {
        val narrowed = BrowseFilterState().withBalanceRange("luck", 0..3)
        assertEquals(1, narrowed.facetFilterCount)
        assertEquals(2, narrowed.withBalanceRange("speed", 5..10).facetFilterCount)
        assertEquals("changing a range replaces it", mapOf("luck" to 2..4), narrowed.withBalanceRange("luck", 2..4).balanceRanges)
        assertEquals("the full scale is no filter", BrowseFilterState(), narrowed.withBalanceRange("luck", 0..10))
    }

    @Test
    fun everyKindOfFilterIsCountedAndClearedButTheSortOrderStays() {
        val all = BrowseFilterState(
            searchQuery = "rummy", selectedFamilyId = "rummy-melding", selectedPlayerCount = "2", selectedDuration = "Short",
            selectedDifficulty = "Easy", selectedRegion = "Europe", selectedMinAge = "8+", balanceRanges = mapOf("luck" to 0..3),
            fitLobbyOnly = true, favoritesOnly = true, sortOrder = CatalogSortOrder.A_TO_Z
        )
        assertEquals(9, all.facetFilterCount)
        assertEquals(BrowseFilterState(sortOrder = CatalogSortOrder.A_TO_Z), all.cleared())
        assertFalse(all.cleared().hasActiveFilters)
        assertTrue("a search alone is a filter", BrowseFilterState(searchQuery = "x").hasActiveFilters)
        assertFalse(BrowseFilterState(searchQuery = "  ").hasActiveFilters)
    }

    @Test
    fun chosenFacetsReachTheCatalogAndNarrowIt() {
        assertTrue(BrowseFilterState().toRequiredFacets().isEmpty())
        val filter = BrowseFilterState(selectedDifficulty = "Easy", balanceRanges = mapOf("luck" to 0..5, "not-an-axis" to 1..2))
        val facets = filter.toRequiredFacets()
        assertEquals(setOf(CatalogFacets.DIFFICULTY, BalanceAxis.LUCK.facet), facets.keys)
        assertEquals((0..5).map { "$it" }.toSet(), facets[BalanceAxis.LUCK.facet])

        val browser = CatalogBrowser(DefaultFamilyRegistry.create())
        val easy = browser.browse(CatalogFilter(requiredFacets = BrowseFilterState(selectedDifficulty = "Easy").toRequiredFacets())).map { it.preset }
        val easyLowLuck = browser.browse(CatalogFilter(requiredFacets = facets)).map { it.preset }
        assertTrue(easy.isNotEmpty() && easy.all { it.difficultyLabel == "Easy" })
        assertTrue(easyLowLuck.size < easy.size && easy.containsAll(easyLowLuck))
    }
}
