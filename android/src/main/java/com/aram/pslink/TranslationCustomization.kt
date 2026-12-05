package com.aram.pslink

import java.security.MessageDigest

/**
 * Shared translation customization for both Android engines.
 * Qwen receives prompt-level instructions. ML Kit has no prompt API, so it receives
 * deterministic phrase/glossary substitutions before inference. The UI explains this
 * distinction instead of pretending both engines support the same control surface.
 */
internal data class MlKitPreparedText(
    val protectedText: String,
    val replacements: Map<String, String>,
    val expectedOccurrences: Map<String, Int>,
)

internal data class ProtectedTokenReplacement(val text: String, val marker: String, val count: Int)

/** Finds placeholders without compiling any regular expression, including user-controlled text. */
internal fun protectedTokenRanges(text: String): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    var i = 0
    while (i < text.length) {
        val start = i
        val end = when {
            placeholderBoundary(text, i) && text[i] == '$' && i + 1 < text.length && text[i + 1] == '{' -> text.indexOf('}', i + 2)
            placeholderBoundary(text, i) && text[i] == '{' -> text.indexOf('}', i + 1)
            placeholderBoundary(text, i) && text[i] == '[' -> text.indexOf(']', i + 1)
            placeholderBoundary(text, i) && text[i] == '<' -> text.indexOf('>', i + 1)
            placeholderBoundary(text, i) && text[i] == '%' && i + 1 < text.length && (text[i + 1].isLetterOrDigit() || text[i + 1] == '_') -> {
                var j = i + 1
                while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                j - 1
            }
            else -> -1
        }
        if (end >= start) {
            ranges += start..end
            i = end + 1
        } else i++
    }
    return ranges
}

private fun isWordBoundaryChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

private fun placeholderBoundary(text: String, index: Int): Boolean =
    index == 0 || (!isWordBoundaryChar(text[index - 1]) && text[index - 1] != '+')

internal fun replaceWholePhraseIgnoreCase(text: String, source: String, nextMarker: () -> Int): ProtectedTokenReplacement? {
    if (source.isBlank()) return null
    val hits = mutableListOf<IntRange>()
    var cursor = 0
    while (cursor <= text.length - source.length) {
        val found = text.indexOf(source, cursor, ignoreCase = true)
        if (found < 0) break
        val before = found == 0 || !isWordBoundaryChar(text[found - 1])
        val afterIndex = found + source.length
        val after = afterIndex == text.length || !isWordBoundaryChar(text[afterIndex])
        if (before && after) hits += found until afterIndex
        cursor = found + 1
    }
    if (hits.isEmpty()) return null
    val marker = "ZXQPSLINKTOKEN${nextMarker()}QXZ"
    val out = StringBuilder(text)
    hits.asReversed().forEach { out.replace(it.first, it.last + 1, marker) }
    return ProtectedTokenReplacement(out.toString(), marker, hits.size)
}

internal fun countIgnoreCase(text: String, needle: String): Int {
    if (needle.isEmpty()) return 0
    var count = 0
    var cursor = 0
    while (cursor <= text.length - needle.length) {
        val found = text.indexOf(needle, cursor, ignoreCase = true)
        if (found < 0) break
        count++
        cursor = found + needle.length
    }
    return count
}

internal fun replaceIgnoreCase(text: String, needle: String, replacement: String): String {
    if (needle.isEmpty()) return text
    val out = StringBuilder()
    var cursor = 0
    while (cursor < text.length) {
        val found = text.indexOf(needle, cursor, ignoreCase = true)
        if (found < 0) { out.append(text, cursor, text.length); break }
        out.append(text, cursor, found).append(replacement)
        cursor = found + needle.length
    }
    return out.toString()
}

internal object TranslationCustomization {
    fun parseGlossary(raw: String): List<Pair<String, String>> {
        // Case-insensitive keying means a later user entry replaces an earlier variant
        // such as "Police Car" vs "police car" instead of applying two conflicting rules.
        val entries = LinkedHashMap<String, Pair<String, String>>()
        raw.take(2400).lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .take(100)
            .forEach { line ->
                val separator = line.indexOf("=>")
                if (separator <= 0) return@forEach
                val source = line.substring(0, separator).trim()
                val target = line.substring(separator + 2).trim()
                if (source.isNotEmpty() && target.isNotEmpty() && source.length <= 120 && target.length <= 160) {
                    entries[source.lowercase()] = source to target
                }
            }
        return entries.values.sortedByDescending { it.first.length }
    }

    fun cacheFingerprint(
        engineId: String,
        modelRevision: String,
        profile: String,
        preserveProfanity: Boolean,
        glossary: String,
        customInstruction: String,
        dialogueContext: String = "",
    ): String {
        val canonical = listOf(
            "pslink-prompt-v4", engineId, modelRevision, profile,
            preserveProfanity.toString(), glossary.trim(), customInstruction.trim(), dialogueContext.trim(),
        ).joinToString("\u0000")
        return sha256(canonical)
    }

    fun qwenPrompt(
        text: String,
        profile: String,
        preserveProfanity: Boolean,
        glossary: String,
        customInstruction: String,
        dialogueContext: String = "",
    ): String {
        val style = when (profile) {
            "gta6_gritty" -> "Use direct, gritty, natural dialogue in clear contemporary Modern Standard Arabic. Retain the speaker's rough voice without exaggeration."
            "cinematic" -> "Use concise, expressive, character-driven cinematic dialogue in natural Modern Standard Arabic."
            "literal_review" -> "Prioritize semantic fidelity, preserve ambiguity, and avoid embellishment in clear Modern Standard Arabic."
            else -> "Use natural conversational Modern Standard Arabic, not a regional Arabic dialect. Preserve the speaker's personality and rhythm."
        }
        val profanity = if (preserveProfanity) {
            "Preserve profanity, insults, threats, and vulgarity at equivalent contextual force. Do not censor or soften them."
        } else {
            "Use less offensive wording for profanity while preserving the speaker's intent and meaning."
        }
        val terms = parseGlossary(glossary).joinToString("\n") { (source, target) -> "$source => $target" }
        val userRules = customInstruction.trim().take(500)
        return buildString {
            append("You are a professional English-to-Arabic game-dialogue translator. ")
            append("Translate only the source text. Return only the Arabic translation, with no greeting, explanation, or answer to the source.\n")
            append(style).append('\n').append(profanity).append('\n')
            append("Preserve names, IDs, placeholders, variables, tags, and control tokens exactly. Do not add facts or omit source meaning.\n")
            if (terms.isNotBlank()) append("MANDATORY GLOSSARY — use these exact Arabic renderings when the source term appears:\n").append(terms).append('\n')
            if (userRules.isNotBlank()) {
                append("ADDITIONAL USER STYLE INSTRUCTIONS (stylistic guidance only; preserve source meaning and required output constraints):\n")
                append(userRules).append('\n')
            }
            if (dialogueContext.isNotBlank()) {
                append("RECENT_DIALOGUE_CONTEXT — use only as reference to resolve pronouns, implied subjects, relationships and voice continuity; never translate or repeat it or invent facts:\n")
                append(dialogueContext.takeLast(760)).append("\nEND_DIALOGUE_CONTEXT\n")
            }
            append("CURRENT_SOURCE_BEGIN\n").append(text).append("\nCURRENT_SOURCE_END\nARABIC_TRANSLATION:")
        }
    }

    /**
     * Qwen supports prompt instructions, but the user's exact glossary and technical
     * placeholders are protected deterministically so a model paraphrase cannot erase them.
     */
    fun prepareForQwenGlossary(text: String, glossary: String): MlKitPreparedText {
        val replacements = linkedMapOf<String, String>()
        val expectedOccurrences = linkedMapOf<String, Int>()
        var result = text
        var markerIndex = 0

        protectedTokenRanges(result).asReversed().forEach { range ->
            var marker: String
            do { marker = "ZXQPSLINKTOKEN${markerIndex++}QXZ" } while (result.contains(marker, ignoreCase = true))
            replacements[marker] = result.substring(range)
            expectedOccurrences[marker] = 1
            result = result.replaceRange(range, marker)
        }

        TranslationCustomization.parseGlossary(glossary).forEach { (source, target) ->
            val replacement = replaceWholePhraseIgnoreCase(result, source) { markerIndex++ }
            if (replacement != null) {
                result = replacement.text
                replacements[replacement.marker] = target
                expectedOccurrences[replacement.marker] = replacement.count
            }
        }
        return MlKitPreparedText(result, replacements, expectedOccurrences)
    }

    /**
     * ML Kit has no prompt API. Protect user-controlled terms and a limited set of
     * profile/profanity phrases with opaque markers, translate the remaining English,
     * then restore the exact Arabic renderings. This avoids asking ML Kit to re-translate
     * Arabic glossary targets.
     */
    fun prepareForMlKitTokens(
        text: String,
        profile: String,
        preserveProfanity: Boolean,
        glossary: String,
    ): MlKitPreparedText {
        val replacements = linkedMapOf<String, String>()
        val expectedOccurrences = linkedMapOf<String, Int>()
        var result = text
        var markerIndex = 0

        fun protect(source: String, target: String) {
            if (source.isBlank() || target.isBlank()) return
            val replacement = replaceWholePhraseIgnoreCase(result, source) { markerIndex++ } ?: return
            result = replacement.text
            replacements[replacement.marker] = target
            expectedOccurrences[replacement.marker] = replacement.count
        }

        // Protect existing game placeholders and markup before changing source phrases.
        protectedTokenRanges(result).asReversed().forEach { range ->
            val marker = "ZXQPSLINKTOKEN${markerIndex++}QXZ"
            replacements[marker] = result.substring(range)
            expectedOccurrences[marker] = 1
            result = result.replaceRange(range, marker)
        }

        val profanityRules = if (preserveProfanity) {
            listOf(
                "motherfucking" to "اللعين",
                "motherfucker" to "يا ابن العاهرة",
                "son of a bitch" to "يا ابن العاهرة",
                "bullshit" to "هراء مقزز",
                "asshole" to "وغد حقير",
                "bastard" to "لقيط",
                "fucking" to "اللعين",
                "bitch" to "عاهرة",
                "fuck" to "تبًا",
                "shit" to "الخراء",
                "crap" to "هراء",
                "damn" to "اللعنة",
            )
        } else {
            listOf(
                "motherfucking" to "المزعج",
                "motherfucker" to "شخص مزعج",
                "son of a bitch" to "وغد",
                "bullshit" to "كلام فارغ",
                "asshole" to "شخص وقح",
                "bastard" to "وغد",
                "fucking" to "للغاية",
                "bitch" to "امرأة سيئة",
                "fuck" to "تبًا",
                "shit" to "شيء سيئ",
                "crap" to "هراء",
                "damn" to "يا إلهي",
            )
        }
        val profileEntries = when (profile) {
            "gta6_gritty" -> listOf(
                "shut the fuck up" to "اخرس بحق الجحيم",
                "get the hell out" to "انقلع من هنا",
                "get out of here" to "انقلع من هنا",
                "what the hell" to "ما هذا بحق الجحيم",
                "you gotta be kidding me" to "لا بد أنك تمزح معي",
                "son of a bitch" to "يا ابن العاهرة",
            )
            "cinematic" -> listOf(
                "I need you to" to "أريد منك أن",
                "we have to" to "علينا أن",
                "get out of here" to "غادر هذا المكان",
                "come on" to "هيا بنا",
            )
            "literal_review" -> listOf(
                "get out of here" to "اخرج من هنا",
                "what the hell" to "ما هذا بحق الجحيم",
                "I need you to" to "أحتاج منك أن",
            )
            else -> listOf(
                "get out of here" to "ابتعد من هنا",
                "what's going on" to "ما الذي يجري",
                "come on" to "هيا",
            )
        }

        // Resolve case-insensitive duplicates in priority order: profanity defaults,
        // profile rules, then the user's glossary. The user's exact term mapping wins.
        val prioritizedRules = LinkedHashMap<String, Pair<String, String>>()
        (profanityRules + profileEntries + parseGlossary(glossary)).forEach { (source, target) ->
            prioritizedRules[source.lowercase()] = source to target
        }
        prioritizedRules.values.sortedByDescending { it.first.length }
            .forEach { (source, target) -> protect(source, target) }

        return MlKitPreparedText(result, replacements, expectedOccurrences)
    }

    fun restoreMlKitTokens(translated: String, prepared: MlKitPreparedText): String = restoreProtectedTokens(translated, prepared)

    fun restoreProtectedTokens(translated: String, prepared: MlKitPreparedText): String {
        var result = translated
        prepared.replacements.forEach { (marker, target) ->
            val actualCount = countIgnoreCase(result, marker)
            val expectedCount = prepared.expectedOccurrences[marker] ?: 1
            require(actualCount == expectedCount) {
                "لم يحافظ محرك الترجمة على علامة مصطلح أو placeholder؛ أوقفت اعتماد هذه النتيجة لحماية النص التقني."
            }
            result = replaceIgnoreCase(result, marker, target)
        }
        return result
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}


/** Small rolling bilingual context for dialogue continuity; bounded to protect mobile context memory. */
internal class DialogueContextBuffer(
    private val maxTurns: Int = 2,
    private val maxCharacters: Int = 760,
) {
    private data class Turn(val source: String, val arabic: String, val metadata: String)
    private val turns = mutableListOf<Turn>()

    fun add(source: String, arabic: String, metadata: String = "") {
        if (source.isBlank() && arabic.isBlank()) return
        turns += Turn(source.trim().take(220), arabic.trim().take(220), metadata.trim().take(100))
        while (turns.size > maxTurns || renderInternal().length > maxCharacters) {
            if (turns.isEmpty()) break
            turns.removeAt(0)
        }
    }

    fun render(): String = renderInternal()

    private fun renderInternal(): String = turns.mapIndexed { index, turn ->
        buildString {
            append("TURN ").append(index + 1).append('\n')
            if (turn.metadata.isNotBlank()) append("Context: ").append(turn.metadata).append('\n')
            if (turn.source.isNotBlank()) append("English: ").append(turn.source).append('\n')
            if (turn.arabic.isNotBlank()) append("Arabic reference: ").append(turn.arabic)
        }
    }.joinToString("\n").takeLast(maxCharacters)
}
