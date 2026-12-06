package io.homeassistant.companion.android.stevora

import android.Manifest
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fully kiosk-native multi-profile wake-phrase enrollment.
 *
 * The local acoustic template matcher accepts the phrase from any enrolled
 * voice. It does NOT identify or authenticate people and all speakers invoke
 * only the selected panel's already-authorized Assist pipeline.
 */
@Composable
internal fun StevoraPanelVoiceTrainingDialog(
    session: StevoraWallPanelSession,
    microphoneAllowed: Boolean,
    requestMicrophonePermission: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val bg = LocalConfiguration.current.locales[0].language == "bg"
    fun tr(bgText: String, enText: String) = if (bg) bgText else enText
    val store = remember(session.installationId, session.panelId) {
        StevoraPanelVoiceProfiles(context, session.installationId, session.panelId)
    }
    val scope = rememberCoroutineScope()
    var profiles by remember(store) { mutableStateOf(store.list()) }
    var selected by remember(store) { mutableStateOf(profiles.firstOrNull()?.id) }
    var newName by remember(store) { mutableStateOf("") }
    var accepted by remember(store) { mutableStateOf(false) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeFile by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDeletion by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        profiles = store.list()
        if (selected !in profiles.map { it.id }) selected = profiles.firstOrNull()?.id
        revision++
    }

    fun stopRecording(keep: Boolean) {
        val recorder = activeRecorder ?: return
        val file = activeFile
        activeRecorder = null
        activeFile = null
        var valid = keep
        try {
            recorder.stop()
        } catch (_: RuntimeException) {
            valid = false
        } finally {
            recorder.release()
        }
        if (!valid || file == null || file.length() < 1024L) {
            file?.delete()
            if (keep) error = tr("Записът е невалиден. Повтори пробата.", "Invalid recording. Please record the sample again.")
        }
        revision++
    }

    // Never leave an active microphone capture running when the panel is
    // backgrounded, the dialog closes, or Android removes this screen.
    LifecycleResumeEffect(Unit) {
        onPauseOrDispose { stopRecording(false) }
    }
    DisposableEffect(Unit) { onDispose { stopRecording(false) } }
    LaunchedEffect(activeRecorder) {
        if (activeRecorder != null) {
            delay(6_000L)
            stopRecording(true) // Bound each recorded wake phrase to six seconds.
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!busy && activeRecorder == null) onClose()
        },
        title = { Text(tr("STEVORA Voice · Профили", "STEVORA Voice · Profiles")) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(tr(
                    "Добави няколко гласа за „Hey Stevora“. Всеки профил записва до 20 проби; препоръчват се 10–20. Обучението и разпознаването на фразата са локални.",
                    "Add different voices for “Hey Stevora”. Record up to 20 samples per profile; 10–20 are recommended. Phrase training and detection remain on-device.",
                ))
                Text(tr(
                    "Това не идентифицира човека и не дава персонални права. Всеки разпознат глас активира същия разрешен Assist pipeline на панела.",
                    "This does not authenticate the speaker or grant personal permissions. Any matching voice starts this panel's authorized Assist pipeline.",
                ), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row {
                    Checkbox(checked = accepted, onCheckedChange = { accepted = it }, enabled = !busy)
                    Text(
                        tr("Имам съгласие да запиша гласовете. Пробите се пазят само на този панел.",
                            "I have consent to record these voices. Samples are stored only on this panel."),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                if (!microphoneAllowed) {
                    OutlinedButton(onClick = requestMicrophonePermission) {
                        Text(tr("Разреши микрофона", "Allow microphone"))
                    }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(40) },
                    label = { Text(tr("Име на гласов профил", "Voice profile name")) },
                    singleLine = true,
                    enabled = !busy && activeRecorder == null && profiles.size < StevoraPanelVoiceProfiles.MAX_PROFILES,
                )
                Button(
                    enabled = !busy && activeRecorder == null && accepted &&
                        newName.trim().isNotEmpty() && profiles.size < StevoraPanelVoiceProfiles.MAX_PROFILES,
                    onClick = {
                        try {
                            val profile = store.create(newName)
                            selected = profile.id
                            newName = ""
                            error = null
                            refresh()
                        } catch (_: Exception) {
                            error = tr("Неуспешно създаване на профила.", "Could not create the profile.")
                        }
                    },
                ) { Text(tr("Добави профил", "Add profile")) }

                profiles.forEach { profile ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { selected = profile.id }, enabled = !busy && activeRecorder == null) {
                            Text((if (selected == profile.id) "● " else "") + profile.name)
                        }
                        OutlinedButton(
                            onClick = { pendingDeletion = profile.id },
                            enabled = !busy && activeRecorder == null,
                        ) { Text(tr("Изтрий", "Delete")) }
                    }
                }
                val id = selected
                if (id != null && id in profiles.map { it.id }) {
                    // revision forces a re-read after recording/training.
                    val sampleCount = remember(id, revision) { store.samples(id).size }
                    val ready = remember(id, revision) { store.ready(id) }
                    Text(tr("Записи: $sampleCount/20", "Recordings: $sampleCount/20"))
                    if (ready) Text(tr("Профилът е обучен и активен.", "Profile trained and active."))
                    if (!ready && sampleCount >= StevoraPanelVoiceProfiles.MIN_TRAINING_SAMPLES) {
                        Text(tr(
                            "След промяна на записите изпълни отново обучението.",
                            "Retrain after adding or removing voice samples.",
                        ))
                    }
                    Button(
                        enabled = !busy && (activeRecorder != null || (accepted && microphoneAllowed &&
                            sampleCount < StevoraPanelVoiceProfiles.MAX_SAMPLES)),
                        onClick = {
                            if (activeRecorder != null) {
                                stopRecording(true)
                            } else {
                                val file = store.nextSample(id)
                                if (file == null) {
                                    error = tr("Няма свободно място за проба.", "No available recording slot.")
                                } else {
                                    var recorder: MediaRecorder? = null
                                    try {
                                        @Suppress("DEPRECATION")
                                        val instance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            MediaRecorder(context)
                                        } else {
                                            MediaRecorder()
                                        }
                                        recorder = instance
                                        instance.setAudioSource(MediaRecorder.AudioSource.MIC)
                                        instance.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                                        instance.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                                        instance.setOutputFile(file.absolutePath)
                                        instance.prepare()
                                        instance.start()
                                        activeFile = file
                                        activeRecorder = instance
                                        error = null
                                    } catch (_: Exception) {
                                        recorder?.release()
                                        file.delete()
                                        error = tr("Микрофонът е зает или записът не стартира.",
                                            "Microphone busy or recording could not start.")
                                    }
                                }
                            }
                        },
                    ) { Text(if (activeRecorder != null) tr("Спри и запази", "Stop and save") else tr("Запиши „Hey Stevora“", "Record “Hey Stevora”")) }
                    OutlinedButton(
                        enabled = !busy && activeRecorder == null && sampleCount > 0,
                        onClick = {
                            store.samples(id).lastOrNull()?.delete()
                            revision++
                            error = null
                        },
                    ) { Text(tr("Изтрий последната проба", "Delete latest sample")) }
                    Button(
                        enabled = !busy && activeRecorder == null &&
                            sampleCount >= StevoraPanelVoiceProfiles.MIN_TRAINING_SAMPLES,
                        onClick = {
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { store.train(id) }
                                    refresh()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    error = tr("Обучението не премина. Провери пробите и опитай отново.",
                                        "Training failed. Check the samples and retry.")
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) { Text(if (busy) tr("Обучава се…", "Training…") else tr("Обучи този глас", "Train this voice")) }
                }
                if (error != null) Text(requireNotNull(error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = onClose, enabled = !busy && activeRecorder == null) {
                Text(tr("Готово", "Done"))
            }
        },
    )
    val deleting = pendingDeletion
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDeletion = null },
            title = { Text(tr("Изтриване на гласов профил", "Delete voice profile")) },
            text = { Text(tr("Всички записи и локалното обучение ще бъдат изтрити.",
                "All recordings and the local trained template will be deleted.")) },
            confirmButton = {
                Button(onClick = {
                    try {
                        store.delete(deleting)
                        refresh()
                    } catch (_: Exception) {
                        error = tr("Изтриването не успя.", "Deletion failed.")
                    }
                    pendingDeletion = null
                }) { Text(tr("Изтрий", "Delete")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDeletion = null }) { Text(tr("Отказ", "Cancel")) }
            },
        )
    }
}
