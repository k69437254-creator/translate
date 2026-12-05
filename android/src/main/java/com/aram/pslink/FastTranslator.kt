package com.aram.pslink

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** On-device ML Kit translator. The language model is prepared once per process. */
internal object FastTranslator {
    @Volatile private var translator: Translator? = null
    @Volatile private var prepared = false
    private val prepareMutex = Mutex()

    private fun client(): Translator = translator ?: synchronized(this) {
        translator ?: Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.ARABIC)
                .build(),
        ).also { translator = it }
    }

    suspend fun prepare() = withContext(Dispatchers.IO) {
        if (prepared) return@withContext
        prepareMutex.withLock {
            if (!prepared) {
                Tasks.await(client().downloadModelIfNeeded(DownloadConditions.Builder().build()))
                prepared = true
            }
        }
    }

    suspend fun translate(text: String): String = withContext(Dispatchers.IO) {
        require(text.isNotBlank()) { "لا يوجد نص لإرساله إلى محرك ML Kit." }
        prepare()
        Tasks.await(client().translate(text))
    }

    suspend fun translateCustomized(
        text: String,
        profile: String,
        preserveProfanity: Boolean,
        glossary: String,
    ): String = withContext(Dispatchers.IO) {
        require(text.isNotBlank()) { "لا يوجد نص لإرساله إلى محرك ML Kit." }
        prepare()
        val protected = TranslationCustomization.prepareForMlKitTokens(
            text, profile, preserveProfanity, glossary,
        )
        val translated = Tasks.await(client().translate(protected.protectedText))
        TranslationCustomization.restoreMlKitTokens(translated, protected).trim()
    }

    fun close() {
        synchronized(this) {
            translator?.close()
            translator = null
            prepared = false
        }
    }
}
