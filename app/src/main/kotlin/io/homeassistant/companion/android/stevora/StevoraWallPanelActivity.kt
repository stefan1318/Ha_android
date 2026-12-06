package io.homeassistant.companion.android.stevora

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dagger.hilt.android.EntryPointAccessors
import io.homeassistant.companion.android.assist.service.AssistVoiceInteractionService
import io.homeassistant.companion.android.assist.AssistActivity
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Dedicated wall-panel surface inside the existing STEVORA application. */
class StevoraWallPanelActivity : ComponentActivity() {
    private val kiosk by lazy { StevoraPanelKiosk(this) }
    private val pin by lazy { StevoraPanelPin(this) }
    private var lastInteraction by mutableLongStateOf(0L)
    private var microphoneAllowed by mutableStateOf(false)
    private var ambient by mutableStateOf(false)
    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        microphoneAllowed = allowed
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        kiosk.closeMaintenanceSettings()
        lastInteraction = SystemClock.elapsedRealtime()
        microphoneAllowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = StevoraDesign.accent)) {
                WallPanel()
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastInteraction = SystemClock.elapsedRealtime()
        ambient = false
        if (window.attributes.screenBrightness == IDLE_BRIGHTNESS) setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
    }

    private fun setBrightness(brightness: Float) {
        window.attributes = window.attributes.apply { screenBrightness = brightness }
    }

    private fun setActive(active: Boolean, configuration: StevoraWallPanelSession?) {
        if (active) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            requestedOrientation = when (configuration?.orientation) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        }
    }

    @Composable
    private fun WallPanel() {
        val scope = rememberCoroutineScope()
        val store = remember { panelPreferences(this) }
        val services = remember { EntryPointAccessors.fromApplication(applicationContext, StevoraServerEntryPoint::class.java) }
        val manager = services.serverManager()
        val panelId = remember {
            store.getString("panel_id", null) ?: UUID.randomUUID().toString().replace("-", "").also {
                store.edit().putString("panel_id", it).apply()
            }
        }
        var approvedSession by remember { mutableStateOf<StevoraWallPanelSession?>(null) }
        var state by remember { mutableStateOf(PanelState.CONNECTING) }
        var name by remember { mutableStateOf("") }
        var requestEnrollment by remember { mutableStateOf(false) }
        var enrollmentFeedback by remember { mutableStateOf<String?>(null) }
        var pendingRebindTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }
        var confirmRebind by remember { mutableStateOf(false) }
        var rebindBusy by remember { mutableStateOf(false) }
        var resumed by remember { mutableStateOf(false) }
        var pinConfigured by remember { mutableStateOf(pin.configured) }
        var active by remember { mutableStateOf(store.getBoolean("enabled", false) && pin.configured) }
        var locked by remember { mutableStateOf(false) }
        var pinDialog by remember { mutableStateOf(false) }
        var maintenance by remember { mutableStateOf(false) }
        var deviceSettingsRequest by remember(approvedSession?.revision) { mutableStateOf<(() -> Unit)?>(null) }
        val voicePreferences = remember { StevoraVoicePreferences(applicationContext) }
        var muted by remember { mutableStateOf(voicePreferences.backgroundPanel?.panelId != panelId) }
        fun mute() {
            muted = true
            voicePreferences.backgroundPanel = null
            AssistVoiceInteractionService.refreshPanelListening(applicationContext)
        }
        var voiceState by remember { mutableStateOf(VoiceState.IDLE) }
        var voiceTrainingOpen by remember { mutableStateOf(false) }
        val configuration = approvedSession
        val bg = configuration?.language?.let { it == "bg" } ?: (LocalConfiguration.current.locales[0].language == "bg")
        fun tr(bgValue: String, enValue: String) = if (bg) bgValue else enValue

        LifecycleResumeEffect(Unit) {
            resumed = true
            if (AssistVoiceInteractionService.isActiveService(applicationContext)) {
                muted = voicePreferences.backgroundPanel?.panelId != panelId
                AssistVoiceInteractionService.refreshPanelListening(applicationContext)
            }
            microphoneAllowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            onPauseOrDispose { resumed = false }
        }
        BackHandler(active) { pinDialog = true }

        LaunchedEffect(manager, requestEnrollment) {
            val enrollment = name.trim().takeIf { requestEnrollment && it.isNotBlank() }
            if (enrollment != null) pendingRebindTarget = null
            while (isActive) {
                var failure: String? = null
                val current = try {
                    withTimeoutOrNull(
                        if (enrollment == null) SESSION_REQUEST_TIMEOUT_MS else ENROLLMENT_REQUEST_TIMEOUT_MS,
                    ) {
                        val server = manager.getServer() ?: run {
                            if (enrollment != null) failure = tr(
                                "Няма избран STEVORA OS сървър. Свържи приложението с тестовия дом.",
                                "No STEVORA OS server selected. Connect the app to your test home.",
                            )
                            return@withTimeoutOrNull null
                        }
                        val socket = manager.webSocketRepository(server.id)
                        val bound = store.getString("installation_id", null)
                        val installation = if (enrollment != null) {
                            // Enrollment must use the authenticated server-issued Panels identity,
                            // not a manifest projected to an unapproved panel.
                            val identity = StevoraPanelAccountIdentity.parse(socket.getStevoraPanelIdentity())
                            if (identity == null) {
                                failure = tr(
                                    "STEVORA OS не върна валидна Panels идентификация. Провери версията и връзката.",
                                    "STEVORA OS did not return a valid Panels identity. Check the version and connection.",
                                )
                                return@withTimeoutOrNull null
                            }
                            when (identity.enrollmentReadiness(bound)) {
                                StevoraPanelEnrollmentReadiness.NOT_PANELS_ACCOUNT -> {
                                    failure = tr(
                                        "Акаунтът не е зададен като Panels. Добави го в STEVORA OS → Wall Panel Manager.",
                                        "This account is not assigned as Panels. Assign it in STEVORA OS → Wall Panel Manager.",
                                    )
                                    return@withTimeoutOrNull null
                                }
                                StevoraPanelEnrollmentReadiness.INSTALLATION_MISMATCH -> {
                                    pendingRebindTarget = server.id to identity.installationId
                                    failure = tr(
                                        "Панелът е обвързан с друг дом. Използвай разрешения процес за пререгистрация.",
                                        "This panel is bound to another home. Use the authorized re-enrollment process.",
                                    )
                                    return@withTimeoutOrNull null
                                }
                                StevoraPanelEnrollmentReadiness.READY -> Unit
                            }
                            identity.installationId
                        } else {
                            val manifest = socket.getStevoraManifestJson(if (bg) "bg" else "en")
                                ?: return@withTimeoutOrNull null
                            JSONObject(manifest).optString("installation_id").takeIf { it.isNotBlank() }
                                ?: return@withTimeoutOrNull null
                        }
                        if (bound != null && bound != installation) return@withTimeoutOrNull null
                        val response = socket.stevoraPanelSession(installation, panelId, enrollment)
                        if (manager.getServer()?.id != server.id) {
                            if (enrollment != null) failure = tr(
                                "Активният сървър беше сменен. Повтори заявката.",
                                "The active server changed. Retry enrollment.",
                            )
                            return@withTimeoutOrNull null
                        }
                        val session = StevoraWallPanelSession.parse(response, server.id, installation, panelId)
                        if (session == null && enrollment != null) failure = tr(
                            "Сървърът не прие заявката. Провери акаунта, достъпа и регистрацията в Wall Panel Manager.",
                            "The server did not accept enrollment. Check the account, access, and Wall Panel Manager.",
                        )
                        session?.also {
                            if (bound == null) store.edit().putString("installation_id", installation).apply()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (enrollment != null) failure = tr(
                        "Неуспешна връзка при регистрацията. Провери STEVORA OS и опитай отново.",
                        "Enrollment connection failed. Check STEVORA OS and try again.",
                    )
                    null
                }
                approvedSession = current?.takeIf { it.approved }
                state = when (current?.status) {
                    "pending" -> PanelState.PENDING
                    "revoked" -> PanelState.REVOKED
                    "approved" -> if (approvedSession != null) PanelState.APPROVED else PanelState.OFFLINE
                    else -> PanelState.OFFLINE
                }
                if (enrollment != null) {
                    enrollmentFeedback = if (current != null) null else failure ?: tr(
                        "Заявката изтече. Провери връзката със STEVORA OS и опитай отново.",
                        "Enrollment timed out. Check the STEVORA OS connection and retry.",
                    )
                    requestEnrollment = false
                    return@LaunchedEffect
                }
                delay(SESSION_REFRESH_MS)
            }
        }

        LaunchedEffect(active, resumed, maintenance, configuration?.kiosk, configuration?.orientation) {
            setActive(active && configuration != null, configuration)
            if (active && resumed && !maintenance) locked = kiosk.enter(configuration?.kiosk == true || kiosk.locked)
            if (!active && kiosk.locked) kiosk.leave()
        }
        // Android can report LOCKED asynchronously after startLockTask().
        LaunchedEffect(active, resumed, maintenance) {
            while (active && resumed && !maintenance && isActive) {
                locked = kiosk.locked
                delay(1_000L)
            }
        }
        LaunchedEffect(maintenance, configuration?.kiosk) {
            if (maintenance && configuration?.kiosk == true) {
                delay(MAINTENANCE_TIMEOUT_MS)
                maintenance = false
            } else if (maintenance) {
                kiosk.closeMaintenanceSettings()
                delay(MAINTENANCE_TIMEOUT_MS)
                maintenance = false
            } else kiosk.closeMaintenanceSettings()
        }
        LaunchedEffect(active, configuration?.roomId, maintenance, lastInteraction) {
            ambient = false
            if (active && configuration != null && !maintenance) {
                delay((lastInteraction + IDLE_TIMEOUT_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                setBrightness(IDLE_BRIGHTNESS)
                ambient = true
            }
        }
        DisposableEffect(active, configuration?.proximity) {
            val sensors = getSystemService(SensorManager::class.java)
            val proximity = sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
            val detector = StevoraPanelProximity(proximity?.maximumRange ?: 0f)
            var pendingWake: kotlinx.coroutines.Job? = null
            val listener = object : SensorEventListener {
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                override fun onSensorChanged(event: SensorEvent) {
                    when (detector.observe(event.values.firstOrNull())) {
                        StevoraPanelProximity.Transition.ENTERED -> {
                            pendingWake = scope.launch {
                                delay(PROXIMITY_DEBOUNCE_MS)
                                onUserInteraction()
                            }
                        }
                        StevoraPanelProximity.Transition.LEFT -> pendingWake?.cancel()
                        StevoraPanelProximity.Transition.UNCHANGED -> Unit
                    }
                }
            }
            if (active && configuration?.proximity == true && proximity != null) {
                sensors?.registerListener(listener, proximity, SensorManager.SENSOR_DELAY_NORMAL)
            }
            onDispose {
                pendingWake?.cancel()
                sensors?.unregisterListener(listener)
            }
        }

        suspend fun startVoice(session: StevoraWallPanelSession, wake: Boolean): Boolean {
            if (manager.getServer()?.id != session.serverId || session.pipelineId == null) return false
            val socket = manager.webSocketRepository(session.serverId)
            val latest = withTimeoutOrNull(SESSION_REQUEST_TIMEOUT_MS) {
                StevoraWallPanelSession.parse(
                    socket.stevoraPanelSession(session.installationId, session.panelId),
                    session.serverId, session.installationId, session.panelId,
                )
            }
            if (latest?.approved != true || !latest.voice || latest.pipelineId != session.pipelineId ||
                manager.getServer()?.id != session.serverId || approvedSession != session ||
                !resumed || muted || maintenance || !microphoneAllowed
            ) return false
            if (wake && withTimeoutOrNull(SESSION_REQUEST_TIMEOUT_MS) {
                    socket.claimStevoraPanelVoice(session.installationId, session.panelId, session.pipelineId)
                } != true
            ) return false
            if (approvedSession != session || !resumed || muted || maintenance || !microphoneAllowed ||
                manager.getServer()?.id != session.serverId
            ) return false
            startActivity(AssistActivity.newInstance(
                this, session.serverId, session.pipelineId, wakeWordPhrase = if (wake) "Hey Stevora" else null,
            ))
            return true
        }

        LaunchedEffect(active, resumed, configuration, muted, microphoneAllowed, maintenance, voiceTrainingOpen) {
            val current = configuration
            if (!active || !resumed || maintenance || voiceTrainingOpen || muted || !microphoneAllowed ||
                current?.voice != true || current.pipelineId == null) {
                voiceState = VoiceState.IDLE
                return@LaunchedEffect
            }
            if (AssistVoiceInteractionService.isActiveService(applicationContext)) {
                voiceState = VoiceState.SYSTEM_ASSISTANT
                return@LaunchedEffect
            }
            if (voicePreferences.backgroundServerId != null || services.assistConfigManager().isWakeWordEnabled()) {
                voiceState = VoiceState.CONFLICT
                return@LaunchedEffect
            }
            val voiceFolder = File(filesDir, "stevora/voice-samples")
            try {
                val trainedFolders = withContext(Dispatchers.IO) {
                    val local = StevoraPanelVoiceProfiles(
                        applicationContext, current.installationId, current.panelId,
                    ).readyDirectories()
                    // Preserve existing one-profile installations until a new
                    // wall-panel profile is trained; no HA permission changes.
                    if (StevoraPhraseModel.ready(voiceFolder)) local + voiceFolder else local
                }
                if (trainedFolders.isEmpty()) {
                    voiceState = VoiceState.PROFILE_REQUIRED
                    return@LaunchedEffect
                }
                while (isActive) {
                    val detected = StevoraPanelMicrophone.capture {
                        StevoraPanelMicrophone.listenWhileAuthorized(
                            locallyAllowed = {
                                resumed && !muted && !maintenance && microphoneAllowed && approvedSession == current &&
                                    !AssistVoiceInteractionService.isActiveService(applicationContext)
                            },
                            remoteAllowed = { true }, // The activity independently refreshes its approved session.
                            listen = {
                                withContext(Dispatchers.IO) {
                                    StevoraPhraseModel.listenProfiles(trainedFolders) {
                                        withContext(Dispatchers.Main) { voiceState = VoiceState.LISTENING }
                                    }
                                }
                            },
                        )
                    }
                    voiceState = VoiceState.IDLE
                    if (!detected || startVoice(current, wake = true)) break
                    delay(SESSION_REFRESH_MS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                voiceState = VoiceState.ERROR
            }
        }

        Column(Modifier.fillMaxSize().background(StevoraDesign.gradient)) {
            Row(
                Modifier.fillMaxWidth().background(StevoraDesign.hero).padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "STEVORA",
                    Modifier.combinedClickable(onClick = {}, onLongClick = { if (pinConfigured) pinDialog = true }),
                    color = StevoraDesign.accent,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        if (configuration != null) tr("Свързан", "Online") else tr("Без активна сесия", "No active session"),
                        color = if (configuration != null) StevoraDesign.success else StevoraDesign.muted,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        if (locked) tr("Защитен киоск", "Secure kiosk")
                        else if (active) tr("Цял екран · без заключване", "Fullscreen · no device lock")
                        else tr("Настройване на стенен панел", "Wall Panel setup"),
                        color = StevoraDesign.muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (active && configuration != null && !maintenance) {
                if (configuration.voice) {
                    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            if (!microphoneAllowed) microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                            else if (!muted) mute()
                            else {
                                muted = false
                                voicePreferences.backgroundPanel = StevoraPanelVoiceBinding(
                                    configuration.serverId, configuration.installationId, configuration.panelId,
                                )
                                AssistVoiceInteractionService.refreshPanelListening(applicationContext)
                            }
                        }) {
                            Text(if (muted) tr("Включи микрофона", "Unmute microphone") else tr("Изключи микрофона", "Mute microphone"))
                        }
                        OutlinedButton(
                            onClick = {
                                if (pinConfigured) {
                                    deviceSettingsRequest = { voiceTrainingOpen = true }
                                    pinDialog = true
                                }
                            },
                            enabled = pinConfigured,
                        ) { Text(tr("Гласови профили · ПИН", "Voice profiles · PIN")) }
                        if (voiceState == VoiceState.PROFILE_REQUIRED || voiceState == VoiceState.ERROR) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    try {
                                        if (!startVoice(configuration, wake = false)) voiceState = VoiceState.ERROR
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        voiceState = VoiceState.ERROR
                                    }
                                }
                            }, enabled = microphoneAllowed && !muted && configuration.pipelineId != null) { Text("Assist") }
                        }
                    }
                    val message = when (voiceState) {
                        VoiceState.IDLE -> if (muted) tr("Микрофонът е изключен.", "Microphone muted.") else ""
                        VoiceState.LISTENING -> tr("Слуша локално за „Hey Stevora“", "Listening locally for “Hey Stevora”")
                        VoiceState.SYSTEM_ASSISTANT -> tr(
                            "Системният асистент управлява фоновото слушане.",
                            "The system assistant manages background listening.",
                        )
                        VoiceState.CONFLICT -> tr("Микрофонът се управлява от друг режим.", "Another mode manages the microphone.")
                        VoiceState.PROFILE_REQUIRED -> tr("Нужен е обучен профил „Hey Stevora“.", "A trained Hey Stevora profile is required.")
                        VoiceState.ERROR -> tr("Гласовият режим е недостъпен.", "Voice mode is unavailable.")
                    }
                    if (message.isNotEmpty()) Text(message, Modifier.padding(12.dp))
                }
                if (ambient) {
                    AmbientPanel(::tr)
                } else {
                    StevoraLivePanel(
                        initialRoom = requireNotNull(configuration.roomId),
                        wallPanel = configuration,
                        authorizeDeviceSettings = { unlock ->
                            if (pinConfigured) {
                                deviceSettingsRequest = unlock
                                pinDialog = true
                            }
                        },
                    )
                }
            } else if (maintenance) {
                PanelMaintenance(
                    tr = ::tr,
                    allowSettings = configuration?.kiosk == true && locked,
                    onReturn = { maintenance = false },
                    onMobile = {
                        mute()
                        store.edit().putBoolean("enabled", false).apply()
                        kiosk.leave()
                        finish()
                    },
                )
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(when (state) {
                        PanelState.CONNECTING -> tr("Свързване със STEVORA OS…", "Connecting to STEVORA OS…")
                        PanelState.PENDING -> tr("Панелът очаква одобрение и стая от администратора.", "The panel needs administrator approval and a room.")
                        PanelState.REVOKED -> tr("Достъпът на панела е отнет.", "Panel access revoked.")
                        PanelState.APPROVED -> tr("Панелът е одобрен.", "Panel approved.")
                        PanelState.OFFLINE -> tr("Панелът е офлайн или липсва достъп за Panels акаунта.", "Panel offline or Panels account access is unavailable.")
                    })
                    if (!active && state == PanelState.OFFLINE) {
                        OutlinedTextField(name, { name = it.take(80) }, label = { Text(tr("Име на панела", "Panel name")) }, singleLine = true)
                        if (requestEnrollment) Text(tr("Изпращане на заявка…", "Sending enrollment request…"))
                        enrollmentFeedback?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (pendingRebindTarget != null) {
                            OutlinedButton(onClick = { confirmRebind = true }) {
                                Text(tr("Пререгистрирай за този дом", "Re-enroll for this home"))
                            }
                        }
                        Button(onClick = {
                            enrollmentFeedback = null
                            requestEnrollment = true
                        }, enabled = name.isNotBlank() && !requestEnrollment) {
                            Text(tr("Заяви регистрация", "Request enrollment"))
                        }
                    }
                    if (!active && configuration != null) {
                        Button(onClick = {
                            if (pinConfigured) {
                                active = true
                                store.edit().putBoolean("enabled", true).apply()
                            } else pinDialog = true
                        }) {
                            Text(if (pinConfigured) tr("Включи стенния панел", "Enable Wall Panel") else tr("Задай сервизен ПИН", "Set maintenance PIN"))
                        }
                    }
                    if (!active) OutlinedButton(onClick = { finish() }) { Text(tr("Мобилен режим", "Mobile Mode")) }
                }
            }
        }
        LaunchedEffect(active, configuration?.approved, configuration?.voice, voiceTrainingOpen) {
            if (voiceTrainingOpen && (!active || configuration?.approved != true || configuration.voice != true)) {
                voiceTrainingOpen = false
            }
        }
        if (voiceTrainingOpen && active && configuration?.approved == true && configuration.voice) {
            StevoraPanelVoiceTrainingDialog(
                session = configuration,
                microphoneAllowed = microphoneAllowed,
                requestMicrophonePermission = {
                    microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                onClose = { voiceTrainingOpen = false },
            )
        }
        if (confirmRebind) {
            AlertDialog(
                onDismissRequest = { if (!rebindBusy) confirmRebind = false },
                title = { Text(tr("Пререгистрация на панел", "Re-enroll Wall Panel")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr(
                            "Това устройство е било свързано с друг STEVORA дом. Ще запазим предишния идентификатор за стария дом и ще използваме отделен идентификатор за текущия.",
                            "This device was bound to another STEVORA home. The previous panel ID will be retained for that home, and a separate ID will be used for the current home.",
                        ))
                        Text(tr(
                            "Новият панел ще остане неактивен, докато администраторът не го одобри в Wall Panel Manager. Старото разрешение трябва да се отнеме от администратора на стария дом, ако вече не е нужно.",
                            "The new panel stays inactive until an administrator approves it in Wall Panel Manager. Revoke the old home's approval separately if it is no longer needed.",
                        ))
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !rebindBusy && pendingRebindTarget != null,
                        onClick = {
                            val target = pendingRebindTarget ?: return@Button
                            rebindBusy = true
                            scope.launch {
                                // Re-check authenticated server identity immediately before rebinding.
                                // Local ID rotation cannot grant access; OS enrollment and admin approval remain mandatory.
                                val verified = try {
                                    val server = manager.getServer()
                                    if (server == null || server.id != target.first) {
                                        false
                                    } else {
                                        val identity = withTimeoutOrNull(ENROLLMENT_REQUEST_TIMEOUT_MS) {
                                            StevoraPanelAccountIdentity.parse(
                                                manager.webSocketRepository(server.id).getStevoraPanelIdentity(),
                                            )
                                        }
                                        identity != null && identity.installationId == target.second &&
                                            identity.enrollmentReadiness(store.getString("installation_id", null)) ==
                                            StevoraPanelEnrollmentReadiness.INSTALLATION_MISMATCH
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    false
                                }
                                if (verified) {
                                    val previousHome = store.getString("installation_id", null)
                                    val previousPanelId = store.getString("panel_id", null)
                                    val cached = store.getString("panel_id/${target.second}", null)
                                    val newPanelId = cached?.takeIf { it.matches(Regex("[0-9a-f]{32}")) }
                                        ?: UUID.randomUUID().toString().replace("-", "")
                                    val saved = withContext(Dispatchers.IO) {
                                        val editor = store.edit()
                                            .putString("installation_id", target.second)
                                            .putString("panel_id", newPanelId)
                                            .putString("panel_id/${target.second}", newPanelId)
                                            .putBoolean("enabled", false)
                                        if (previousHome != null && previousPanelId != null) {
                                            editor.putString("panel_id/$previousHome", previousPanelId)
                                        }
                                        editor.commit()
                                    }
                                    if (saved) {
                                        mute()
                                        rebindBusy = false
                                        confirmRebind = false
                                        recreate()
                                        return@launch
                                    }
                                }
                                enrollmentFeedback = tr(
                                    "Пререгистрацията не беше потвърдена. Провери сървъра и Panels акаунта.",
                                    "Re-enrollment was not verified. Check the server and Panels account.",
                                )
                                pendingRebindTarget = null
                                rebindBusy = false
                                confirmRebind = false
                            }
                        },
                    ) { Text(tr("Потвърди смяната", "Confirm home change")) }
                },
                dismissButton = {
                    OutlinedButton(onClick = { confirmRebind = false }, enabled = !rebindBusy) {
                        Text(tr("Отказ", "Cancel"))
                    }
                },
            )
        }
        if (pinDialog) {
            PanelPinDialog(
                tr = ::tr, settingPin = !pinConfigured, onDismiss = {
                    deviceSettingsRequest = null
                    pinDialog = false
                },
                onSubmit = { value ->
                    val result = if (pinConfigured) pin.verify(value) else pin.provision(value)
                    if (result) {
                        if (pinConfigured) {
                            val unlock = deviceSettingsRequest
                            if (unlock == null) {
                                mute()
                                maintenance = true
                            } else if (approvedSession != null) {
                                unlock()
                            }
                            deviceSettingsRequest = null
                        }
                        pinConfigured = true
                        pinDialog = false
                    }
                    result
                },
            )
        }
    }

    @Composable
    private fun AmbientPanel(tr: (String, String) -> String) {
        val clock = android.text.format.DateFormat.getTimeFormat(this)
        var time by remember { mutableStateOf(clock.format(java.util.Date())) }
        LaunchedEffect(clock) {
            while (isActive) {
                val now = System.currentTimeMillis()
                time = clock.format(java.util.Date(now))
                delay(60_000L - now % 60_000L)
            }
        }
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(time, style = MaterialTheme.typography.displayLarge, color = StevoraDesign.foreground)
                OutlinedButton(onClick = ::onUserInteraction) {
                    Text(tr("Отвори контролите", "Open room controls"))
                }
            }
        }
    }

    @Composable
    private fun PanelMaintenance(tr: (String, String) -> String, allowSettings: Boolean, onReturn: () -> Unit, onMobile: () -> Unit) {
        var settingsFailed by remember { mutableStateOf(false) }
        var hardware by remember { mutableStateOf(StevoraPanelHardware.inspect(this)) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Сервизен режим", "Maintenance"), style = MaterialTheme.typography.headlineSmall)
            Text(tr("Достъпни аудио входове", "Available audio inputs") + " · ${hardware.audioRoutes.inputTypes.size}")
            Text(tr("Достъпни аудио изходи", "Available audio outputs") + " · ${hardware.audioRoutes.outputTypes.size}")
            if (hardware.audioRoutes.usbInput) Text(tr("USB аудио вход", "USB audio input detected"))
            if (hardware.audioRoutes.usbOutput) Text(tr("USB аудио изход", "USB audio output detected"))
            if (!hardware.microphonePermission) Text(tr("Микрофонът няма разрешение.", "Microphone permission is missing."))
            Text(tr("Датчици за близост и светлина", "Proximity and light sensors") + " · ${hardware.proximity} / ${hardware.ambient}")
            Text(tr("Камери / разрешение", "Cameras / permission") + " · ${hardware.cameras} / ${hardware.cameraPermission}")
            Text("Wi-Fi / Ethernet / Bluetooth · ${hardware.wifi} / ${hardware.ethernet} / ${hardware.bluetooth}")
            val usbStatus = when (hardware.usbAccess) {
                StevoraPeripheralAccess.UNAVAILABLE -> tr("Няма USB устройство", "No USB device detected")
                StevoraPeripheralAccess.PERMISSION_REQUIRED -> tr("USB достъпът изисква разрешение", "USB access requires permission")
                StevoraPeripheralAccess.ACCESSIBLE -> tr("Разрешен е достъп до USB устройство", "USB device access granted")
            }
            Text("USB / SD · ${hardware.usbDevices} / ${hardware.removableVolumes} · $usbStatus")
            Text("AEC / NS · ${hardware.echoControl} / ${hardware.noiseControl}")
            Text(tr("Температурен статус", "Thermal status") + " · ${hardware.thermal ?: "—"}")
            Text(tr("Батерия / зареждане", "Battery / charging") + " · ${hardware.batteryPercent?.let { "$it%" } ?: "—"} / ${hardware.charging ?: "—"}")
            hardware.oemFeatures.forEach { (feature, access) ->
                val label = when (access) {
                    StevoraOemAccess.SDK_REQUIRED -> tr("Изисква SDK на производителя", "Vendor SDK required")
                    StevoraOemAccess.UNAVAILABLE -> tr("Не е налично", "Unavailable")
                    StevoraOemAccess.PERMISSION_REQUIRED -> tr("Изисква разрешение", "Permission required")
                    StevoraOemAccess.ACCESSIBLE -> tr("Достъпът е потвърден", "Access confirmed")
                }
                Text("${feature.name} · $label")
            }
            OutlinedButton(onClick = { hardware = StevoraPanelHardware.inspect(this@StevoraWallPanelActivity) }) {
                Text(tr("Обнови диагностиката", "Refresh diagnostics"))
            }
            if (allowSettings) {
                OutlinedButton(onClick = { settingsFailed = !kiosk.openMaintenanceSettings() }) {
                    Text(tr("Отвори настройките на Android", "Open Android settings"))
                }
            }
            if (settingsFailed) Text(tr("Android не разреши настройките в киоск.", "Android denied settings in kiosk."))
            Button(onClick = onReturn) { Text(tr("Върни панела", "Return to panel")) }
            OutlinedButton(onClick = onMobile) { Text(tr("Изход към мобилен режим", "Exit to Mobile Mode")) }
        }
    }

    private enum class PanelState { CONNECTING, PENDING, APPROVED, REVOKED, OFFLINE }
    private enum class VoiceState { IDLE, LISTENING, SYSTEM_ASSISTANT, CONFLICT, PROFILE_REQUIRED, ERROR }

    companion object {
        private const val SESSION_REQUEST_TIMEOUT_MS = 5_000L
        private const val ENROLLMENT_REQUEST_TIMEOUT_MS = 12_000L
        private const val SESSION_REFRESH_MS = 3_000L
        private const val MAINTENANCE_TIMEOUT_MS = 120_000L
        private const val IDLE_TIMEOUT_MS = 60_000L
        private const val IDLE_BRIGHTNESS = 0.06f
        private const val PROXIMITY_DEBOUNCE_MS = 250L

        private fun panelPreferences(context: Context) = context.getSharedPreferences("stevora.wallpanel", Context.MODE_PRIVATE)

        internal fun enabled(context: Context): Boolean = panelPreferences(context).getBoolean("enabled", false)

        internal fun intent(context: Context) = Intent(context, StevoraWallPanelActivity::class.java)
    }
}

@Composable
private fun PanelPinDialog(
    tr: (String, String) -> String,
    settingPin: Boolean,
    onDismiss: () -> Unit,
    onSubmit: suspend (String) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(tr("Локален сервизен ПИН", "Local maintenance PIN")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pin, { pin = it.take(32) }, enabled = !busy, singleLine = true,
                    label = { Text(tr("ПИН (поне 6 цифри)", "PIN (at least 6 digits)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation())
                if (settingPin) {
                    OutlinedTextField(confirmation, { confirmation = it.take(32) }, enabled = !busy, singleLine = true,
                        label = { Text(tr("Повтори ПИН", "Repeat PIN")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation())
                }
                if (failed) Text(tr("ПИН е отказан. Изчакай преди нов опит.", "PIN rejected. Wait before retrying."))
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && StevoraPanelPin.valid(pin) && (!settingPin || pin == confirmation),
                onClick = {
                    busy = true
                    scope.launch {
                        failed = !onSubmit(pin)
                        pin = ""
                        confirmation = ""
                        busy = false
                    }
                },
            ) { Text(tr("Потвърди", "Confirm")) }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss, enabled = !busy) { Text(tr("Отказ", "Cancel")) } },
    )
}
