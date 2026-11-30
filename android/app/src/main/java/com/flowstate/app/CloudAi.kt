package com.flowstate.app

import android.content.Context
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible cloud engine. Works with OpenAI, Groq, OpenRouter and
 * Gemini's OpenAI-compatible endpoint by changing the base URL, model and key.
 */
class CloudAi(private val context: Context) : AiEngine {
    override val label: String get() = "Cloud AI"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile private var cancelled = false
    @Volatile private var currentCall: Call? = null
    @Volatile private var status = "Ready"
    @Volatile private var diagnosticsText = "No cloud request yet."

    override fun activate(modelPath: String, onStatus: (String) -> Unit): EngineActivation {
        onStatus("Checking cloud AI settings…")
        val key = AiSettings.apiKey(context)
        if (key.isBlank()) {
            return EngineActivation(false, "Add an API key in AI settings to use Cloud AI.")
        }
        if (AiSettings.endpoint(context).isBlank() || AiSettings.model(context).isBlank()) {
            return EngineActivation(false, "Add an API endpoint and model in AI settings.")
        }
        status = "Ready"
        diagnosticsText = "cloud:configured=1 model=${AiSettings.model(context)}"
        return EngineActivation(true)
    }

    override fun generate(prompt: String, maxTokens: Int): String {
        val appContext = context.applicationContext
        val key = AiSettings.apiKey(appContext)
        if (key.isBlank()) return "AI needs attention: add an API key in AI settings."

        val base = AiSettings.endpoint(appContext)
        val url = if (base.contains("/chat/completions")) base else base.trimEnd('/') + "/chat/completions"
        val model = AiSettings.model(appContext)
        cancelled = false
        status = "Contacting cloud AI…"
        val started = System.currentTimeMillis()

        val payload = JSONObject()
            .put("model", model)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", AiPrompts.SYSTEM))
                .put(JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.2)
            .put("max_tokens", maxTokens.coerceIn(1, 1024))

        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .post(body)
            .build()

        return try {
            val call = client.newCall(request)
            currentCall = call
            val response = call.execute()
            val text = response.use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val message = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: raw.take(300)
                    throw IOException("HTTP ${resp.code}: $message")
                }
                raw
            }
            val choices = JSONObject(text).optJSONArray("choices")
            val content = if (choices != null && choices.length() > 0) {
                val message = choices.optJSONObject(0)?.optJSONObject("message")
                when (val raw = message?.opt("content")) {
                    is String -> raw
                    is JSONArray -> (0 until raw.length()).joinToString("") { index ->
                        raw.optJSONObject(index)?.optString("text").orEmpty()
                    }
                    else -> ""
                }
            } else {
                ""
            }
            if (content.isBlank()) throw IOException("The provider returned no text.")

            val elapsed = System.currentTimeMillis() - started
            diagnosticsText = "cloud:ok=1 model=$model elapsed_ms=$elapsed chars=${content.length}"
            status = "Ready"
            content
        } catch (e: IOException) {
            val elapsed = System.currentTimeMillis() - started
            val reason = if (cancelled) "cancelled" else (e.message ?: "network error")
            diagnosticsText = "cloud:ok=0 model=$model elapsed_ms=$elapsed error=$reason"
            status = "Ready"
            "I couldn't reach Cloud AI: $reason"
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - started
            diagnosticsText = "cloud:ok=0 elapsed_ms=$elapsed error=${e.message}"
            status = "Ready"
            "I couldn't read the Cloud AI response: ${e.message}"
        } finally {
            currentCall = null
        }
    }

    override fun cancelGeneration() {
        cancelled = true
        currentCall?.cancel()
        status = "Ready"
    }

    override fun getStatus(): String = status

    override fun diagnostics(): String =
        "endpoint=${AiSettings.endpoint(context)} model=${AiSettings.model(context)} $diagnosticsText"
}
