package io.homeassistant.companion.android.stevora

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StevoraPanelMicrophoneTest {
    private val binding = StevoraPanelVoiceBinding(3, "home", "panel")
    private val approved = StevoraWallPanelSession(
        3, "home", "panel", "approved", 1, "room", setOf("room"),
        null, null, false, true, false, "pipeline",
    )

    @Test
    fun onlyApprovedMatchingPanelWithVoiceCanResolveItsPipeline() {
        assertEquals("pipeline", binding.pipeline(approved))
        assertEquals("new-pipeline", binding.pipeline(approved.copy(pipelineId = "new-pipeline")))
        for (invalid in listOf(
            null, approved.copy(status = "revoked"), approved.copy(status = "pending"),
            approved.copy(voice = false), approved.copy(panelId = "another"),
            approved.copy(installationId = "another"), approved.copy(serverId = 4),
            approved.copy(roomId = null), approved.copy(pipelineId = null),
        )) {
            assertNull(binding.pipeline(invalid))
        }
    }

    @Test
    fun localPermissionLossStopsActiveCapture() = runTest {
        var allowed = true
        var released = false
        assertFalse(StevoraPanelMicrophone.listenWhileAuthorized(
            locallyAllowed = { allowed },
            remoteAllowed = { true },
            listen = {
                try {
                    allowed = false
                    awaitCancellation()
                } finally {
                    released = true
                }
            },
        ))
        assertTrue(released)
    }

    @Test
    fun disconnectedOrRevokedPanelStopsThenCanRecoverAfterFreshAuthorization() = runTest {
        var released = false
        assertFalse(StevoraPanelMicrophone.listenWhileAuthorized(
            locallyAllowed = { true },
            remoteAllowed = { false },
            listen = {
                try {
                    awaitCancellation()
                } finally {
                    released = true
                }
            },
        ))
        assertTrue(released)
        assertTrue(StevoraPanelMicrophone.listenWhileAuthorized({ true }, { true }, {}))
    }

    @Test
    fun cancelledServiceReleasesMicrophoneBeforeAnotherOwnerCanCapture() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        var firstReleased = false
        var secondStarted = false
        val first = launch {
            StevoraPanelMicrophone.capture {
                try {
                    firstStarted.complete(Unit)
                    awaitCancellation()
                } finally {
                    firstReleased = true
                }
            }
        }
        firstStarted.await()
        val second = launch {
            StevoraPanelMicrophone.capture {
                assertTrue(firstReleased)
                secondStarted = true
            }
        }
        assertFalse(secondStarted)
        first.cancelAndJoin()
        second.join()
        assertTrue(secondStarted)
    }
}
