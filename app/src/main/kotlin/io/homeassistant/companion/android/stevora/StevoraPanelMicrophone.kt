package io.homeassistant.companion.android.stevora

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class StevoraPanelVoiceBinding(val serverId: Int, val installationId: String, val panelId: String) {
    fun pipeline(session: StevoraWallPanelSession?): String? =
        session?.takeIf {
            it.approved && it.voice && it.serverId == serverId && it.installationId == installationId &&
                it.panelId == panelId
        }?.pipelineId
}

/** Serializes local wake recording during a handoff between panel and system assistant. */
internal object StevoraPanelMicrophone {
    private val lock = Mutex()

    suspend fun listenWhileAuthorized(
        locallyAllowed: () -> Boolean,
        remoteAllowed: suspend () -> Boolean,
        listen: suspend () -> Unit,
        localCheckMs: Long = 250L,
        remoteCheckMs: Long = 5_000L,
    ): Boolean = coroutineScope {
        if (!locallyAllowed()) return@coroutineScope false
        val recorder = async { listen(); true }
        val local = launch {
            while (locallyAllowed()) delay(localCheckMs)
            recorder.cancel()
        }
        val remote = launch {
            while (true) {
                delay(remoteCheckMs)
                if (!remoteAllowed()) {
                    recorder.cancel()
                    break
                }
            }
        }
        try {
            recorder.join()
            !recorder.isCancelled && locallyAllowed()
        } finally {
            local.cancel()
            remote.cancel()
        }
    }

    suspend fun <T> capture(record: suspend () -> T): T = lock.withLock { record() }
}
