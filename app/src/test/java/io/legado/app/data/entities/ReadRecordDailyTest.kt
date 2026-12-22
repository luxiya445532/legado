package io.legado.app.data.entities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReadRecordDailyTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `same day interval attributes all duration to single date`() {
        val end = LocalDateTime.of(2026, 12, 22, 21, 30, 0).atZone(zone).toInstant().toEpochMilli()
        val result = splitDurationByDay(end, 15 * 60_000L, zone)
        assertEquals(listOf("2026-12-22" to 15 * 60_000L), result)
    }

    @Test
    fun `midnight crossing interval splits accurately across dates`() {
        val end = LocalDateTime.of(2026, 12, 22, 0, 15, 0).atZone(zone).toInstant().toEpochMilli()
        val result = splitDurationByDay(end, 40 * 60_000L, zone)
        assertEquals(
            listOf(
                "2026-12-21" to 25 * 60_000L,
                "2026-12-22" to 15 * 60_000L,
            ),
            result,
        )
    }

    @Test
    fun `interval ending at exact midnight belongs to previous day`() {
        val end = LocalDateTime.of(2026, 12, 22, 0, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val result = splitDurationByDay(end, 10 * 60_000L, zone)
        assertEquals(listOf("2026-12-21" to 10 * 60_000L), result)
    }

    @Test
    fun `non positive elapsed returns empty list`() {
        val now = LocalDateTime.of(2026, 12, 22, 12, 0, 0).atZone(zone).toInstant().toEpochMilli()
        assertTrue(splitDurationByDay(now, 0L, zone).isEmpty())
        assertTrue(splitDurationByDay(now, -500L, zone).isEmpty())
    }
}
