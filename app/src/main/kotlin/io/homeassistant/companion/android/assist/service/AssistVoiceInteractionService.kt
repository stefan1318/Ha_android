package io.homeassistant.companion.android.assist.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import androidx.annotation.RequiresPermission
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import io.homeassistant.companion.android.assist.service.AssistVoiceInteractionService.Companion.isActiveService
import io.homeassistant.companion.android.assist.wakeword.MicroWakeWordModelConfig
import io.homeassistant.companion.android.assist.wakeword.WakeWordListener
import io.homeassistant.companion.android.assist.wakeword.WakeWordListenerFactory
import io.homeassistant.companion.android.common.R as commonR
import io.homeassistant.companion.android.common.data.servers.ServerManager
import io.homeassistant.companion.android.stevora.StevoraConfiguration
import io.homeassistant.companion.android.stevora.StevoraPanelMicrophone
import io.homeassistant.companion.android.stevora.StevoraPanelVoiceBinding
import io.homeassistant.companion.android.stevora.StevoraWallPanelActivity
import io.homeassistant.companion.android.stevora.StevoraWallPanelSession
import io.homeassistant.companion.android.stevora.StevoraPhraseModel
import io.homeassistant.companion.android.stevora.StevoraVoicePreferences
import io.homeassistant.companion.android.stevora.resolveStevoraPipeline
import java.io.File
import io.homeassistant.companion.android.common.util.CHANNEL_ASSIST_LISTENING
import io.homeassistant.companion.android.common.util.SdkVersion
import io.homeassistant.companion.android.settings.assist.AssistConfigManager
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Voice interaction service used when the app is set as the system's default assistant.
 *
 * When the user sets this app as their default assistant, this service is kept running by the
 * system. It can respond to:
 * - Assistant button presses
 * - Lock screen assistant gestures
 * - Voice commands from Bluetooth devices
 *
 * This service also manages wake word detection via [WakeWordListener]. When listening is enabled,
 * it runs as a foreground service with microphone access to detect configured wake words.
 */
@AndroidEntryPoint
class AssistVoiceInteractionService : VoiceInteractionService() {
    @Inject
    lateinit var assistConfigManager: AssistConfigManager

    @Inject
    lateinit var wakeWordListenerFactory: WakeWordListenerFactory

    @Inject
    lateinit var serverManager: ServerManager

    private val stevoraVoice by lazy { StevoraVoicePreferences(this) }
    private var stevoraListening: Job? = null
    private var panelRefresh: Job? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wakeWordListener: WakeWordListener by lazy {
        wakeWordListenerFactory.create(
            onWakeWordDetected = ::onWakeWordDetected,
            onListenerReady = ::onListenerReady,
            onListenerStopped = ::onListenerStopped,
        )
    }
    private var isServiceReady = false

    /** One-way latch set once the service has begun tearing down (via [onShutdown] or [onDestroy]). */
    private var isTornDown = false

    /** Non-null only while the receiver is registered (between [onReady] and [onShutdown]). */
    private var actionReceiver: BroadcastReceiver? = null

    override fun onReady() {
        super.onReady()
        if (isTornDown) {
            // The system can deliver onReady even after onShutdown/onDestroy while it is winding the
            // service down. Registering a receiver on the dying context would later crash in
            // onShutdown, so ignore this spurious signal
            Timber.w("Ignoring onReady delivered after shutdown")
            return
        }
        isServiceReady = true
        Timber.d("VoiceInteractionService is ready")
        actionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handleAction(intent.action)
            }
        }
        ContextCompat.registerReceiver(
            this,
            actionReceiver,
            IntentFilter().apply {
                addAction(ACTION_START_LISTENING)
                addAction(ACTION_STOP_LISTENING)
                addAction(ACTION_RESUME_LISTENING)
                addAction(ACTION_REFRESH_PANEL)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        serviceScope.launch {
            if (StevoraWallPanelActivity.enabled(this@AssistVoiceInteractionService) ||
                stevoraVoice.backgroundServerId != null || assistConfigManager.isWakeWordEnabled()
            ) {
                Timber.d("Wake word detection is enabled, starting listener")
                startListening()
            } else {
                Timber.d("Wake word detection is disabled")
            }
        }
    }

    override fun onShutdown() {
        super.onShutdown()
        isTornDown = true
        isServiceReady = false
        Timber.d("VoiceInteractionService is shutting down")
        actionReceiver?.let { receiver ->
            actionReceiver = null
            try {
                unregisterReceiver(receiver)
            } catch (e: IllegalArgumentException) {
                // On some devices the framework tears down the receiver registration before
                // onShutdown() runs while the service instance (and this field) survives. There is
                // no API to query whether a receiver is still registered, so swallowing this is the
                // documented way to handle the resulting "Receiver not registered" error
                Timber.w(e, "Action receiver was already unregistered")
            }
        }
        // Don't use stopListening() as it launches a coroutine that may not complete before cancel
        serviceScope.cancel()
    }

    override fun onDestroy() {
        // onShutdown is not guaranteed to run before onDestroy, so latch teardown here too to keep
        // a late onReady from re-initializing an already-destroyed instance
        isTornDown = true
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Fallback for commands delivered via startService() when the service is already running
        handleAction(intent?.action)
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onLaunchVoiceAssistFromKeyguard() {
        // In panel mode the authenticated panel pipeline is the only voice entry point.
        if (StevoraWallPanelActivity.enabled(this)) return
        Timber.d("Launching Assist from keyguard")
        launchAssist()
    }

    private fun handleAction(action: String?) {
        when (action) {
            ACTION_START_LISTENING -> startListening()
            ACTION_STOP_LISTENING -> stopListening()
            ACTION_RESUME_LISTENING -> resumeListening()
            ACTION_REFRESH_PANEL -> refreshPanelListening()
        }
    }

    /**
     * Start listening for wake words to trigger the assistant.
     *
     * Loads the currently selected wake word model and begins detection.
     * If already listening, the current listener is stopped and restarted with the
     * currently selected model. Call this method after changing the wake word selection
     * to apply the new model.
     *
     * Requires RECORD_AUDIO permission to be granted.
     */
    @SuppressLint("MissingPermission")
    private fun startListening() {
        if (StevoraWallPanelActivity.enabled(this)) {
            refreshPanelListening()
            return
        }
        if (!hasRecordAudioPermission()) {
            Timber.w("RECORD_AUDIO permission not granted, cannot start listening")
            return
        }

        serviceScope.launch {
            val serverId = stevoraVoice.backgroundServerId
            if (stevoraListening?.isCompleted == false) return@launch
            wakeWordListener.stop()
            if (serverId != null) {
                if (stevoraListening?.isCompleted != false && stevoraVoice.backgroundServerId == serverId) {
                    startStevoraListening(serverId)
                }
            } else {
                val model = loadWakeWordModel()
                wakeWordListener.start(this, model)
            }
        }
    }

    private fun refreshPanelListening() {
        if (!isServiceReady || isTornDown) return
        panelRefresh?.cancel()
        panelRefresh = serviceScope.launch {
            stevoraListening?.cancelAndJoin()
            wakeWordListener.stop()
            val binding = stevoraVoice.backgroundPanel ?: return@launch
            if (StevoraWallPanelActivity.enabled(this@AssistVoiceInteractionService)) {
                stevoraListening = serviceScope.launch { listenForPanel(binding) }
            }
        }
    }

    private suspend fun listenForPanel(binding: StevoraPanelVoiceBinding) {
        val service = this
        val samples = File(filesDir, "stevora/voice-samples")
        if (!withContext(Dispatchers.IO) { StevoraPhraseModel.ready(samples) }) return
        fun eligible() = isServiceReady && !isTornDown && isActiveService(service) &&
            StevoraWallPanelActivity.enabled(service) && stevoraVoice.backgroundPanel == binding &&
            hasRecordAudioPermission() && NotificationManagerCompat.from(service).areNotificationsEnabled()

        suspend fun confirmedPipeline(): String? {
            if (!eligible() || serverManager.getServer()?.id != binding.serverId) return null
            return try {
                withTimeoutOrNull(3_000L) {
                    val socket = serverManager.webSocketRepository(binding.serverId)
                    val session = StevoraWallPanelSession.parse(
                        socket.stevoraPanelSession(binding.installationId, binding.panelId),
                        binding.serverId, binding.installationId, binding.panelId,
                    )
                    binding.pipeline(session)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        while (eligible()) {
            val pipeline = confirmedPipeline()
            if (pipeline == null) {
                delay(3_000L)
                continue
            }
            val detected = try {
                StevoraPanelMicrophone.capture {
                    if (confirmedPipeline() != pipeline || !eligible()) return@capture false
                    startForegroundWithNotification(StevoraConfiguration.WAKE_PHRASE)
                    try {
                        StevoraPanelMicrophone.listenWhileAuthorized(
                            locallyAllowed = ::eligible,
                            remoteAllowed = { confirmedPipeline() == pipeline },
                            listen = { withContext(Dispatchers.IO) { StevoraPhraseModel.listen(samples) } },
                        )
                    } finally {
                        stopForegroundCompat()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Panel microphone unavailable")
                false
            }
            if (detected && confirmedPipeline() == pipeline) {
                val claimed = try {
                    withTimeoutOrNull(3_000L) {
                        serverManager.webSocketRepository(binding.serverId)
                            .claimStevoraPanelVoice(binding.installationId, binding.panelId, pipeline)
                    } == true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (claimed && eligible() && serverManager.getServer()?.id == binding.serverId) {
                    launchAssist(StevoraConfiguration.WAKE_PHRASE, binding.serverId, pipeline)
                    return
                }
            }
            delay(2_000L)
        }
    }

    private fun startStevoraListening(serverId: Int) {
        stevoraListening = serviceScope.launch {
            val samples = File(filesDir, "stevora/voice-samples")
            val unavailable = when {
                !isServiceReady || !isActiveService(this@AssistVoiceInteractionService) -> "system assistant inactive"
                !stevoraVoice.automaticListening -> "automatic listening disabled"
                !NotificationManagerCompat.from(this@AssistVoiceInteractionService).areNotificationsEnabled() -> "notifications disabled"
                serverManager.getServer()?.id != serverId -> "configured home is not active"
                !withContext(Dispatchers.IO) { StevoraPhraseModel.ready(samples) } -> "local voice profile unavailable"
                else -> null
            }
            if (unavailable != null) {
                android.util.Log.w("StevoraWake", "Background listener not started: $unavailable")
                return@launch
            }
            val service = this@AssistVoiceInteractionService
            fun optedIn(): Boolean = isServiceReady && !isTornDown &&
                stevoraVoice.automaticListening && stevoraVoice.backgroundServerId == serverId &&
                hasRecordAudioPermission() && isActiveService(service) &&
                NotificationManagerCompat.from(service).areNotificationsEnabled()

            val socket = serverManager.webSocketRepository(serverId)
            suspend fun resolvePipeline() = try {
                withTimeoutOrNull(8_000L) { socket.resolveStevoraPipeline() }?.takeIf { it.sttEngine != null }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            var retryDelay = 2_000L
            while (isActive && optedIn() && serverManager.getServer()?.id == serverId) {
                val pipeline = resolvePipeline()
                if (pipeline == null) {
                    delay(retryDelay)
                    retryDelay = (retryDelay * 2).coerceAtMost(30_000L)
                    continue
                }
                if (!optedIn() || serverManager.getServer()?.id != serverId) return@launch
                retryDelay = 2_000L
                try {
                    startForegroundWithNotification(StevoraConfiguration.WAKE_PHRASE)
                    StevoraPanelMicrophone.capture {
                        withContext(Dispatchers.IO) { StevoraPhraseModel.listen(samples) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("StevoraWake", "Background microphone stopped: ${e.javaClass.simpleName}")
                    return@launch
                } finally {
                    stopForegroundCompat()
                }
                if (!optedIn() || serverManager.getServer()?.id != serverId) return@launch
                val selected = resolvePipeline()
                if (optedIn() && serverManager.getServer()?.id == serverId && selected?.id == pipeline.id) {
                    launchAssist(StevoraConfiguration.WAKE_PHRASE, serverId, pipeline.id)
                    return@launch
                }
                delay(retryDelay)
            }
        }
    }

    private suspend fun loadWakeWordModel(): MicroWakeWordModelConfig {
        val selectedModel = assistConfigManager.getSelectedWakeWordModel()
        if (selectedModel != null) {
            Timber.d("Using selected wake word model: ${selectedModel.wakeWord}")
            return selectedModel
        }

        // Fall back to first available model if none selected
        val availableModels = assistConfigManager.getAvailableModels()
        check(availableModels.isNotEmpty()) { "No wake word models found in assets" }

        val fallbackModel = availableModels.first()
        Timber.d("No model selected, using fallback: ${fallbackModel.wakeWord}")
        return fallbackModel
    }

    private fun onListenerReady(model: MicroWakeWordModelConfig) {
        serviceScope.launch {
            startForegroundWithNotification(model.wakeWord)
        }
    }

    private fun onListenerStopped() {
        stopForegroundCompat()
    }

    /**
     * Stop listening for wake word.
     */
    private fun stopListening() {
        if (StevoraWallPanelActivity.enabled(this)) {
            stevoraVoice.backgroundPanel = null
            panelRefresh?.cancel()
        } else if (stevoraVoice.backgroundServerId != null) {
            stevoraVoice.backgroundServerId = null
        }
        stevoraListening?.cancel()
        serviceScope.launch {
            wakeWordListener.stop()
        }
    }

    /**
     * Resume wake word listening if it is still enabled in settings.
     */
    private fun resumeListening() {
        serviceScope.launch {
            if (StevoraWallPanelActivity.enabled(this@AssistVoiceInteractionService) ||
                stevoraVoice.backgroundServerId != null || assistConfigManager.isWakeWordEnabled()
            ) {
                startListening()
            }
        }
    }

    private fun onWakeWordDetected(model: MicroWakeWordModelConfig) {
        sendBroadcast(
            Intent(ACTION_WAKE_WORD_DETECTED).setPackage(packageName),
        )

        Timber.i("Wake word '${model.wakeWord}' detected, launching Assist")

        // Stop the listener before launching Assist to release the microphone.
        // Before Android 10 (API 29), only one component can hold an AudioRecord at a time.
        // See https://developer.android.com/media/platform/sharing-audio-input
        serviceScope.launch {
            wakeWordListener.stop()
            launchAssist(wakeWord = model.wakeWord)
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun startForegroundWithNotification(wakeWord: String) {
        if (SdkVersion.isAtLeast(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)) {
            startForeground(
                NOTIFICATION_ID,
                createNotification(wakeWord),
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, createNotification(wakeWord))
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun launchAssist(wakeWord: String? = null, serverId: Int? = null, pipelineId: String? = null) {
        if (!isServiceReady) {
            Timber.w("Cannot launch Assist: VoiceInteractionService is not ready yet")
            return
        }
        val args = Bundle().apply {
            wakeWord?.let { putString(EXTRA_WAKE_WORD, it) }
            serverId?.let { putInt(EXTRA_STEVORA_SERVER, it) }
            pipelineId?.let { putString(EXTRA_STEVORA_PIPELINE, it) }
        }
        showSession(args, 0)
    }

    private fun createNotification(wakeWord: String): Notification {
        createNotificationChannel()

        val stopIntent = Intent(this, AssistVoiceInteractionService::class.java).apply {
            action = ACTION_STOP_LISTENING
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ASSIST_LISTENING)
            .setContentTitle(getString(commonR.string.assist_listening_title))
            .setContentText(getString(commonR.string.assist_listening_wakeword, wakeWord))
            .setSmallIcon(commonR.drawable.ic_stat_ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .addAction(
                commonR.drawable.ic_stat_ic_notification,
                getString(commonR.string.assist_stop_listening),
                stopPendingIntent,
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (SdkVersion.isAtLeast(Build.VERSION_CODES.O)) {
            val channel = NotificationChannel(
                CHANNEL_ASSIST_LISTENING,
                getString(commonR.string.assist_listening_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(commonR.string.assist_listening_channel_description)
                setShowBadge(false)
            }

            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 9001

        @VisibleForTesting
        const val ACTION_START_LISTENING = "io.homeassistant.companion.android.START_LISTENING"

        @VisibleForTesting
        const val ACTION_STOP_LISTENING = "io.homeassistant.companion.android.STOP_LISTENING"

        @VisibleForTesting
        const val ACTION_RESUME_LISTENING = "io.homeassistant.companion.android.RESUME_LISTENING"

        /** Bundle key for passing the detected wake word phrase to the session. */
        const val EXTRA_WAKE_WORD = "wake_word"
        internal const val EXTRA_STEVORA_SERVER = "stevora_server"
        internal const val EXTRA_STEVORA_PIPELINE = "stevora_pipeline"

        private const val ACTION_REFRESH_PANEL = "io.homeassistant.companion.android.REFRESH_PANEL_VOICE"

        private const val ACTION_WAKE_WORD_DETECTED = "io.homeassistant.companion.android.WAKE_WORD_DETECTED"

        /**
         * Check if this VoiceInteractionService is currently the active system assistant.
         */
        fun isActiveService(context: Context): Boolean {
            val componentName = ComponentName(
                context,
                AssistVoiceInteractionService::class.java,
            )
            return isActiveService(context, componentName)
        }

        /**
         * Start listening for wake words.
         *
         * Sends a package-scoped broadcast to the service to begin wake word detection.
         * If already listening, the current listener is stopped and restarted with the
         * currently selected wake word model. Call this method after changing the wake word
         * selection to apply the new model.
         *
         * Requires [Manifest.permission.RECORD_AUDIO] permission to access the microphone.
         */
        @RequiresPermission(Manifest.permission.RECORD_AUDIO)
        fun startListening(context: Context) {
            broadcastAction(context, ACTION_START_LISTENING)
        }

        /**
         * Stop listening for wake word.
         */
        fun stopListening(context: Context) {
            broadcastAction(context, ACTION_STOP_LISTENING)
        }

        /**
         * Resume wake word listening if it is still enabled in settings.
         */
        internal fun refreshPanelListening(context: Context) {
            broadcastAction(context, ACTION_REFRESH_PANEL)
        }

        fun resumeListening(context: Context) {
            broadcastAction(context, ACTION_RESUME_LISTENING)
        }

        /**
         * Sends a package-scoped broadcast to communicate with the service.
         *
         * Unlike [Context.startService], broadcasts are not subject to background
         * execution restrictions on Android 8+, making them safe to send from anywhere
         * including FCM/WebSocket callbacks and [android.app.Activity.onDestroy].
         *
         * Note: The broadcast is only delivered to [AssistVoiceInteractionService] while it is
         * running and its internal broadcast receiver is registered (after the service is ready).
         * If the service is not running or not yet ready when this is called, the broadcast will
         * be silently dropped. Callers that require guaranteed delivery should ensure the service
         * is active before invoking this method using [isActiveService].
         */
        private fun broadcastAction(context: Context, action: String) {
            context.sendBroadcast(
                Intent(action).setPackage(context.packageName),
            )
        }

        /**
         * Returns a [Flow] that emits each time a wake word is detected by the service.
         *
         * Internally registers a package-scoped [BroadcastReceiver] for the detection
         * broadcast and unregisters it when the flow collection is cancelled.
         */
        @SuppressLint("WrongConstant")
        fun wakeWordDetections(context: Context): Flow<Unit> = callbackFlow {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    trySend(Unit)
                }
            }

            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(ACTION_WAKE_WORD_DETECTED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )

            awaitClose {
                context.unregisterReceiver(receiver)
            }
        }
    }
}
