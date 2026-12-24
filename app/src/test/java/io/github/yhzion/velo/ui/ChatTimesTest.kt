package io.github.yhzion.velo.ui

import io.github.yhzion.velo.chat.AgentReply
import io.github.yhzion.velo.chat.ChatNote
import io.github.yhzion.velo.chat.UserMessage
import io.github.yhzion.velo.chat.chatTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatTimesTest {
    private val zone = ZoneId.of("America/Toronto")
    private fun t(iso: String) = chatTime(iso)!!

    @Test fun aTimeLineGoesOverTheFirstAndAfterAPauseOrANewDay() {
        val items = listOf(
            UserMessage("a", "hi", 0, t("2026-12-22T14:00:00-05:00")),
            AgentReply("b", "hello", emptyList(), t("2026-12-22T14:01:00-05:00")),
            ChatNote("c", "no date"),
            UserMessage("d", "back", 0, t("2026-12-22T14:31:00-05:00")),
            AgentReply("e", "ok", emptyList(), t("2026-12-22T23:50:00-05:00")),
            UserMessage("f", "late", 0, t("2026-12-23T00:05:00-05:00")),
        )
        assertEquals(setOf("a", "d", "e", "f"), chatTimeHeads(items, zone))
    }

    @Test fun nothingDatedHasNoTimeLine() =
        assertEquals(emptySet<String>(), chatTimeHeads(listOf(UserMessage("a", "hi", 0), ChatNote("b", "x")), zone))

    @Test fun theLineSaysTheHourTodayAndTheDayBeforeIt() {
        val now = t("2026-12-23T16:00:00-05:00")
        val en = Locale.US
        assertEquals("2:05 PM", chatTimeHead(t("2026-12-23T14:05:00-05:00"), now, zone, en, h24 = false))
        assertEquals("14:05", chatTimeHead(t("2026-12-23T14:05:00-05:00"), now, zone, en, h24 = true))
        assertEquals("Yesterday 9:30 AM", chatTimeHead(t("2026-12-22T09:30:00-05:00"), now, zone, en, h24 = false))
        assertEquals("Saturday 9:30 AM", chatTimeHead(t("2026-12-19T09:30:00-05:00"), now, zone, en, h24 = false))
        assertEquals("Thu, Dec 3 9:30 AM", chatTimeHead(t("2026-12-03T09:30:00-05:00"), now, zone, en, h24 = false))
        assertEquals("Nov 30, 2025 9:30 AM", chatTimeHead(t("2025-11-30T09:30:00-05:00"), now, zone, en, h24 = false))
    }

    @Test fun datesAreReadWithTheirOffset() {
        assertEquals(t("2026-12-23T19:00:00Z"), t("2026-12-23T14:00:00-05:00"))
        assertEquals(1_766_516_400_123L, chatTime("2025-12-23T19:00:00.123Z"))
        assertNull(chatTime(""))
        assertNull(chatTime("yesterday"))
    }
}
