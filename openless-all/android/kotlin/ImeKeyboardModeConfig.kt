package com.openless.app

import android.content.SharedPreferences
import org.json.JSONObject

/** Explicit picker actions configure the existing actor, without enabling learning/cloud features. */
internal object ImeKeyboardModeConfig {
    fun read(prefs: SharedPreferences): JSONObject =
        runCatching { JSONObject(prefs.getString("ime_actor_pro", "{}") ?: "{}") }.getOrElse { JSONObject() }

    fun activate(prefs: SharedPreferences, choice: String) {
        require(choice in ImeKeyboardChoices.all.map { it.id } && choice != "stroke")
        val config = read(prefs).apply {
            put("scheme", when (choice) { "wubi" -> "wubi86"; "double" -> "flypy"; else -> "full" })
            put("t9", choice == "pinyin9")
        }
        prefs.edit().putString("ime_actor_pro", config.toString()).apply {
            if (choice in setOf("pinyin9", "wubi", "double", "handwriting")) putBoolean("ime_actor_enabled", true)
        }.apply()
    }
}
