package dev.kindly.assistant.llm

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.RateLimitException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import dev.kindly.assistant.core.UserFacingException
import dev.kindly.assistant.data.Provider
import dev.kindly.assistant.data.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** A failure with a message that is safe and useful to show or speak to the user. */
class LlmException(message: String) : UserFacingException(message)

/** One blocking request: system prompt plus one user message in, text out. Call it off the main thread. */
interface LlmClient {
    /** [picture] is an optional JPEG of the screen, for models that can read images. */
    fun complete(system: String, user: String, picture: ByteArray? = null): String
}

object LlmFactory {
    fun create(settings: Settings): LlmClient {
        val provider = settings.provider
        val model = settings.model(provider)
        val key = settings.apiKey(provider)
        if (model.isBlank()) throw LlmException("Enter a model name in Kindly's settings first.")
        if (key.isBlank() && provider != Provider.CUSTOM) {
            throw LlmException("Add your ${provider.label} key in Kindly's settings first.")
        }
        return when (provider) {
            Provider.ANTHROPIC -> AnthropicLlm(key, model)
            Provider.GEMINI -> GeminiLlm(provider.baseUrl, key, model)
            Provider.OPENAI, Provider.OPENROUTER -> OpenAiCompatibleLlm(provider.baseUrl, key, model)
            Provider.CUSTOM -> {
                val base = settings.customBaseUrl
                if (base.isBlank()) throw LlmException("Enter your server's address in Kindly's settings first.")
                // Screen text and the key must never travel unencrypted.
                if (!base.startsWith("https://")) throw LlmException("Your server's address must start with https://")
                OpenAiCompatibleLlm(base, key, model)
            }
        }
    }
}

/** Claude, through the official Anthropic SDK. */
private class AnthropicLlm(apiKey: String, private val model: String) : LlmClient {
    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build()

    override fun complete(system: String, user: String, picture: ByteArray?): String {
        val builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(system)
        if (picture == null) {
            builder.addUserMessage(user)
        } else {
            val image = BetaBase64ImageSource.builder()
                .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                .data(Base64.getEncoder().encodeToString(picture))
                .build()
            builder.addUserMessageOfContentBlockParams(listOf(BetaContentBlockParam.ofImage(image), BetaContentBlockParam.ofText(user)))
        }

        // Effort is the depth control on current models; Claude Haiku 4.5 rejects it.
        if (!model.contains("haiku-4")) {
            builder.outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
        }
        // If a safety classifier declines a request, let the API retry it on a fallback model.
        if (FALLBACK_MODELS.any { model == it }) {
            builder.fallbacksDefault().addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
        }

        val message = try {
            client.beta().messages().create(builder.build())
        } catch (e: RateLimitException) {
            throw LlmException("Claude is rate limited right now. Try again in a moment.")
        } catch (e: AnthropicServiceException) {
            throw LlmException("Claude returned an error (${e.statusCode()}): ${e.message.orEmpty().take(200)}")
        } catch (e: Exception) {
            throw LlmException("Could not reach Claude: ${e.message.orEmpty().take(200)}")
        }

        if (message.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
            throw LlmException("The model declined this request.")
        }
        return message.content().mapNotNull { block -> block.text().orElse(null)?.text() }.joinToString("")
    }

    private companion object {
        val FALLBACK_MODELS = setOf(
            "claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5",
        )
    }
}

/** OpenAI, OpenRouter, and local servers such as Ollama or LM Studio that speak the same chat format. */
private class OpenAiCompatibleLlm(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : LlmClient {
    override fun complete(system: String, user: String, picture: ByteArray?): String {
        val content: Any = if (picture == null) user else JSONArray()
            .put(JSONObject().put("type", "text").put("text", user))
            .put(
                JSONObject().put("type", "image_url").put(
                    "image_url", JSONObject().put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(picture)),
                )
            )
        val body = JSONObject()
            .put("model", model)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", content))
            )
        val headers = if (apiKey.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $apiKey")
        val response = Http.postJson("$baseUrl/chat/completions", headers, body)
        val choices = response.optJSONArray("choices")
        val text = choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
        if (text.isBlank()) throw LlmException("The model sent back an empty reply.")
        return text
    }
}

private class GeminiLlm(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : LlmClient {
    override fun complete(system: String, user: String, picture: ByteArray?): String {
        val sent = JSONArray().put(JSONObject().put("text", user))
        if (picture != null) {
            sent.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", Base64.getEncoder().encodeToString(picture)),
                )
            )
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", sent)))
        val response = Http.postJson("$baseUrl/models/$model:generateContent", mapOf("x-goog-api-key" to apiKey), body)
        val parts = response.optJSONArray("candidates")
            ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val text = buildString {
            if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
        }
        if (text.isBlank()) throw LlmException("The model sent back an empty reply.")
        return text
    }
}

private object Http {
    fun postJson(url: String, headers: Map<String, String>, body: JSONObject): JSONObject {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw LlmException("The server address is not valid.")
        }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 120_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val reason = when (code) {
                    401, 403 -> "the key was not accepted"
                    404 -> "the model or address was not found"
                    429 -> "too many requests, or no credit left"
                    else -> text.take(200)
                }
                throw LlmException("The model returned an error ($code): $reason")
            }
            return JSONObject(text)
        } catch (e: IOException) {
            throw LlmException("Could not reach the model: ${e.message.orEmpty().take(200)}")
        } catch (e: org.json.JSONException) {
            throw LlmException("The model's reply was not in the expected format.")
        } finally {
            connection.disconnect()
        }
    }
}
