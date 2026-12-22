package io.legado.app.ui.about

import io.legado.app.data.entities.ReadRecordDaily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReadReportCalculatorTest {

    @Test
    fun `period date ranges match monday-to-today, month, and year`() {
        val tuesday = LocalDate.of(2026, 12, 22)
        assertEquals(
            ReadReportDateRange(LocalDate.of(2026, 12, 21), tuesday),
            ReadReportCalculator.periodDateRange(ReadReportPeriod.WEEK, tuesday),
        )
        assertEquals(
            ReadReportDateRange(LocalDate.of(2026, 12, 1), tuesday),
            ReadReportCalculator.periodDateRange(ReadReportPeriod.MONTH, tuesday),
        )
        assertEquals(
            ReadReportDateRange(LocalDate.of(2026, 1, 1), tuesday),
            ReadReportCalculator.periodDateRange(ReadReportPeriod.YEAR, tuesday),
        )

        val monday = LocalDate.of(2026, 12, 21)
        assertEquals(
            ReadReportDateRange(monday, monday),
            ReadReportCalculator.periodDateRange(ReadReportPeriod.WEEK, monday),
        )
    }

    @Test
    fun `weekly report aggregates books, reading days, and daily average`() {
        val today = LocalDate.of(2026, 12, 22) // Tuesday
        val records = listOf(
            // Outside week (Sunday) - excluded
            ReadRecordDaily("d1", "OldBook", "A", "2026-12-20", 3_600_000L, "OldBook", "A"),
            // Monday - two books across two devices
            ReadRecordDaily("d1", "BookA", "Auth1", "2026-12-21", 1_800_000L, "BookA", "Auth1"),
            ReadRecordDaily("d2", "BookA", "Auth1", "2026-12-21", 600_000L, "BookA", "Auth1"),
            ReadRecordDaily("d1", "BookB", "Auth2", "2026-12-21", 1_200_000L, "BookB", "Auth2"),
            // Tuesday
            ReadRecordDaily("d1", "BookB", "Auth2", "2026-12-22", 2_400_000L, "BookB", "Auth2"),
        )

        val report = ReadReportCalculator.buildReport(ReadReportPeriod.WEEK, records, today)
        assertEquals(6_000_000L, report.totalTime)
        assertEquals(2, report.readingDays)
        assertEquals(2, report.elapsedDays)
        assertEquals(3_000_000L, report.dailyAverageTime)
        assertEquals(2, report.books.size)
        assertEquals("BookB", report.books[0].bookName)
        assertEquals(3_600_000L, report.books[0].readTime)
        assertEquals("BookA", report.books[1].bookName)
        assertEquals(2_400_000L, report.books[1].readTime)
        assertTrue(report.topTenBooks.isEmpty())
        assertEquals(0, report.maxStreakDays)
    }

    @Test
    fun `yearly report computes top 10 and streak days`() {
        val today = LocalDate.of(2026, 12, 22)
        val records = mutableListOf<ReadRecordDaily>()
        // 12 books in 2026
        for (i in 1..12) {
            records.add(
                ReadRecordDaily(
                    deviceId = "d1",
                    bookName = "Book $i",
                    author = "Author $i",
                    date = "2026-06-%02d".format(i),
                    readTime = i * 600_000L,
                    displayBookName = "Book $i",
                    displayAuthor = "Author $i",
                )
            )
        }
        // 5-day streak earlier in June (June 1..5 is already part of 1..12; let's check current streak Dec 19..21, today Dec 22 unread)
        records.add(ReadRecordDaily("d1", "Book 12", "Author 12", "2026-12-19", 60_000L, "Book 12", "Author 12"))
        records.add(ReadRecordDaily("d1", "Book 12", "Author 12", "2026-12-20", 60_000L, "Book 12", "Author 12"))
        records.add(ReadRecordDaily("d1", "Book 12", "Author 12", "2026-12-21", 60_000L, "Book 12", "Author 12"))

        val report = ReadReportCalculator.buildReport(ReadReportPeriod.YEAR, records, today)
        assertEquals(12, report.books.size)
        assertEquals(10, report.topTenBooks.size)
        assertEquals("Book 12", report.topTenBooks.first().bookName)
        assertEquals("Book 3", report.topTenBooks.last().bookName)
        assertEquals(12, report.maxStreakDays)
        assertEquals(3, report.currentStreakDays)
    }

    @Test
    fun `streak ignores gaps older than yesterday`() {
        val start = LocalDate.of(2026, 1, 1)
        val today = LocalDate.of(2026, 12, 22)
        val active = setOf(
            LocalDate.of(2026, 12, 18),
            LocalDate.of(2026, 12, 19),
            LocalDate.of(2026, 12, 20),
        )
        assertEquals(3, ReadReportCalculator.calculateMaxStreak(active, start, today))
        assertEquals(0, ReadReportCalculator.calculateCurrentStreak(active, start, today))
    }
}
