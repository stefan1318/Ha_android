package io.homeassistant.companion.android.stevora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StevoraPanelAccountIdentityTest {
    @Test fun panelIdentityProhibitsRegistrationAndPresence() {
        val value = StevoraPanelAccountIdentity.parse(
            """{"schema_version":2,"installation_id":"home-a","account_role":"panels",
                "mobile_app_registration_allowed":false,"presence_allowed":false}""",
        )
        assertTrue(value?.isPanel == true)
        assertFalse(value!!.mobileAppRegistrationAllowed)
    }

    @Test fun enrollmentRequiresAnExplicitPanelsRoleAndMatchingInstallation() {
        val panel = StevoraPanelAccountIdentity.parse(
            """{"schema_version":2,"installation_id":"home-a","account_role":"panels",
                "mobile_app_registration_allowed":false,"presence_allowed":false}""",
        )!!
        val ordinaryUser = StevoraPanelAccountIdentity.parse(
            """{"schema_version":2,"installation_id":"home-a","account_role":"user",
                "mobile_app_registration_allowed":true,"presence_allowed":true}""",
        )!!
        assertEquals(StevoraPanelEnrollmentReadiness.READY, panel.enrollmentReadiness(null))
        assertEquals(StevoraPanelEnrollmentReadiness.READY, panel.enrollmentReadiness("home-a"))
        assertEquals(StevoraPanelEnrollmentReadiness.INSTALLATION_MISMATCH, panel.enrollmentReadiness("home-b"))
        assertEquals(StevoraPanelEnrollmentReadiness.NOT_PANELS_ACCOUNT, ordinaryUser.enrollmentReadiness(null))
    }

    @Test fun invalidIdentityFailsClosed() {
        assertNull(StevoraPanelAccountIdentity.parse(null))
        assertNull(StevoraPanelAccountIdentity.parse("{}"))
        assertNull(StevoraPanelAccountIdentity.parse(
            """{"schema_version":2,"installation_id":"home-a","account_role":"panels",
                "mobile_app_registration_allowed":true,"presence_allowed":false}""",
        ))
    }
}
