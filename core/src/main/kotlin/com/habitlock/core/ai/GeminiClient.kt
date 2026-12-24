package com.habitlock.core.ai

import com.habitlock.core.net.HttpResponse
import com.habitlock.core.net.HttpTransport
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.util.Base64

data class GeminiModel(val id: String, val displayName: String)

/** One piece of the user message sent to the model. */
sealed interface GeminiPart {
    data class Text(val text: String) : GeminiPart

    /** Binary data such as a photo, sent inline (so keep it small). */
    class Inline(val mimeType: String, val data: ByteArray) : GeminiPart
}

/** Keeps [current] if the account still offers it; otherwise picks a fast one with a free tier. */
fun pickModel(available: List<GeminiModel>, current: String): String? {
    if (available.any { it.id == current }) return current
    val usable = available.filterNot { m -> listOf("preview", "exp", "image", "tts", "live", "thinking").any { it in m.id } }
        .ifEmpty { available }
    return usable.lastOrNull { "flash" in it.id && "lite" !in it.id }?.id
        ?: usable.firstOrNull { "flash" in it.id }?.id
        ?: usable.firstOrNull()?.id
}

/**
 * Models to try when [failed] gives no answer, best first. Only plain Flash and Flash-Lite ones: Google offers those
 * for free, and nothing in the API tells which others are. The two kinds alternate, since the newest Flash may be
 * the very model that just failed under another name.
 */
fun fallbackModels(available: List<GeminiModel>, failed: String, limit: Int = 3): List<String> {
    val plain = Regex("""gemini-(\d+(?:\.\d+)?)-flash(-lite)?""")
    val (lite, full) = available.map { it.id }.filter { it != failed }.mapNotNull(plain::matchEntire)
        .sortedByDescending { it.groupValues[1].toDouble() }.partition { it.groupValues[2].isNotEmpty() }
    return (0 until maxOf(lite.size, full.size)).flatMap { listOfNotNull(full.getOrNull(it), lite.getOrNull(it)) }.map { it.value }.take(limit)
}

class GeminiException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { Network, Auth, RateLimited, Server, BadRequest, BadResponse }
}

/** Thin client for the Gemini REST API using the user's own API key. */
class GeminiClient(
    private val http: HttpTransport,
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class ModelsResponse(val models: List<ModelDto> = emptyList(), val nextPageToken: String? = null)

    @Serializable
    private data class ModelDto(
        val name: String,
        val displayName: String? = null,
        val supportedGenerationMethods: List<String> = emptyList(),
    )

    /** Models that can generate text, which also validates the key. */
    suspend fun listModels(apiKey: String): List<GeminiModel> {
        val result = mutableListOf<GeminiModel>()
        var token: String? = null
        do {
            val url = "$baseUrl/models?pageSize=100" + (token?.let { "&pageToken=$it" } ?: "")
            val response = request { http.get(url, headers(apiKey)) }
            val page = parse<ModelsResponse>(response)
            page.models
                .filter { "generateContent" in it.supportedGenerationMethods && it.name.startsWith("models/gemini") }
                .mapTo(result) { GeminiModel(it.name.removePrefix("models/"), it.displayName ?: it.name) }
            token = page.nextPageToken
        } while (token != null)
        return result.sortedBy { it.id }
    }

    /** Asks the model for a JSON object matching [schema] and returns the raw JSON text. */
    suspend fun generateJson(apiKey: String, model: String, system: String, user: List<GeminiPart>, schema: JsonObject): String {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { add(textPart(system)) } }
            putJsonArray("contents") {
                add(buildJsonObject { put("role", "user"); putJsonArray("parts") { user.forEach { add(part(it)) } } })
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("responseSchema", schema)
                put("temperature", 0)
            }
        }
        val response = request { http.post("$baseUrl/models/$model:generateContent", headers(apiKey), body.toString()) }
        val parsed = parse<GenerateResponse>(response)
        return parsed.candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text
            ?: throw GeminiException(GeminiException.Kind.BadResponse, "No text in response")
    }

    @Serializable
    private data class GenerateResponse(val candidates: List<Candidate> = emptyList())

    @Serializable
    private data class Candidate(val content: Content? = null)

    @Serializable
    private data class Content(val parts: List<Part> = emptyList())

    @Serializable
    private data class Part(val text: String? = null)

    private fun textPart(text: String) = buildJsonObject { put("text", text) }

    private fun part(part: GeminiPart): JsonObject = when (part) {
        is GeminiPart.Text -> textPart(part.text)
        is GeminiPart.Inline -> buildJsonObject {
            putJsonObject("inline_data") {
                put("mime_type", part.mimeType)
                put("data", Base64.getEncoder().encodeToString(part.data))
            }
        }
    }

    private fun headers(apiKey: String) = mapOf("x-goog-api-key" to apiKey, "Content-Type" to "application/json")

    private suspend fun request(call: suspend () -> HttpResponse): HttpResponse {
        val response = try {
            call()
        } catch (e: IOException) {
            throw GeminiException(GeminiException.Kind.Network, e.message ?: "Network error", e)
        }
        if (response.status in 200..299) return response
        val kind = when (response.status) {
            401, 403 -> GeminiException.Kind.Auth
            400 -> if ("API key" in response.body) GeminiException.Kind.Auth else GeminiException.Kind.BadRequest
            429 -> GeminiException.Kind.RateLimited
            in 500..599 -> GeminiException.Kind.Server
            else -> GeminiException.Kind.BadRequest
        }
        throw GeminiException(kind, "HTTP ${response.status}: ${response.body.take(300)}")
    }

    private inline fun <reified T> parse(response: HttpResponse): T = try {
        json.decodeFromString<T>(response.body)
    } catch (e: Exception) {
        throw GeminiException(GeminiException.Kind.BadResponse, "Unreadable response", e)
    }

    companion object {
        /** JSON schema (Gemini's OpenAPI subset) for `{ "passed": bool, "feedback": string }`. */
        val verdictSchema: JsonObject = buildJsonObject {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("passed") { put("type", "BOOLEAN") }
                putJsonObject("feedback") { put("type", "STRING") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("passed")); add(JsonPrimitive("feedback")) })
        }
    }
}
