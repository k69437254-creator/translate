package com.aram.pslink.translation

import org.json.JSONObject

object TranslationProfiles {
    val names = listOf(
        "gta6_fusha" to "GTA VI Professional",
        "gta6_gritty" to "Street Dialogue",
        "cinematic" to "Cinematic Dialogue",
        "literal_review" to "Faithful Translation",
    )

    fun systemPrompt(profile: String): String = """
        You are PS-Link, a professional offline English-to-Arabic game localization engine.
        Translate into contemporary conversational Modern Standard Arabic only; never use a local Arabic dialect.
        Preserve meaning, emotion, sarcasm, threats, insults, profanity, speaker personality, placeholders, tags,
        variables, IDs, and punctuation. Do not add facts, omit information, or change technical tokens.
        Return only one JSON object with exactly the keys id and target_ar.
        Profile: ${profileRules(profile)}
    """.trimIndent()

    private fun profileRules(profile: String): String = when (profile) {
        "gta6_gritty" -> "Keep street-level directness and equivalent force of vulgarity without exaggeration."
        "cinematic" -> "Use polished, natural, character-driven cinematic dialogue."
        "literal_review" -> "Prioritize close semantic fidelity and preserve source ambiguity."
        else -> "Use natural modern Fusha dialogue with credible rhythm and equivalent emotional force."
    }

    fun userPrompt(id: String, source: String, previous: String?, next: String?): String {
        val item = JSONObject()
            .put("id", id)
            .put("source_text", source)
        if (!previous.isNullOrBlank()) item.put("previous_context", previous)
        if (!next.isNullOrBlank()) item.put("next_context", next)
        return "Translate this single item. Keep id exactly unchanged. INPUT: $item"
    }

    fun parseTarget(raw: String, expectedId: String): String {
        val cleaned = raw.trim().removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        require(start >= 0 && end > start) { "Model output is not a JSON object" }
        val result = JSONObject(cleaned.substring(start, end + 1))
        require(result.optString("id") == expectedId) { "Model returned a different id" }
        return result.optString("target_ar").trim().also {
            require(it.isNotEmpty()) { "Model returned an empty translation" }
        }
    }
}
