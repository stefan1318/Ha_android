package io.homeassistant.companion.android.stevora

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.homeassistant.companion.android.common.data.integration.Entity
import io.homeassistant.companion.android.common.data.servers.ServerManager
import kotlin.math.roundToInt
import io.homeassistant.companion.android.common.data.websocket.impl.entities.StateChangedEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val bg = StevoraDesign.background
private val tile = StevoraDesign.surface
private val panelBorder = StevoraDesign.border
private val cyan = StevoraDesign.accent
private val white = StevoraDesign.foreground
private val secondary = StevoraDesign.muted

// Server-controlled room/entity inventory; never carry Dunav entity IDs into another home.
// Only the selected OS manifest may populate this panel.
private data class StevoraControl(
    val id: String,
    val room: String,
    val labelBg: String,
    val labelEn: String,
    val actions: Set<String>,
    val category: String,
    val icon: String?,
)

private val visibleDomains = setOf(
    "climate", "light", "switch", "fan", "media_player", "cover",
    "lock", "sensor", "binary_sensor",
)
private fun shownInStevora(entityId: String, friendlyName: String = ""): Boolean =
    entityId.substringBefore('.') in visibleDomains &&
        !entityId.contains("backlight", ignoreCase = true) &&
        !friendlyName.contains("backlight", ignoreCase = true)

private fun localized(bgLanguage: Boolean, bgText: String, enText: String): String = if (bgLanguage) bgText else enText

private fun hvacLabel(mode: String, bgLanguage: Boolean): String = when (mode) {
    "off" -> localized(bgLanguage, "Изкл.", "Off")
    "heat" -> localized(bgLanguage, "Топло", "Heat")
    "cool" -> localized(bgLanguage, "Студено", "Cool")
    "dry" -> localized(bgLanguage, "Изсуш.", "Dry")
    "fan_only" -> localized(bgLanguage, "Вент.", "Fan")
    "heat_cool" -> localized(bgLanguage, "Авто", "Auto")
    else -> mode
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface StevoraServerEntryPoint {
    fun languagesManager(): io.homeassistant.companion.android.settings.language.LanguagesManager
    fun serverManager(): ServerManager
    fun defaultAssistantManager(): io.homeassistant.companion.android.settings.assist.DefaultAssistantManager
    fun assistConfigManager(): io.homeassistant.companion.android.settings.assist.AssistConfigManager
}

/**
 * Native, authenticated, room-based STEVORA controls.
 * Only explicit panel entities are rendered; the HA entity registry additionally
 * suppresses hidden, configuration and diagnostic entries.
 * The dashboard and Home Assistant entities are never modified by this screen.
 */
@Composable
internal fun StevoraLivePanel(
    initialRoom: String = "all",
    wallPanel: StevoraWallPanelSession? = null,
    authorizeDeviceSettings: ((() -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    val bgLanguage = LocalConfiguration.current.locales[0].language == "bg"
    val manager = remember(context) {
        EntryPointAccessors.fromApplication(context, StevoraServerEntryPoint::class.java).serverManager()
    }
    var entities by remember { mutableStateOf<List<Entity>>(emptyList()) }
    var status by remember { mutableStateOf(localized(bgLanguage, "Свързване със STEVORA…", "Connecting to STEVORA…")) }
    var busy by remember { mutableStateOf<String?>(null) }
    var liveConnected by remember { mutableStateOf(false) }
    var selectedRoom by remember(initialRoom) { mutableStateOf(initialRoom) }
    var roomOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var roomNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var panelControls by remember { mutableStateOf<List<StevoraControl>>(emptyList()) }
    var activeControlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var advancedBacklights by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var backlightNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var adaptiveActions by remember { mutableStateOf<Map<String, List<StevoraAdaptiveAction>>?>(null) }
    var temperatureUnit by remember { mutableStateOf<String?>(null) }
    var deviceCategories by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var climateGroups by remember { mutableStateOf<Map<String, List<StevoraClimateGroup>>>(emptyMap()) }
    var activeServerId by remember { mutableStateOf<Int?>(null) }
    var activeInstallationId by remember { mutableStateOf<String?>(null) }
    var temperatureSensorId by remember { mutableStateOf<String?>(null) }
    var humiditySensorId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val preferenceWrites = remember { Dispatchers.IO.limitedParallelism(1) }
    val prefs by androidx.compose.runtime.produceState<android.content.SharedPreferences?>(null, context) {
        value = withContext(Dispatchers.IO) {
            context.getSharedPreferences("stevora.favorites", android.content.Context.MODE_PRIVATE)
        }
    }
    var favoriteScope by remember { mutableStateOf<String?>(null) }
    var administratorScope by remember { mutableStateOf<Int?>(null) }
    var favorites by remember(favoriteScope) { mutableStateOf(emptySet<String>()) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var editingOrder by remember(favoriteScope) { mutableStateOf(false) }
    var tileOrder by remember(favoriteScope) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(prefs, favoriteScope) {
        val store = prefs ?: return@LaunchedEffect
        val key = favoriteScope ?: return@LaunchedEffect
        val (savedFavorites, savedOrder) = withContext(Dispatchers.IO) {
            store.getStringSet(key, emptySet())?.toSet().orEmpty() to
                store.getString("order/$key", null)?.split("\n").orEmpty()
        }
        favorites = savedFavorites
        tileOrder = savedOrder
    }

    // Discover against the currently active HA server. Never use another home's
    // cached manifest or hardcoded Dunav entity IDs after switching servers.
    var manifestGeneration by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(manager, activeServerId) {
        val id = activeServerId ?: return@LaunchedEffect
        manager.webSocketRepository(id).getStevoraManifestChanges()?.collect {
            manifestGeneration++
        }
    }
    LaunchedEffect(manager, bgLanguage, manifestGeneration, wallPanel) {
        while (isActive) {
            liveConnected = false
            adaptiveActions = null
            advancedBacklights = emptyMap()
            backlightNames = emptyMap()
            var pendingEvents: ReceiveChannel<StateChangedEvent>? = null
            try {
                val server = manager.getServer()
                if (server == null || (wallPanel != null && server.id != wallPanel.serverId)) {
                    favoriteScope = null
                    favorites = emptySet()
                    activeServerId = null
                    roomOrder = emptyList()
                    roomNames = emptyMap()
                    panelControls = emptyList()
                    activeControlIds = emptySet()
                    entities = emptyList()
                    temperatureSensorId = null
                    humiditySensorId = null
                    status = localized(bgLanguage, "Добавете Home Hub в настройките", "Connect a Home Hub in Settings")
                } else {
                    if (activeServerId != server.id) {
                        // Clear the prior home's visible UI before any network request.
                        activeInstallationId = null
                        entities = emptyList()
                        selectedCategory = null
                        deviceCategories = emptyMap()
                        climateGroups = emptyMap()
                        temperatureUnit = null
                        roomOrder = emptyList()
                        roomNames = emptyMap()
                        panelControls = emptyList()
                        activeControlIds = emptySet()
                        temperatureSensorId = null
                        humiditySensorId = null
                        favoriteScope = null
                        favorites = emptySet()
                        favoritesOnly = false
                        activeServerId = server.id
                    }
                    val repo = manager.webSocketRepository(server.id)
                    val changes = if (wallPanel == null) repo.getStateChanges()
                    else repo.getStevoraPanelStateChanges(wallPanel.installationId, wallPanel.panelId)
                    if (changes == null) {
                        status = localized(bgLanguage, "Няма връзка — нов опит…", "Hub unavailable — retrying")
                    } else {
                        val received = changes.produceIn(this)
                        pendingEvents = received
                        val manifestRaw = repo.getStevoraManifestJson(if (bgLanguage) "bg" else "en", wallPanel?.panelId)
                        val manifestOk = manifestRaw != null &&
                            StevoraHomeProjection.apply(server.id, manifestRaw)
                        if (!manifestOk) StevoraHomeProjection.clear(server.id)
                        val manifest = if (manifestOk) StevoraHomeProjection.home.value[server.id] else null

                        if (manifest == null || (wallPanel != null && manifest.installationId != wallPanel.installationId)) {
                            entities = emptyList()
                            roomOrder = emptyList()
                            roomNames = emptyMap()
                            panelControls = emptyList()
                            activeControlIds = emptySet()
                            temperatureSensorId = null
                            humiditySensorId = null
                            status =
                                localized(
                                    bgLanguage,
                                    "Липсва съвместим STEVORA OS манифест",
                                    "Compatible STEVORA OS manifest unavailable",
                                )
                            kotlinx.coroutines.delay(5_000)
                            continue
                        }

                        val language = if (bgLanguage) "bg" else "en"
                        val rawCatalog = repo.getStevoraCapabilityCatalogJson(language, manifest.installationId, wallPanel?.panelId)
                        adaptiveActions = parseStevoraAdaptiveActions(rawCatalog, manifest.installationId, language)
                        val deviceCatalog = parseStevoraDeviceCatalog(rawCatalog, manifest.installationId, language)
                        temperatureUnit = repo.getConfig()?.unitSystem?.get("temperature")
                        deviceCategories = deviceCatalog?.categories.orEmpty()
                        climateGroups = deviceCatalog?.climateGroups.orEmpty()
                        if (selectedCategory !in deviceCategories.keys) selectedCategory = null

                        // The entity registry marks HA-hidden and config/diagnostic helpers.
                        // A missing registry must never make actions available.
                        val registry = if (wallPanel == null) repo.getEntityRegistry().orEmpty() else emptyList()
                        val excludedIds = registry.filter {
                            it.hiddenBy != null || it.entityCategory != null
                        }.map { it.entityId }.toSet()
                        val snapshot = if (wallPanel == null) repo.getStates()
                        else repo.getStevoraPanelStates(wallPanel.installationId, wallPanel.panelId)
                        if (snapshot == null) {
                            status = localized(bgLanguage, "Няма връзка — нов опит…", "Hub unavailable — retrying")
                        } else {
                            val user = repo.getCurrentUser()
                            favoriteScope = user?.let { "${server.id}/${manifest.installationId}/${it.id}" }
                            administratorScope = server.id.takeIf { wallPanel == null && (user?.isAdmin == true || user?.isOwner == true) }
                            val sourceRooms = manifest.rooms.filter { wallPanel == null || it.id in wallPanel.allowedRoomIds }
                            val mappedEntities = manifest.entityMappings
                            val byId = snapshot.associateBy { it.entityId }
                            val display = sourceRooms.flatMap { room ->
                                mappedEntities[room.id].orEmpty().distinct().mapNotNull { id ->
                                    val entity = byId[id] ?: return@mapNotNull null
                                    val name = entity.attributes["friendly_name"] as? String
                                        ?: id.substringAfter('.').replace('_', ' ')
                                    if (id in excludedIds || !shownInStevora(id, name) ||
                                        deviceCatalog?.devices?.get(id)?.advancedBacklight == true
                                    ) {
                                        null
                                    } else {
                                        val presentation = deviceCatalog?.devices?.get(id)
                                        StevoraControl(
                                            id = id,
                                            room = room.id,
                                            labelBg = presentation?.name ?: manifest.localizedEntityNames[id] ?: name,
                                            labelEn = presentation?.name ?: manifest.localizedEntityNames[id] ?: name,
                                            actions = manifest.controlsByEntity[id].orEmpty(),
                                            category = presentation?.category ?: entity.domain,
                                            icon = presentation?.icon,
                                        )
                                    }
                                }
                            }.distinctBy { it.id }
                            val allowed = display.map { it.id }.toSet()
                            val capabilityDevices = deviceCatalog?.devices.orEmpty()
                            val childDevices = capabilityDevices.filterValues { it.advancedBacklight }
                            advancedBacklights = display.mapNotNull { control ->
                                val children = deviceCatalog?.advancedBacklightsFor(control.id, control.room).orEmpty()
                                (control.id to children).takeIf { children.isNotEmpty() }
                            }.toMap()
                            backlightNames = childDevices.mapNotNull { (id, child) -> child.name?.let { id to it } }.toMap()
                            val observed = allowed + advancedBacklights.values.flatten()
                            activeServerId = server.id
                            activeInstallationId = manifest.installationId
                            roomOrder = sourceRooms.map { it.id }
                            roomNames = sourceRooms.associate { it.id to it.name }
                            panelControls = display
                            activeControlIds = display.filter { it.actions.isNotEmpty() }.map { it.id }.toSet()
                            if (selectedRoom != "all" && selectedRoom !in roomOrder) selectedRoom = "all"
                            entities = snapshot.filter { it.entityId in observed }
                            // Informational telemetry is picked by HA device class, not a
                            // particular home's HomePod entity ID.
                            val sensors = entities.filter { it.domain == "sensor" }
                            temperatureSensorId = sensors.firstOrNull {
                                it.attributes["device_class"] == "temperature"
                            }?.entityId
                            humiditySensorId = sensors.firstOrNull {
                                it.attributes["device_class"] == "humidity"
                            }?.entityId
                            liveConnected = true
                            status = localized(
                                bgLanguage,
                                "STEVORA manifest • свързано",
                                "STEVORA manifest • connected",
                            ) + " • " + display.size + " entities"

                            // Refresh active server + manifest at least every 20 s, even if
                            // state-change events keep the previous server's stream alive.
                            kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                                for (event in received) {
                                    entities = applyStevoraStateEvent(entities, observed, event)
                                }
                            }
                            status = localized(bgLanguage, "Опресняване на STEVORA…", "Refreshing STEVORA…")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                liveConnected = false
                status = localized(bgLanguage, "Проблем с връзката — нов опит…", "Connection unavailable — retrying")
            } finally {
                pendingEvents?.cancel()
            }
            liveConnected = false
            delay(2_000L)
        }
    }

    fun executeAdaptive(
        target: Int?,
        entity: Entity,
        action: StevoraAdaptiveAction,
        parameters: Map<String, Any>,
        confirmed: Boolean,
        advancedParent: String? = null,
    ) {
        val installationId = activeInstallationId ?: return
        val permitted = if (advancedParent == null) {
            entity.entityId in activeControlIds
        } else {
            action.confirmationRequired && confirmed &&
                entity.entityId in advancedBacklights[advancedParent].orEmpty()
        }
        if (target == null ||
            target != activeServerId ||
            !liveConnected ||
            busy != null ||
            !permitted ||
            entities.firstOrNull { it.entityId == entity.entityId }?.state.let {
                it == null || it in setOf("unknown", "unavailable")
            } ||
            action !in adaptiveActions?.get(entity.entityId).orEmpty()
        ) {
            return
        }
        busy = entity.entityId
        scope.launch {
            try {
                if (manager.getServer()?.id != target || activeInstallationId != installationId) return@launch
                val accepted = manager.webSocketRepository(target).executeStevoraCapabilityAction(
                    installationId,
                    action.capabilityId,
                    action.id,
                    parameters,
                    confirmed,
                    panelId = wallPanel?.panelId,
                )
                if (!accepted) status = localized(bgLanguage, "Командата беше отказана", "Command rejected")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = localized(bgLanguage, "Командата не беше изпълнена", "Command failed — check the hub")
            } finally {
                busy = null
            }
        }
    }

    fun execute(entity: Entity, service: String, data: Map<String, Any?> = emptyMap()) {
        if (wallPanel != null) return
        if (!liveConnected || busy != null || entity.entityId !in activeControlIds) return
        val targetServerId = activeServerId ?: return
        busy = entity.entityId
        scope.launch {
            try {
                // Never dispatch a command to a previous home after server switching.
                if (manager.getServer()?.id != targetServerId) {
                    status =
                        localized(bgLanguage, "Домът е сменен — обновете екрана", "Home changed — refresh the view")
                    return@launch
                }
                val required = when (service) {
                    "turn_on", "turn_off" -> when {
                        "color_temp_kelvin" in data -> "color_temp"
                        "effect" in data -> "effect"
                        "brightness" in data -> "brightness"
                        "rgb_color" in data -> "color"
                        else -> "toggle"
                    }
                    "media_play_pause" -> "play_pause"
                    "volume_set" -> "volume"
                    "set_cover_position" -> "position"
                    "set_cover_tilt_position" -> "tilt"
                    "set_percentage" -> "percentage"
                    "set_direction" -> "direction"
                    "oscillate" -> "oscillate"
                    "set_preset_mode" -> "preset_mode"
                    "set_fan_mode" -> "fan_mode"
                    "set_swing_mode" -> "swing_mode"
                    "select_source" -> "source"
                    "set_temperature" -> "temperature"
                    "set_hvac_mode" -> "hvac_mode"
                    "open_cover", "stop_cover", "close_cover" -> service.removeSuffix("_cover")
                    else -> return@launch
                }
                val allowed = StevoraHomeProjection.home.value[targetServerId]?.controlsByEntity?.get(
                    entity.entityId,
                ).orEmpty()
                if (required !in allowed || entity.state in setOf("unknown", "unavailable")) return@launch
                manager.integrationRepository(targetServerId).callAction(
                    entity.domain,
                    service,
                    data + ("entity_id" to entity.entityId),
                )
                // State_changed WebSocket events update the affected tile.
                // Do not issue a whole-home snapshot after each command.
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = localized(bgLanguage, "Командата не беше изпълнена", "Command failed — check the hub")
            } finally {
                busy = null
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(StevoraDesign.gradient)) {
        val wide = maxWidth >= 700.dp
        val sidePadding = if (wide) 28.dp else 16.dp
        val contentWidth = maxWidth - sidePadding * 2
        val columns = ((contentWidth + StevoraDesign.gridGap) /
            (StevoraDesign.deviceCardMinWidth + StevoraDesign.gridGap)).toInt().coerceIn(1, 3)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = sidePadding, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("STEVORA", fontSize = 28.sp, color = white, letterSpacing = 3.sp)
                    Text(
                        localized(bgLanguage, "HOME • КОНТРОЛЕН ЦЕНТЪР", "HOME • COMMAND CENTER"),
                        fontSize = 11.sp,
                        color = cyan,
                        letterSpacing = 1.sp,
                    )
                }
                Text(
                    if (liveConnected) "● ONLINE" else "● OFFLINE",
                    color = if (status.startsWith("Connected") ||
                        status.startsWith("Свързано")
                    ) {
                        Color(0xFF4CE0B3)
                    } else {
                        secondary
                    },
                    fontSize = 12.sp,
                )
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = tile),
                shape = RoundedCornerShape(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(localized(bgLanguage, "Моят дом", "My Home"), color = white, fontSize = 22.sp)
                        Text(status, color = secondary, fontSize = 12.sp)
                    }
                    Text("⌂", color = cyan, fontSize = 38.sp)
                }
            }
            val temp = entities.firstOrNull { it.entityId == temperatureSensorId }
            val humidity = entities.firstOrNull { it.entityId == humiditySensorId }
            if (temp != null || humidity != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(
                        Triple(
                            localized(bgLanguage, "Температура", "Temperature"),
                            temp,
                            temp?.attributes?.get("unit_of_measurement") as? String ?: "",
                        ),
                        Triple(localized(bgLanguage, "Влажност", "Humidity"), humidity, "%"),
                    ).forEach { (label, sensor, unit) ->
                        val state = sensor?.state?.takeUnless {
                            it == "unknown" || it == "unavailable"
                        }
                        StevoraMetricCard(
                            label = label,
                            value = if (state == null) "—" else "$state $unit",
                            detail = localized(bgLanguage, "HA датчик", "HA sensor"),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Text(
                localized(bgLanguage, "ПОМЕЩЕНИЯ", "ROOMS"),
                color = secondary,
                fontSize = 12.sp,
                letterSpacing = 2.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (favoriteScope != null) {
                    if (favoriteScope != null && prefs != null && wallPanel == null) {
                        TextButton(onClick = { editingOrder = !editingOrder }) {
                            Text(if (editingOrder) localized(bgLanguage, "Готово", "Done") else localized(bgLanguage, "Подредба", "Reorder"))
                        }
                    }
                    OutlinedButton(onClick = { favoritesOnly = !favoritesOnly }) {
                        Text((if (favoritesOnly) "★ " else "☆ ") + localized(bgLanguage, "Избрани", "Favorites"))
                    }
                }
                (if (wallPanel == null) listOf("all") + roomOrder else roomOrder).forEach { room ->
                    val title = if (room == "all") {
                        localized(bgLanguage, "Всички", "All rooms")
                    } else {
                        roomNames[room] ?: room
                    }
                    val active = selectedRoom == room
                    Card(
                        modifier = Modifier.clickable { selectedRoom = room },
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = if (active) cyan else tile),
                    ) {
                        Text(
                            title,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                            color = if (active) bg else white,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
            val availableCategories = deviceCategories.filterKeys { category ->
                panelControls.any { it.category == category }
            }
            if (availableCategories.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text(localized(bgLanguage, "Устройства", "Devices")) },
                    )
                    availableCategories.forEach { (category, label) ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text("${stevoraDeviceGlyph(category)} $label") },
                        )
                    }
                }
            }
            val selectedRooms = if (selectedRoom == "all") roomOrder else listOf(selectedRoom)
            val climate = climateGroups[selectedCategory]
            val groups = if (climate.isNullOrEmpty()) {
                selectedRooms.map { room ->
                    StevoraClimateGroup(room, panelControls.filter {
                        it.room == room && (selectedCategory == null || it.category == selectedCategory)
                    }.map { it.id }.toSet())
                }
            } else {
                climate.filter { selectedRoom == "all" || it.areaId == selectedRoom }
            }
            groups.forEach { section ->
                val items = panelControls
                    .filter { it.id in section.entityIds && (!favoritesOnly || it.id in favorites) }
                    .mapNotNull { control ->
                        entities.firstOrNull { it.entityId == control.id }?.let { control to it }
                    }.sortedBy { (control, _) -> tileOrder.indexOf(control.id).takeIf { it >= 0 } ?: Int.MAX_VALUE }
                if (items.isNotEmpty()) {
                    val title = section.areaId?.let { roomNames[it] ?: it }
                        ?: localized(bgLanguage, "Обща система", "Shared system")
                    Text(title, color = white, fontSize = 21.sp)
                    items.chunked(columns).forEach { group ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(StevoraDesign.gridGap),
                        ) {
                            group.forEach { (control, entity) ->
                                androidx.compose.foundation.layout.Box(modifier = Modifier.weight(1f)) {
                                    val controlName = if (bgLanguage) control.labelBg else control.labelEn
                                    val isEnergy = control.category == "energy"
                                    val energyUnit = (entity.attributes["unit_of_measurement"] as? String)
                                        ?.takeIf { isEnergy }
                                    val energyReading = stevoraEnergyReading(entity.state, energyUnit)
                                    val reading = energyReading?.localizedLabel(bgLanguage)
                                        ?: stevoraDeviceReading(entity, bgLanguage)
                                    val childIds = advancedBacklights[control.id].orEmpty()
                                    var expanded by androidx.compose.runtime.saveable.rememberSaveable(
                                        activeServerId,
                                        entity.entityId,
                                    ) {
                                        mutableStateOf(false)
                                    }
                                    var deviceSettingsAuthorized by remember(activeServerId, entity.entityId, wallPanel, expanded) {
                                        mutableStateOf(false)
                                    }
                                    var settingsOpen by remember(activeServerId, entity.entityId) { mutableStateOf(false) }
                                    val openDevice = { expanded = true }
                                    val activeColor by animateColorAsState(
                                        targetValue = if (entity.state == "on" ||
                                            (entity.domain == "climate" && entity.state != "off")
                                        ) {
                                            StevoraDesign.surfaceRaised
                                        } else {
                                            tile
                                        },
                                        animationSpec = tween(320),
                                        label = "stevora-device-state",
                                    )
                                    StevoraDeviceTileFrame(color = activeColor, onOpen = openDevice) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            TextButton(onClick = openDevice, modifier = Modifier.weight(1f)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    StevoraLiveDeviceIcon(entity, control.category, control.icon, liveConnected)
                                                    Text(controlName, color = white, fontSize = 17.sp)
                                                }
                                            }
                                            favoriteScope?.takeIf { prefs != null }?.let { key ->
                                                androidx.compose.material3.TextButton(onClick = {
                                                    favorites =
                                                        if (entity.entityId in
                                                            favorites
                                                        ) {
                                                            favorites - entity.entityId
                                                        } else {
                                                            favorites + entity.entityId
                                                        }
                                                    val selected = favorites
                                                    scope.launch(preferenceWrites) { prefs?.edit()?.putStringSet(key, selected)?.apply() }
                                                }) {
                                                    Text(
                                                        if (entity.entityId in favorites) "★" else "☆",
                                                        modifier = Modifier.semantics {
                                                            contentDescription =
                                                                localized(bgLanguage, "Избрани", "Favorite")
                                                        },
                                                    )
                                                }
                                            }
                                            if (busy == entity.entityId) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    color = cyan,
                                                    strokeWidth = 2.dp,
                                                )
                                            }
                                        }
                                        Text(reading, color = secondary)
                                        if (editingOrder && wallPanel == null) {
                                            val ids = items.map { it.first.id }
                                            val index = ids.indexOf(control.id)
                                            Row {
                                                for ((offset, label) in listOf(
                                                    -1 to localized(bgLanguage, "Нагоре", "Move up"),
                                                    1 to localized(bgLanguage, "Надолу", "Move down"),
                                                )) {
                                                    TextButton(enabled = index + offset in ids.indices, onClick = {
                                                        val updated = ids.toMutableList()
                                                        updated.add(index + offset, updated.removeAt(index))
                                                        tileOrder = tileOrder.filterNot { it in ids } + updated
                                                        favoriteScope?.takeIf { prefs != null }?.let { key ->
                                                            val ordered = tileOrder.joinToString("\n")
                                                            scope.launch(preferenceWrites) { prefs?.edit()?.putString("order/$key", ordered)?.apply() }
                                                        }
                                                    }) { Text(label) }
                                                }
                                            }
                                        } else if (liveConnected && entity.entityId in activeControlIds &&
                                            entity.state !in setOf("unknown", "unavailable")
                                        ) {
                                            val powerAction = if (entity.state == "off") "turn_on" else "turn_off"
                                            val ids = when (entity.domain) {
                                                "light", "switch", "fan", "climate" -> setOf(powerAction)
                                                "media_player" -> if (entity.state == "off") setOf("turn_on") else setOf("media_play_pause", "turn_off")
                                                "cover" -> setOf(when (entity.state) {
                                                    "opening", "closing" -> "stop_cover"
                                                    "closed" -> "open_cover"
                                                    else -> "close_cover"
                                                })
                                                "vacuum" -> if (entity.state == "cleaning") setOf("pause", "return_to_base") else setOf("start", "return_to_base")
                                                else -> emptySet()
                                            }
                                            val issued = adaptiveActions?.get(entity.entityId).orEmpty().filter {
                                                it.id in ids && it.parameters.isEmpty() && !it.confirmationRequired
                                            }
                                            issued.forEach { action ->
                                                StevoraAdaptiveActionControl(
                                                    action, bgLanguage, busy == null,
                                                    powerOn = stevoraPowerState(entity.domain, entity.state),
                                                ) { parameters, confirmed ->
                                                    executeAdaptive(activeServerId, entity, action, parameters, confirmed)
                                                }
                                            }
                                            if (adaptiveActions == null && wallPanel == null && "toggle" in control.actions &&
                                                entity.domain in setOf("light", "switch", "fan") && entity.state in setOf("on", "off")
                                            ) {
                                                StevoraPowerSwitch(
                                                    on = entity.state == "on",
                                                    bg = bgLanguage,
                                                    label = if (entity.state == "on") localized(bgLanguage, "Изключи", "Turn off")
                                                        else localized(bgLanguage, "Включи", "Turn on"),
                                                    enabled = busy == null,
                                                    onClick = { execute(entity, powerAction) },
                                                )
                                            }
                                        }
                                    }
                                    val adminServer = administratorScope
                                    if (settingsOpen && wallPanel == null && liveConnected && adminServer != null &&
                                        adminServer == activeServerId
                                    ) {
                                        androidx.compose.ui.window.Dialog(onDismissRequest = { settingsOpen = false }) {
                                            androidx.compose.material3.Surface {
                                                StevoraManagersHome(
                                                    StevoraSettingsPage.Devices,
                                                    adminServer,
                                                    onBack = { settingsOpen = false },
                                                    initialEntity = entity.entityId,
                                                )
                                            }
                                        }
                                    }
                                    if (expanded) {
                                        AlertDialog(
                                            onDismissRequest = { expanded = false },
                                            title = { Text(listOfNotNull(controlName, roomNames[control.room]).joinToString(" · ")) },
                                            confirmButton = {
                                                TextButton(onClick = { expanded = false }) {
                                                    Text(localized(bgLanguage, "Затвори", "Close"))
                                                }
                                            },
                                            text = {
                                                Column(
                                                    Modifier.verticalScroll(rememberScrollState()),
                                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Text(reading)
                                                    if (wallPanel == null && liveConnected && administratorScope != null &&
                                                        administratorScope == activeServerId
                                                    ) {
                                                        OutlinedButton(onClick = {
                                                            expanded = false
                                                            settingsOpen = true
                                                        }) {
                                                            Text(localized(bgLanguage, "Настройки на устройството", "Device settings"))
                                                        }
                                                    }
                                                    if (childIds.isNotEmpty() && wallPanel != null && !deviceSettingsAuthorized) {
                                                        OutlinedButton(onClick = {
                                                            authorizeDeviceSettings?.invoke { deviceSettingsAuthorized = true }
                                                        }, enabled = authorizeDeviceSettings != null) {
                                                            Text(localized(bgLanguage, "Настройки на устройството · ПИН", "Device settings · PIN"))
                                                        }
                                                    }
                                                    if (childIds.isNotEmpty() && (wallPanel == null || deviceSettingsAuthorized)) {
                                                        var showBacklights by remember(control.id) { mutableStateOf(false) }
                                                        OutlinedButton(onClick = { showBacklights = !showBacklights }) {
                                                            Text(localized(bgLanguage, "Разширени подсветки", "Advanced backlights"))
                                                        }
                                                        if (showBacklights) {
                                                            for (childId in childIds) {
                                                                val child = entities.firstOrNull { it.entityId == childId } ?: continue
                                                                Text(backlightNames[childId] ?: localized(bgLanguage, "Подсветка", "Backlight"))
                                                                Text(stevoraDeviceReading(child, bgLanguage))
                                                                adaptiveActions?.get(childId).orEmpty().filter {
                                                                    it.confirmationRequired
                                                                }.forEach { action ->
                                                                    androidx.compose.runtime.key(childId, action.id) {
                                                                        StevoraAdaptiveActionControl(
                                                                            action,
                                                                            bgLanguage,
                                                                            enabled = liveConnected && busy == null &&
                                                                                child.state !in setOf("unavailable", "unknown"),
                                                                        ) { parameters, confirmed ->
                                                                            executeAdaptive(
                                                                                activeServerId, child, action, parameters,
                                                                                confirmed, advancedParent = control.id,
                                                                            )
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                    val historyUnit = stevoraEnergyReading("0", energyUnit)?.unit
                                                    if (historyUnit != null) {
                                                        val historyServer = activeServerId
                                                        androidx.compose.runtime.key(
                                                            historyServer,
                                                            activeInstallationId,
                                                            entity.entityId,
                                                            historyUnit,
                                                        ) {
                                                            StevoraEnergyHistory(historyUnit, liveConnected, bgLanguage) { start, end ->
                                                                if (historyServer == null || manager.getServer()?.id != historyServer) {
                                                                    null
                                                                } else {
                                                                    val history = manager.webSocketRepository(historyServer)
                                                                        .getStevoraEnergyHistory(start, end, entity.entityId)
                                                                    if (manager.getServer()?.id == historyServer) {
                                                                        history?.get(entity.entityId) as? kotlinx.serialization.json.JsonArray
                                                                            ?: history?.let { kotlinx.serialization.json.JsonArray(emptyList()) }
                                                                    } else {
                                                                        null
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                    val available =
                                                        entity.state != "unavailable" && entity.state != "unknown"
                                                    if (!isEnergy && wallPanel == null && available && liveConnected) {
                                                        StevoraDeviceOptions(entity, control.actions, bgLanguage) {
                                                                service,
                                                                fields,
                                                            ->
                                                            execute(entity, service, fields)
                                                        }
                                                    }
                                                    val catalog = adaptiveActions
                                                    if (available && liveConnected && catalog != null) {
                                                        val target = activeServerId
                                                        val canAct = busy == null && entity.entityId in activeControlIds
                                                        val actions = catalog[entity.entityId].orEmpty()
                                                        val on = stevoraPowerState(entity.domain, entity.state)
                                                        val power = on?.let { active ->
                                                            actions.firstOrNull {
                                                                it.id == (if (active) "turn_off" else "turn_on") && it.parameters.isEmpty()
                                                            }
                                                        }
                                                        val detailActions = if (isEnergy || wallPanel != null ||
                                                            entity.domain in setOf("media_player", "cover")
                                                        ) {
                                                            actions.filter {
                                                                power == null || it == power || it.parameters.isNotEmpty() ||
                                                                    it.id !in setOf("turn_on", "turn_off", "toggle")
                                                            }
                                                        } else {
                                                            listOfNotNull(power)
                                                        }
                                                        detailActions.forEach { action ->
                                                            androidx.compose.runtime.key(
                                                                target,
                                                                entity.entityId,
                                                                action.id,
                                                            ) {
                                                                StevoraAdaptiveActionControl(
                                                                    action,
                                                                    bgLanguage,
                                                                    canAct,
                                                                    powerOn = on,
                                                                    reported = action.parameters.keys.mapNotNull { key ->
                                                                        val value = when (key) {
                                                                            "brightness_pct" -> (entity.attributes["brightness"] as? Number)
                                                                                ?.let { (it.toDouble() * 100 / 255).toInt() }
                                                                            "position" -> entity.attributes["current_position"]
                                                                            "hvac_mode" -> entity.state
                                                                            else -> entity.attributes[key]
                                                                        }
                                                                        value?.toString()?.let { key to it }
                                                                    }.toMap(),
                                                                ) {
                                                                        parameters,
                                                                        confirmed,
                                                                    ->
                                                                    executeAdaptive(
                                                                        target,
                                                                        entity,
                                                                        action,
                                                                        parameters,
                                                                        confirmed,
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    } else if (isEnergy || wallPanel != null || control.actions.isEmpty() ||
                                                        !available ||
                                                        !liveConnected
                                                    ) {
                                                        // The dialog still presents the live reading above.
                                                    } else if (entity.domain == "media_player") {
                                                        if ("play_pause" in control.actions) {
                                                            OutlinedButton(onClick = {
                                                                execute(entity, "media_play_pause")
                                                            }) {
                                                                Text(
                                                                    localized(
                                                                        bgLanguage,
                                                                        "Пусни / пауза",
                                                                        "Play / pause",
                                                                    ),
                                                                )
                                                            }
                                                        }
                                                        val volume = (entity.attributes["volume_level"] as? Number)?.toFloat()
                                                        if ("volume" in control.actions && volume != null) {
                                                            var level by remember(entity.entityId, volume) {
                                                                mutableStateOf(volume.coerceIn(0f, 1f))
                                                            }
                                                            Text(
                                                                localized(bgLanguage, "Сила на звука", "Volume"),
                                                                color = secondary,
                                                            )
                                                            Slider(value = level, colors = stevoraControlSliderColors(), onValueChange = {
                                                                level = it
                                                            }, onValueChangeFinished = {
                                                                execute(
                                                                    entity,
                                                                    "volume_set",
                                                                    mapOf(
                                                                        "volume_level" to level,
                                                                    ),
                                                                )
                                                            })
                                                        }
                                                    } else if (entity.domain == "cover") {
                                                        listOf("open", "stop", "close").filter {
                                                            it in control.actions
                                                        }.forEach { action ->
                                                            OutlinedButton(onClick = {
                                                                execute(entity, action + "_cover")
                                                            }) {
                                                                Text(
                                                                    when (action) {
                                                                        "open" -> localized(
                                                                            bgLanguage,
                                                                            "Отвори",
                                                                            "Open",
                                                                        )
                                                                        "close" -> localized(
                                                                            bgLanguage,
                                                                            "Затвори",
                                                                            "Close",
                                                                        )
                                                                        else -> localized(bgLanguage, "Спри", "Stop")
                                                                    },
                                                                )
                                                            }
                                                        }
                                                    } else if (entity.domain == "climate") {
                                                        val current = entity.attributes["current_temperature"] as? Number
                                                        val currentReading = current?.toFloat()
                                                        val animatedRoomTemp by animateFloatAsState(
                                                            targetValue = currentReading ?: 0f,
                                                            animationSpec = tween(600),
                                                            label = "stevora-room-temperature",
                                                        )
                                                        Card(
                                                            colors = CardDefaults.cardColors(
                                                                containerColor = StevoraDesign.background,
                                                            ),
                                                            shape = RoundedCornerShape(18.dp),
                                                            modifier = Modifier.fillMaxWidth(),
                                                        ) {
                                                            Column(
                                                                Modifier.fillMaxWidth().padding(16.dp),
                                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                                            ) {
                                                                Text(
                                                                    localized(
                                                                        bgLanguage,
                                                                        "ТЕМПЕРАТУРА В СТАЯТА",
                                                                        "ROOM TEMPERATURE",
                                                                    ),
                                                                    color = secondary,
                                                                    fontSize = 11.sp,
                                                                )
                                                                Text(
                                                                    if (currentReading ==
                                                                        null
                                                                    ) {
                                                                        "—"
                                                                    } else {
                                                                        "%.1f %s".format(animatedRoomTemp, temperatureUnit ?: "°")
                                                                    },
                                                                    color = white,
                                                                    fontSize = 35.sp,
                                                                )
                                                            }
                                                        }
                                                        val mode = entity.state
                                                        val modes = (entity.attributes["hvac_modes"] as? List<*>)
                                                            ?.filterIsInstance<String>().orEmpty()
                                                        Text(
                                                            localized(bgLanguage, "Режим: ", "Mode: ") +
                                                                hvacLabel(mode, bgLanguage),
                                                            color = secondary,
                                                            fontSize = 13.sp,
                                                        )
                                                        // Wrap modes into a responsive two-column grid instead of
                                                        // clipping buttons inside a narrow tablet card.
                                                        modes.filter {
                                                            "hvac_mode" in control.actions
                                                        }.chunked(2).forEach { modeRow ->
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            ) {
                                                                modeRow.forEach { supportedMode ->
                                                                    val selected = supportedMode == mode
                                                                    Button(
                                                                        modifier = Modifier.weight(1f),
                                                                        onClick = {
                                                                            if (!selected) {
                                                                                execute(
                                                                                    entity,
                                                                                    "set_hvac_mode",
                                                                                    mapOf(
                                                                                        "hvac_mode" to supportedMode,
                                                                                    ),
                                                                                )
                                                                            }
                                                                        },
                                                                        enabled = busy != entity.entityId,
                                                                        colors = ButtonDefaults.buttonColors(
                                                                            containerColor = if (selected) {
                                                                                cyan
                                                                            } else {
                                                                                Color(
                                                                                    0xFF254158,
                                                                                )
                                                                            },
                                                                            contentColor = if (selected) bg else white,
                                                                        ),
                                                                    ) {
                                                                        Text(
                                                                            hvacLabel(supportedMode, bgLanguage),
                                                                            fontSize = 12.sp,
                                                                            maxLines = 1,
                                                                        )
                                                                    }
                                                                }
                                                                if (modeRow.size == 1) Spacer(Modifier.weight(1f))
                                                            }
                                                        }
                                                        val range =
                                                            stevoraTemperatureRange(entity.attributes, temperatureUnit)
                                                        if ("temperature" in control.actions && range != null) {
                                                            val canSet = busy != entity.entityId
                                                            Row(
                                                                Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.SpaceEvenly,
                                                                verticalAlignment = Alignment.CenterVertically,
                                                            ) {
                                                                OutlinedButton(
                                                                    onClick = {
                                                                        execute(
                                                                            entity,
                                                                            "set_temperature",
                                                                            mapOf(
                                                                                "temperature" to range.lower,
                                                                            ),
                                                                        )
                                                                    },
                                                                    enabled = canSet && range.lower != null,
                                                                ) { Text("−") }
                                                                Text(
                                                                    range.target.toString() + (temperatureUnit ?: "°"),
                                                                    color = cyan,
                                                                    fontSize = 24.sp,
                                                                )
                                                                OutlinedButton(
                                                                    onClick = {
                                                                        execute(
                                                                            entity,
                                                                            "set_temperature",
                                                                            mapOf(
                                                                                "temperature" to range.higher,
                                                                            ),
                                                                        )
                                                                    },
                                                                    enabled = canSet && range.higher != null,
                                                                ) { Text("+") }
                                                            }
                                                            Text(
                                                                "${range.min}–${range.max}${temperatureUnit ?: "°"}",
                                                                color = secondary,
                                                            )
                                                        }
                                                    } else if (entity.domain == "light" ||
                                                        entity.domain == "fan" ||
                                                        entity.domain == "switch"
                                                    ) {
                                                        if (adaptiveActions == null && "toggle" in control.actions &&
                                                            entity.state in setOf("on", "off")
                                                        ) {
                                                            val on = entity.state == "on"
                                                            StevoraPowerSwitch(
                                                                on = on,
                                                                label = if (on) localized(bgLanguage, "Изключи", "Turn off")
                                                                    else localized(bgLanguage, "Включи", "Turn on"),
                                                                enabled = busy == null,
                                                                bg = bgLanguage,
                                                                onClick = { execute(entity, if (on) "turn_off" else "turn_on") },
                                                            )
                                                        }
                                                        val colorModes = (entity.attributes["supported_color_modes"] as? List<*>)
                                                            ?.filterIsInstance<String>().orEmpty()
                                                        val hasRgb = colorModes.any {
                                                            it in setOf("rgb", "rgbw", "rgbww", "hs", "xy")
                                                        }
                                                        if (entity.domain == "light" &&
                                                            (
                                                                "brightness" in control.actions ||
                                                                    (hasRgb && "color" in control.actions)
                                                                )
                                                        ) {
                                                            val brightness = (entity.attributes["brightness"] as? Number)?.toInt()
                                                            val percent = ((brightness ?: 255) * 100f / 255f).roundToInt().coerceIn(
                                                                1,
                                                                100,
                                                            )
                                                            var brightnessPercent by remember(
                                                                entity.entityId,
                                                                percent,
                                                            ) {
                                                                mutableStateOf(percent.toFloat())
                                                            }
                                                            val animatedBrightness by animateFloatAsState(
                                                                targetValue = brightnessPercent,
                                                                animationSpec = tween(260),
                                                                label = "stevora-led-brightness",
                                                            )
                                                            val rgb = (entity.attributes["rgb_color"] as? List<*>)
                                                                ?.mapNotNull { (it as? Number)?.toInt() }
                                                            val stripColor = if (rgb != null && rgb.size >= 3) {
                                                                Color(
                                                                    rgb[0].coerceIn(0, 255),
                                                                    rgb[1].coerceIn(0, 255),
                                                                    rgb[2].coerceIn(0, 255),
                                                                )
                                                            } else {
                                                                Color.White
                                                            }
                                                            val animatedStripColor by animateColorAsState(
                                                                targetValue = if (entity.state ==
                                                                    "on"
                                                                ) {
                                                                    stripColor
                                                                } else {
                                                                    StevoraDesign.border
                                                                },
                                                                animationSpec = tween(450),
                                                                label = "stevora-led-color",
                                                            )
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                            ) {
                                                                Box(
                                                                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                                                                        .background(animatedStripColor),
                                                                )
                                                                Column {
                                                                    Text(
                                                                        localized(bgLanguage, "LED ЦВЯТ", "LED COLOR"),
                                                                        color = secondary,
                                                                        fontSize = 11.sp,
                                                                    )
                                                                    Text(
                                                                        if (entity.state == "on") {
                                                                            localized(bgLanguage, "Активна", "Active")
                                                                        } else {
                                                                            localized(bgLanguage, "Изключена", "Off")
                                                                        },
                                                                        color = white,
                                                                    )
                                                                }
                                                            }
                                                            if (available) {
                                                                if ("brightness" in control.actions) {
                                                                    Text(
                                                                        localized(bgLanguage, "Яркост", "Brightness") +
                                                                            ": " + animatedBrightness.roundToInt() + "%",
                                                                        color = white,
                                                                    )
                                                                    Slider(
                                                                        value = brightnessPercent,
                                                                        colors = stevoraControlSliderColors(),
                                                                        valueRange = 1f..100f,
                                                                        onValueChange = { brightnessPercent = it },
                                                                        onValueChangeFinished = {
                                                                            execute(
                                                                                entity,
                                                                                "turn_on",
                                                                                mapOf(
                                                                                    "brightness" to
                                                                                        (brightnessPercent * 255f / 100f).roundToInt(),
                                                                                ),
                                                                            )
                                                                        },
                                                                        enabled = busy != entity.entityId,
                                                                    )
                                                                }
                                                                if (hasRgb && "color" in control.actions) {
                                                                    Text(
                                                                        localized(
                                                                            bgLanguage,
                                                                            "ЦВЕТОВИ СЦЕНИ",
                                                                            "COLOR PRESETS",
                                                                        ),
                                                                        color = secondary,
                                                                        fontSize = 11.sp,
                                                                    )
                                                                    Row(
                                                                        modifier = Modifier.fillMaxWidth().horizontalScroll(
                                                                            rememberScrollState(),
                                                                        ),
                                                                        horizontalArrangement = Arrangement.spacedBy(
                                                                            10.dp,
                                                                        ),
                                                                    ) {
                                                                        listOf(
                                                                            Triple(
                                                                                "Бяло",
                                                                                "White",
                                                                                listOf(255, 255, 255),
                                                                            ),
                                                                            Triple(
                                                                                "Топло",
                                                                                "Warm",
                                                                                listOf(255, 190, 110),
                                                                            ),
                                                                            Triple(
                                                                                "Розово",
                                                                                "Pink",
                                                                                listOf(255, 80, 160),
                                                                            ),
                                                                            Triple("Червено", "Red", listOf(255, 0, 0)),
                                                                            Triple(
                                                                                "Синьо",
                                                                                "Blue",
                                                                                listOf(30, 110, 255),
                                                                            ),
                                                                            Triple(
                                                                                "Лилаво",
                                                                                "Purple",
                                                                                listOf(160, 60, 255),
                                                                            ),
                                                                        ).forEach { (labelBg, labelEn, preset) ->
                                                                            Column(
                                                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                                                verticalArrangement = Arrangement.spacedBy(
                                                                                    5.dp,
                                                                                ),
                                                                            ) {
                                                                                val color =
                                                                                    Color(
                                                                                        preset[0],
                                                                                        preset[1],
                                                                                        preset[2],
                                                                                    )
                                                                                Card(
                                                                                    modifier = Modifier.size(
                                                                                        44.dp,
                                                                                    ).clickable(
                                                                                        enabled =
                                                                                        busy != entity.entityId,
                                                                                    ) {
                                                                                        execute(
                                                                                            entity,
                                                                                            "turn_on",
                                                                                            mapOf(
                                                                                                "rgb_color" to preset,
                                                                                            ),
                                                                                        )
                                                                                    },
                                                                                    shape = RoundedCornerShape(14.dp),
                                                                                    border = BorderStroke(
                                                                                        2.dp,
                                                                                        if (rgb ==
                                                                                            preset
                                                                                        ) {
                                                                                            cyan
                                                                                        } else {
                                                                                            panelBorder
                                                                                        },
                                                                                    ),
                                                                                    colors = CardDefaults.cardColors(
                                                                                        containerColor = color,
                                                                                    ),
                                                                                ) {}
                                                                                Text(
                                                                                    if (bgLanguage) labelBg else labelEn,
                                                                                    color = secondary,
                                                                                    fontSize = 11.sp,
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            repeat(columns - group.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (favoritesOnly && favorites.none { id -> panelControls.any { it.id == id } }) {
                Text(localized(bgLanguage, "Няма избрани устройства", "No favorite devices"), color = secondary)
            }
            if (entities.isEmpty()) {
                Text(
                    localized(
                        bgLanguage,
                        "Няма активни STEVORA контроли. Проверете връзката и настройките на панела.",
                        "No STEVORA controls available. Check the connection and panel configuration.",
                    ),
                    color = secondary,
                )
            }
        }
    }
}

private fun stevoraDeviceReading(entity: Entity, bg: Boolean): String {
    val label = when (entity.state) {
        "off" -> localized(bg, "Изключено", "Off")
        "on" -> localized(bg, "Включено", "On")
        "unavailable", "unknown" -> localized(bg, "Няма данни", "Unavailable")
        else -> entity.state.replace('_', ' ')
    }
    val unit = entity.attributes["unit_of_measurement"] as? String
    return if (unit.isNullOrBlank()) label else "$label $unit"
}

internal data class StevoraTemperatureRange(
    val target: Double,
    val min: Double,
    val max: Double,
    val lower: Double?,
    val higher: Double?,
)

internal fun stevoraTemperatureRange(attributes: Map<String, Any?>, unit: String?): StevoraTemperatureRange? {
    fun number(key: String) = (attributes[key] as? Number)?.toDouble()?.takeIf { it.isFinite() }
    val target = number("temperature") ?: return null
    val min = number("min_temp") ?: return null
    val rawMax = number("max_temp") ?: return null
    val step = number("target_temp_step")?.takeIf { it > 0 } ?: 1.0
    val mixed = unit == "°C" &&
        (attributes["hvac_modes"] as? List<*>)?.contains("cool") == true &&
        min in 5.0..25.0 &&
        rawMax in 60.0..100.0 &&
        target in min..40.0
    val max = if (mixed) min + kotlin.math.floor(((rawMax - 32) * 5 / 9 - min) / step) * step else rawMax
    if (max <= min) return null
    fun next(delta: Double) = (kotlin.math.round((target + delta) * 10_000) / 10_000).takeIf { it in min..max }
    return StevoraTemperatureRange(target, min, max, next(-step), next(step))
}
