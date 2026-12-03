package io.homeassistant.companion.android.stevora

import io.homeassistant.companion.android.common.data.integration.Entity
import io.homeassistant.companion.android.common.data.websocket.impl.entities.StateChangedEvent

internal fun applyStevoraStateEvent(
    snapshot: List<Entity>,
    observed: Set<String>,
    event: StateChangedEvent,
): List<Entity> {
    if (event.entityId !in observed) return snapshot
    val current = snapshot.firstOrNull { it.entityId == event.entityId }
    val observedState = event.newState ?: event.oldState
    if (observedState != null && observedState.entityId != event.entityId) return snapshot
    if (current != null && observedState != null && observedState.lastUpdated < current.lastUpdated) return snapshot
    return snapshot.filterNot { it.entityId == event.entityId } + listOfNotNull(event.newState)
}
