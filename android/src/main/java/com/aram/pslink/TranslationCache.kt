package com.aram.pslink

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

/** Small on-device cache keyed by the exact source text and prompt profile. */
internal class TranslationCache private constructor(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "pslink_translation_cache.db", null, 1
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE translations (
                source_hash TEXT PRIMARY KEY,
                source_text TEXT NOT NULL,
                profile TEXT NOT NULL,
                preserve_profanity INTEGER NOT NULL,
                translated_text TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX translations_lookup ON translations(source_hash, profile, preserve_profanity)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun get(source: String, profile: String, preserveProfanity: Boolean): String? {
        val hash = hash(source, profile, preserveProfanity)
        readableDatabase.query(
            "translations", arrayOf("translated_text"),
            "source_hash = ? AND source_text = ? AND profile = ? AND preserve_profanity = ?",
            arrayOf(hash, source, profile, if (preserveProfanity) "1" else "0"),
            null, null, null, "1"
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getString(0) else null }
    }

    fun save(source: String, profile: String, preserveProfanity: Boolean, translated: String) {
        val values = android.content.ContentValues().apply {
            put("source_hash", hash(source, profile, preserveProfanity))
            put("source_text", source)
            put("profile", profile)
            put("preserve_profanity", if (preserveProfanity) 1 else 0)
            put("translated_text", translated)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("translations", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun hash(source: String, profile: String, preserveProfanity: Boolean): String =
        MessageDigest.getInstance("SHA-256")
            .digest("$profile\u0000$preserveProfanity\u0000$source".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        @Volatile private var instance: TranslationCache? = null
        fun get(context: Context): TranslationCache = instance ?: synchronized(this) {
            instance ?: TranslationCache(context).also { instance = it }
        }
    }
}
