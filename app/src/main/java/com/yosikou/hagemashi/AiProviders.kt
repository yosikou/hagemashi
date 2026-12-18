package com.yosikou.hagemashi

import android.content.Context
import kotlin.concurrent.withLock
import org.json.JSONArray
import org.json.JSONObject

// CHATGPT signs in with the ChatGPT account (recommended). The others use the user's own API key.
internal enum class AiProvider(val host: TargetHost?, val keyPage: String?) {
    CHATGPT(null, null),
    OPENAI_API(TargetHost.API, "https://platform.openai.com/api-keys"),
    ANTHROPIC(TargetHost.ANTHROPIC, "https://console.anthropic.com/settings/keys"),
    GEMINI(TargetHost.GEMINI, "https://aistudio.google.com/apikey")
}
// API-key destinations are hidden in public builds until their providers' terms clearly allow consumer use
// (OpenAI, Anthropic and Gemini API terms address businesses and developers; Gemini restricts unpaid use and some regions).
internal const val API_PROVIDERS_ENABLED = false
internal val apiProviders = listOf(AiProvider.OPENAI_API, AiProvider.ANTHROPIC, AiProvider.GEMINI)
internal fun validApiModel(value: String): Boolean = value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}"))
internal fun validApiKey(value: String): Boolean = value.length in 8..512 && value.all { it.code in 0x21..0x7e }

// Keys live only on this device, encrypted with the Android Keystore, outside backups and app data restores.
internal class ApiKeyStore(private val storage: CredentialStorage) {
    constructor(context: Context) : this(CredentialVault(context.applicationContext, "api-keys.v1", "hagemashi.apikeys.v1"))
    fun key(provider: AiProvider): String? = synchronized(lock) { storage.read().optJSONObject("keys")?.optString(provider.name)?.takeIf { validApiKey(it) } }
    fun providers(): Set<AiProvider> = synchronized(lock) {
        val keys = runCatching { storage.read().optJSONObject("keys") }.getOrNull() ?: return emptySet()
        apiProviders.filter { keys.optString(it.name).let(::validApiKey) }.toSet()
    }
    fun save(provider: AiProvider, key: String) = synchronized(lock) {
        require(provider != AiProvider.CHATGPT && validApiKey(key))
        val root = storage.read()
        root.put("keys", (root.optJSONObject("keys") ?: JSONObject()).put(provider.name, key))
        storage.write(root)
    }
    fun remove(provider: AiProvider) = synchronized(lock) {
        val root = storage.read()
        root.optJSONObject("keys")?.remove(provider.name)
        storage.write(root)
    }
    companion object { private val lock = Any() }
}

internal fun providerHeaders(provider: AiProvider, key: String): Map<String, String> = when (provider) {
    AiProvider.ANTHROPIC -> mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")
    AiProvider.GEMINI -> mapOf("x-goog-api-key" to key)
    AiProvider.OPENAI_API -> mapOf("Authorization" to "Bearer $key")
    AiProvider.CHATGPT -> error("not an API key destination")
}

// Text-generation models only, newest first. The recommended model is placed first.
internal fun parseProviderModels(provider: AiProvider, json: JSONObject): List<Model> {
    fun objects(array: JSONArray?) = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
    val excluded = Regex("(?i)audio|realtime|transcribe|tts|speech|search|image|vision-preview|embedding|moderation|dall-e|whisper|codex|instruct|computer-use|live|veo|imagen|aqa|learnlm|gemma")
    val models = when (provider) {
        AiProvider.OPENAI_API -> objects(json.optJSONArray("data")).filter { it.optString("id").startsWith("gpt-") }
            .sortedByDescending { it.optLong("created") }.map { Model(it.getString("id"), it.getString("id")) }
        AiProvider.ANTHROPIC -> objects(json.optJSONArray("data")).filter { it.optString("id").startsWith("claude-") }
            .map { Model(it.getString("id"), it.optString("display_name").ifBlank { it.getString("id") }) }
        AiProvider.GEMINI -> objects(json.optJSONArray("models")).filter { m ->
            val methods = m.optJSONArray("supportedGenerationMethods")
            m.optString("name").startsWith("models/gemini-") && (0 until (methods?.length() ?: 0)).any { methods?.optString(it) == "generateContent" }
        }.map { Model(it.getString("name").removePrefix("models/"), it.optString("displayName").ifBlank { it.getString("name").removePrefix("models/") }) }
            .sortedByDescending { versionOf(it.slug) }
        AiProvider.CHATGPT -> emptyList()
    }.filter { validApiModel(it.slug) && !excluded.containsMatchIn(it.slug) }.distinctBy { it.slug }.take(100)
    val recommended = when (provider) {
        AiProvider.OPENAI_API -> models.firstOrNull { it.slug.contains("-mini") && !it.slug.contains("nano") && !it.slug.contains("preview") }
        AiProvider.ANTHROPIC -> models.firstOrNull { it.slug.contains("sonnet") }
        AiProvider.GEMINI -> models.firstOrNull { it.slug.contains("flash") && !it.slug.contains("lite") && !it.slug.contains("preview") && !it.slug.contains("exp") && !it.slug.contains("thinking") }
        AiProvider.CHATGPT -> null
    } ?: models.firstOrNull()
    return listOfNotNull(recommended) + models.filter { it != recommended }
}
private fun versionOf(slug: String): Double = Regex("gemini-([0-9]+(?:\\.[0-9]+)?)").find(slug)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

internal fun providerRequest(provider: AiProvider, model: String, instructions: String, input: String): JSONObject = when (provider) {
    AiProvider.ANTHROPIC -> JSONObject().put("model", model).put("max_tokens", 2048).put("system", instructions)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", input)))
    AiProvider.GEMINI -> JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", input)))))
    AiProvider.OPENAI_API -> generationRequest(model, instructions, input)
    AiProvider.CHATGPT -> error("not an API key destination")
}

// Only a complete, non-blank answer counts. Partial or refused answers are never shown.
internal fun providerAnswer(provider: AiProvider, json: JSONObject): String {
    val text = when (provider) {
        AiProvider.ANTHROPIC -> {
            if (json.optString("stop_reason") in setOf("refusal", "max_tokens")) throw Problem(Failure.PROTOCOL)
            val content = json.optJSONArray("content") ?: throw Problem(Failure.PROTOCOL)
            (0 until content.length()).mapNotNull { content.optJSONObject(it) }.filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
        }
        AiProvider.GEMINI -> {
            val candidate = json.optJSONArray("candidates")?.optJSONObject(0) ?: throw Problem(Failure.PROTOCOL)
            if (candidate.optString("finishReason").let { it.isNotEmpty() && it != "STOP" }) throw Problem(Failure.PROTOCOL)
            val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: throw Problem(Failure.PROTOCOL)
            (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
        }
        else -> throw Problem(Failure.PROTOCOL)
    }
    if (text.isBlank() || text.length > 20000) throw Problem(Failure.PROTOCOL)
    return text
}

internal class ApiProviderClient(private val keys: ApiKeyStore, private val http: Http, private val sending: DataSending) {
    constructor(context: Context) : this(ApiKeyStore(context), Http(), DataSending(context))

    // Sends nothing but the key: listing models checks the key before it is saved.
    fun models(provider: AiProvider, key: String, operation: Operation): List<Model> = operation.step(Stage.MODELS) {
        require(provider != AiProvider.CHATGPT && validApiKey(key))
        val url = when (provider) {
            AiProvider.OPENAI_API -> "$RESOURCE/models"
            AiProvider.ANTHROPIC -> "https://api.anthropic.com/v1/models?limit=100"
            AiProvider.GEMINI -> "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200"
            AiProvider.CHATGPT -> error("unreachable")
        }
        parseProviderModels(provider, http.keyedJson(url, providerHeaders(provider, key), operation))
    }

    fun generate(provider: AiProvider, model: String, instructions: String, input: String, operation: Operation,
        beforeRequest: () -> Unit = {}, kind: GenerationKind = GenerationKind.MANUAL, expectedVersion: Long? = null): String = AiExecution.lock.withLock {
        sending.check(kind, expectedVersion, provider)
        if (!validApiModel(model)) throw Problem(Failure.POLICY)
        val key = keys.key(provider) ?: throw Problem(Failure.EXPIRED)
        operation.step(Stage.GENERATION) {
            beforeRequest()
            val send: ((() -> Unit) -> Unit) = { write -> sending.write(kind, operation, expectedVersion, provider, write) }
            when (provider) {
                AiProvider.OPENAI_API -> http.generate(generationRequest(model, instructions, input), key, operation, send)
                AiProvider.ANTHROPIC -> providerAnswer(provider, http.keyedGenerate("https://api.anthropic.com/v1/messages",
                    providerRequest(provider, model, instructions, input), providerHeaders(provider, key), operation, send))
                AiProvider.GEMINI -> providerAnswer(provider, http.keyedGenerate("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                    providerRequest(provider, model, instructions, input), providerHeaders(provider, key), operation, send))
                AiProvider.CHATGPT -> throw Problem(Failure.PROTOCOL)
            }
        }
    }
}

// One entry point for automatic generation, whichever destination is chosen.
internal fun generateWith(context: Context, cfg: AppSettings, model: String, instructions: String, input: String, operation: Operation,
    beforeRequest: () -> Unit, kind: GenerationKind, expectedVersion: Long?): String =
    if (cfg.provider == AiProvider.CHATGPT) ConnectionRepository(context).generate(model, instructions, input, operation, beforeRequest, kind, expectedVersion)
    else ApiProviderClient(context).generate(cfg.provider, model, instructions, input, operation, beforeRequest, kind, expectedVersion)
