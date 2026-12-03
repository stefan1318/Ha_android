package io.homeassistant.companion.android.stevora

import org.json.JSONObject

internal data class StevoraWallPanelSession(
    val serverId: Int,
    val installationId: String,
    val panelId: String,
    val status: String,
    val revision: Int,
    val roomId: String?,
    val allowedRoomIds: Set<String>,
    val language: String?,
    val orientation: String?,
    val kiosk: Boolean,
    val voice: Boolean,
    val proximity: Boolean,
    val pipelineId: String?,
) {
    val approved: Boolean get() = status == "approved" && !roomId.isNullOrBlank()

    companion object {
        fun parse(source: String?, serverId: Int, installationId: String, panelId: String): StevoraWallPanelSession? {
            if (source == null) return null
            return runCatching {
                val json = JSONObject(source)
                if (json.getInt("schema_version") != 2 || json.getString("installation_id") != installationId ||
                    json.getString("panel_id") != panelId || json.getString("account_role") != "panels"
                ) return null
                val status = json.getString("status")
                if (status !in setOf("pending", "approved", "revoked")) return null
                fun optional(key: String) = json.optString(key).takeIf { it.isNotBlank() && it != "null" }
                val area = optional("room_id")
                val allowedRooms = buildSet {
                    val rooms = json.optJSONArray("allowed_room_ids")
                    for (i in 0 until (rooms?.length() ?: 0)) {
                        rooms?.optString(i)?.takeIf(String::isNotBlank)?.let(::add)
                    }
                    area?.let(::add)
                }
                StevoraWallPanelSession(
                    serverId, installationId, panelId, status, json.getInt("config_revision"), area, allowedRooms,
                    optional("language"), optional("orientation"), json.optBoolean("kiosk"), json.optBoolean("voice"),
                    json.optBoolean("proximity"), optional("pipeline_id"),
                )
            }.getOrNull()
        }
    }
}
