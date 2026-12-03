package io.homeassistant.companion.android.stevora

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StevoraWallPanelSessionTest {
    private val source = """
        {
          "schema_version":2, "installation_id":"home-a", "panel_id":"panel-a",
          "account_role":"panels", "status":"approved", "config_revision":5,
          "room_id":"hall", "allowed_room_ids":["kitchen"], "pipeline_id":"pipeline-a",
          "voice":true
        }
    """.trimIndent()

    @Test
    fun approvedSessionOnlyUsesItsBoundHomePanelAndRoom() {
        val session = requireNotNull(StevoraWallPanelSession.parse(source, 1, "home-a", "panel-a"))
        assertTrue(session.approved)
        assertEquals(setOf("hall", "kitchen"), session.allowedRoomIds)
        assertTrue(session.voice)
        assertFalse(session.kiosk)
        assertNull(StevoraWallPanelSession.parse(source, 1, "home-b", "panel-a"))
        assertNull(StevoraWallPanelSession.parse(source, 1, "home-a", "panel-b"))
    }

    @Test
    fun approvalRequiresAnAssignedRoomAndPanelsRole() {
        val withoutRoom = JSONObject(source).put("room_id", JSONObject.NULL).toString()
        assertFalse(requireNotNull(StevoraWallPanelSession.parse(withoutRoom, 1, "home-a", "panel-a")).approved)
        val revoked = JSONObject(source).put("status", "revoked").toString()
        assertFalse(requireNotNull(StevoraWallPanelSession.parse(revoked, 1, "home-a", "panel-a")).approved)
        val admin = JSONObject(source).put("account_role", "admin").toString()
        assertNull(StevoraWallPanelSession.parse(admin, 1, "home-a", "panel-a"))
        val future = JSONObject(source).put("schema_version", 3).toString()
        assertNull(StevoraWallPanelSession.parse(future, 1, "home-a", "panel-a"))
    }

    @Test
    fun maintenancePinRequiresSixAsciiDigits() {
        assertTrue(StevoraPanelPin.valid("428016"))
        assertFalse(StevoraPanelPin.valid("12345"))
        assertFalse(StevoraPanelPin.valid("12345x"))
        assertFalse(StevoraPanelPin.valid("１２３４５６"))
    }
}
