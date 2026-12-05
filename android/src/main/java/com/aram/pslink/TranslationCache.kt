package com.aram.pslink

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

/** Cache entries are isolated by engine, model revision and the complete style configuration. */
internal class TranslationCache private constructor(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    "pslink_translation_cache.db",
    null,
    DATABASE_VERSION,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE translations (
                source_hash TEXT PRIMARY KEY,
                source_text TEXT NOT NULL,
                profile TEXT NOT NULL,
                preserve_profanity INTEGER NOT NULL,
                engine_id TEXT NOT NULL,
                config_hash TEXT NOT NULL,
                translated_text TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )""".trimIndent(),
        )
        db.execSQL("CREATE INDEX translations_lookup ON translations(source_hash, engine_id, config_hash)")
    }

    /** Old entries did not identify the translation engine; retaining them could return ML Kit text for Qwen. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS translations")
        onCreate(db)
    }

    fun get(
        source: String,
        profile: String,
        preserveProfanity: Boolean,
        engineId: String,
        configHash: String,
    ): String? {
        val hash = hash(source, profile, preserveProfanity, engineId, configHash)
        readableDatabase.query(
            "translations",
            arrayOf("translated_text"),
            "source_hash = ? AND source_text = ? AND profile = ? AND preserve_profanity = ? AND engine_id = ? AND config_hash = ?",
            arrayOf(hash, source, profile, if (preserveProfanity) "1" else "0", engineId, configHash),
            null,
            null,
            null,
            "1",
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getString(0) else null }
    }

    fun save(
        source: String,
        profile: String,
        preserveProfanity: Boolean,
        engineId: String,
        configHash: String,
        translated: String,
    ) {
        val values = ContentValues().apply {
            put("source_hash", hash(source, profile, preserveProfanity, engineId, configHash))
            put("source_text", source)
            put("profile", profile)
            put("preserve_profanity", if (preserveProfanity) 1 else 0)
            put("engine_id", engineId)
            put("config_hash", configHash)
            put("translated_text", translated)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("translations", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun hash(
        source: String,
        profile: String,
        preserveProfanity: Boolean,
        engineId: String,
        configHash: String,
    ): String = MessageDigest.getInstance("SHA-256")
        .digest("$engineId\u0000$configHash\u0000$profile\u0000$preserveProfanity\u0000$source".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        private const val DATABASE_VERSION = 2
        @Volatile private var instance: TranslationCache? = null

        fun get(context: Context): TranslationCache = instance ?: synchronized(this) {
            instance ?: TranslationCache(context).also { instance = it }
        }
    }
}
