package com.focusguard.essentials.data.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class DailyEssentialsDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    companion object {
        const val DATABASE_NAME = "daily_essentials.db"
        const val DATABASE_VERSION = 4

        const val TABLE_SALAH = "daily_salah"
        const val TABLE_BOOKS = "books"
        const val TABLE_READING = "daily_reading"
        const val TABLE_QURAN_HADITH = "daily_quran_hadith"
        const val TABLE_QAZA_SETTINGS = "qaza_settings"
        const val TABLE_QAZA_DAILY = "daily_qaza"
        const val TABLE_TUITIONS = "tuitions"
        const val TABLE_TUITION_ATTENDANCE = "tuition_attendance"
        const val TABLE_TUITION_PAYMENTS = "tuition_payments"
        const val TABLE_SLEEP = "daily_sleep"
        const val TABLE_WASTE_OF_TIME = "daily_waste_of_time"

        @Volatile
        private var instance: DailyEssentialsDatabaseHelper? = null

        fun getInstance(context: Context): DailyEssentialsDatabaseHelper {
            return instance ?: synchronized(this) {
                instance ?: DailyEssentialsDatabaseHelper(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        try {
            db.enableWriteAheadLogging()
        } catch (_: Exception) {
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SALAH (
                date TEXT PRIMARY KEY,
                fajr INTEGER NOT NULL DEFAULT 0,
                dhuhr INTEGER NOT NULL DEFAULT 0,
                asr INTEGER NOT NULL DEFAULT 0,
                maghrib INTEGER NOT NULL DEFAULT 0,
                isha INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_BOOKS (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL UNIQUE COLLATE NOCASE,
                total_pages INTEGER NOT NULL DEFAULT 0,
                is_active INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_READING (
                id TEXT PRIMARY KEY,
                date TEXT NOT NULL,
                book_id TEXT NOT NULL,
                pages_read INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                UNIQUE(date, book_id) ON CONFLICT REPLACE,
                FOREIGN KEY(book_id) REFERENCES $TABLE_BOOKS(id) ON DELETE CASCADE
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_QURAN_HADITH (
                date TEXT PRIMARY KEY,
                quran_study_pages INTEGER NOT NULL DEFAULT 0,
                quran_study_ayahs INTEGER NOT NULL DEFAULT 0,
                quran_memo_pages INTEGER NOT NULL DEFAULT 0,
                quran_memo_ayahs INTEGER NOT NULL DEFAULT 0,
                hadith_study_count INTEGER NOT NULL DEFAULT 0,
                hadith_memo_count INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_QAZA_SETTINGS (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                is_configured INTEGER NOT NULL DEFAULT 0,
                start_date TEXT NOT NULL,
                fajr_initial INTEGER NOT NULL DEFAULT 0,
                dhuhr_initial INTEGER NOT NULL DEFAULT 0,
                asr_initial INTEGER NOT NULL DEFAULT 0,
                maghrib_initial INTEGER NOT NULL DEFAULT 0,
                isha_initial INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_QAZA_DAILY (
                date TEXT PRIMARY KEY,
                fajr_completed INTEGER NOT NULL DEFAULT 0,
                dhuhr_completed INTEGER NOT NULL DEFAULT 0,
                asr_completed INTEGER NOT NULL DEFAULT 0,
                maghrib_completed INTEGER NOT NULL DEFAULT 0,
                isha_completed INTEGER NOT NULL DEFAULT 0,
                fajr_added INTEGER NOT NULL DEFAULT 0,
                dhuhr_added INTEGER NOT NULL DEFAULT 0,
                asr_added INTEGER NOT NULL DEFAULT 0,
                maghrib_added INTEGER NOT NULL DEFAULT 0,
                isha_added INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            );
            """.trimIndent()
        )

        // Prepopulate default qaza row if not present using parameterized ContentValues
        val defaultQaza = ContentValues().apply {
            put("id", 1)
            put("is_configured", 0)
            put("start_date", LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
            put("fajr_initial", 0)
            put("dhuhr_initial", 0)
            put("asr_initial", 0)
            put("maghrib_initial", 0)
            put("isha_initial", 0)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict(TABLE_QAZA_SETTINGS, null, defaultQaza, SQLiteDatabase.CONFLICT_IGNORE)

        createTuitionTables(db)
        createSleepAndWasteTables(db)
    }

    private fun createTuitionTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TUITIONS (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                is_active INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                kind TEXT NOT NULL DEFAULT 'tuition'
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TUITION_ATTENDANCE (
                tuition_id TEXT NOT NULL,
                date TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                PRIMARY KEY (tuition_id, date),
                FOREIGN KEY(tuition_id) REFERENCES $TABLE_TUITIONS(id) ON DELETE CASCADE
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TUITION_PAYMENTS (
                tuition_id TEXT NOT NULL,
                date TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                amount INTEGER,
                PRIMARY KEY (tuition_id, date),
                FOREIGN KEY(tuition_id) REFERENCES $TABLE_TUITIONS(id) ON DELETE CASCADE
            );
            """.trimIndent()
        )
    }


    private fun createSleepAndWasteTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SLEEP (
                date TEXT PRIMARY KEY,
                night_sleep_minutes INTEGER NOT NULL DEFAULT 0,
                power_nap_minutes INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            );
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_WASTE_OF_TIME (
                date TEXT PRIMARY KEY,
                screen_time_minutes INTEGER NOT NULL DEFAULT 0,
                others_minutes INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            );
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTuitionTables(db)
        }
        if (oldVersion < 3) {
            createSleepAndWasteTables(db)
        }
        if (oldVersion < 4) {
            // Event Tracker: tuitions become one event kind; payments can carry an amount.
            addColumnIfMissing(db, TABLE_TUITIONS, "kind", "TEXT NOT NULL DEFAULT 'tuition'")
            addColumnIfMissing(db, TABLE_TUITION_PAYMENTS, "amount", "INTEGER")
        }
    }

    private fun addColumnIfMissing(
        db: SQLiteDatabase,
        table: String,
        column: String,
        definition: String
    ) {
        var exists = false
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && cursor.getString(nameIndex) == column) {
                    exists = true
                    break
                }
            }
        }
        if (!exists) {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
        }
    }
}
