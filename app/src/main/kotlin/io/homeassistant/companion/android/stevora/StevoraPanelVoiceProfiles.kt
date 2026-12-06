package io.homeassistant.companion.android.stevora

import android.content.Context
import java.io.File
import java.util.UUID

/** Private on-device samples and speaker-dependent phrase templates for ONE physical panel. */
internal data class StevoraPanelVoiceProfile(val id: String, val name: String)

/**
 * The samples never leave Android app-private storage. Trained templates are
 * local acoustic wake-phrase matches, NOT speaker identity or authorization.
 * Keeping paths installation/panel scoped also prevents one shared Panels
 * account from accidentally mixing recordings between two wall displays.
 */
internal class StevoraPanelVoiceProfiles(
    context: Context,
    installationId: String,
    panelId: String,
) {
    private val idPattern = Regex("[0-9a-f]{32}")
    private val root: File

    init {
        require(installationId.matches(Regex("[A-Za-z0-9_-]{1,128}")))
        require(panelId.matches(idPattern))
        root = File(context.applicationContext.filesDir, "stevora/panel-voice/$installationId/$panelId")
    }

    fun list(): List<StevoraPanelVoiceProfile> =
        root.listFiles().orEmpty().filter { it.isDirectory && it.name.matches(idPattern) }
            .mapNotNull { dir ->
                val label = File(dir, "name.txt")
                val name = runCatching { label.readText(Charsets.UTF_8).trim() }.getOrNull()
                if (name.isNullOrEmpty() || name.length > 40) null
                else StevoraPanelVoiceProfile(dir.name, name)
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    fun create(name: String): StevoraPanelVoiceProfile {
        val label = name.trim()
        require(label.length in 1..40)
        require(list().size < MAX_PROFILES)
        val id = UUID.randomUUID().toString().replace("-", "")
        val dir = directory(id)
        check(dir.mkdirs()) { "Could not create voice profile storage" }
        File(dir, "name.txt").writeText(label, Charsets.UTF_8)
        return StevoraPanelVoiceProfile(id, label)
    }

    fun directory(id: String): File {
        require(id.matches(idPattern)) { "Invalid local voice profile" }
        return File(root, id)
    }

    fun samples(id: String): List<File> = StevoraPhraseModel.samples(directory(id))

    fun nextSample(id: String): File? {
        val dir = directory(id)
        if (!File(dir, "name.txt").isFile) return null
        return (1..MAX_SAMPLES).asSequence()
            .map { File(dir, "sample_%02d.m4a".format(java.util.Locale.ROOT, it)) }
            .firstOrNull { !it.exists() }
    }

    fun train(id: String) {
        val directory = directory(id)
        require(File(directory, "name.txt").isFile)
        require(samples(id).size in MIN_TRAINING_SAMPLES..MAX_SAMPLES)
        StevoraPhraseModel.train(directory)
    }

    fun ready(id: String) = StevoraPhraseModel.ready(directory(id))

    fun readyDirectories(): List<File> =
        list().map { directory(it.id) }.filter(StevoraPhraseModel::ready)

    fun delete(id: String): Boolean {
        val dir = directory(id)
        require(File(dir, "name.txt").isFile)
        return dir.deleteRecursively()
    }

    companion object {
        const val MAX_PROFILES = 8
        const val MAX_SAMPLES = 20
        const val MIN_TRAINING_SAMPLES = 3
    }
}
