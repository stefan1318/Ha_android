package io.homeassistant.companion.android.stevora

import io.homeassistant.companion.android.common.data.integration.Entity
import io.homeassistant.companion.android.common.data.websocket.impl.entities.StateChangedEvent
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class StevoraStateRecoveryTest {
    private val id = "light.hall"
    private val observed = setOf(id)

    private fun state(value: String, second: Int, entityId: String = id): Entity {
        val time = LocalDateTime.of(2026, 12, 3, 10, 0, second)
        return Entity(entityId, value, emptyMap(), time, time)
    }

    @Test
    fun bufferedEventCannotOverwriteANewerReconnectSnapshot() {
        val snapshot = listOf(state("on", 10))
        val earlier = StateChangedEvent(id, newState = state("off", 9))
        val removedEarlier = StateChangedEvent(id, oldState = state("off", 9))
        assertEquals(snapshot, applyStevoraStateEvent(snapshot, observed, earlier))
        assertEquals(snapshot, applyStevoraStateEvent(snapshot, observed, removedEarlier))
    }

    @Test
    fun scopeChangeDiscardsBufferedEventsAndNewerRemovalClearsAVisibleState() {
        val snapshot = listOf(state("on", 10))
        val newer = StateChangedEvent(id, newState = state("off", 11))
        val removed = StateChangedEvent(id, oldState = state("on", 10))
        assertEquals(emptyList<Entity>(), applyStevoraStateEvent(emptyList(), emptySet(), newer))
        assertEquals(listOf(state("off", 11)), applyStevoraStateEvent(snapshot, observed, newer))
        assertEquals(emptyList<Entity>(), applyStevoraStateEvent(snapshot, observed, removed))
        val mismatched = StateChangedEvent(id, newState = state("off", 11, "light.private"))
        assertEquals(snapshot, applyStevoraStateEvent(snapshot, observed, mismatched))
    }
}
