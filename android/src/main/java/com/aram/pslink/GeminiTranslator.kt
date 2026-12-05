package com.aram.pslink

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Optional cloud engine. The user supplies their own Gemini API key; no key is shipped in the APK. */
internal object GeminiTranslator {
    private const val MODEL = "gemini-3.5-flash-lite"
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    suspend fun translate(text: String, apiKey: String, profile: String, preserveProfanity: Boolean): String = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isBlank()) error("أدخل مفتاح Gemini الشخصي من الإعدادات أولًا.")
        val instruction = """
            Translate the following American English dialogue into natural Arabic.
            Preserve literary meaning, subtext, character voice, sarcasm, humor, cultural references,
            and the exact intensity of slang, insults, and profanity. Do not censor or soften profanity.
            Use the requested style: $profile.
            Preserve line breaks. Return only the Arabic translation, with no explanation or quotation marks.
            User profanity preservation setting: $preserveProfanity.

            SOURCE:
            $text
        """.trimIndent()
        val body = JSONObject().put("contents", org.json.JSONArray().put(
            JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", instruction)))
        )).put("generationConfig", JSONObject().put("temperature", 0.35).put("maxOutputTokens", 2048))

        val connection = (URL("$ENDPOINT?key=$key").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (connection.responseCode !in 200..299) {
                val message = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                error("فشل Gemini (${connection.responseCode}): ${message ?: "تحقق من المفتاح والحد المجاني"}")
            }
            val result = JSONObject(response).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text").orEmpty().trim()
            if (result.isBlank()) error("أعاد Gemini نتيجة فارغة.")
            result
        } finally {
            connection.disconnect()
        }
    }
}
