package com.flowstate.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Persisted appearance and layout preferences, independent of AI settings. */
data class UiPrefs(
    val theme: String = THEME_CLASSIC,
    val accentColor: Int = DEFAULT_ACCENT,
    val textColor: Int? = null,
    val fontScale: Float = 1f,
    val animations: Boolean = true,
    val animatedBackground: Boolean = false,
    val hiddenSections: Set<String> = emptySet(),
    val sectionOrder: List<String> = DEFAULT_ORDER,
    val defaultTab: Int = 0,
    val sectionColors: Map<String, Int> = emptyMap()
) {
    companion object {
        const val THEME_CLASSIC = "classic"
        const val THEME_OLED = "oled"
        const val THEME_SUNSET = "sunset"
        const val THEME_NEON = "neon"
        const val THEME_FOREST = "forest"
        const val THEMES = "classic|oled|sunset|neon|forest"

        const val DEFAULT_ACCENT = 0xFF3D5BA9.toInt()
        val DEFAULT_ORDER = listOf("home", "school", "work", "deyc", "personal")
        val SECTION_NAMES = mapOf(
            "home" to "Home", "school" to "School", "work" to "Work",
            "deyc" to "DEYC", "personal" to "Personal"
        )
    }
}

class UiSettings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("flowstate-ui", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<UiPrefs> = _state

    fun update(transform: (UiPrefs) -> UiPrefs) {
        val next = transform(_state.value)
        _state.value = next
        save(next)
    }

    /** One-tap return to the original look and layout. */
    fun reset() {
        _state.value = UiPrefs()
        save(UiPrefs())
    }

    private fun load(): UiPrefs {
        val raw = prefs.getString("prefs", null) ?: return UiPrefs()
        return runCatching {
            val o = JSONObject(raw)
            val colors = o.optJSONObject("sectionColors") ?: JSONObject()
            val colorMap = buildMap<String, Int> {
                val keys = colors.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, colors.getInt(key))
                }
            }
            val storedOrder = o.optJSONArray("sectionOrder")?.asStringList()
                ?.filter { it in UiPrefs.DEFAULT_ORDER } ?: emptyList()
            val fullOrder = storedOrder + UiPrefs.DEFAULT_ORDER.filter { it !in storedOrder }
            UiPrefs(
                theme = o.optString("theme", UiPrefs.THEME_CLASSIC),
                accentColor = o.optInt("accentColor", UiPrefs.DEFAULT_ACCENT),
                textColor = if (o.isNull("textColor")) null else o.getInt("textColor"),
                fontScale = o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.8f, 1.5f),
                animations = o.optBoolean("animations", true),
                animatedBackground = o.optBoolean("animatedBackground", false),
                hiddenSections = o.optJSONArray("hiddenSections")?.asStringSet() ?: emptySet(),
                sectionOrder = fullOrder.ifEmpty { UiPrefs.DEFAULT_ORDER },
                defaultTab = o.optInt("defaultTab", 0).coerceIn(0, 4),
                sectionColors = colorMap
            )
        }.getOrDefault(UiPrefs())
    }

    private fun save(p: UiPrefs) {
        val colors = JSONObject()
        p.sectionColors.forEach { (k, v) -> colors.put(k, v) }
        val o = JSONObject()
            .put("theme", p.theme)
            .put("accentColor", p.accentColor)
            .put("textColor", p.textColor ?: JSONObject.NULL)
            .put("fontScale", p.fontScale.toDouble())
            .put("animations", p.animations)
            .put("animatedBackground", p.animatedBackground)
            .put("hiddenSections", JSONArray(p.hiddenSections))
            .put("sectionOrder", JSONArray(p.sectionOrder))
            .put("defaultTab", p.defaultTab)
            .put("sectionColors", colors)
        prefs.edit().putString("prefs", o.toString()).apply()
    }

    private fun JSONArray.asStringList(): List<String> =
        (0 until length()).map { getString(it) }

    private fun JSONArray.asStringSet(): Set<String> = asStringList().toSet()
}
