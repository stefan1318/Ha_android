package io.homeassistant.companion.android.stevora

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.saveable.rememberSaveable
import io.homeassistant.companion.android.common.R

private fun JSONArray?.strings(): Set<String> =
    (0 until (this?.length() ?: 0)).mapNotNull { index -> this?.optString(index)?.takeIf { it.isNotBlank() } }.toSet()

private fun Set<String>.toggling(id: String): Set<String> = if (id in this) this - id else this + id

private fun JSONArray?.records(): List<JSONObject> =
    (0 until (this?.length() ?: 0)).mapNotNull { index -> this?.optJSONObject(index) }

/** Admin authorization is enforced by the STEVORA integration, never by Compose. */
@Composable
internal fun StevoraManagersHome(
    page: StevoraSettingsPage,
    serverId: Int,
    onBack: () -> Unit,
    initialEntity: String? = null,
) {
    val context = LocalContext.current.applicationContext
    val bg = LocalConfiguration.current.locales[0].language == "bg"
    fun tr(a: String, b: String) = if (bg) a else b
    val manager = remember(context) {
        EntryPointAccessors.fromApplication(context, StevoraServerEntryPoint::class.java).serverManager()
    }
    val scope = rememberCoroutineScope()
    var rooms by remember { mutableStateOf<JSONObject?>(null) }
    var assistants by remember { mutableStateOf<JSONObject?>(null) }
    var status by remember { mutableStateOf("") }
    var refresh by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var roster by remember { mutableStateOf<List<StevoraChoice>?>(null) }
    var roomNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var editingEntity by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf("") }
    var deviceIcon by remember { mutableStateOf("") }
    var deviceLayout by remember { mutableStateOf("compact") }
    var deviceCategory by remember { mutableStateOf("auto") }
    var deviceArea by remember { mutableStateOf("") }
    var automaticControls by remember { mutableStateOf(true) }
    var deviceControls by remember { mutableStateOf(emptySet<String>()) }
    var deviceUsers by remember { mutableStateOf(emptySet<String>()) }
    var localizedRoomNames by remember { mutableStateOf<Map<String, Map<String, String>>>(emptyMap()) }
    var localizedDeviceNames by remember { mutableStateOf<Map<String, Map<String, String>>>(emptyMap()) }

    LaunchedEffect(manager, serverId, page, refresh) {
        busy = true
        try {
            val socket = manager.webSocketRepository(serverId)
            rooms = if (page == StevoraSettingsPage.Assistants) null
            else socket.stevoraManagerCommand("stevora/admin/rooms/get")?.let(::JSONObject)
            val aliases = rooms?.optJSONObject("room_aliases")
            roomNames = buildMap {
                aliases?.keys()?.forEach { key -> put(key, aliases.optString(key)) }
            }
            val translations = rooms?.optJSONObject("translations")
            fun readLabels(kind: String): Map<String, Map<String, String>> {
                val items = translations?.optJSONObject(kind)
                return buildMap {
                    items?.keys()?.forEach { key ->
                        val names = items.optJSONObject(key)
                        put(key, mapOf("bg" to (names?.optString("bg") ?: ""),
                                       "en" to (names?.optString("en") ?: "")))
                    }
                }
            }
            localizedRoomNames = readLabels("rooms")
            localizedDeviceNames = readLabels("entities")
            assistants = if (page == StevoraSettingsPage.Assistants)
                socket.stevoraManagerCommand("stevora/admin/assistants/get")?.let(::JSONObject) else null
            if (page == StevoraSettingsPage.Devices && rooms != null) {
                roster = try {
                    socket.stevoraManagerCommand("stevora/admin/assistants/get")?.let(::JSONObject)
                        ?.optJSONArray("users")?.records()?.map { StevoraChoice(it.getString("id"), it.optString("name")) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { null }
            }
            if (rooms == null && assistants == null) status =
                tr("Нужна е STEVORA интеграция и администраторски достъп.",
                   "STEVORA integration and administrator access are required.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            rooms = null
            assistants = null
            status = e.message ?: tr("Няма връзка", "Connection unavailable")
        } finally {
            busy = false
        }
    }
    fun changeVisibility(entityId: String, mode: String) {
        val revision = rooms?.optInt("revision") ?: return
        scope.launch {
            busy = true
            try {
                val fields = mapOf<String, Any?>(
                    "expected_revision" to revision,
                    "entities" to listOf(mapOf("entity_id" to entityId, "visibility" to mode))
                )
                val result = manager.webSocketRepository(serverId)
                    .stevoraManagerCommand("stevora/admin/rooms/update", fields)
                status = if (result != null) tr("Запазено", "Saved") else
                    tr("Отказано или конфликт на версията", "Denied or revision conflict")
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Error"
            } finally {
                busy = false
            }
        }
    }
    fun setDefaultPipeline(id: String?) {
        val snapshot = assistants ?: return
        val revision = snapshot.optInt("revision")
        val overrides = snapshot.optJSONObject("settings")?.optJSONObject("user_pipelines")
        val userPipelines = mutableMapOf<String, String>()
        overrides?.keys()?.forEach { key -> userPipelines[key] = overrides.optString(key) }
        scope.launch {
            busy = true
            try {
                val fields = mapOf<String, Any?>(
                    "expected_revision" to revision,
                    "default_pipeline" to id,
                    "user_pipelines" to userPipelines
                )
                val result = manager.webSocketRepository(serverId)
                    .stevoraManagerCommand("stevora/admin/assistants/update", fields)
                status = if (result != null) tr("Асистентът е запазен", "Assistant saved") else
                    tr("Отказано или конфликт на версията", "Denied or revision conflict")
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Error"
            } finally {
                busy = false
            }
        }
    }

    fun saveRooms(areaId: String, order: List<String>?) {
        val snapshot = rooms ?: return
        val aliases = snapshot.optJSONObject("entity_aliases")
        val entityAliases = mutableMapOf<String, String>()
        aliases?.keys()?.forEach { key -> entityAliases[key] = aliases.optString(key) }
        val existingNames = snapshot.optJSONObject("room_aliases")
        val names = mutableMapOf<String, String>()
        existingNames?.keys()?.forEach { key -> names[key] = existingNames.optString(key) }
        roomNames[areaId]?.let { names[areaId] = it }
        val fields = mutableMapOf<String, Any?>("expected_revision" to snapshot.optInt("revision"),
            "room_aliases" to names, "entity_aliases" to entityAliases)
        val labels = localizedRoomNames[areaId].orEmpty()
        fields["room_labels"] = mapOf(areaId to mapOf("bg" to labels["bg"].orEmpty(), "en" to labels["en"].orEmpty()))
        if (order != null) fields["room_order"] = order
        scope.launch {
            busy = true
            try {
                val result = manager.webSocketRepository(serverId).stevoraManagerCommand(
                    "stevora/admin/rooms/aliases/update",
                    fields
                )
                status = if (result != null) tr("Имената са запазени", "Room names saved") else
                    tr("Отказано или конфликт на версията", "Denied or revision conflict")
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Error"
            } finally {
                busy = false
            }
        }
    }

    fun editDevice(entityId: String) {
        val profile = rooms?.optJSONObject("device_profiles")?.optJSONObject(entityId)
        editingEntity = entityId
        deviceName = profile?.optString("name") ?: ""
        deviceIcon = profile?.optString("icon") ?: ""
        deviceLayout = profile?.optString("layout") ?: "compact"
        deviceCategory = profile?.optString("display_category", "auto") ?: "auto"
        deviceArea = profile?.optString("area_id")?.takeUnless { it == "null" } ?: ""
        automaticControls = profile?.optJSONArray("controls") == null
        deviceControls = profile?.optJSONArray("controls").strings()
        deviceUsers = profile?.optJSONArray("user_ids").strings()
    }
    fun saveDevice() {
        val snapshot = rooms ?: return
        val entityId = editingEntity.takeIf { it.isNotEmpty() } ?: return
        val profile = mutableMapOf<String, Any?>(
            "name" to deviceName, "icon" to deviceIcon, "layout" to deviceLayout,
            "area_id" to deviceArea.ifBlank { null },
            "display_category" to deviceCategory,
            "user_ids" to deviceUsers.sorted()
        )
        if (!automaticControls) profile["controls"] = deviceControls.sorted()
        scope.launch {
            busy = true
            try {
                val result = manager.webSocketRepository(serverId).stevoraManagerCommand(
                    "stevora/admin/devices/update",
                    mapOf("expected_revision" to snapshot.optInt("revision"),
                          "profiles" to mapOf(entityId to profile))
                )
                status = if (result != null) tr("Устройството е запазено", "Device saved") else
                    tr("Отказано или конфликт на версията", "Denied or revision conflict")
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Error"
            } finally {
                busy = false
            }
        }
    }

    fun saveTranslation(id: String) {
        val snapshot = rooms ?: return
        val labels = localizedDeviceNames[id].orEmpty()
        scope.launch {
            busy = true
            try {
                val result = manager.webSocketRepository(serverId).stevoraManagerCommand(
                    "stevora/admin/translations/update",
                    mapOf("expected_revision" to snapshot.optInt("revision"),
                          "rooms" to emptyMap<String, Any>(), "entities" to mapOf(id to labels))
                )
                status = if (result != null) tr("Преводите са запазени", "Translations saved") else
                    tr("Отказано или конфликт", "Denied or revision conflict")
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Error"
            } finally {
                busy = false
            }
        }
    }

    fun setUserPipeline(userId: String, pipelineId: String?) {
        val snapshot = assistants ?: return
        val revision = snapshot.optInt("revision")
        val settings = snapshot.optJSONObject("settings")
        val defaultId = settings?.optString("default_pipeline")?.takeIf { it.isNotBlank() && it != "null" }
        val existing = settings?.optJSONObject("user_pipelines")
        val overrides = mutableMapOf<String, String>()
        existing?.keys()?.forEach { key -> overrides[key] = existing.optString(key) }
        if (pipelineId == null) overrides.remove(userId) else overrides[userId] = pipelineId
        scope.launch {
            busy = true
            try {
                val result = manager.webSocketRepository(serverId).stevoraManagerCommand(
                    "stevora/admin/assistants/update",
                    mapOf("expected_revision" to revision, "default_pipeline" to defaultId,
                          "user_pipelines" to overrides)
                )
                status = if (result != null) tr("Запазено", "Saved") else
                    tr("Отказано или конфликт на версията", "Denied or revision conflict")
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Error"
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(StevoraDesign.background)
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(onClick = onBack) { Text(tr("‹ Назад", "‹ Back")) }
        Text(stringResource(when (page) {
            StevoraSettingsPage.Rooms -> R.string.stevora_rooms
            StevoraSettingsPage.Devices -> R.string.stevora_devices
            else -> R.string.stevora_assistants
        }), color = StevoraDesign.foreground)
        if (busy) androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (status.isNotEmpty()) Text(status, color = StevoraDesign.accent)
        assistants?.let { snapshot ->
            val inherit = StevoraChoice("", tr("Автоматично", "Automatic"))
            val pipelines = remember(snapshot) {
                snapshot.optJSONArray("pipelines").records().map { StevoraChoice(it.getString("id"), it.optString("name")) }
            }
            val settings = snapshot.optJSONObject("settings")
            val default = settings?.optString("default_pipeline").orEmpty().takeUnless { it == "null" }.orEmpty()
            if (!busy) StevoraSettingsPicker(tr("Основен асистент", "Default assistant"), listOf(inherit) + pipelines, default) {
                setDefaultPipeline(it.ifEmpty { null })
            }
            var user by rememberSaveable(serverId) { mutableStateOf<String?>(null) }
            val users = remember(snapshot) {
                snapshot.optJSONArray("users").records().map { StevoraChoice(it.getString("id"), it.optString("name")) }
            }
            StevoraSettingsPicker(stringResource(R.string.stevora_choose_user), users, user) { user = it }
            val selected = users.firstOrNull { it.id == user }
            if (selected != null && !busy) {
                val pipeline = settings?.optJSONObject("user_pipelines")?.optString(selected.id).orEmpty()
                StevoraSettingsPicker(tr("Личен асистент", "Personal assistant"),
                    listOf(StevoraChoice("", tr("Наследи основния", "Use default"))) + pipelines, pipeline) {
                    setUserPipeline(selected.id, it.ifEmpty { null })
                }
            }
        }
        val areas = remember(rooms) { rooms?.optJSONArray("rooms").records() }
        val roomOptions = remember(rooms, bg) {
            areas.map { area ->
                val id = area.getString("id")
                StevoraChoice(id, localizedRoomNames[id]?.get(if (bg) "bg" else "en").orEmpty().ifBlank {
                    roomNames[id].orEmpty().ifBlank { area.optString("name", id) }
                }, area.optString("name"))
            }
        }
        if (page == StevoraSettingsPage.Rooms && rooms != null) {
            var selectedRoom by rememberSaveable(serverId) { mutableStateOf<String?>(null) }
            StevoraSettingsPicker(stringResource(R.string.stevora_choose_room), roomOptions, selectedRoom) { selectedRoom = it }
            areas.firstOrNull { it.optString("id") == selectedRoom }?.let { area ->
                val areaId = area.getString("id")
                OutlinedTextField(
                    value = roomNames[areaId] ?: area.optString("name"),
                    onValueChange = { name -> roomNames = roomNames + (areaId to name) },
                    label = { Text(tr("Име на стая", "Room name")) },
                    modifier = Modifier.fillMaxWidth()
                )
                val order = remember(rooms) {
                    val stored = rooms?.optJSONArray("room_order")
                    val ids = areas.map { it.optString("id") }
                    ((0 until (stored?.length() ?: 0)).map { stored!!.getString(it) }.filter { it in ids } + ids).distinct()
                }
                val position = order.indexOf(areaId)
                var rank by remember(areaId, rooms) { mutableStateOf(position) }
                val positions = remember(order) { order.indices.map { StevoraChoice(it.toString(), (it + 1).toString()) } }
                StevoraSettingsPicker(tr("Позиция", "Position"), positions, rank.toString()) { rank = it.toInt() }
                val id = areaId
                for (locale in listOf("bg", "en")) {
                    OutlinedTextField(
                        value = localizedRoomNames[id]?.get(locale) ?: "",
                        onValueChange = { value ->
                            localizedRoomNames = localizedRoomNames + (id to
                                ((localizedRoomNames[id] ?: emptyMap()) + (locale to value)))
                        },
                        label = { Text(locale.uppercase()) }
                    )
                }
                OutlinedButton(onClick = {
                    val next = if (rank != position && rank in order.indices) order.toMutableList().apply {
                        remove(areaId)
                        add(rank, areaId)
                    } else null
                    saveRooms(areaId, next)
                }, enabled = !busy) {
                    Text(tr("Запази стаята", "Save room"))
                }
            }
        }
        if (page == StevoraSettingsPage.Devices && rooms != null) {
            val inventory = remember(rooms) { rooms?.optJSONArray("entities").records() }
            val options = remember(rooms, bg) {
                val names = roomOptions.associate { it.id to it.name }
                inventory.map { entity ->
                    val id = entity.getString("entity_id")
                    val original = entity.optString("name", id)
                    val label = localizedDeviceNames[id]?.get(if (bg) "bg" else "en").orEmpty().ifBlank {
                        rooms?.optJSONObject("device_profiles")?.optJSONObject(id)?.optString("name").orEmpty().ifBlank { original }
                    }
                    StevoraChoice(id, label, listOfNotNull(names[entity.optString("area_id")], original.takeIf { it != label }, id).joinToString(" · "))
                }
            }
            var selectedDevice by rememberSaveable(serverId, initialEntity) { mutableStateOf(initialEntity) }
            StevoraSettingsPicker(stringResource(R.string.stevora_choose_device), options, selectedDevice) { selectedDevice = it }
            val entity = inventory.firstOrNull { it.optString("entity_id") == selectedDevice }
            if (entity != null) {
                val id = entity.getString("entity_id")
                LaunchedEffect(id, rooms) { editDevice(id) }
                if (editingEntity == id) {
                    var registry by remember(serverId, id) { mutableStateOf<JSONObject?>(null) }
                    var registryChange by remember(serverId, id) { mutableStateOf<String?>(null) }
                    LaunchedEffect(serverId, id, refresh) {
                        registry = try {
                            manager.webSocketRepository(serverId).stevoraManagerCommand(
                                "config/entity_registry/get", mapOf("entity_id" to id),
                            )?.let(::JSONObject)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    val entry = registry
                    if (entry != null) {
                        for (key in listOf("hidden_by", "disabled_by")) {
                            if (!entry.has(key) || !entry.isNull(key) && entry.optString(key) != "user") continue
                            val marked = !entry.isNull(key)
                            val label = when (key) {
                                "hidden_by" -> if (marked) tr("Покажи в Home Assistant", "Show in Home Assistant")
                                    else tr("Скрий в Home Assistant", "Hide in Home Assistant")
                                else -> if (marked) tr("Активирай в Home Assistant", "Enable in Home Assistant")
                                    else tr("Деактивирай в Home Assistant", "Disable in Home Assistant")
                            }
                            OutlinedButton(enabled = !busy, onClick = { registryChange = key }) { Text(label) }
                            if (registryChange == key) {
                                androidx.compose.material3.AlertDialog(
                                    onDismissRequest = { registryChange = null },
                                    title = { Text(label) },
                                    text = { Text(id) },
                                    confirmButton = {
                                        androidx.compose.material3.TextButton(onClick = {
                                            registryChange = null
                                            busy = true
                                            scope.launch {
                                                try {
                                                    val socket = manager.webSocketRepository(serverId)
                                                    val current = socket.stevoraManagerCommand(
                                                        "config/entity_registry/get", mapOf("entity_id" to id),
                                                    )?.let(::JSONObject)
                                                    check(manager.getServer()?.id == serverId && current?.has(key) == true &&
                                                        current.optString(key) == entry.optString(key))
                                                    val reply = socket.stevoraManagerCommand(
                                                        "config/entity_registry/update",
                                                        mapOf("entity_id" to id, key to if (marked) null else "user"),
                                                    )?.let(::JSONObject) ?: error(tr("Промяната е отказана.", "Change rejected."))
                                                    if (reply.optBoolean("require_restart")) {
                                                        status = tr("Нужно е рестартиране на Home Assistant.", "Home Assistant needs a restart.")
                                                    }
                                                    refresh++
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    status = e.message ?: tr("Промяната е отказана.", "Change rejected.")
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }) { Text(label) }
                                    },
                                )
                            }
                        }
                    }

                    for (locale in listOf("bg", "en")) {
                        OutlinedTextField(
                            value = localizedDeviceNames[id]?.get(locale) ?: "",
                            onValueChange = { value ->
                                localizedDeviceNames = localizedDeviceNames + (id to
                                    ((localizedDeviceNames[id] ?: emptyMap()) + (locale to value)))
                            },
                            label = { Text(tr("Име", "Name") + " · " + locale.uppercase()) }
                        )
                    }
                    OutlinedButton(onClick = { saveTranslation(id) }, enabled = !busy) {
                        Text(tr("Запази преводите", "Save translations"))
                    }
                    OutlinedTextField(deviceName, { deviceName = it }, label = { Text(tr("Име", "Name")) })
                    OutlinedTextField(deviceIcon, { deviceIcon = it }, label = { Text("mdi:icon") })
                    StevoraSettingsPicker(tr("Оформление", "Layout"), listOf(
                        StevoraChoice("info", tr("Информация", "Information")), StevoraChoice("compact", tr("Компактен", "Compact")),
                        StevoraChoice("expanded", tr("Разширен", "Expanded"))), deviceLayout) { deviceLayout = it }
                    val categories = listOf("auto" to tr("Автоматично", "Automatic"), "lighting" to tr("Осветление", "Lighting"),
                        "switches" to tr("Ключове", "Switches"), "climate" to tr("Климат", "Climate"), "fans" to tr("Вентилатори", "Fans"),
                        "covers" to tr("Щори", "Covers"), "media" to tr("Медия", "Media"), "sensors" to tr("Датчици", "Sensors"),
                        "binary_sensors" to tr("Двоични датчици", "Binary sensors"), "locks" to tr("Брави", "Locks"))
                    StevoraSettingsPicker(tr("Категория", "Display category"), categories.map { StevoraChoice(it.first, it.second) },
                        deviceCategory) { deviceCategory = it }
                    StevoraSettingsPicker(stringResource(R.string.stevora_choose_room),
                        listOf(StevoraChoice("", tr("Автоматично", "Automatic"))) + roomOptions, deviceArea) { deviceArea = it }
                    OutlinedButton(onClick = { automaticControls = !automaticControls }) {
                        Text(if (automaticControls) tr("Контроли: автоматични", "Controls: automatic") else tr("Контроли: избрани", "Controls: selected"))
                    }
                    if (!automaticControls) {
                        val actions = entity.optJSONArray("available_controls").strings() + deviceControls
                        StevoraSettingsPicker(tr("Избрани контроли", "Selected controls"),
                            actions.sorted().map { StevoraChoice(it, it.replace('_', ' ')) }, null, deviceControls) {
                            deviceControls = deviceControls.toggling(it)
                        }
                    }
                    val knownUsers = roster
                    if (knownUsers != null) {
                        val knownIds = knownUsers.map { it.id }.toSet()
                        val users = knownUsers + (deviceUsers - knownIds).map { StevoraChoice(it, it) }
                        StevoraSettingsPicker(tr("Видимост по потребители", "Audience"), users, null, deviceUsers) {
                            deviceUsers = deviceUsers.toggling(it)
                        }
                        if (deviceUsers.isEmpty()) Text(tr("Всички потребители с достъп в дома.",
                            "All users with access in this home."), color = StevoraDesign.muted)
                    } else {
                        Text(tr("Обнови, за да заредиш списъка с потребители.", "Refresh to load the user list."),
                            color = StevoraDesign.muted)
                    }
                    Button(onClick = { saveDevice() }, enabled = !busy) {
                        Text(tr("Запази устройството", "Save device"))
                    }
                }
                if (entity.optBoolean("disabled") || entity.optBoolean("hidden")) {
                    Text(tr("Недостъпно в HA", "Unavailable in HA"), color = StevoraDesign.muted)
                } else if (!busy) {
                    val visibility = rooms?.optJSONObject("visibility")?.optString(id).orEmpty().ifBlank { "default" }
                    StevoraSettingsPicker(tr("Видимост", "Visibility"), listOf(
                        StevoraChoice("default", tr("Автоматично", "Automatic")),
                        StevoraChoice("include", stringResource(R.string.stevora_visible)),
                        StevoraChoice("exclude", stringResource(R.string.stevora_hidden)),
                    ), visibility) { changeVisibility(id, it) }
                }
            }
        }
        Button(onClick = { refresh++ }, enabled = !busy) {
            Text(tr("Обнови", "Refresh"))
        }
    }
}
