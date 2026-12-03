package io.homeassistant.companion.android.stevora

internal data class StevoraHubCursor(val epoch: String, val scope: String, val seq: Long) {
    fun requestFields(): Map<String, Any> = mapOf("epoch" to epoch, "scope" to scope, "seq" to seq)

    fun follows(previous: StevoraHubCursor?, reset: Boolean): Boolean {
        if (previous == null) return true
        if (reset) return this != previous
        return epoch == previous.epoch && scope == previous.scope && seq >= previous.seq
    }
}
