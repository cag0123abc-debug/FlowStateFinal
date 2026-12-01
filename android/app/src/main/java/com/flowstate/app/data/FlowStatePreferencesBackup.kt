package com.flowstate.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Captures small native preferences without embedding device-only binary files. */
internal object FlowStatePreferencesBackup {
    private val preferenceFiles = listOf(
        "flowstate_legacy_appearance",
        "flowstate_tab_widgets",
        "flowstate_web_browser",
        "flowstate_notifications"
    )

    fun snapshot(context: Context): JSONObject {
        val root = JSONObject()
        preferenceFiles.forEach { fileName ->
            val values = JSONObject()
            context.getSharedPreferences(fileName, Context.MODE_PRIVATE).all.forEach { (key, value) ->
                val typed = JSONObject()
                when (value) {
                    is String -> typed.put("type", "string").put("value", value)
                    is Int -> typed.put("type", "int").put("value", value)
                    is Long -> typed.put("type", "long").put("value", value)
                    is Float -> typed.put("type", "float").put("value", value.toDouble())
                    is Boolean -> typed.put("type", "boolean").put("value", value)
                    is Set<*> -> typed.put("type", "string_set").put("value", JSONArray(value.filterIsInstance<String>()))
                }
                if (typed.has("type")) values.put(key, typed)
            }
            root.put(fileName, values)
        }
        return root
    }

    fun restore(context: Context, root: JSONObject?) {
        if (root == null) return
        preferenceFiles.forEach { fileName ->
            val values = root.optJSONObject(fileName) ?: return@forEach
            val editor = context.getSharedPreferences(fileName, Context.MODE_PRIVATE).edit()
            val keys = values.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val entry = values.optJSONObject(key) ?: continue
                val value = entry.opt("value")
                when (entry.optString("type")) {
                    "string" -> if (value is String) editor.putString(key, value)
                    "int" -> editor.putInt(key, (value as? Number)?.toInt() ?: continue)
                    "long" -> editor.putLong(key, (value as? Number)?.toLong() ?: continue)
                    "float" -> editor.putFloat(key, (value as? Number)?.toFloat() ?: continue)
                    "boolean" -> editor.putBoolean(key, value as? Boolean ?: continue)
                    "string_set" -> {
                        val array = value as? JSONArray ?: continue
                        editor.putStringSet(key, (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet())
                    }
                }
            }
            editor.apply()
        }
    }
}
