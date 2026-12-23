package com.focusguard.essentials.data.repository

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.focusguard.essentials.data.database.DailyEssentialsDatabaseHelper
import com.focusguard.essentials.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.util.Locale
import java.util.UUID

/**
 * Event Tracker kinds. Tuition is an income event (salary); every other kind is
 * an expense event (cost). Stored in the `kind` column of the `tuitions` table.
 */
object EventKinds {
    const val TUITION = "tuition"
    const val WALKING = "walking"
    const val TOUR = "tour"
    const val CUSTOM = "custom"

    val all: List<String> = listOf(TUITION, WALKING, TOUR, CUSTOM)

    fun normalize(raw: String?): String =
        if (raw != null && all.contains(raw)) raw else TUITION

    fun isIncome(kind: String): Boolean = kind == TUITION

    fun label(kind: String): String = when (kind) {
        WALKING -> "Walking"
        TOUR -> "Tour"
        CUSTOM -> "Other"
        else -> "Tuition"
    }
}

class DailyEssentialsRepository(context: Context) {

    companion object {
        private val dbMutex = Mutex()
    }

    private val dbHelper = DailyEssentialsDatabaseHelper.getInstance(context)

    private val readableDb: SQLiteDatabase
        get() = dbHelper.readableDatabase

    private val writableDb: SQLiteDatabase
        get() = dbHelper.writableDatabase

    private inline fun <T> inWriteTransaction(block: (SQLiteDatabase) -> T): T {
        val db = writableDb
        db.beginTransaction()
        return try {
            val result = block(db)
            db.setTransactionSuccessful()
            result
        } finally {
            db.endTransaction()
        }
    }

    // ==========================================
    // 1. SALAH
    // ==========================================

    private fun getSalahRecordInternal(date: String): DailySalahRecord {
        val cursor = readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_SALAH,
            null,
            "date = ?",
            arrayOf(date),
            null,
            null,
            null
        )
        return cursor.use {
            if (it.moveToFirst()) {
                parseSalahRecord(it)
            } else {
                DailySalahRecord(date = date)
            }
        }
    }

    private fun saveSalahRecordInternal(record: DailySalahRecord) {
        val values = ContentValues().apply {
            put("date", record.date)
            put("fajr", if (record.fajr) 1 else 0)
            put("dhuhr", if (record.dhuhr) 1 else 0)
            put("asr", if (record.asr) 1 else 0)
            put("maghrib", if (record.maghrib) 1 else 0)
            put("isha", if (record.isha) 1 else 0)
            put("updated_at", record.updatedAt)
        }
        writableDb.insertWithOnConflict(
            DailyEssentialsDatabaseHelper.TABLE_SALAH,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    suspend fun getSalahRecord(date: String): DailySalahRecord = withContext(Dispatchers.IO) {
        getSalahRecordInternal(date)
    }

    suspend fun saveSalahRecord(record: DailySalahRecord) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            saveSalahRecordInternal(record)
        }
    }

    suspend fun toggleSalah(date: String, type: SalahType): DailySalahRecord = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction {
                val current = getSalahRecordInternal(date)
                val updated = current.copyWithToggle(type)
                saveSalahRecordInternal(updated)
                updated
            }
        }
    }

    private fun parseSalahRecord(cursor: Cursor): DailySalahRecord {
        return DailySalahRecord(
            date = cursor.getString(cursor.getColumnIndexOrThrow("date")),
            fajr = cursor.getInt(cursor.getColumnIndexOrThrow("fajr")) == 1,
            dhuhr = cursor.getInt(cursor.getColumnIndexOrThrow("dhuhr")) == 1,
            asr = cursor.getInt(cursor.getColumnIndexOrThrow("asr")) == 1,
            maghrib = cursor.getInt(cursor.getColumnIndexOrThrow("maghrib")) == 1,
            isha = cursor.getInt(cursor.getColumnIndexOrThrow("isha")) == 1,
            updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"))
        )
    }

    // ==========================================
    // 2. BOOKS & READING
    // ==========================================

    suspend fun getBooksCatalog(): List<Book> = withContext(Dispatchers.IO) {
        val list = mutableListOf<Book>()
        val cursor = readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_BOOKS,
            null,
            "is_active = 1",
            null,
            null,
            null,
            "title ASC"
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    Book(
                        id = it.getString(it.getColumnIndexOrThrow("id")),
                        title = it.getString(it.getColumnIndexOrThrow("title")),
                        totalPages = it.getInt(it.getColumnIndexOrThrow("total_pages")),
                        isActive = it.getInt(it.getColumnIndexOrThrow("is_active")) == 1,
                        createdAt = it.getLong(it.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        list
    }

    private fun saveBookInternal(book: Book) {
        val safeTotalPages = book.totalPages.coerceAtLeast(0)
        val trimmedTitle = book.title.trim()
        val updateValues = ContentValues().apply {
            put("title", trimmedTitle)
            put("total_pages", safeTotalPages)
            put("is_active", if (book.isActive) 1 else 0)
        }
        val rowsUpdated = writableDb.update(
            DailyEssentialsDatabaseHelper.TABLE_BOOKS,
            updateValues,
            "id = ?",
            arrayOf(book.id)
        )
        if (rowsUpdated == 0) {
            val insertValues = ContentValues().apply {
                put("id", book.id)
                put("title", trimmedTitle)
                put("total_pages", safeTotalPages)
                put("is_active", if (book.isActive) 1 else 0)
                put("created_at", book.createdAt)
            }
            writableDb.insert(
                DailyEssentialsDatabaseHelper.TABLE_BOOKS,
                null,
                insertValues
            )
        }
    }

    private fun getOrCreateBookInternal(title: String, totalPages: Int = 0): Book {
        val trimmed = title.trim()
        val safeTotalPages = totalPages.coerceAtLeast(0)
        val cursor = readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_BOOKS,
            null,
            "LOWER(title) = LOWER(?)",
            arrayOf(trimmed),
            null,
            null,
            null
        )
        cursor.use {
            if (it.moveToFirst()) {
                val book = Book(
                    id = it.getString(it.getColumnIndexOrThrow("id")),
                    title = it.getString(it.getColumnIndexOrThrow("title")),
                    totalPages = it.getInt(it.getColumnIndexOrThrow("total_pages")),
                    isActive = it.getInt(it.getColumnIndexOrThrow("is_active")) == 1,
                    createdAt = it.getLong(it.getColumnIndexOrThrow("created_at"))
                )
                if (!book.isActive || (safeTotalPages > 0 && book.totalPages != safeTotalPages)) {
                    val updated = book.copy(
                        totalPages = if (safeTotalPages > 0) safeTotalPages else book.totalPages,
                        isActive = true
                    )
                    saveBookInternal(updated)
                    return updated
                }
                return book
            }
        }

        val newBook = Book(
            id = UUID.randomUUID().toString(),
            title = trimmed,
            totalPages = safeTotalPages,
            isActive = true,
            createdAt = System.currentTimeMillis()
        )
        saveBookInternal(newBook)
        return newBook
    }

    suspend fun getOrCreateBook(title: String, totalPages: Int = 0): Book = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction {
                getOrCreateBookInternal(title, totalPages)
            }
        }
    }

    suspend fun saveBook(book: Book) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            saveBookInternal(book)
        }
    }

    suspend fun deleteBook(bookId: String) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction { db ->
                db.delete(
                    DailyEssentialsDatabaseHelper.TABLE_READING,
                    "book_id = ?",
                    arrayOf(bookId)
                )
                db.delete(
                    DailyEssentialsDatabaseHelper.TABLE_BOOKS,
                    "id = ?",
                    arrayOf(bookId)
                )
            }
        }
    }

    suspend fun getReadingsForDate(date: String): List<DailyReadingRecord> = withContext(Dispatchers.IO) {
        val query = """
            SELECT r.id, r.date, r.book_id, r.pages_read, r.updated_at, b.title, b.total_pages
            FROM ${DailyEssentialsDatabaseHelper.TABLE_READING} r
            LEFT JOIN ${DailyEssentialsDatabaseHelper.TABLE_BOOKS} b ON r.book_id = b.id
            WHERE r.date = ?
            ORDER BY r.updated_at ASC
        """.trimIndent()

        val list = mutableListOf<DailyReadingRecord>()
        val cursor = readableDb.rawQuery(query, arrayOf(date))
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    DailyReadingRecord(
                        id = it.getString(0),
                        date = it.getString(1),
                        bookId = it.getString(2),
                        pagesRead = it.getInt(3),
                        updatedAt = it.getLong(4),
                        bookTitle = it.getString(5) ?: "Unknown Book",
                        totalPages = if (it.isNull(6)) 0 else it.getInt(6)
                    )
                )
            }
        }
        list
    }

    suspend fun saveReading(
        date: String,
        bookTitle: String,
        pagesRead: Int,
        totalPages: Int = 0
    ): DailyReadingRecord = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction { db ->
                val safePages = pagesRead.coerceAtLeast(0)
                val book = getOrCreateBookInternal(bookTitle, totalPages)
                val now = System.currentTimeMillis()

                var existingId: String? = null
                db.query(
                    DailyEssentialsDatabaseHelper.TABLE_READING,
                    arrayOf("id"),
                    "date = ? AND book_id = ?",
                    arrayOf(date, book.id),
                    null,
                    null,
                    null
                ).use { c ->
                    if (c.moveToFirst()) {
                        existingId = c.getString(0)
                    }
                }

                val finalId = existingId ?: UUID.randomUUID().toString()
                if (existingId != null) {
                    val upd = ContentValues().apply {
                        put("pages_read", safePages)
                        put("updated_at", now)
                    }
                    db.update(
                        DailyEssentialsDatabaseHelper.TABLE_READING,
                        upd,
                        "id = ?",
                        arrayOf(finalId)
                    )
                } else {
                    val values = ContentValues().apply {
                        put("id", finalId)
                        put("date", date)
                        put("book_id", book.id)
                        put("pages_read", safePages)
                        put("updated_at", now)
                    }
                    db.insert(
                        DailyEssentialsDatabaseHelper.TABLE_READING,
                        null,
                        values
                    )
                }

                DailyReadingRecord(
                    id = finalId,
                    date = date,
                    bookId = book.id,
                    bookTitle = book.title,
                    pagesRead = safePages,
                    totalPages = book.totalPages,
                    updatedAt = now
                )
            }
        }
    }

    suspend fun deleteReading(readingId: String) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            writableDb.delete(
                DailyEssentialsDatabaseHelper.TABLE_READING,
                "id = ?",
                arrayOf(readingId)
            )
        }
    }

    suspend fun getLifetimePagesForBook(bookId: String): Int = withContext(Dispatchers.IO) {
        val cursor = readableDb.rawQuery(
            "SELECT COALESCE(SUM(pages_read), 0) FROM ${DailyEssentialsDatabaseHelper.TABLE_READING} WHERE book_id = ?",
            arrayOf(bookId)
        )
        cursor.use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    // ==========================================
    // 3. QURAN & HADITH
    // ==========================================

    suspend fun getQuranHadithRecord(date: String): QuranHadithRecord = withContext(Dispatchers.IO) {
        val cursor = readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_QURAN_HADITH,
            null,
            "date = ?",
            arrayOf(date),
            null,
            null,
            null
        )
        cursor.use {
            if (it.moveToFirst()) {
                QuranHadithRecord(
                    date = it.getString(it.getColumnIndexOrThrow("date")),
                    quranStudyPages = it.getInt(it.getColumnIndexOrThrow("quran_study_pages")),
                    quranStudyAyahs = it.getInt(it.getColumnIndexOrThrow("quran_study_ayahs")),
                    quranMemoPages = it.getInt(it.getColumnIndexOrThrow("quran_memo_pages")),
                    quranMemoAyahs = it.getInt(it.getColumnIndexOrThrow("quran_memo_ayahs")),
                    hadithStudyCount = it.getInt(it.getColumnIndexOrThrow("hadith_study_count")),
                    hadithMemoCount = it.getInt(it.getColumnIndexOrThrow("hadith_memo_count")),
                    updatedAt = it.getLong(it.getColumnIndexOrThrow("updated_at"))
                )
            } else {
                QuranHadithRecord(date = date)
            }
        }
    }

    suspend fun saveQuranHadithRecord(record: QuranHadithRecord) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            val values = ContentValues().apply {
                put("date", record.date)
                put("quran_study_pages", record.quranStudyPages.coerceAtLeast(0))
                put("quran_study_ayahs", record.quranStudyAyahs.coerceAtLeast(0))
                put("quran_memo_pages", record.quranMemoPages.coerceAtLeast(0))
                put("quran_memo_ayahs", record.quranMemoAyahs.coerceAtLeast(0))
                put("hadith_study_count", record.hadithStudyCount.coerceAtLeast(0))
                put("hadith_memo_count", record.hadithMemoCount.coerceAtLeast(0))
                put("updated_at", record.updatedAt)
            }
            writableDb.insertWithOnConflict(
                DailyEssentialsDatabaseHelper.TABLE_QURAN_HADITH,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    // ==========================================
    // 4. QAZA SALAH & SETTINGS
    // ==========================================

    suspend fun getQazaSettings(): QazaSettings = withContext(Dispatchers.IO) {
        val cursor = readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS,
            null,
            "id = 1",
            null,
            null,
            null,
            null
        )
        cursor.use {
            if (it.moveToFirst()) {
                QazaSettings(
                    isConfigured = it.getInt(it.getColumnIndexOrThrow("is_configured")) == 1,
                    startDate = it.getString(it.getColumnIndexOrThrow("start_date")),
                    fajrInitial = it.getInt(it.getColumnIndexOrThrow("fajr_initial")),
                    dhuhrInitial = it.getInt(it.getColumnIndexOrThrow("dhuhr_initial")),
                    asrInitial = it.getInt(it.getColumnIndexOrThrow("asr_initial")),
                    maghribInitial = it.getInt(it.getColumnIndexOrThrow("maghrib_initial")),
                    ishaInitial = it.getInt(it.getColumnIndexOrThrow("isha_initial")),
                    updatedAt = it.getLong(it.getColumnIndexOrThrow("updated_at"))
                )
            } else {
                QazaSettings()
            }
        }
    }

    suspend fun saveQazaSettings(settings: QazaSettings) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            val values = ContentValues().apply {
                put("id", 1)
                put("is_configured", if (settings.isConfigured) 1 else 0)
                put("start_date", settings.startDate)
                put("fajr_initial", settings.fajrInitial.coerceAtLeast(0))
                put("dhuhr_initial", settings.dhuhrInitial.coerceAtLeast(0))
                put("asr_initial", settings.asrInitial.coerceAtLeast(0))
                put("maghrib_initial", settings.maghribInitial.coerceAtLeast(0))
                put("isha_initial", settings.ishaInitial.coerceAtLeast(0))
                put("updated_at", settings.updatedAt)
            }
            writableDb.insertWithOnConflict(
                DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    private fun getDailyQazaRecordInternal(date: String): DailyQazaRecord {
        val cursor = readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY,
            null,
            "date = ?",
            arrayOf(date),
            null,
            null,
            null
        )
        return cursor.use {
            if (it.moveToFirst()) {
                DailyQazaRecord(
                    date = it.getString(it.getColumnIndexOrThrow("date")),
                    fajrCompleted = it.getInt(it.getColumnIndexOrThrow("fajr_completed")),
                    dhuhrCompleted = it.getInt(it.getColumnIndexOrThrow("dhuhr_completed")),
                    asrCompleted = it.getInt(it.getColumnIndexOrThrow("asr_completed")),
                    maghribCompleted = it.getInt(it.getColumnIndexOrThrow("maghrib_completed")),
                    ishaCompleted = it.getInt(it.getColumnIndexOrThrow("isha_completed")),
                    fajrAdded = it.getInt(it.getColumnIndexOrThrow("fajr_added")),
                    dhuhrAdded = it.getInt(it.getColumnIndexOrThrow("dhuhr_added")),
                    asrAdded = it.getInt(it.getColumnIndexOrThrow("asr_added")),
                    maghribAdded = it.getInt(it.getColumnIndexOrThrow("maghrib_added")),
                    ishaAdded = it.getInt(it.getColumnIndexOrThrow("isha_added")),
                    updatedAt = it.getLong(it.getColumnIndexOrThrow("updated_at"))
                )
            } else {
                DailyQazaRecord(date = date)
            }
        }
    }

    private fun saveDailyQazaRecordInternal(record: DailyQazaRecord) {
        val values = ContentValues().apply {
            put("date", record.date)
            put("fajr_completed", record.fajrCompleted.coerceAtLeast(0))
            put("dhuhr_completed", record.dhuhrCompleted.coerceAtLeast(0))
            put("asr_completed", record.asrCompleted.coerceAtLeast(0))
            put("maghrib_completed", record.maghribCompleted.coerceAtLeast(0))
            put("isha_completed", record.ishaCompleted.coerceAtLeast(0))
            put("fajr_added", record.fajrAdded.coerceAtLeast(0))
            put("dhuhr_added", record.dhuhrAdded.coerceAtLeast(0))
            put("asr_added", record.asrAdded.coerceAtLeast(0))
            put("maghrib_added", record.maghribAdded.coerceAtLeast(0))
            put("isha_added", record.ishaAdded.coerceAtLeast(0))
            put("updated_at", record.updatedAt)
        }
        writableDb.insertWithOnConflict(
            DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    suspend fun getDailyQazaRecord(date: String): DailyQazaRecord = withContext(Dispatchers.IO) {
        getDailyQazaRecordInternal(date)
    }

    suspend fun saveDailyQazaRecord(record: DailyQazaRecord) = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            saveDailyQazaRecordInternal(record)
        }
    }

    suspend fun incrementDailyQaza(date: String, type: SalahType, delta: Int): DailyQazaRecord = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction {
                val current = getDailyQazaRecordInternal(date)
                val updated = current.copyWithIncrement(type, delta)
                saveDailyQazaRecordInternal(updated)
                updated
            }
        }
    }

    suspend fun setDailyQazaCount(date: String, type: SalahType, count: Int): DailyQazaRecord = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction {
                val current = getDailyQazaRecordInternal(date)
                val updated = current.copyWithCount(type, count)
                saveDailyQazaRecordInternal(updated)
                updated
            }
        }
    }

    // ==========================================
    // 5. MONTHLY CALCULATIONS & CARRY FORWARD
    // ==========================================

    suspend fun getMonthlyQazaSummary(yearMonth: String): MonthlyQazaSummary = withContext(Dispatchers.IO) {
        val settings = getQazaSettings()
        val ym = YearMonth.parse(yearMonth)
        val monthStart = "$yearMonth-01"
        val nextMonthStart = "${ym.plusMonths(1)}-01"

        // 1. Prior to this month: date < monthStart
        var priorFajrCompleted = 0
        var priorDhuhrCompleted = 0
        var priorAsrCompleted = 0
        var priorMaghribCompleted = 0
        var priorIshaCompleted = 0

        var priorFajrAdded = 0
        var priorDhuhrAdded = 0
        var priorAsrAdded = 0
        var priorMaghribAdded = 0
        var priorIshaAdded = 0

        val priorCursor = readableDb.rawQuery(
            """
            SELECT 
                COALESCE(SUM(fajr_completed), 0), COALESCE(SUM(dhuhr_completed), 0),
                COALESCE(SUM(asr_completed), 0), COALESCE(SUM(maghrib_completed), 0),
                COALESCE(SUM(isha_completed), 0),
                COALESCE(SUM(fajr_added), 0), COALESCE(SUM(dhuhr_added), 0),
                COALESCE(SUM(asr_added), 0), COALESCE(SUM(maghrib_added), 0),
                COALESCE(SUM(isha_added), 0)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY}
            WHERE date < ?
            """.trimIndent(),
            arrayOf(monthStart)
        )
        priorCursor.use {
            if (it.moveToFirst()) {
                priorFajrCompleted = it.getInt(0)
                priorDhuhrCompleted = it.getInt(1)
                priorAsrCompleted = it.getInt(2)
                priorMaghribCompleted = it.getInt(3)
                priorIshaCompleted = it.getInt(4)

                priorFajrAdded = it.getInt(5)
                priorDhuhrAdded = it.getInt(6)
                priorAsrAdded = it.getInt(7)
                priorMaghribAdded = it.getInt(8)
                priorIshaAdded = it.getInt(9)
            }
        }

        // 2. This month: date >= monthStart AND date < nextMonthStart
        var monthFajrCompleted = 0
        var monthDhuhrCompleted = 0
        var monthAsrCompleted = 0
        var monthMaghribCompleted = 0
        var monthIshaCompleted = 0

        var monthFajrAdded = 0
        var monthDhuhrAdded = 0
        var monthAsrAdded = 0
        var monthMaghribAdded = 0
        var monthIshaAdded = 0

        val monthCursor = readableDb.rawQuery(
            """
            SELECT 
                COALESCE(SUM(fajr_completed), 0), COALESCE(SUM(dhuhr_completed), 0),
                COALESCE(SUM(asr_completed), 0), COALESCE(SUM(maghrib_completed), 0),
                COALESCE(SUM(isha_completed), 0),
                COALESCE(SUM(fajr_added), 0), COALESCE(SUM(dhuhr_added), 0),
                COALESCE(SUM(asr_added), 0), COALESCE(SUM(maghrib_added), 0),
                COALESCE(SUM(isha_added), 0)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY}
            WHERE date >= ? AND date < ?
            """.trimIndent(),
            arrayOf(monthStart, nextMonthStart)
        )
        monthCursor.use {
            if (it.moveToFirst()) {
                monthFajrCompleted = it.getInt(0)
                monthDhuhrCompleted = it.getInt(1)
                monthAsrCompleted = it.getInt(2)
                monthMaghribCompleted = it.getInt(3)
                monthIshaCompleted = it.getInt(4)

                monthFajrAdded = it.getInt(5)
                monthDhuhrAdded = it.getInt(6)
                monthAsrAdded = it.getInt(7)
                monthMaghribAdded = it.getInt(8)
                monthIshaAdded = it.getInt(9)
            }
        }

        // Calculation: Remaining Qaza = Previous Outstanding + Newly Added Qaza - Completed Qaza
        fun buildSummary(
            type: SalahType,
            initial: Int,
            pAdded: Int,
            pComp: Int,
            mAdded: Int,
            mComp: Int
        ): QazaPrayerSummary {
            val priorOutstanding = maxOf(0, initial + pAdded - pComp)
            val remaining = maxOf(0, priorOutstanding + mAdded - mComp)
            return QazaPrayerSummary(
                type = type,
                priorOutstanding = priorOutstanding,
                addedThisMonth = mAdded,
                completedThisMonth = mComp,
                remaining = remaining
            )
        }

        val prayersMap = mapOf(
            SalahType.FAJR to buildSummary(
                SalahType.FAJR,
                settings.fajrInitial,
                priorFajrAdded,
                priorFajrCompleted,
                monthFajrAdded,
                monthFajrCompleted
            ),
            SalahType.DHUHR to buildSummary(
                SalahType.DHUHR,
                settings.dhuhrInitial,
                priorDhuhrAdded,
                priorDhuhrCompleted,
                monthDhuhrAdded,
                monthDhuhrCompleted
            ),
            SalahType.ASR to buildSummary(
                SalahType.ASR,
                settings.asrInitial,
                priorAsrAdded,
                priorAsrCompleted,
                monthAsrAdded,
                monthAsrCompleted
            ),
            SalahType.MAGHRIB to buildSummary(
                SalahType.MAGHRIB,
                settings.maghribInitial,
                priorMaghribAdded,
                priorMaghribCompleted,
                monthMaghribAdded,
                monthMaghribCompleted
            ),
            SalahType.ISHA to buildSummary(
                SalahType.ISHA,
                settings.ishaInitial,
                priorIshaAdded,
                priorIshaCompleted,
                monthIshaAdded,
                monthIshaCompleted
            )
        )

        val totalCompletedThisMonth = prayersMap.values.sumOf { it.completedThisMonth }
        val totalRemaining = prayersMap.values.sumOf { it.remaining }

        MonthlyQazaSummary(
            yearMonth = yearMonth,
            isConfigured = settings.isConfigured,
            prayers = prayersMap,
            totalCompletedThisMonth = totalCompletedThisMonth,
            totalRemaining = totalRemaining
        )
    }

    // ==========================================
    // 5B. SLEEP & WASTE OF TIME
    // ==========================================

    fun getSleepRecord(date: String): DailySleepRecord {
        readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_SLEEP,
            arrayOf("night_sleep_minutes", "power_nap_minutes", "updated_at"),
            "date = ?",
            arrayOf(date),
            null, null, null
        ).use { c ->
            if (c.moveToFirst()) {
                return DailySleepRecord(
                    date = date,
                    nightSleepMinutes = c.getInt(0),
                    powerNapMinutes = c.getInt(1),
                    updatedAt = c.getLong(2)
                )
            }
        }
        return DailySleepRecord(date = date)
    }

    suspend fun saveSleepRecord(record: DailySleepRecord) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("date", record.date)
            put("night_sleep_minutes", record.nightSleepMinutes.coerceAtLeast(0))
            put("power_nap_minutes", record.powerNapMinutes.coerceAtLeast(0))
            put("updated_at", System.currentTimeMillis())
        }
        writableDb.insertWithOnConflict(
            DailyEssentialsDatabaseHelper.TABLE_SLEEP,
            null,
            cv,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getSleepHoursMap(startDate: String, endDateInclusive: String): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_SLEEP,
            arrayOf("date", "night_sleep_minutes", "power_nap_minutes"),
            "date >= ? AND date <= ?",
            arrayOf(startDate, endDateInclusive),
            null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val mins = c.getInt(1) + c.getInt(2)
                if (mins > 0) out[c.getString(0)] = mins / 60.0
            }
        }
        return out
    }

    fun getWasteOfTimeRecord(date: String): DailyWasteOfTimeRecord {
        readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_WASTE_OF_TIME,
            arrayOf("screen_time_minutes", "others_minutes", "updated_at"),
            "date = ?",
            arrayOf(date),
            null, null, null
        ).use { c ->
            if (c.moveToFirst()) {
                return DailyWasteOfTimeRecord(
                    date = date,
                    screenTimeMinutes = c.getInt(0),
                    othersMinutes = c.getInt(1),
                    updatedAt = c.getLong(2)
                )
            }
        }
        return DailyWasteOfTimeRecord(date = date)
    }

    suspend fun saveWasteOfTimeRecord(record: DailyWasteOfTimeRecord) = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put("date", record.date)
            put("screen_time_minutes", record.screenTimeMinutes.coerceAtLeast(0))
            put("others_minutes", record.othersMinutes.coerceAtLeast(0))
            put("updated_at", System.currentTimeMillis())
        }
        writableDb.insertWithOnConflict(
            DailyEssentialsDatabaseHelper.TABLE_WASTE_OF_TIME,
            null,
            cv,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getWasteHoursMap(startDate: String, endDateInclusive: String): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_WASTE_OF_TIME,
            arrayOf("date", "screen_time_minutes", "others_minutes"),
            "date >= ? AND date <= ?",
            arrayOf(startDate, endDateInclusive),
            null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val mins = c.getInt(1) + c.getInt(2)
                if (mins > 0) out[c.getString(0)] = mins / 60.0
            }
        }
        return out
    }

    // ==========================================
    // 6. COMPLETE MONTHLY REPORT
    // ==========================================

    suspend fun getMonthlyReport(yearMonth: String): MonthlyReportData = withContext(Dispatchers.IO) {
        val ym = YearMonth.parse(yearMonth)
        val daysInMonth = ym.lengthOfMonth()
        val monthStart = "$yearMonth-01"
        val nextMonthStart = "${ym.plusMonths(1)}-01"
        val monthRangeArgs = arrayOf(monthStart, nextMonthStart)

        // 1. Salah consistency
        var fajrDone = 0
        var dhuhrDone = 0
        var asrDone = 0
        var maghribDone = 0
        var ishaDone = 0

        val salahCursor = readableDb.rawQuery(
            """
            SELECT COALESCE(SUM(fajr), 0), COALESCE(SUM(dhuhr), 0),
                   COALESCE(SUM(asr), 0), COALESCE(SUM(maghrib), 0),
                   COALESCE(SUM(isha), 0)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_SALAH}
            WHERE date >= ? AND date < ?
            """.trimIndent(),
            monthRangeArgs
        )
        salahCursor.use {
            if (it.moveToFirst()) {
                fajrDone = it.getInt(0)
                dhuhrDone = it.getInt(1)
                asrDone = it.getInt(2)
                maghribDone = it.getInt(3)
                ishaDone = it.getInt(4)
            }
        }

        val totalSalahCompleted = fajrDone + dhuhrDone + asrDone + maghribDone + ishaDone
        val totalSalahPossible = daysInMonth * 5

        fun makeConsistency(type: SalahType, count: Int): SalahConsistencyStat {
            val pct = if (daysInMonth > 0) (count.toFloat() / daysInMonth.toFloat()) * 100f else 0f
            return SalahConsistencyStat(
                type = type,
                completedDays = count,
                totalDays = daysInMonth,
                percentage = pct.coerceIn(0f, 100f)
            )
        }

        val consistencyList = listOf(
            makeConsistency(SalahType.FAJR, fajrDone),
            makeConsistency(SalahType.DHUHR, dhuhrDone),
            makeConsistency(SalahType.ASR, asrDone),
            makeConsistency(SalahType.MAGHRIB, maghribDone),
            makeConsistency(SalahType.ISHA, ishaDone)
        )

        // 2. Reading summaries for this month (single query with lifetime pages subquery)
        val bookSummaries = mutableListOf<BookMonthlySummary>()
        var totalReadingPages = 0

        val readingCursor = readableDb.rawQuery(
            """
            SELECT b.id, b.title, b.total_pages, COALESCE(SUM(r.pages_read), 0),
                   (SELECT COALESCE(SUM(r2.pages_read), 0)
                    FROM ${DailyEssentialsDatabaseHelper.TABLE_READING} r2
                    WHERE r2.book_id = b.id)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_READING} r
            JOIN ${DailyEssentialsDatabaseHelper.TABLE_BOOKS} b ON r.book_id = b.id
            WHERE r.date >= ? AND r.date < ?
            GROUP BY b.id
            ORDER BY SUM(r.pages_read) DESC
            """.trimIndent(),
            monthRangeArgs
        )
        readingCursor.use {
            while (it.moveToNext()) {
                val bookId = it.getString(0)
                val bookTitle = it.getString(1)
                val totalPages = it.getInt(2)
                val pagesInMonth = it.getInt(3)
                val lifetimePages = it.getInt(4)
                totalReadingPages += pagesInMonth

                bookSummaries.add(
                    BookMonthlySummary(
                        bookId = bookId,
                        bookTitle = bookTitle,
                        pagesThisMonth = pagesInMonth,
                        lifetimePages = lifetimePages,
                        totalPages = totalPages
                    )
                )
            }
        }

        // 3. Quran & Hadith summaries
        var quranStudyPages = 0
        var quranStudyAyahs = 0
        var quranMemoPages = 0
        var quranMemoAyahs = 0
        var hadithStudyCount = 0
        var hadithMemoCount = 0

        val qhCursor = readableDb.rawQuery(
            """
            SELECT 
                COALESCE(SUM(quran_study_pages), 0), COALESCE(SUM(quran_study_ayahs), 0),
                COALESCE(SUM(quran_memo_pages), 0), COALESCE(SUM(quran_memo_ayahs), 0),
                COALESCE(SUM(hadith_study_count), 0), COALESCE(SUM(hadith_memo_count), 0)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_QURAN_HADITH}
            WHERE date >= ? AND date < ?
            """.trimIndent(),
            monthRangeArgs
        )
        qhCursor.use {
            if (it.moveToFirst()) {
                quranStudyPages = it.getInt(0)
                quranStudyAyahs = it.getInt(1)
                quranMemoPages = it.getInt(2)
                quranMemoAyahs = it.getInt(3)
                hadithStudyCount = it.getInt(4)
                hadithMemoCount = it.getInt(5)
            }
        }

        // 4. Qaza summary
        val qazaSummary = getMonthlyQazaSummary(yearMonth)

        // 5. Daily activity intensity map for calendar heat-map (Locale.US ensures ASCII ISO dates)
        val activityMap = mutableMapOf<String, Float>()
        for (day in 1..daysInMonth) {
            val dStr = String.format(Locale.US, "%s-%02d", yearMonth, day)
            activityMap[dStr] = 0f
        }

        val dailySalahMap = mutableMapOf<String, Int>()
        val dsCursor = readableDb.rawQuery(
            "SELECT date, (fajr + dhuhr + asr + maghrib + isha) FROM ${DailyEssentialsDatabaseHelper.TABLE_SALAH} WHERE date >= ? AND date < ?",
            monthRangeArgs
        )
        dsCursor.use {
            while (it.moveToNext()) {
                dailySalahMap[it.getString(0)] = it.getInt(1)
            }
        }

        val dailyReadingMap = mutableMapOf<String, Int>()
        val drCursor = readableDb.rawQuery(
            "SELECT date, COALESCE(SUM(pages_read), 0) FROM ${DailyEssentialsDatabaseHelper.TABLE_READING} WHERE date >= ? AND date < ? GROUP BY date",
            monthRangeArgs
        )
        drCursor.use {
            while (it.moveToNext()) {
                dailyReadingMap[it.getString(0)] = it.getInt(1)
            }
        }

        val dailyQhMap = mutableMapOf<String, Int>()
        val dqCursor = readableDb.rawQuery(
            """
            SELECT date, (quran_study_pages + quran_study_ayahs + quran_memo_pages + quran_memo_ayahs + hadith_study_count + hadith_memo_count)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_QURAN_HADITH} WHERE date >= ? AND date < ?
            """.trimIndent(),
            monthRangeArgs
        )
        dqCursor.use {
            while (it.moveToNext()) {
                dailyQhMap[it.getString(0)] = it.getInt(1)
            }
        }

        val dailyQazaMap = mutableMapOf<String, Int>()
        val dqzCursor = readableDb.rawQuery(
            "SELECT date, (fajr_completed + dhuhr_completed + asr_completed + maghrib_completed + isha_completed) FROM ${DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY} WHERE date >= ? AND date < ?",
            monthRangeArgs
        )
        dqzCursor.use {
            while (it.moveToNext()) {
                dailyQazaMap[it.getString(0)] = it.getInt(1)
            }
        }

        for ((date, _) in activityMap) {
            val sScore = (dailySalahMap[date] ?: 0) // 0..5
            val rScore = if ((dailyReadingMap[date] ?: 0) > 0) 2 else 0
            val qScore = if ((dailyQhMap[date] ?: 0) > 0) 2 else 0
            val zScore = if ((dailyQazaMap[date] ?: 0) > 0) 1 else 0
            val totalScore = sScore + rScore + qScore + zScore // max 10
            val intensity = (totalScore / 10f).coerceIn(0f, 1f)
            activityMap[date] = intensity
        }


        // 5B. Sleep & Waste of time monthly totals
        var totalNightSleepMinutes = 0
        var totalPowerNapMinutes = 0
        var sleepLoggedDays = 0
        readableDb.rawQuery(
            """
            SELECT COALESCE(SUM(night_sleep_minutes), 0),
                   COALESCE(SUM(power_nap_minutes), 0),
                   COUNT(*)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_SLEEP}
            WHERE date >= ? AND date < ? AND (night_sleep_minutes > 0 OR power_nap_minutes > 0)
            """.trimIndent(),
            monthRangeArgs
        ).use { c ->
            if (c.moveToFirst()) {
                totalNightSleepMinutes = c.getInt(0)
                totalPowerNapMinutes = c.getInt(1)
                sleepLoggedDays = c.getInt(2)
            }
        }

        var totalScreenTimeMinutes = 0
        var totalOthersWasteMinutes = 0
        var wasteLoggedDays = 0
        readableDb.rawQuery(
            """
            SELECT COALESCE(SUM(screen_time_minutes), 0),
                   COALESCE(SUM(others_minutes), 0),
                   COUNT(*)
            FROM ${DailyEssentialsDatabaseHelper.TABLE_WASTE_OF_TIME}
            WHERE date >= ? AND date < ? AND (screen_time_minutes > 0 OR others_minutes > 0)
            """.trimIndent(),
            monthRangeArgs
        ).use { c ->
            if (c.moveToFirst()) {
                totalScreenTimeMinutes = c.getInt(0)
                totalOthersWasteMinutes = c.getInt(1)
                wasteLoggedDays = c.getInt(2)
            }
        }

        MonthlyReportData(
            yearMonth = yearMonth,
            daysInMonth = daysInMonth,
            totalSalahCompleted = totalSalahCompleted,
            totalSalahPossible = totalSalahPossible,
            salahConsistency = consistencyList,
            totalReadingPages = totalReadingPages,
            bookSummaries = bookSummaries,
            quranStudyPages = quranStudyPages,
            quranStudyAyahs = quranStudyAyahs,
            quranMemoPages = quranMemoPages,
            quranMemoAyahs = quranMemoAyahs,
            hadithStudyCount = hadithStudyCount,
            hadithMemoCount = hadithMemoCount,
            qazaSummary = qazaSummary,
            dailyActivityIntensity = activityMap,
            totalNightSleepMinutes = totalNightSleepMinutes,
            totalPowerNapMinutes = totalPowerNapMinutes,
            sleepLoggedDays = sleepLoggedDays,
            totalScreenTimeMinutes = totalScreenTimeMinutes,
            totalOthersWasteMinutes = totalOthersWasteMinutes,
            wasteLoggedDays = wasteLoggedDays
        )
    }

    // ==========================================
    // 7. COMPREHENSIVE DAY DATA
    // ==========================================

    suspend fun getDayData(date: String): DailyEssentialsDayData = withContext(Dispatchers.IO) {
        val salah = getSalahRecord(date)
        val readings = getReadingsForDate(date)
        val quranHadith = getQuranHadithRecord(date)
        val qaza = getDailyQazaRecord(date)
        val catalog = getBooksCatalog()
        val sleep = getSleepRecord(date)
        val wasteOfTime = getWasteOfTimeRecord(date)

        DailyEssentialsDayData(
            date = date,
            salah = salah,
            readings = readings,
            quranHadith = quranHadith,
            qaza = qaza,
            booksCatalog = catalog,
            sleep = sleep,
            wasteOfTime = wasteOfTime
        )
    }

    // ==========================================
    // 8. EVENT TRACKER (tuition = income event, others = cost events)
    // ==========================================

    data class EventEntry(
        val id: String,
        val name: String,
        val kind: String,
        val doneDatesInMonth: List<String>,
        val paymentDatesInMonth: List<String>,
        val amountByDate: Map<String, Long>
    ) {
        val isIncome: Boolean get() = EventKinds.isIncome(kind)
        val totalAmount: Long get() = amountByDate.values.sum()
    }

    private data class EventRow(val id: String, val name: String, val kind: String)

    suspend fun getEventsForMonth(yearMonth: String): List<EventEntry> = withContext(Dispatchers.IO) {
        val ym = YearMonth.parse(yearMonth)
        val monthStart = "$yearMonth-01"
        val nextMonthStart = "${ym.plusMonths(1)}-01"
        val rows = mutableListOf<EventRow>()
        readableDb.query(
            DailyEssentialsDatabaseHelper.TABLE_TUITIONS,
            arrayOf("id", "name", "kind"),
            "is_active = 1",
            null,
            null,
            null,
            "created_at ASC"
        ).use { c ->
            while (c.moveToNext()) {
                rows.add(EventRow(c.getString(0), c.getString(1), EventKinds.normalize(c.getString(2))))
            }
        }

        rows.map { row ->
            val done = mutableListOf<String>()
            readableDb.query(
                DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
                arrayOf("date"),
                "tuition_id = ? AND date >= ? AND date < ?",
                arrayOf(row.id, monthStart, nextMonthStart),
                null,
                null,
                "date ASC"
            ).use { c ->
                while (c.moveToNext()) {
                    done.add(c.getString(0))
                }
            }

            val paymentDates = mutableListOf<String>()
            val amounts = LinkedHashMap<String, Long>()
            readableDb.query(
                DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS,
                arrayOf("date", "amount"),
                "tuition_id = ? AND date >= ? AND date < ?",
                arrayOf(row.id, monthStart, nextMonthStart),
                null,
                null,
                "date ASC"
            ).use { c ->
                while (c.moveToNext()) {
                    val date = c.getString(0)
                    paymentDates.add(date)
                    if (!c.isNull(1)) {
                        amounts[date] = c.getLong(1)
                    }
                }
            }

            EventEntry(
                id = row.id,
                name = row.name,
                kind = row.kind,
                doneDatesInMonth = done,
                paymentDatesInMonth = paymentDates,
                amountByDate = amounts
            )
        }
    }

    suspend fun addEvent(name: String, kind: String): String = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            val trimmed = name.trim()
            val id = UUID.randomUUID().toString()
            val values = ContentValues().apply {
                put("id", id)
                put("name", trimmed)
                put("kind", EventKinds.normalize(kind))
                put("is_active", 1)
                put("created_at", System.currentTimeMillis())
            }
            writableDb.insert(DailyEssentialsDatabaseHelper.TABLE_TUITIONS, null, values)
            id
        }
    }

    suspend fun renameEvent(eventId: String, newName: String): Int = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            val values = ContentValues().apply {
                put("name", newName.trim())
            }
            writableDb.update(
                DailyEssentialsDatabaseHelper.TABLE_TUITIONS,
                values,
                "id = ?",
                arrayOf(eventId)
            )
        }
    }

    suspend fun deleteEvent(eventId: String): Int = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction { db ->
                db.delete(
                    DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
                    "tuition_id = ?",
                    arrayOf(eventId)
                )
                db.delete(
                    DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS,
                    "tuition_id = ?",
                    arrayOf(eventId)
                )
                db.delete(
                    DailyEssentialsDatabaseHelper.TABLE_TUITIONS,
                    "id = ?",
                    arrayOf(eventId)
                )
            }
        }
    }

    suspend fun toggleEventDone(eventId: String, date: String): Boolean = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            inWriteTransaction { db ->
                var exists = false
                db.query(
                    DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
                    arrayOf("date"),
                    "tuition_id = ? AND date = ?",
                    arrayOf(eventId, date),
                    null,
                    null,
                    null
                ).use { c ->
                    exists = c.moveToFirst()
                }

                if (exists) {
                    db.delete(
                        DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
                        "tuition_id = ? AND date = ?",
                        arrayOf(eventId, date)
                    )
                    false
                } else {
                    val values = ContentValues().apply {
                        put("tuition_id", eventId)
                        put("date", date)
                        put("created_at", System.currentTimeMillis())
                    }
                    db.insertWithOnConflict(
                        DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
                        null,
                        values,
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                    true
                }
            }
        }
    }

    /**
     * Records (or updates) the payment for [date]: salary received for a tuition,
     * or the cost for any other event. [amount] is in taka; null means "no amount".
     */
    suspend fun recordEventPayment(eventId: String, date: String, amount: Long?): Long =
        withContext(Dispatchers.IO) {
            dbMutex.withLock {
                val values = ContentValues().apply {
                    put("tuition_id", eventId)
                    put("date", date)
                    put("created_at", System.currentTimeMillis())
                    if (amount != null && amount >= 0L) {
                        put("amount", amount)
                    } else {
                        putNull("amount")
                    }
                }
                writableDb.insertWithOnConflict(
                    DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS,
                    null,
                    values,
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
        }

    suspend fun removeEventPayment(eventId: String, date: String): Int = withContext(Dispatchers.IO) {
        dbMutex.withLock {
            writableDb.delete(
                DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS,
                "tuition_id = ? AND date = ?",
                arrayOf(eventId, date)
            )
        }
    }
}
