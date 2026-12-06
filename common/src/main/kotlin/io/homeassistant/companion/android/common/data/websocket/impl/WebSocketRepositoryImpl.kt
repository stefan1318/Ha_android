package io.homeassistant.companion.android.common.data.websocket.impl

import io.homeassistant.companion.android.common.data.HomeAssistantVersion
import io.homeassistant.companion.android.common.data.integration.ActionData
import io.homeassistant.companion.android.common.data.integration.IntegrationDomains.TODO_DOMAIN
import io.homeassistant.companion.android.common.data.integration.impl.entities.EntityResponse
import io.homeassistant.companion.android.common.data.servers.ServerManager
import io.homeassistant.companion.android.common.data.websocket.SubscriptionReconnectPolicy
import io.homeassistant.companion.android.common.data.websocket.WebSocketCore
import io.homeassistant.companion.android.common.data.websocket.WebSocketRepository
import io.homeassistant.companion.android.common.data.websocket.WebSocketRequest
import io.homeassistant.companion.android.common.data.websocket.WebSocketState
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.EVENT_AREA_REGISTRY_UPDATED
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.EVENT_DEVICE_REGISTRY_UPDATED
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.EVENT_ENTITY_REGISTRY_UPDATED
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.EVENT_STATE_CHANGED
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_ASSIST_PIPELINE_RUN
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_CAMERA_WEBRTC_OFFER
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_PUSH_NOTIFICATION_CHANNEL
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_RENDER_TEMPLATE
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_SUBSCRIBE_ENTITIES
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_SUBSCRIBE_EVENTS
import io.homeassistant.companion.android.common.data.websocket.impl.WebSocketConstants.SUBSCRIBE_TYPE_SUBSCRIBE_TRIGGER
import io.homeassistant.companion.android.common.data.websocket.impl.entities.AreaRegistryResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.AreaRegistryUpdatedEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.AssistPipelineEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.AssistPipelineListResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.AssistPipelineResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.CameraCapabilitiesResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.CameraWebRtcClientConfigResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.CompressedStateChangedEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.ConversationResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.CurrentUserResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.DeviceRegistryResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.DeviceRegistryUpdatedEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.DomainResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.EntityRegistryDisplayResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.EntityRegistryResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.EntityRegistryUpdatedEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.FloorRegistryResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.GetConfigResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.GetTodosResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.MatterCommissionResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.RawMessageSocketResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.StateChangedEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.TemplateUpdatedEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.ThreadDatasetResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.ThreadDatasetTlvResponse
import io.homeassistant.companion.android.common.data.websocket.impl.entities.TriggerEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.WebRtcCandidate
import io.homeassistant.companion.android.common.data.websocket.impl.entities.WebRtcEvent
import io.homeassistant.companion.android.common.data.websocket.impl.entities.webRtcJsonMapper
import io.homeassistant.companion.android.common.util.kotlinJsonMapper
import io.homeassistant.companion.android.common.util.toHexString
import io.homeassistant.companion.android.database.server.ServerUserInfo
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import okhttp3.WebSocketListener

private const val MAX_STEVORA_CLIMATE_SENSORS = 4
private val matterTimeout = 2.minutes

class WebSocketRepositoryImpl internal constructor(
    private val webSocketCore: WebSocketCore,
    private val serverManager: ServerManager,
) : WebSocketListener(),
    WebSocketRepository {

    override fun getConnectionState(): WebSocketState {
        return webSocketCore.getConnectionState()
    }

    override fun shutdown() {
        return webSocketCore.shutdown()
    }

    override suspend fun sendPing(): Boolean = webSocketCore.ping()

    override suspend fun stevoraManagerCommand(command: String, fields: Map<String, Any?>): String? {
        val allowed = setOf(
            "stevora/admin/capabilities",
            "config/entity_registry/get", "config/entity_registry/update",
            "stevora/admin/rooms/get", "stevora/admin/rooms/update",
            "stevora/admin/rooms/aliases/update", "stevora/admin/devices/update", "stevora/admin/translations/update", "stevora/admin/assistants/get",
            "stevora/admin/assistants/update", "stevora/assistants/resolve"
        )
        require(command in allowed) { "Unsupported STEVORA manager command" }
        val response = webSocketCore.sendMessage(fields + mapOf("type" to command))
        if (response?.success != true) return null
        return response.result?.toString()
    }

    override suspend fun executeStevoraCapabilityAction(
        installationId: String,
        capabilityId: String,
        actionId: String,
        parameters: Map<String, Any>,
        confirmed: Boolean,
        panelId: String?,
    ): Boolean {
        val requestId = UUID.randomUUID().toString().replace("-", "")
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "stevora/os/v2/experience/action",
                "schema_version" to 2,
                "installation_id" to installationId,
                "request_id" to requestId,
                "capability_id" to capabilityId,
                "action_id" to actionId,
                "parameters" to parameters,
                "confirmed" to confirmed,
            ) + if (panelId == null) emptyMap() else mapOf("panel_id" to panelId),
        )
        if (response?.success != true) return false
        val receipt = response.result as? JsonObject ?: return false
        return receipt["installation_id"] == JsonPrimitive(installationId) &&
            receipt["request_id"] == JsonPrimitive(requestId) &&
            receipt["status"] == JsonPrimitive("accepted")
    }

    override suspend fun getStevoraPanelIdentity(): String? {
        val response = webSocketCore.sendMessage(
            mapOf("type" to "stevora/os/v2/panel/identity", "schema_version" to 2),
        )
        return if (response?.success == true) response.result?.toString() else null
    }

    override suspend fun stevoraPanelSession(installationId: String, panelId: String, name: String?): String? {
        val fields = mutableMapOf<String, Any>(
            "type" to if (name == null) "stevora/os/v2/panel/session" else "stevora/os/v2/panel/enroll",
            "schema_version" to 2,
            "installation_id" to installationId,
            "panel_id" to panelId,
        )
        if (name != null) fields["name"] = name
        val response = webSocketCore.sendMessage(fields)
        return if (response?.success == true) response.result?.toString() else null
    }

    override suspend fun getStevoraPanelStates(installationId: String, panelId: String): List<EntityResponse>? =
        mapResponse(webSocketCore.sendMessage(panelStateScope(installationId, panelId) + ("type" to "stevora/os/v2/panel/states")))

    override suspend fun getStevoraPanelStateChanges(installationId: String, panelId: String): Flow<StateChangedEvent>? =
        webSocketCore.subscribeTo("stevora/os/v2/panel/states/subscribe", panelStateScope(installationId, panelId))

    override suspend fun claimStevoraPanelVoice(installationId: String, panelId: String, pipelineId: String): Boolean {
        val response = webSocketCore.sendMessage(
            panelStateScope(installationId, panelId) + mapOf(
                "type" to "stevora/os/v2/panel/voice/claim",
                "pipeline_id" to pipelineId,
            ),
        )
        if (response?.success != true) return false
        val receipt = response.result as? JsonObject ?: return false
        return receipt["installation_id"] == JsonPrimitive(installationId) &&
            receipt["panel_id"] == JsonPrimitive(panelId) &&
            receipt["pipeline_id"] == JsonPrimitive(pipelineId) &&
            receipt["granted"] == JsonPrimitive(true)
    }

    private fun panelStateScope(installationId: String, panelId: String) = mapOf(
        "schema_version" to 2,
        "installation_id" to installationId,
        "panel_id" to panelId,
    )

    override suspend fun getStevoraCapabilityCatalogJson(language: String, installationId: String, panelId: String?): String? {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "stevora/os/v2/experience",
                "supported_schema_versions" to listOf(2),
                "installation_id" to installationId,
                "language" to if (language == "bg") "bg" else "en",
            ) + if (panelId == null) emptyMap() else mapOf("panel_id" to panelId),
        )
        return if (response?.success == true) response.result?.toString() else null
    }

    override suspend fun recoverStevoraEvents(installationId: String, cursor: Map<String, Any>?): String? {
        val fields = buildMap<String, Any> {
            put("type", "stevora/os/v2/hub/events")
            put("schema_version", 2)
            put("installation_id", installationId)
            if (cursor != null) put("cursor", cursor)
        }
        val reply = webSocketCore.sendMessage(fields)
        return reply?.result?.toString()?.takeIf { reply.success == true }
    }

    override suspend fun getStevoraManifestChanges(): Flow<Unit>? {
        val revisions = listOfNotNull(
            webSocketCore.subscribeTo<Unit>(WebSocketConstants.STEVORA_MANIFEST_SUBSCRIBE),
            webSocketCore.subscribeTo<Unit>(
                WebSocketConstants.STEVORA_EXPERIENCE_SUBSCRIBE,
                mapOf("supported_schema_versions" to listOf(2)),
            ),
        )
        return if (revisions.isEmpty()) null else revisions.merge()
    }

    override suspend fun getStevoraManifestJson(language: String, panelId: String?): String? {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "stevora/os/v2/manifest",
                "supported_schema_versions" to listOf(2),
                "language" to if (language == "bg") "bg" else "en",
            ) + if (panelId == null) emptyMap() else mapOf("panel_id" to panelId),
        )
        if (response?.success != true) return null
        return response.result?.toString()
    }

    override suspend fun getConfig(): GetConfigResponse? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "get_config",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getTodos(entityId: String): GetTodosResponse? {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "call_service",
                "domain" to TODO_DOMAIN,
                "service" to "get_items",
                "target" to mapOf(
                    "entity_id" to entityId,
                ),
                "return_response" to true,
            ),
        )
        return mapResponse(response)
    }

    override suspend fun updateTodo(entityId: String, todoItem: String, newName: String?, status: String?): Boolean {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "call_service",
                "domain" to TODO_DOMAIN,
                "service" to "update_item",
                "target" to mapOf(
                    "entity_id" to entityId,
                ),
                "service_data" to mapOf(
                    "item" to todoItem,
                    "status" to status,
                    "rename" to newName,
                ).filterValues { it != null },
            ),
        )
        return response?.success == true
    }

    override suspend fun getCurrentUser(): CurrentUserResponse? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "auth/current_user",
            ),
        )

        val response: CurrentUserResponse? = mapResponse(socketResponse)
        response?.let { updateServerWithUser(it) }
        return response
    }

    override suspend fun validateStevoraAutomation(config: JsonObject): JsonObject? {
        if (getCurrentUser()?.let { it.isAdmin || it.isOwner } != true) return null
        val fields = listOf("triggers", "conditions", "actions")
        val payload = fields.mapNotNull { field ->
            config[field]?.let { field to it }
        }.toMap()
        val response = webSocketCore.sendMessage(
            mapOf("type" to "validate_config") + payload,
        )
        return response?.takeIf { it.success == true }?.result as? JsonObject
    }

    override suspend fun getStevoraAutomationConfig(entityId: String): JsonObject? {
        if (!entityId.startsWith("automation.") || getCurrentUser()?.let { it.isAdmin || it.isOwner } != true) {
            return null
        }
        val response = webSocketCore.sendMessage(
            mapOf("type" to "automation/config", "entity_id" to entityId),
        )
        return response?.takeIf { it.success == true }?.result as? JsonObject
    }

    override suspend fun getStevoraProfile(): JsonObject? {
        val reply = webSocketCore.sendMessage(mapOf("type" to "frontend/get_user_data", "key" to "stevora_profile"))
        val result = reply?.takeIf { it.success == true }?.result as? JsonObject ?: return null
        return result["value"] as? JsonObject ?: JsonObject(emptyMap())
    }

    override suspend fun saveStevoraLanguage(language: String): Boolean {
        require(language in setOf("bg", "en"))
        val existing = getStevoraProfile() ?: return false
        val value = JsonObject(existing + ("language" to kotlinx.serialization.json.JsonPrimitive(language)))
        return webSocketCore.sendMessage(
            mapOf("type" to "frontend/set_user_data", "key" to "stevora_profile", "value" to value),
        )?.success == true
    }

    override suspend fun getStevoraClimateHistory(
        startTime: String,
        endTime: String,
        entityIds: List<String>,
    ): JsonObject? {
        if (
            entityIds.isEmpty() ||
            entityIds.size > MAX_STEVORA_CLIMATE_SENSORS ||
            entityIds.any { !it.startsWith("sensor.") }
        ) {
            return null
        }
        return stevoraHistory(startTime, endTime, entityIds, includeAttributes = false)
    }

    override suspend fun getStevoraEnergyHistory(startTime: String, endTime: String, entityId: String): JsonObject? {
        return stevoraHistory(startTime, endTime, listOf(entityId), includeAttributes = true)
    }

    private suspend fun stevoraHistory(
        startTime: String,
        endTime: String,
        entityIds: List<String>,
        includeAttributes: Boolean,
    ): JsonObject? {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "history/history_during_period",
                "start_time" to startTime,
                "end_time" to endTime,
                "entity_ids" to entityIds,
                "include_start_time_state" to !includeAttributes,
                "minimal_response" to !includeAttributes,
                "no_attributes" to !includeAttributes,
            ),
        )
        return response?.takeIf { it.success == true }?.result as? JsonObject
    }

    override suspend fun getStates(): List<EntityResponse>? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "get_states",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getAreaRegistry(): List<AreaRegistryResponse>? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "config/area_registry/list",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getDeviceRegistry(): List<DeviceRegistryResponse>? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "config/device_registry/list",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getEntityRegistry(): List<EntityRegistryResponse>? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "config/entity_registry/list",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getEntityRegistryDisplay(): EntityRegistryDisplayResponse? {
        if (!isServerAtLeast(MIN_VERSION_ENTITY_REGISTRY_DISPLAY)) return null

        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "config/entity_registry/list_for_display",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getFloorRegistry(): List<FloorRegistryResponse>? {
        if (!isServerAtLeast(MIN_VERSION_FLOOR_REGISTRY)) return null

        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "config/floor_registry/list",
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getEntityRegistryFor(entityId: String): EntityRegistryResponse? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "config/entity_registry/get",
                "entity_id" to entityId,
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getServices(): List<DomainResponse>? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "get_services",
            ),
        )

        val response: Map<String, Map<String, ActionData>>? = mapResponse(socketResponse)
        return response?.map {
            DomainResponse(it.key, it.value)
        }
    }

    override suspend fun getConversation(speech: String): ConversationResponse? {
        // TODO: Send default locale of device with request.
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "conversation/process",
                "text" to speech,
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getAssistPipeline(pipelineId: String?): AssistPipelineResponse? {
        val socketResponse = webSocketCore.sendMessage(
            buildMap {
                put("type", "assist_pipeline/pipeline/get")
                pipelineId?.let { put("pipeline_id", pipelineId) }
            },
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getAssistPipelines(): AssistPipelineListResponse? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "assist_pipeline/pipeline/list",
            ),
        )

        return mapResponse(socketResponse)
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun runAssistPipelineForText(
        text: String,
        pipelineId: String?,
        conversationId: String?,
    ): Flow<AssistPipelineEvent>? {
        val data = buildMap {
            put("start_stage", "intent")
            put("end_stage", "intent")
            put("input", mapOf("text" to text))
            put("conversation_id", conversationId)
            pipelineId?.let { put("pipeline", it) }
            webSocketCore.server()?.deviceRegistryId?.let { put("device_id", it) }
        }
        return webSocketCore.subscribeTo(
            SUBSCRIBE_TYPE_ASSIST_PIPELINE_RUN,
            data,
        )
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun runAssistPipelineForVoice(
        sampleRate: Int,
        outputTts: Boolean,
        pipelineId: String?,
        conversationId: String?,
        wakeWordPhrase: String?,
    ): Flow<AssistPipelineEvent>? {
        val data = buildMap {
            put("start_stage", "stt")
            put("end_stage", if (outputTts) "tts" else "intent")
            put(
                "input",
                buildMap<String, Any?> {
                    put("sample_rate", sampleRate)
                    wakeWordPhrase?.let { put("wake_word_phrase", it) }
                },
            )
            put("conversation_id", conversationId)
            pipelineId?.let { put("pipeline", it) }
            webSocketCore.server()?.deviceRegistryId?.let { put("device_id", it) }
        }
        return webSocketCore.subscribeTo(
            SUBSCRIBE_TYPE_ASSIST_PIPELINE_RUN,
            data,
        )
    }

    override suspend fun sendVoiceData(binaryHandlerId: Int, data: ByteArray): Boolean =
        webSocketCore.sendBytes(byteArrayOf(binaryHandlerId.toByte()) + data)

    override suspend fun getStateChanges(): Flow<StateChangedEvent>? = subscribeToEventsForType(EVENT_STATE_CHANGED)

    override suspend fun getStateChanges(entityIds: List<String>): Flow<TriggerEvent>? =
        subscribeToTrigger("state", mapOf("entity_id" to entityIds))

    override suspend fun getCompressedStateAndChanges(): Flow<CompressedStateChangedEvent>? =
        webSocketCore.subscribeTo(SUBSCRIBE_TYPE_SUBSCRIBE_ENTITIES)

    override suspend fun getCompressedStateAndChanges(entityIds: List<String>): Flow<CompressedStateChangedEvent>? =
        webSocketCore.subscribeTo(SUBSCRIBE_TYPE_SUBSCRIBE_ENTITIES, mapOf("entity_ids" to entityIds))

    override suspend fun getAreaRegistryUpdates(): Flow<AreaRegistryUpdatedEvent>? =
        subscribeToEventsForType(EVENT_AREA_REGISTRY_UPDATED)

    override suspend fun getDeviceRegistryUpdates(): Flow<DeviceRegistryUpdatedEvent>? =
        subscribeToEventsForType(EVENT_DEVICE_REGISTRY_UPDATED)

    override suspend fun getEntityRegistryUpdates(): Flow<EntityRegistryUpdatedEvent>? =
        subscribeToEventsForType(EVENT_ENTITY_REGISTRY_UPDATED)

    private suspend fun <T : Any> subscribeToEventsForType(eventType: String): Flow<T>? =
        webSocketCore.subscribeTo(SUBSCRIBE_TYPE_SUBSCRIBE_EVENTS, mapOf("event_type" to eventType))

    override suspend fun getTemplateUpdates(template: String): Flow<TemplateUpdatedEvent>? =
        webSocketCore.subscribeTo(SUBSCRIBE_TYPE_RENDER_TEMPLATE, mapOf("template" to template))

    private suspend fun subscribeToTrigger(platform: String, data: Map<Any, Any>): Flow<TriggerEvent>? {
        val triggerData = buildMap {
            put("platform", platform)
            putAll(data)
        }
        return webSocketCore.subscribeTo(SUBSCRIBE_TYPE_SUBSCRIBE_TRIGGER, mapOf("trigger" to triggerData))
    }

    override suspend fun getNotifications(): Flow<Map<String, Any>>? = webSocketCore.server()?.let {
        webSocketCore.subscribeTo(
            SUBSCRIBE_TYPE_PUSH_NOTIFICATION_CHANNEL,
            mapOf(
                "webhook_id" to it.connection.webhookId!!,
                "support_confirm" to true,
            ),
            10.seconds,
        )
    }

    override suspend fun ackNotification(confirmId: String): Boolean {
        val response = webSocketCore.server()?.let {
            webSocketCore.sendMessage(
                mapOf(
                    "type" to "mobile_app/push_notification_confirm",
                    "webhook_id" to it.connection.webhookId!!,
                    "confirm_id" to confirmId,
                ),
            )
        }
        return response?.success == true
    }

    override suspend fun commissionMatterDevice(code: String): MatterCommissionResponse? {
        val response = webSocketCore.sendMessage(
            WebSocketRequest(
                message = mapOf(
                    "type" to "matter/commission",
                    "code" to code,
                ),
                // Matter commissioning takes at least 60 seconds + interview
                timeout = matterTimeout,
            ),
        )

        return response?.let {
            MatterCommissionResponse(
                success = response.success == true,
                errorCode = ((response.error as? JsonObject)?.get("code") as? JsonPrimitive)?.intOrNull,
            )
        }
    }

    override suspend fun commissionMatterDeviceOnNetwork(pin: Long, ip: String): MatterCommissionResponse? {
        val response = webSocketCore.sendMessage(
            WebSocketRequest(
                message = buildMap {
                    put("type", "matter/commission_on_network")
                    put("pin", pin)
                    if (isServerAtLeast(HomeAssistantVersion(2024, 1, 0))) {
                        put("ip_addr", ip)
                    }
                },
                // Matter commissioning takes at least 60 seconds + interview
                timeout = matterTimeout,
            ),
        )

        return response?.let {
            MatterCommissionResponse(
                success = response.success == true,
                errorCode = ((response.error as? JsonObject)?.get("code") as? JsonPrimitive)?.intOrNull,
            )
        }
    }

    override suspend fun getThreadDatasets(): List<ThreadDatasetResponse>? {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "thread/list_datasets",
            ),
        )

        val result = (response?.result as? JsonObject)?.get("datasets")
        return if (response?.success == true && result != null) {
            kotlinJsonMapper.decodeFromJsonElement(result)
        } else {
            null
        }
    }

    override suspend fun getThreadDatasetTlv(datasetId: String): ThreadDatasetTlvResponse? {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "thread/get_dataset_tlv",
                "dataset_id" to datasetId,
            ),
        )

        return mapResponse(response)
    }

    override suspend fun addThreadDataset(tlv: ByteArray): Boolean {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "thread/add_dataset_tlv",
                "source" to "Google",
                "tlv" to tlv.toHexString(),
            ),
        )
        return response?.success == true
    }

    override suspend fun getCameraCapabilities(entityId: String): CameraCapabilitiesResponse? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "camera/capabilities",
                "entity_id" to entityId,
            ),
        )

        return mapResponse(socketResponse)
    }

    override suspend fun getCameraWebRtcClientConfig(entityId: String): CameraWebRtcClientConfigResponse? {
        val socketResponse = webSocketCore.sendMessage(
            mapOf(
                "type" to "camera/webrtc/get_client_config",
                "entity_id" to entityId,
            ),
        )

        // The response follows the camelCase W3C dictionaries so it cannot be decoded with the
        // shared snake_case mapper used by mapResponse. The success check avoids decoding an
        // error payload when the camera does not support WebRTC.
        return socketResponse?.takeIf { it.success == true }?.result?.let {
            webRtcJsonMapper.decodeFromJsonElement(it)
        }
    }

    override suspend fun startCameraWebRtcSession(entityId: String, offerSdp: String): Flow<WebRtcEvent>? =
        webSocketCore.subscribeTo(
            SUBSCRIBE_TYPE_CAMERA_WEBRTC_OFFER,
            mapOf(
                "entity_id" to entityId,
                "offer" to offerSdp,
            ),
            // The server closes the session with the connection; replaying the offer would open a
            // new one for a peer connection that is already negotiated
            reconnectPolicy = SubscriptionReconnectPolicy.Complete,
        )

    override suspend fun sendCameraWebRtcCandidate(
        entityId: String,
        sessionId: String,
        candidate: WebRtcCandidate,
    ): Boolean {
        val response = webSocketCore.sendMessage(
            mapOf(
                "type" to "camera/webrtc/candidate",
                "entity_id" to entityId,
                "session_id" to sessionId,
                "candidate" to webRtcJsonMapper.encodeToJsonElement(candidate),
            ),
        )
        return response?.success == true
    }

    /**
     * Update server entry in [serverManager] with information from a [CurrentUserResponse] like user
     * name and admin status.
     */
    private suspend fun updateServerWithUser(user: CurrentUserResponse) {
        webSocketCore.server()?.let { server ->
            val userIdChanged = server.user.id != user.id
            serverManager.updateServer(
                server.copy(
                    user = ServerUserInfo(
                        id = user.id,
                        name = user.name,
                        isOwner = user.isOwner,
                        isAdmin = user.isAdmin,
                        picturePath = if (userIdChanged) null else server.user.picturePath,
                    ),
                ),
            )
        }
    }

    /** Whether the server this repository talks to runs at least [version]. */
    private suspend fun isServerAtLeast(version: HomeAssistantVersion): Boolean =
        webSocketCore.server()?.version?.isAtLeast(version) == true

    private inline fun <reified T> mapResponse(response: RawMessageSocketResponse?): T? =
        response?.result?.run { kotlinJsonMapper.decodeFromJsonElement(this) }
}

/**
 * Minimum server version to use `config/entity_registry/list_for_display`.
 *
 * The command itself exists since 2023.3, but only since 2024.10 (https://github.com/home-assistant/core/pull/125832)
 * is the `en` field the server-resolved display name (`name or original_name`) and the `hn`
 * (`has_entity_name`) flag present. Before 2024.10, `en` was only sent for entities with
 * `has_entity_name` and no user-set name, so it cannot be trusted as the display name. Older
 * servers use `config/entity_registry/list` instead.
 */
private val MIN_VERSION_ENTITY_REGISTRY_DISPLAY = HomeAssistantVersion(year = 2024, month = 10, release = 0)

/** Minimum server version of the `config/floor_registry/list` command (https://github.com/home-assistant/core/pull/110741). */
private val MIN_VERSION_FLOOR_REGISTRY = HomeAssistantVersion(year = 2024, month = 3, release = 0)
