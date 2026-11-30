package com.flowstate.app

import android.content.Context

/**
 * AI backend selection and BYOK credentials. Stored in app-private storage;
 * no cloud service is contacted unless the user supplies a key and sends a message.
 */
object AiSettings {
    private const val PREFS = "flowstate-ai-settings"
    private const val KEY_ENGINE = "engine"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_MODEL = "model"
    private const val KEY_API_KEY = "api_key"

    const val ENGINE_CLOUD = "cloud"
    const val ENGINE_NATIVE = "native"

    // Gemini free tier is the default so only the key needs to be entered.
    const val DEFAULT_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/openai"
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun engine(context: Context): String =
        prefs(context).getString(KEY_ENGINE, ENGINE_CLOUD) ?: ENGINE_CLOUD

    fun endpoint(context: Context): String =
        prefs(context).getString(KEY_ENDPOINT, DEFAULT_ENDPOINT) ?: DEFAULT_ENDPOINT

    fun model(context: Context): String =
        prefs(context).getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL

    fun apiKey(context: Context): String {
        val stored = prefs(context).getString(KEY_API_KEY, "") ?: ""
        if (stored.isNotBlank()) return stored
        // Baked into every CI-built APK from a GitHub Actions secret.
        return runCatching {
            context.applicationContext.assets.open("api_key.txt").bufferedReader().use { it.readText().trim() }
        }.getOrDefault("")
    }

    fun save(context: Context, engine: String, endpoint: String, model: String, apiKey: String) {
        prefs(context).edit()
            .putString(KEY_ENGINE, if (engine == ENGINE_NATIVE) ENGINE_NATIVE else ENGINE_CLOUD)
            .putString(KEY_ENDPOINT, endpoint.trim())
            .putString(KEY_MODEL, model.trim())
            .putString(KEY_API_KEY, apiKey.trim())
            .apply()
    }

    fun isCloud(context: Context): Boolean = engine(context) == ENGINE_CLOUD
}
