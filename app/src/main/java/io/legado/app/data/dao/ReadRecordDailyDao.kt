package io.legado.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.legado.app.data.entities.ReadRecordDaily

@Dao
interface ReadRecordDailyDao {

    @get:Query("select * from readRecordDaily")
    val all: List<ReadRecordDaily>

    @Query("select * from readRecordDaily where date >= :startDate and date <= :endDate")
    fun getByDateRange(startDate: String, endDate: String): List<ReadRecordDaily>

    @Query(
        """select * from readRecordDaily
        where deviceId = :deviceId and bookName = :bookName and author = :author and date = :date"""
    )
    fun getRecord(deviceId: String, bookName: String, author: String, date: String): ReadRecordDaily?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(vararg records: ReadRecordDaily)

    @Transaction
    fun addReadTime(
        deviceId: String,
        bookName: String,
        author: String,
        displayBookName: String,
        displayAuthor: String,
        slices: List<Pair<String, Long>>,
    ) {
        slices.forEach { (date, duration) ->
            if (duration <= 0L) return@forEach
            val existing = getRecord(deviceId, bookName, author, date)
            val updated = (existing ?: ReadRecordDaily(
                deviceId = deviceId,
                bookName = bookName,
                author = author,
                date = date,
            )).copy(
                readTime = (existing?.readTime ?: 0L) + duration,
                displayBookName = displayBookName.ifBlank { bookName },
                displayAuthor = displayAuthor,
            )
            insert(updated)
        }
    }

    @Query(
        """update readRecordDaily set displayBookName = :newName, displayAuthor = :newAuthor
        where displayBookName = :oldName and displayAuthor = :oldAuthor"""
    )
    fun updateDisplayMetadata(oldName: String, oldAuthor: String, newName: String, newAuthor: String)

    @Query(
        """update readRecordDaily set displayAuthor = :author
        where bookName = :bookName and author = '' and displayAuthor = ''"""
    )
    fun assignUnknownAuthor(bookName: String, author: String)

    @Query("delete from readRecordDaily where displayBookName = :bookName and displayAuthor = :author")
    fun deleteByBook(bookName: String, author: String)

    @Query("delete from readRecordDaily")
    fun clear()
}
