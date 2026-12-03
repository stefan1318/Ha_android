package io.homeassistant.companion.android.stevora

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.android.EntryPointAccessors
import io.homeassistant.companion.android.common.data.servers.ServerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject

@Composable
internal fun StevoraSystemHome(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val bgLanguage = LocalConfiguration.current.locales[0].language == "bg"
    fun localized(bg: String, en: String) = if (bgLanguage) bg else en
    val manager = remember(context) {
        EntryPointAccessors.fromApplication(context, StevoraServerEntryPoint::class.java).serverManager()
    }
    var connection by remember { mutableStateOf(localized("Проверка на Home Hub…", "Checking Home Hub…")) }
    var total by remember { mutableStateOf<Int?>(null) }
    var unavailable by remember { mutableStateOf<Int?>(null) }
    var latestEvent by remember { mutableStateOf<String?>(null) }
    var aiRouting by remember { mutableStateOf(localized("Проверка…", "Checking…")) }

    LaunchedEffect(manager) {
        var scopeKey: String? = null
        var cursor: StevoraHubCursor? = null
        while (isActive) {
            var delayMillis = 10_000L
            try {
                val server = manager.getServer()
                val socket = server?.let { manager.webSocketRepository(it.id) }
                val manifest = socket?.getStevoraManifestJson()
                val allowed = if (server != null && manifest != null && StevoraHomeProjection.apply(server.id, manifest)) {
                    StevoraHomeProjection.home.value[server.id]?.entityMappings?.values?.flatten()?.toSet()
                } else null
                val snapshot = allowed?.let { ids -> socket?.getStates()?.filter { it.entityId in ids } }
                var recoveredStates: JSONObject? = null
                val home = server?.let { StevoraHomeProjection.home.value[it.id] }
                val user = socket?.getCurrentUser()
                val nextKey = if (snapshot != null && home != null && user != null) {
                    "${server.id}/${home.installationId}/${user.id}"
                } else null
                if (scopeKey != nextKey) {
                    cursor = null
                    latestEvent = null
                    scopeKey = nextKey
                }
                if (nextKey != null && home != null && socket != null) {
                    val raw = socket.recoverStevoraEvents(home.installationId, cursor?.requestFields())
                    val page = raw?.let(::JSONObject)?.takeIf {
                        it.optInt("schema_version") == 2 && it.optString("installation_id") == home.installationId
                    }
                    val token = page?.optJSONObject("cursor")
                    if (token == null || manager.getServer()?.id != server.id) {
                        cursor = null
                        latestEvent = null
                    } else {
                        val reset = page.optBoolean("reset_required")
                        val hasMore = page.optBoolean("has_more")
                        val next = StevoraHubCursor(token.getString("epoch"), token.getString("scope"), token.getLong("seq"))
                        check(next.follows(cursor, reset) && (!hasMore || next != cursor)) {
                            "Invalid Home Hub recovery cursor"
                        }
                        if (reset) latestEvent = null
                        if (hasMore) delayMillis = 250L
                        recoveredStates = page.optJSONObject("snapshot")
                        val events = page.getJSONArray("events")
                        for (index in events.length() - 1 downTo 0) {
                            val event = events.getJSONObject(index)
                            val id = event.getString("entity_id")
                            if (!(recoveredStates?.has(id) ?: (allowed?.contains(id) == true))) continue
                            val name = home.localizedEntityNames[id] ?: continue
                            latestEvent = "$name · ${event.optString("at")}"
                            break
                        }
                        cursor = next
                    }
                }
                val pipeline = socket?.resolveStevoraPipeline()
                aiRouting = pipeline?.name ?: localized("Недостъпно", "Unavailable")
                connection = if (snapshot != null) "● ONLINE" else "● OFFLINE"
                total = recoveredStates?.length() ?: snapshot?.size
                unavailable = recoveredStates?.let { states ->
                    states.keys().asSequence().count { states.optString(it) in setOf("unavailable", "unknown") }
                } ?: snapshot?.count { it.state == "unavailable" || it.state == "unknown" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                connection = "● OFFLINE"
                total = null
                unavailable = null
                aiRouting = "Unavailable"
                latestEvent = null
                cursor = null
            }
            delay(delayMillis)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF08131F))
            .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("STEVORA", fontSize = 28.sp, color = Color(0xFFF4FAFF), letterSpacing = 3.sp)
        Text(localized("СИСТЕМА • HOME HUB", "SYSTEM • HOME HUB"), fontSize = 12.sp, color = Color(0xFF27B9F5))
        listOf(
            localized("Връзка с Home Hub", "Home Hub connection") to connection,
            localized("Регистрирани устройства и състояния", "Registered entity states") to (total?.toString() ?: "—"),
            localized("Недостъпни или неизвестни", "Unavailable or unknown") to (unavailable?.toString() ?: "—"),
            localized("Маршрутизиране на AI", "AI pipeline routing") to aiRouting,
            localized("Последно събитие в Hub", "Latest Hub event") to (latestEvent ?: "—"),
        ).forEach { (title, value) ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF122437)),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, fontSize = 13.sp, color = Color(0xFFA6BCCD))
                    Text(value, fontSize = 23.sp, color = Color(0xFFF4FAFF))
                }
            }
        }
        Text(
            localized("Диагностика от Home Assistant в реално време. Обновяване на всеки 10 секунди.", "Live Home Assistant connection diagnostics. Values refresh every 10 seconds."),
            fontSize = 12.sp, color = Color(0xFFA6BCCD),
        )
        OutlinedButton(onClick = onBack) { Text(localized("Начало", "Home")) }
    }
}
