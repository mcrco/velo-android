package io.github.yhzion.velo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneLayoutTest {
    @Test fun onlyANarrowWindowHasTheBar() {
        assertEquals(true, hasPhoneBar(offered = true, widthDp = 411, tabletop = false))
        assertEquals(false, hasPhoneBar(offered = true, widthDp = 915, tabletop = false))
        assertEquals(false, hasPhoneBar(offered = true, widthDp = 411, tabletop = true))
        assertEquals(false, hasPhoneBar(offered = false, widthDp = 411, tabletop = false))
    }

    @Test fun aTableFitsWhereItsColumnsCanGiveWay() {
        assertEquals(listOf(100, 200), fittedColumns(listOf(100, 200), 300, 88))
        // Only the wide one gives way.
        assertEquals(listOf(100, 200), fittedColumns(listOf(100, 900), 300, 88))
        assertEquals(listOf(150, 150), fittedColumns(listOf(400, 900), 300, 88))
        assertEquals(listOf(50, 125, 125), fittedColumns(listOf(50, 400, 130), 300, 88))
        // Too many to read side by side: the table scrolls.
        assertNull(fittedColumns(listOf(200, 200, 200, 200), 300, 88))
    }

    @Test fun theBarSaysWhatTheAgentDoes() {
        assertEquals("Not connected", chatStateWord(connected = false, waiting = true, working = true, activity = ""))
        assertEquals("Waiting for you", chatStateWord(connected = true, waiting = true, working = false, activity = "working"))
        assertEquals("Working", chatStateWord(connected = true, waiting = false, working = true, activity = ""))
        assertNull(chatStateWord(connected = true, waiting = false, working = false, activity = "idle"))
    }
}
