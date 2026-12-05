package com.aram.pslink

/** JNI access to llama.cpp. The model is loaded once and each translation uses a fresh context sequence. */
internal object NativeLlama {
    @Volatile
    var isLoaded: Boolean = false
        private set

    init { System.loadLibrary("pslink-native") }

    private external fun loadModelNative(path: String, contextSize: Int, threadCount: Int): String?
    private external fun translateNative(prompt: String, maxTokens: Int): String
    private external fun cancelTranslationNative()
    private external fun unloadModelNative()

    fun load(path: String, contextSize: Int, threadCount: Int): String? {
        val failure = loadModelNative(path, contextSize, threadCount)
        isLoaded = failure == null
        return failure?.removePrefix("[[PSLINK_ERROR]]")
    }

    fun translate(prompt: String, maxTokens: Int): String {
        val value = translateNative(prompt, maxTokens)
        if (value.startsWith("[[PSLINK_ERROR]]")) throw IllegalStateException(value.removePrefix("[[PSLINK_ERROR]]"))
        return value
    }

    /** Does not wait for the inference mutex; native generation polls this atomic flag. */
    fun cancel() {
        runCatching { cancelTranslationNative() }
    }

    fun unload() {
        if (isLoaded) unloadModelNative()
        isLoaded = false
    }
}
