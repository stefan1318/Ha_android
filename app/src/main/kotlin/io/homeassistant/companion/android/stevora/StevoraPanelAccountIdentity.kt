package io.homeassistant.companion.android.stevora

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** Server-authenticated role gate, resolved before any HA mobile_app registration. */
internal data class StevoraPanelAccountIdentity(
    val installationId: String,
    val role: String,
    val mobileAppRegistrationAllowed: Boolean,
    val presenceAllowed: Boolean,
) {
    val isPanel: Boolean get() = role == "panels"

    companion object {
        fun parse(source: String?): StevoraPanelAccountIdentity? = runCatching {
            val root = Json.parseToJsonElement(source ?: return null) as? JsonObject ?: return null
            if ((root["schema_version"] as? JsonPrimitive)?.intOrNull != 2) return null
            val installation = (root["installation_id"] as? JsonPrimitive)?.content
                ?.takeIf { it.isNotBlank() } ?: return null
            val role = (root["account_role"] as? JsonPrimitive)?.content
                ?.takeIf { it in setOf("admin", "user", "panels") } ?: return null
            val mobile = (root["mobile_app_registration_allowed"] as? JsonPrimitive)?.booleanOrNull ?: return null
            val presence = (root["presence_allowed"] as? JsonPrimitive)?.booleanOrNull ?: return null
            // A malformed or inconsistent role contract MUST NOT trigger registration.
            if (mobile == (role == "panels") || presence == (role == "panels")) return null
            StevoraPanelAccountIdentity(installation, role, mobile, presence)
        }.getOrNull()
    }
}

/** Preflight state for onboarding; this never grants privileges or replaces OS authorization. */
internal enum class StevoraPanelEnrollmentReadiness {
    READY,
    NOT_PANELS_ACCOUNT,
    INSTALLATION_MISMATCH,
}

internal fun StevoraPanelAccountIdentity.enrollmentReadiness(
    boundInstallationId: String?,
): StevoraPanelEnrollmentReadiness = when {
    !isPanel -> StevoraPanelEnrollmentReadiness.NOT_PANELS_ACCOUNT
    boundInstallationId != null && boundInstallationId != installationId ->
        StevoraPanelEnrollmentReadiness.INSTALLATION_MISMATCH
    else -> StevoraPanelEnrollmentReadiness.READY
}
