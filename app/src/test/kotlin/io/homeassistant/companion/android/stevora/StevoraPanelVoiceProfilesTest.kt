package io.homeassistant.companion.android.stevora

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StevoraPanelVoiceProfilesTest {
    @Test
    fun multiplePanelsKeepDistinctLocalVoiceProfiles() {
        val app = RuntimeEnvironment.getApplication()
        val firstPanel = "1".repeat(32)
        val secondPanel = "2".repeat(32)
        val a = StevoraPanelVoiceProfiles(app, "test-home-a", firstPanel)
        val b = StevoraPanelVoiceProfiles(app, "test-home-a", secondPanel)
        try {
            val alice = a.create("Alice")
            val bob = a.create("Bob")
            val other = b.create("Guest")
            assertEquals(setOf("Alice", "Bob"), a.list().map { it.name }.toSet())
            assertEquals(listOf("Guest"), b.list().map { it.name })
            assertNotEquals(a.directory(alice.id).canonicalPath, b.directory(other.id).canonicalPath)
            assertFalse(a.ready(alice.id))
            assertTrue(a.delete(alice.id))
            assertEquals(listOf("Bob"), a.list().map { it.name })
            assertEquals(listOf("Guest"), b.list().map { it.name })
            assertEquals(0, b.samples(other.id).size)
            assertTrue(a.directory(bob.id).exists())
        } finally {
            File(app.filesDir, "stevora/panel-voice/test-home-a").deleteRecursively()
        }
    }

    @Test
    fun profileIdAndCountAreBoundedAndCannotEscapePrivateStorage() {
        val app = RuntimeEnvironment.getApplication()
        val panel = "3".repeat(32)
        val profiles = StevoraPanelVoiceProfiles(app, "test-home-b", panel)
        try {
            assertTrue(runCatching { profiles.directory("../../different-home") }.isFailure)
            assertTrue(runCatching { profiles.create(" ") }.isFailure)
            val identities = (1..StevoraPanelVoiceProfiles.MAX_PROFILES).map { profiles.create("Speaker $it") }
            assertEquals(StevoraPanelVoiceProfiles.MAX_PROFILES, identities.size)
            assertTrue(runCatching { profiles.create("Ninth speaker") }.isFailure)
            assertTrue(profiles.nextSample(identities.first().id)?.name == "sample_01.m4a")
        } finally {
            File(app.filesDir, "stevora/panel-voice/test-home-b").deleteRecursively()
        }
    }
}
