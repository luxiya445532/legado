package io.legado.app.ui.about

import io.legado.app.data.entities.ReadRecordDaily
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class ReadReportPeriod {
    WEEK,
    MONTH,
    YEAR,
}

data class ReadReportDateRange(
    val startDate: LocalDate,
    val endDate: LocalDate,
)

data class ReadReportBookItem(
    val bookName: String,
    val author: String,
    val readTime: Long,
    val coverUrl: String? = null,
)

data class ReadReportSummary(
    val period: ReadReportPeriod,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val totalTime: Long,
    val readingDays: Int,
    val elapsedDays: Int,
    val dailyAverageTime: Long,
    val books: List<ReadReportBookItem>,
    val topTenBooks: List<ReadReportBookItem>,
    val maxStreakDays: Int,
    val currentStreakDays: Int,
)

object ReadReportCalculator {

    const val EFFECTIVE_READ_DAY_MIN_MS = 1_000L

    fun periodDateRange(
        period: ReadReportPeriod,
        today: LocalDate = LocalDate.now(),
    ): ReadReportDateRange {
        val start = when (period) {
            ReadReportPeriod.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            ReadReportPeriod.MONTH -> today.withDayOfMonth(1)
            ReadReportPeriod.YEAR -> today.withDayOfYear(1)
        }
        return ReadReportDateRange(start, today)
    }

    fun buildReport(
        period: ReadReportPeriod,
        records: List<ReadRecordDaily>,
        today: LocalDate = LocalDate.now(),
        minDayReadMs: Long = EFFECTIVE_READ_DAY_MIN_MS,
    ): ReadReportSummary {
        val range = periodDateRange(period, today)
        val inRange = records.mapNotNull { record ->
            if (record.readTime <= 0L) return@mapNotNull null
            val date = runCatching { LocalDate.parse(record.date) }.getOrNull() ?: return@mapNotNull null
            if (date.isBefore(range.startDate) || date.isAfter(range.endDate)) return@mapNotNull null
            date to record
        }

        val dailyTotals = linkedMapOf<LocalDate, Long>()
        val bookTotals = linkedMapOf<Pair<String, String>, Long>()
        var totalTime = 0L

        inRange.forEach { (date, record) ->
            totalTime += record.readTime
            dailyTotals[date] = (dailyTotals[date] ?: 0L) + record.readTime
            val bookKey = record.displayBookName.ifBlank { record.bookName } to record.displayAuthor
            bookTotals[bookKey] = (bookTotals[bookKey] ?: 0L) + record.readTime
        }

        val activeDates = dailyTotals.filterValues { it >= minDayReadMs }.keys
        val elapsedDays = (ChronoUnit.DAYS.between(range.startDate, range.endDate).toInt() + 1).coerceAtLeast(1)
        val books = bookTotals.entries
            .filter { it.value > 0L }
            .sortedWith(
                compareByDescending<Map.Entry<Pair<String, String>, Long>> { it.value }
                    .thenBy { it.key.first }
                    .thenBy { it.key.second }
            )
            .map { (identity, time) ->
                ReadReportBookItem(
                    bookName = identity.first,
                    author = identity.second,
                    readTime = time,
                )
            }

        val topTen = if (period == ReadReportPeriod.YEAR) books.take(10) else emptyList()
        val maxStreak = if (period == ReadReportPeriod.YEAR) {
            calculateMaxStreak(activeDates, range.startDate, range.endDate)
        } else {
            0
        }
        val currentStreak = if (period == ReadReportPeriod.YEAR) {
            calculateCurrentStreak(activeDates, range.startDate, range.endDate)
        } else {
            0
        }

        return ReadReportSummary(
            period = period,
            startDate = range.startDate,
            endDate = range.endDate,
            totalTime = totalTime,
            readingDays = activeDates.size,
            elapsedDays = elapsedDays,
            dailyAverageTime = totalTime / elapsedDays,
            books = books,
            topTenBooks = topTen,
            maxStreakDays = maxStreak,
            currentStreakDays = currentStreak,
        )
    }

    fun calculateMaxStreak(
        activeDates: Set<LocalDate>,
        startDate: LocalDate,
        endDate: LocalDate,
    ): Int {
        val sorted = activeDates
            .filter { !it.isBefore(startDate) && !it.isAfter(endDate) }
            .sorted()
        var best = 0
        var current = 0
        var previous: LocalDate? = null
        sorted.forEach { date ->
            current = if (previous != null && previous!!.plusDays(1) == date) current + 1 else 1
            if (current > best) best = current
            previous = date
        }
        return best
    }

    fun calculateCurrentStreak(
        activeDates: Set<LocalDate>,
        startDate: LocalDate,
        endDate: LocalDate,
    ): Int {
        var cursor = when {
            endDate in activeDates -> endDate
            !endDate.minusDays(1).isBefore(startDate) && endDate.minusDays(1) in activeDates -> endDate.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (!cursor.isBefore(startDate) && cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }
}
