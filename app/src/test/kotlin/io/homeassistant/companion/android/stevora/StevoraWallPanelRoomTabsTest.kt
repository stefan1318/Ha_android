package io.homeassistant.companion.android.stevora

import org.junit.Assert.assertEquals
import org.junit.Test

class StevoraWallPanelRoomTabsTest {
    @Test fun centralPanelShowsOnlyTheExplicitlyApprovedRoomsAndAllTab() {
        val allowed = listOf("living", "kitchen", "bedroom")
        assertEquals(listOf("all", "living", "kitchen", "bedroom"), wallPanelRoomTabs(allowed, true))
        assertEquals("all", wallPanelSelectedRoom("all", allowed, true))
        assertEquals("kitchen", wallPanelSelectedRoom("kitchen", allowed, true))
        assertEquals("all", wallPanelSelectedRoom("unapproved-room", allowed, true))
    }

    @Test fun singleRoomWallPanelDoesNotShowRedundantAllTab() {
        assertEquals(listOf("living"), wallPanelRoomTabs(listOf("living"), true))
        assertEquals("living", wallPanelSelectedRoom("all", listOf("living"), true))
    }

    @Test fun normalMobileDashboardKeepsAllRoomsTab() {
        assertEquals(listOf("all", "living"), wallPanelRoomTabs(listOf("living"), false))
        assertEquals("all", wallPanelSelectedRoom("all", listOf("living"), false))
    }
}
