package io.homeassistant.companion.android.stevora

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StevoraHubCursorTest {
    @Test
    fun rejectsRewindAndPermissionChangesWithoutReset() {
        val prior = StevoraHubCursor("run", "original", 9)
        assertTrue(prior.follows(prior, reset = false))
        assertTrue(prior.copy(seq = 10).follows(prior, reset = false))
        assertFalse(prior.copy(seq = 8).follows(prior, reset = false))
        assertFalse(prior.copy(scope = "limited").follows(prior, reset = false))
        assertFalse(prior.copy(epoch = "restart").follows(prior, reset = false))
        assertTrue(prior.copy(epoch = "restart", seq = 2).follows(prior, reset = true))
        assertFalse(prior.follows(prior, reset = true))
    }
}
