package com.yosikou.hagemashi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AiProvidersTest {
    @Test fun recommendedModelComesFirstAndNonTextModelsAreDropped() {
        val openai = JSONObject("""{"data":[{"id":"gpt-5-nano","created":30},{"id":"gpt-5-mini","created":20},{"id":"gpt-5","created":10},{"id":"gpt-4o-audio-preview","created":40},{"id":"dall-e-3","created":50}]}""")
        assertEquals(listOf("gpt-5-mini", "gpt-5-nano", "gpt-5"), parseProviderModels(AiProvider.OPENAI_API, openai).map { it.slug })
        val anthropic = JSONObject("""{"data":[{"id":"claude-opus-5-5","display_name":"Opus"},{"id":"claude-sonnet-5-5","display_name":"Sonnet"}]}""")
        assertEquals("claude-sonnet-5-5", parseProviderModels(AiProvider.ANTHROPIC, anthropic).first().slug)
        val gemini = JSONObject("""{"models":[
            {"name":"models/gemini-2.5-flash-lite","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3.0-flash-preview","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-2.5-flash","displayName":"Flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent"]},
            {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]}]}""")
        val models = parseProviderModels(AiProvider.GEMINI, gemini)
        assertEquals("gemini-2.5-flash", models.first().slug)
        assertFalse(models.any { it.slug.contains("embedding") })
    }

    @Test fun answersMustBeCompleteText() {
        val ok = JSONObject("""{"stop_reason":"end_turn","content":[{"type":"text","text":"hello"}]}""")
        assertEquals("hello", providerAnswer(AiProvider.ANTHROPIC, ok))
        for (bad in listOf("""{"stop_reason":"max_tokens","content":[{"type":"text","text":"cut"}]}""", """{"stop_reason":"refusal","content":[]}""", """{"content":[{"type":"text","text":" "}]}"""))
            assertEquals(Failure.PROTOCOL, assertThrows(Problem::class.java) { providerAnswer(AiProvider.ANTHROPIC, JSONObject(bad)) }.kind)
        val gemini = JSONObject("""{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"thinking","thought":true},{"text":"hi"}]}}]}""")
        assertEquals("hi", providerAnswer(AiProvider.GEMINI, gemini))
        val safety = JSONObject("""{"candidates":[{"finishReason":"SAFETY","content":{"parts":[{"text":"x"}]}}]}""")
        assertThrows(Problem::class.java) { providerAnswer(AiProvider.GEMINI, safety) }
    }

    @Test fun requestsKeepInstructionsSeparateFromInput() {
        val a = providerRequest(AiProvider.ANTHROPIC, "claude-sonnet-5-5", "rules", "data")
        assertEquals("rules", a.getString("system"))
        assertEquals("data", a.getJSONArray("messages").getJSONObject(0).getString("content"))
        val g = providerRequest(AiProvider.GEMINI, "gemini-2.5-flash", "rules", "data")
        assertEquals("rules", g.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        assertFalse(g.has("model"))
    }

    @Test fun keysAndModelsAreValidated() {
        assertTrue(validApiKey("sk-abcdefgh"))
        assertFalse(validApiKey("short"))
        assertFalse(validApiKey("sk-abc\ndefgh"))
        assertFalse(validApiKey("sk-abc defgh"))
        assertTrue(validApiModel("gemini-2.5-flash"))
        assertFalse(validApiModel("../models"))
        assertFalse(validApiModel("a/b"))
        assertEquals(mapOf("x-goog-api-key" to "k"), providerHeaders(AiProvider.GEMINI, "k"))
    }

    @Test fun consentIsPerDestination() {
        val accepted = consentDecision(AppSettings(personas = listOf(Persona("friend", "friend", "prompt"))), true)
        assertTrue(hasDataConsent(accepted))
        val switched = accepted.copy(provider = AiProvider.ANTHROPIC)
        assertFalse(hasDataConsent(switched))
        GenerationKind.entries.forEach { assertFalse(canSendData(switched, it)) }
        assertTrue(hasDataConsent(consentDecision(switched, true)))
        assertEquals(AiProvider.ANTHROPIC, consentDecision(switched, true).consentProvider)
    }

    @Test fun activeModelFollowsTheDestination() {
        val cfg = AppSettings(personas = emptyList(), modelId = "chatgpt-model", apiModel = "claude-sonnet-5-5")
        assertEquals("chatgpt-model", activeModel(cfg))
        assertEquals("claude-sonnet-5-5", activeModel(cfg.copy(provider = AiProvider.ANTHROPIC)))
    }

    @Test fun switchingDestinationAlwaysAsksAgain() {
        val accepted = consentDecision(AppSettings(personas = listOf(Persona("friend", "friend", "prompt"))), true).copy(automaticGeneration = true)
        val gemini = switchProvider(accepted, AiProvider.GEMINI)
        assertFalse(hasDataConsent(gemini)); assertFalse(gemini.automaticGeneration); assertNull(gemini.apiModel)
        val back = switchProvider(gemini, AiProvider.CHATGPT)
        assertFalse(hasDataConsent(back))
        assertSame(accepted, switchProvider(accepted, AiProvider.CHATGPT))
    }

    @Test fun hiddenApiDestinationsFallBackToTheChatGptAccountWithoutConsent() {
        assertFalse(API_PROVIDERS_ENABLED)
        val personas = listOf(Persona("friend", "Friend", "friendly"), Persona("numbers", "Coach", "numbers"), Persona("companion", "Companion", "relaxed"))
        val stored = consentDecision(AppSettings(personas = personas).copy(provider = AiProvider.ANTHROPIC), true)
        val loaded = decodeSettings(encodeSettings(stored), personas)
        assertEquals(AiProvider.CHATGPT, loaded.provider)
        assertFalse(hasDataConsent(loaded))
    }

    @Test fun consentGivenForTheEarlierDataItemsMustBeGivenAgain() {
        val personas = listOf(Persona("friend", "Friend", "friendly"), Persona("numbers", "Coach", "numbers"), Persona("companion", "Companion", "relaxed"))
        val old = consentDecision(AppSettings(personas = personas), true).copy(consentControlsVersion = 1, consentAcceptedVersion = 1, consentShownVersion = 1, automaticGeneration = true)
        val loaded = migrateDataConsent(decodeSettings(encodeSettings(old), personas))
        assertFalse(hasDataConsent(loaded))
        assertFalse(loaded.automaticGeneration)
        assertNotEquals(DATA_CONSENT_VERSION, loaded.consentShownVersion)
    }
}
