package com.aram.pslink.translation

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

class TranslationDatabase(context: Context) : SQLiteOpenHelper(
    context,
    "pslink_translation.db",
    null,
    1,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE records (
                id TEXT PRIMARY KEY,
                source_hash TEXT NOT NULL,
                target_ar TEXT,
                status TEXT NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )""".trimIndent(),
        )
        db.execSQL("CREATE INDEX records_status_idx ON records(status)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun isComplete(id: String, source: String): Boolean {
        readableDatabase.query(
            "records",
            arrayOf("source_hash", "status", "target_ar"),
            "id = ?",
            arrayOf(id),
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return false
            return cursor.getString(0) == sha256(source) &&
                cursor.getString(1) == "complete" &&
                !cursor.isNull(2)
        }
    }

    fun save(id: String, source: String, target: String?, status: String, attempts: Int) {
        writableDatabase.execSQL(
            """INSERT OR REPLACE INTO records
                (id, source_hash, target_ar, status, attempts, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)""",
            arrayOf(id, sha256(source), target, status, attempts, System.currentTimeMillis()),
        )
    }

    fun getTarget(id: String, source: String): String? {
        readableDatabase.query(
            "records",
            arrayOf("source_hash", "target_ar", "status"),
            "id = ?",
            arrayOf(id),
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            if (cursor.getString(0) != sha256(source) || cursor.getString(2) != "complete") return null
            return cursor.getString(1)
        }
    }

    fun counts(): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        readableDatabase.rawQuery("SELECT status, COUNT(*) FROM records GROUP BY status", null).use { cursor ->
            while (cursor.moveToNext()) result[cursor.getString(0)] = cursor.getInt(1)
        }
        return result
    }

    companion object {
        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
