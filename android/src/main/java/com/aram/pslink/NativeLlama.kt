package com.aram.pslink

import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicLong

/** Serialized JNI lifecycle. Cancellation never waits for the inference monitor. */
internal object NativeLlama {
    @Volatile
    var isLoaded: Boolean = false
        private set

    private val cancellationGeneration = AtomicLong(0)

    init { System.loadLibrary("pslink-native") }

    private external fun loadModelNative(path: String, contextSize: Int, threadCount: Int, gpuLayers: Int): String?
    private external fun translateNative(prompt: String, maxTokens: Int, expectedCancellationGeneration: Long): String
    private external fun cancelTranslationNative(newCancellationGeneration: Long)
    private external fun unloadModelNative()

    fun load(path: String, contextSize: Int, threadCount: Int, gpuLayers: Int = 0): String? = synchronized(this) {
        if (isLoaded) return@synchronized null
        val failure = try {
            loadModelNative(path, contextSize, threadCount, gpuLayers)
        } catch (oom: OutOfMemoryError) {
            "نفدت الذاكرة أثناء تحميل النموذج."
        } catch (error: Exception) {
            error.localizedMessage ?: "تعذّر تحميل النموذج عبر JNI."
        }
        isLoaded = failure == null
        if (failure != null) runCatching { unloadModelNative() }
        failure?.removePrefix("[[PSLINK_ERROR]]")
    }

    fun translate(prompt: String, maxTokens: Int): String = synchronized(this) {
        if (!isLoaded) throw IllegalStateException("حمّل نموذج الترجمة أولًا.")
        val generation = cancellationGeneration.get()
        val value = try {
            translateNative(prompt, maxTokens, generation)
        } catch (oom: OutOfMemoryError) {
            throw IllegalStateException("نفدت الذاكرة أثناء الترجمة. قصّر النص وأغلق التطبيقات الأخرى.", oom)
        } catch (error: Exception) {
            throw IllegalStateException(error.localizedMessage ?: "تعذّر تشغيل محرك الترجمة.", error)
        }
        if (cancellationGeneration.get() != generation) throw CancellationException("أُلغيت عملية الترجمة.")
        if (value.startsWith("[[PSLINK_ERROR]]")) throw IllegalStateException(value.removePrefix("[[PSLINK_ERROR]]"))
        value
    }

    /** Atomic JNI signal; intentionally does not synchronize with a blocked native inference call. */
    fun cancel() {
        val generation = cancellationGeneration.incrementAndGet()
        runCatching { cancelTranslationNative(generation) }
    }

    fun unload() = synchronized(this) {
        if (isLoaded) unloadModelNative()
        isLoaded = false
    }
}
