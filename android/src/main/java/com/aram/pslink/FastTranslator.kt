package com.aram.pslink

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fast on-device English -> Arabic translator.
 * ML Kit downloads a small language model once; all subsequent translations run locally.
 */
internal object FastTranslator {
    @Volatile
    private var translator: Translator? = null

    private fun client(): Translator {
        return translator ?: synchronized(this) {
            translator ?: Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.ARABIC)
                    .build()
            ).also { translator = it }
        }
    }

    suspend fun prepare() = withContext(Dispatchers.IO) {
        Tasks.await(client().downloadModelIfNeeded(DownloadConditions.Builder().build()))
    }

    suspend fun translate(text: String): String = withContext(Dispatchers.IO) {
        prepare()
        Tasks.await(client().translate(text))
    }

    fun close() {
        translator?.close()
        translator = null
    }
}
