package com.openless.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import java.io.File
import java.util.WeakHashMap
import org.json.JSONObject

object OpenLessAndroidPreferences {
    private const val TAG = "OpenLessAndroidPrefs"
    private const val APP_DIR = "OpenLess"
    private const val PREFERENCES_FILE = "preferences.json"
    private const val KEY_OVERLAY_TRIGGER = "androidOverlayTrigger"
    private const val KEY_OVERLAY_ACTIVATION_MODE = "androidOverlayActivationMode"
    private const val KEY_OVERLAY_LEFT_SWIPE_ACTION = "androidOverlayLeftSwipeAction"
    private const val KEY_OVERLAY_CANCEL_SWIPE_DIRECTION = "androidOverlayCancelSwipeDirection"
    private const val KEY_OVERLAY_GESTURE_ACTIONS = "androidOverlayGestureActions"
    private const val KEY_OVERLAY_SIZE_DP = "androidOverlaySizeDp"
    private const val KEY_CHINESE_SCRIPT_PREFERENCE = "chineseScriptPreference"
    private const val DEFAULT_OVERLAY_SIZE_DP = 72
    private const val MIN_OVERLAY_SIZE_DP = 48
    private const val MAX_OVERLAY_SIZE_DP = 120
    private val VALID_OVERLAY_TRIGGERS = setOf("background", "always", "never")
    private val VALID_OVERLAY_ACTIVATION_MODES = setOf("tap", "long_press")
    private val VALID_OVERLAY_LEFT_SWIPE_ACTIONS = setOf("translation", "style_pack")
    private val VALID_OVERLAY_CANCEL_SWIPE_DIRECTIONS = setOf("up", "down")
    private val VALID_OVERLAY_GESTURE_ACTIONS =
        setOf("none", "quick_note", "translation", "style_pack", "cancel", "voice_edit")
    private data class PolicyEpochState(var fingerprint: String, var epoch: Long)
    private val policyEpochLock = Any()
    private val policyEpochs = WeakHashMap<Context, PolicyEpochState>()

    fun overlayTriggerMode(context: Context): String? {
        val value = readPreferenceString(context, KEY_OVERLAY_TRIGGER) ?: return null
        if (value == "keyboard") {
            return "background"
        }
        return value.takeIf { it in VALID_OVERLAY_TRIGGERS }
    }

    fun overlayDisplayAllowed(context: Context): Boolean {
        return shouldDisplayOverlay(overlayTriggerMode(context))
    }

    internal fun shouldDisplayOverlay(trigger: String?): Boolean = trigger != "never"

    fun isKeyboardOverlayTrigger(context: Context): Boolean {
        return readPreferenceString(context, KEY_OVERLAY_TRIGGER) == "keyboard"
    }

    fun overlayActivationMode(context: Context): String {
        return readPreferenceString(context, KEY_OVERLAY_ACTIVATION_MODE)?.takeIf {
            it in VALID_OVERLAY_ACTIVATION_MODES
        } ?: "tap"
    }

    fun overlayLeftSwipeAction(context: Context): String {
        return readPreferenceString(context, KEY_OVERLAY_LEFT_SWIPE_ACTION)?.takeIf {
            it in VALID_OVERLAY_LEFT_SWIPE_ACTIONS
        } ?: "translation"
    }

    fun overlayCancelSwipeDirection(context: Context): String {
        return readPreferenceString(context, KEY_OVERLAY_CANCEL_SWIPE_DIRECTION)?.takeIf {
            it in VALID_OVERLAY_CANCEL_SWIPE_DIRECTIONS
        } ?: "up"
    }

    fun overlayGestureAction(context: Context, direction: String): String {
        val stored = readPreferences(context)?.optJSONObject(KEY_OVERLAY_GESTURE_ACTIONS)?.optString(direction, "")
        if (stored == "qa") return "none"
        if (stored != null && stored in VALID_OVERLAY_GESTURE_ACTIONS) return stored
        val legacyLeft = overlayLeftSwipeAction(context)
        val legacyCancel = overlayCancelSwipeDirection(context)
        return when (direction) {
            "up" -> if (legacyCancel == "up") "cancel" else "none"
            "down" -> if (legacyCancel == "down") "cancel" else "none"
            "left" -> legacyLeft
            "right" -> "none"
            else -> "none"
        }
    }

    fun overlaySizeDp(context: Context): Int {
        return readPreferenceInt(context, KEY_OVERLAY_SIZE_DP)
            ?.coerceIn(MIN_OVERLAY_SIZE_DP, MAX_OVERLAY_SIZE_DP) ?: DEFAULT_OVERLAY_SIZE_DP
    }

    fun chineseScriptPreference(context: Context): String {
        return readPreferenceString(context, KEY_CHINESE_SCRIPT_PREFERENCE)
            ?.takeIf { it == "simplified" || it == "traditional" }
            ?: "simplified"
    }

    fun strokeAssociationEnabled(context: Context): Boolean =
        readPreferenceBoolean(context, "strokeAssociationEnabled") ?: true

    fun strokeUsageEnabled(context: Context): Boolean =
        readPreferenceBoolean(context, "strokeUsageEnabled") ?: true

    /**
     * Returns a process-local token for the settings store revision. The token
     * changes even when a setting is disabled and re-enabled before a queued
     * learning task drains, so the task cannot mistake the final state for the
     * state that admitted the old write.
     */
    fun learningPolicyEpoch(context: Context): Long {
        val app = context.applicationContext
        val fingerprint = policyFingerprint(app)
        synchronized(policyEpochLock) {
            val state = policyEpochs[app]
            if (state == null) {
                policyEpochs[app] = PolicyEpochState(fingerprint, 0L)
                return 0L
            }
            if (state.fingerprint != fingerprint) {
                state.fingerprint = fingerprint
                state.epoch++
            }
            return state.epoch
        }
    }

    fun cursorContextEnabled(context: Context): Boolean =
        readPreferenceBoolean(context, "cursorContextEnabled") ?: true

    private fun readPreferenceString(context: Context, key: String): String? =
        readPreferences(context)?.optString(key, "")?.takeIf { it.isNotBlank() }

    private fun readPreferenceInt(context: Context, key: String): Int? =
        readPreferences(context)?.takeIf { it.has(key) }?.optInt(key)

    private fun readPreferenceBoolean(context: Context, key: String): Boolean? =
        readPreferences(context)?.takeIf { it.has(key) }?.optBoolean(key)

    private fun policyFingerprint(context: Context): String {
        val files = preferenceFiles(context).distinctBy { it.absolutePath }
        val escape = System.getenv("OPENLESS_STORE_BACKEND") == "json"
        if (!escape) {
            val db = File(files.first().parentFile, "openless.sqlite3")
            if (db.isFile) {
                val version = runCatching {
                    SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { connection ->
                        runCatching {
                            connection.rawQuery(
                                "SELECT revision FROM store_document WHERE name=?",
                                arrayOf(PREFERENCES_FILE),
                            ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else -1L }
                        }.getOrElse {
                            connection.rawQuery("PRAGMA data_version", null).use { cursor ->
                                if (cursor.moveToFirst()) cursor.getLong(0) else -1L
                            }
                        }
                    }
                }.getOrDefault(-1L)
                return "sqlite:$version:${fileFingerprint(db)}:${fileFingerprint(File(db.path + "-wal"))}:${fileFingerprint(File(db.path + "-shm"))}"
            }
        }
        val source = files.asSequence()
            .map { if (escape && !it.isFile) File(it.path + ".migrated.bak") else it }
            .firstOrNull { it.isFile }
        if (source == null) return "missing"
        val payloadHash = runCatching { source.readText().hashCode() }.getOrDefault(0)
        return "file:${source.absolutePath}:${fileFingerprint(source)}:$payloadHash"
    }

    private fun fileFingerprint(file: File): String = "${file.lastModified()}:${file.length()}"

    // These readers also run before the native host is ready. Use a read-only
    // connection to the WAL database; never bootstrap Core on the IME thread.
    private fun readPreferences(context: Context): JSONObject? {
        val files = preferenceFiles(context).distinctBy { it.absolutePath }
        val db = File(files.first().parentFile, "openless.sqlite3")
        val escape = System.getenv("OPENLESS_STORE_BACKEND") == "json"
        if (!escape && db.isFile) {
            try {
                SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { connection ->
                    connection.rawQuery("SELECT payload FROM store_document WHERE name=?", arrayOf(PREFERENCES_FILE)).use { cursor ->
                        if (cursor.moveToFirst()) return JSONObject(cursor.getString(0))
                    }
                }
            } catch (error: SQLiteException) {
                // During initial migration the table may not exist yet.
                Log.w(TAG, "Could not read native settings database", error)
            } catch (error: org.json.JSONException) {
                Log.w(TAG, "Invalid native settings payload", error)
                return null
            }
        }
        for (file in files) {
            val source = if (escape && !file.isFile) File(file.path + ".migrated.bak") else file
            if (!source.isFile) continue
            try { return JSONObject(source.readText()) }
            catch (error: Exception) { Log.w(TAG, "Could not read legacy native settings", error) }
        }
        return null
    }

    private fun preferenceFiles(context: Context): List<File> {
        val files = mutableListOf<File>()
        files += File(File(context.filesDir, APP_DIR), PREFERENCES_FILE)
        val envDir = System.getenv("TAURI_ANDROID_APP_DATA_DIR")
        if (!envDir.isNullOrBlank()) {
            files += File(File(envDir), APP_DIR).resolve(PREFERENCES_FILE)
        }
        files += File(File(context.cacheDir, APP_DIR), PREFERENCES_FILE)
        return files
    }
}
