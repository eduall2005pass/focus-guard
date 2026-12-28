package com.focusguard.study.filter

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

/**
 * Low-memory SQLite storage for large domain blocklists (1M+ domains) and PIN-protected allowlist.
 * Lives in Device-Protected Storage (DE) so blocking works immediately on boot.
 */
class BlocklistDatabaseHelper(context: Context) : SQLiteOpenHelper(
    resolveDeviceProtectedContext(context),
    DB_NAME,
    null,
    DB_VERSION
) {
    companion object {
        private const val TAG = "FocusGuard_BlocklistDB"
        private const val DB_NAME = "focus_guard_blocklist.db"
        private const val DB_VERSION = 2

        const val TABLE_SOURCES = "filter_sources"
        const val TABLE_DOMAINS = "blocked_domains"
        const val TABLE_ALLOWLIST = "allowlist_domains"

        const val COL_SOURCE_ID = "id"
        const val COL_SOURCE_NAME = "name"
        const val COL_SOURCE_URL = "url"
        const val COL_SOURCE_BUILTIN = "is_builtin"
        const val COL_SOURCE_ENABLED = "enabled"
        const val COL_SOURCE_COUNT = "domain_count"
        const val COL_SOURCE_UPDATED = "last_updated"
        const val COL_SOURCE_ERROR = "last_error"

        const val COL_DOMAIN = "domain"
        const val COL_DOMAIN_SOURCE_ID = "source_id"

        private fun resolveDeviceProtectedContext(context: Context): Context {
            val appCtx = context.applicationContext ?: context
            return try {
                appCtx.createDeviceProtectedStorageContext()
            } catch (_: Exception) {
                appCtx
            }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            db.enableWriteAheadLogging()
        } catch (e: Exception) {
            Log.w(TAG, "WAL enable notice: ${e.message}")
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SOURCES (
                $COL_SOURCE_ID TEXT PRIMARY KEY,
                $COL_SOURCE_NAME TEXT NOT NULL,
                $COL_SOURCE_URL TEXT NOT NULL,
                $COL_SOURCE_BUILTIN INTEGER NOT NULL DEFAULT 0,
                $COL_SOURCE_ENABLED INTEGER NOT NULL DEFAULT 1,
                $COL_SOURCE_COUNT INTEGER NOT NULL DEFAULT 0,
                $COL_SOURCE_UPDATED INTEGER NOT NULL DEFAULT 0,
                $COL_SOURCE_ERROR TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_DOMAINS (
                $COL_DOMAIN TEXT NOT NULL,
                $COL_DOMAIN_SOURCE_ID TEXT NOT NULL,
                PRIMARY KEY ($COL_DOMAIN_SOURCE_ID, $COL_DOMAIN)
            ) WITHOUT ROWID
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_blocked_domains_domain ON $TABLE_DOMAINS($COL_DOMAIN)"
        )
        createAllowlistTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createAllowlistTable(db)
        }
    }

    private fun createAllowlistTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_ALLOWLIST (
                $COL_DOMAIN TEXT PRIMARY KEY
            ) WITHOUT ROWID
            """.trimIndent()
        )
    }
}
