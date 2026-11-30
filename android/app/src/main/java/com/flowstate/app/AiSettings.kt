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

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun engine(context: Context): String =
        prefs(context).getString(KEY_ENGINE, ENGINE_CLOUD) ?: ENGINE_CLOUD

    fun endpoint(context: Context): String =
        prefs(context).getString(KEY_ENDPOINT, "https://api.openai.com/v1") ?: "https://api.openai.com/v1"

    fun model(context: Context): String =
        prefs(context).getString(KEY_MODEL, "gpt-4o-mini") ?: "gpt-4o-mini"

    fun apiKey(context: Context): String =
        prefs(context).getString(KEY_API_KEY, "") ?: ""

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
