package com.aram.pslink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {
    @Test fun everyChunkStaysWithinConfiguredCharacterLimit() {
        val source = (1..500).joinToString(" ") { "line$it." }
        val chunks = splitForTranslation(source, 80)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 80 })
    }

    @Test fun paragraphAndSentenceSplitsRetainWordsAndPlaceholders() {
        val source = "Hey, {PLAYER_NAME}! Don't touch [MISSION_ID].\n\nGet outta here."
        val chunks = splitForTranslation(source, 24)
        val tokensBefore = Regex("[A-Za-z0-9_]+|\\{[^}]+}|\\[[^]]+]").findAll(source).map { it.value }.toList()
        val tokensAfter = Regex("[A-Za-z0-9_]+|\\{[^}]+}|\\[[^]]+]").findAll(chunks.joinToString(" ")).map { it.value }.toList()
        assertEquals(tokensBefore, tokensAfter)
    }

    @Test fun emptyTextProducesNoNonemptyWork() {
        assertTrue(splitForTranslation("  \n ").isEmpty())
    }
}
