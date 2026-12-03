package io.homeassistant.companion.android.stevora

import android.content.Context

/**
 * Local preferences for a future per-user voice setup flow.
 *
 * Calibration does NOT train a new TFLite model. Voice recording is not
 * performed by this class, and no audio is transmitted or persisted.
 */
internal class StevoraVoicePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "stevora_voice_preferences",
        Context.MODE_PRIVATE,
    )

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(
                KEY_ENABLED,
                value,
            ).apply()
        }

    var automaticListening: Boolean
        get() = prefs.getBoolean("automatic_listening", false)
        set(value) = prefs.edit().putBoolean("automatic_listening", value).apply()

    var backgroundServerId: Int?
        get() = prefs.getInt("background_server_id", -1).takeIf { it >= 0 }
        set(value) = prefs.edit().putInt("background_server_id", value ?: -1).apply()

    var backgroundPanel: StevoraPanelVoiceBinding?
        get() {
            val server = prefs.getInt("panel_server", -1)
            val installation = prefs.getString("panel_installation", null)
            val panel = prefs.getString("panel_id", null)
            if (server < 0 || installation.isNullOrBlank() || panel.isNullOrBlank()) return null
            return StevoraPanelVoiceBinding(server, installation, panel)
        }
        set(value) {
            prefs.edit().putInt("panel_server", value?.serverId ?: -1)
                .putString("panel_installation", value?.installationId)
                .putString("panel_id", value?.panelId).apply()
        }

    var sensitivity: Float
        get() = prefs.getFloat(KEY_SENSITIVITY, DEFAULT_SENSITIVITY).coerceIn(0.0f, 1.0f)
        set(value) {
            require(value.isFinite()) { "Sensitivity must be finite" }
            prefs.edit().putFloat(KEY_SENSITIVITY, value.coerceIn(0.0f, 1.0f)).apply()
        }

    var setupCompleted: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_SETUP_COMPLETED, value).apply()

    companion object {
        const val DEFAULT_SENSITIVITY = 0.5f
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_SETUP_COMPLETED = "setup_completed"
    }
}
