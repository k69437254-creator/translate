package com.aram.pslink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationCustomizationTest {
    @Test fun parsesUserGlossaryAndSortsLongPhrasesFirst() {
        val entries = TranslationCustomization.parseGlossary(
            "# comment\ncar => سيارة\npolice car => سيارة شرطة\ninvalid line\n",
        )
        assertEquals(listOf("police car" to "سيارة شرطة", "car" to "سيارة"), entries)
    }

    @Test fun mlKitProtectsProfileAndUserTermsThenRestoresExactArabic() {
        val prepared = TranslationCustomization.prepareForMlKitTokens(
            "Get out of here, police car!",
            "gta6_gritty",
            true,
            "police car => دورية الشرطة",
        )
        assertTrue(prepared.protectedText.contains("ZXQPSLINKTOKEN"))
        assertTrue(prepared.replacements.values.contains("انقلع من هنا"))
        assertTrue(prepared.replacements.values.contains("دورية الشرطة"))
        val simulatedMlKit = "${prepared.protectedText} translated"
        val restored = TranslationCustomization.restoreMlKitTokens(simulatedMlKit, prepared)
        assertTrue(restored.contains("انقلع من هنا"))
        assertTrue(restored.contains("دورية الشرطة"))
    }

    @Test fun mlKitFailsClosedIfATechnicalMarkerIsDropped() {
        val prepared = TranslationCustomization.prepareForMlKitTokens(
            "Hello {PLAYER_NAME}", "gta6_fusha", true, "",
        )
        val thrown = runCatching {
            TranslationCustomization.restoreMlKitTokens("Hello", prepared)
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test fun mlKitProfilesChangeRealPhraseRenderings() {
        val fusha = TranslationCustomization.prepareForMlKitTokens("Get out of here", "gta6_fusha", true, "")
        val gritty = TranslationCustomization.prepareForMlKitTokens("Get out of here", "gta6_gritty", true, "")
        val cinematic = TranslationCustomization.prepareForMlKitTokens("Get out of here", "cinematic", true, "")
        val literal = TranslationCustomization.prepareForMlKitTokens("Get out of here", "literal_review", true, "")
        assertTrue(fusha.replacements.values.contains("ابتعد من هنا"))
        assertTrue(gritty.replacements.values.contains("انقلع من هنا"))
        assertTrue(cinematic.replacements.values.contains("غادر هذا المكان"))
        assertTrue(literal.replacements.values.contains("اخرج من هنا"))
    }

    @Test fun userGlossaryOverridesBuiltInProfanityMapping() {
        val prepared = TranslationCustomization.prepareForMlKitTokens(
            "This is bullshit", "gta6_fusha", true, "bullshit => كلام فارغ خاص",
        )
        assertTrue(prepared.replacements.values.contains("كلام فارغ خاص"))
        assertTrue(!prepared.replacements.values.contains("هراء مقزز"))
    }

    @Test fun mlKitPreservesPlaceholdersExactly() {
        val prepared = TranslationCustomization.prepareForMlKitTokens(
            "Hey {PLAYER_NAME}, keep {VEHICLE_NAME}; open [MISSION_ID] now!",
            "gta6_fusha", true, "",
        )
        val restored = TranslationCustomization.restoreMlKitTokens(prepared.protectedText, prepared)
        assertTrue(restored.contains("{PLAYER_NAME}"))
        assertTrue(restored.contains("{VEHICLE_NAME}"))
        assertTrue(restored.contains("[MISSION_ID]"))
    }

    @Test fun profanitySwitchChangesTheActualMlKitReplacement() {
        val strong = TranslationCustomization.prepareForMlKitTokens("That is bullshit", "gta6_fusha", true, "")
        val mild = TranslationCustomization.prepareForMlKitTokens("That is bullshit", "gta6_fusha", false, "")
        assertNotEquals(strong.replacements.values, mild.replacements.values)
        assertTrue(strong.replacements.values.contains("هراء مقزز"))
        assertTrue(mild.replacements.values.contains("كلام فارغ"))
    }

    @Test fun cacheFingerprintSeparatesEnginesAndStyleConfiguration() {
        val qwen = TranslationCustomization.cacheFingerprint("qwen", "qwen-gguf-v1", "gta6_fusha", true, "", "")
        val mlkit = TranslationCustomization.cacheFingerprint("mlkit", "mlkit-en-ar-v1", "gta6_fusha", true, "", "")
        val custom = TranslationCustomization.cacheFingerprint("qwen", "qwen-gguf-v1", "gta6_gritty", true, "", "rough street dialogue")
        assertNotEquals(qwen, mlkit)
        assertNotEquals(qwen, custom)
    }

    @Test fun glossaryUsesLatestCaseInsensitiveUserEntry() {
        val entries = TranslationCustomization.parseGlossary(
            "Police Car => سيارة شرطة\npolice car => دورية الشرطة\n",
        )
        assertEquals(listOf("police car" to "دورية الشرطة"), entries)
    }

    @Test fun qwenRestoresExactGlossaryAndPlaceholders() {
        val prepared = TranslationCustomization.prepareForQwenGlossary(
            "Hey {PLAYER_NAME}, get in the police car [VEHICLE_ID]!",
            "police car => دورية الشرطة",
        )
        val restored = TranslationCustomization.restoreProtectedTokens(prepared.protectedText, prepared)
        assertTrue(restored.contains("{PLAYER_NAME}"))
        assertTrue(restored.contains("دورية الشرطة"))
        assertTrue(restored.contains("[VEHICLE_ID]"))
    }

    @Test fun qwenRejectsMissingPlaceholderOrGlossaryMarker() {
        val prepared = TranslationCustomization.prepareForQwenGlossary(
            "Keep {PLAYER_NAME} in the police car", "police car => دورية الشرطة",
        )
        val thrown = runCatching {
            TranslationCustomization.restoreProtectedTokens("Keep {PLAYER_NAME}", prepared)
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test fun qwenPromptContainsCustomInstructionAndGlossary() {
        val prompt = TranslationCustomization.qwenPrompt(
            "Hey, buddy!", "gta6_gritty", true,
            "buddy => يا صاح", "Use sharp but natural dialogue.",
        )
        assertTrue(prompt.contains("buddy => يا صاح"))
        assertTrue(prompt.contains("Use sharp but natural dialogue."))
        assertTrue(prompt.contains("SOURCE_BEGIN"))
    }
}
