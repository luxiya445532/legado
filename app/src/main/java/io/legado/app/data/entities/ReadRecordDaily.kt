package io.legado.app.data.entities

import androidx.room.Entity
import androidx.room.Index
import java.time.Instant
import java.time.ZoneId

@Entity(
    tableName = "readRecordDaily",
    primaryKeys = ["deviceId", "bookName", "author", "date"],
    indices = [
        Index(value = ["date"]),
        Index(value = ["displayBookName", "displayAuthor"]),
    ],
)
data class ReadRecordDaily(
    var deviceId: String = "",
    var bookName: String = "",
    var author: String = "",
    /** Local calendar date in ISO yyyy-MM-dd format. */
    var date: String = "",
    var readTime: Long = 0L,
    var displayBookName: String = bookName,
    var displayAuthor: String = author,
)

/**
 * Splits a reading interval ending at [endTimeMillis] with length [elapsedMillis]
 * across local calendar days so midnight-crossing sessions attribute time accurately.
 */
fun splitDurationByDay(
    endTimeMillis: Long,
    elapsedMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<Pair<String, Long>> {
    if (elapsedMillis <= 0L) return emptyList()
    val byDay = linkedMapOf<String, Long>()
    var cursorEnd = endTimeMillis
    var remaining = elapsedMillis
    while (remaining > 0L) {
        val localDate = Instant.ofEpochMilli(cursorEnd).atZone(zoneId).toLocalDate()
        val startOfDayMillis = localDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val (targetDate, availableSpan) = if (cursorEnd <= startOfDayMillis) {
            val prevDate = localDate.minusDays(1)
            val prevStart = prevDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
            prevDate to (cursorEnd - prevStart).coerceAtLeast(1L)
        } else {
            localDate to (cursorEnd - startOfDayMillis).coerceAtLeast(1L)
        }
        val chunk = minOf(remaining, availableSpan)
        val key = targetDate.toString()
        byDay[key] = (byDay[key] ?: 0L) + chunk
        remaining -= chunk
        cursorEnd -= chunk
    }
    return byDay.entries.map { it.key to it.value }.reversed()
}
