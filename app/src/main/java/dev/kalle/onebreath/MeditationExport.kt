package dev.kalle.onebreath

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class ExportStatus(val busy: Boolean = false, val error: String? = null)

/** A document write belongs to the application, so closing the editor cannot truncate it. */
internal class MeditationExport(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val status = MutableStateFlow(ExportStatus())

    fun save(uri: Uri, audio: MeditationAudio) {
        if(status.value.busy) return
        status.value = ExportStatus(busy = true)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val cache = mutableMapOf<ChimeSound, ByteArray>()
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered(65536).use { wav ->
                        audio.render(wav, { sound -> cache.getOrPut(sound) { context.chimePcm(sound) } }) { timeline, stream ->
                            GuidedWav.writePcm(context, timeline, stream)
                        }
                    }
                }
                status.value = ExportStatus()
                Toast.makeText(context, uiText("Audio saved", "Ljudet har sparats"), Toast.LENGTH_SHORT).show()
            } catch(e: Exception) {
                // ACTION_CREATE_DOCUMENT creates a new file, never an existing user document.
                withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }
                failed(e)
            }
        }
    }

    fun failed(e: Exception) {
        status.value = ExportStatus(error = e.localizedMessage ?: e.javaClass.simpleName)
        Toast.makeText(context, uiText("Couldn’t save audio", "Kunde inte spara ljudet"), Toast.LENGTH_LONG).show()
    }
}

internal data class Download(val status: ExportStatus, val launch: () -> Unit)

@Composable
internal fun rememberMeditationDownload(store: BreathStore, name: String): Download {
    val export = (LocalContext.current.applicationContext as BreathApplication).export
    val status by export.status.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if(uri != null) export.save(uri, MeditationAudio.capture(store))
    }
    return Download(status) {
        try {
            launcher.launch(name.replace('/', '-').replace('\\', '-') + ".wav")
        } catch(e: android.content.ActivityNotFoundException) {
            export.failed(e)
        }
    }
}

@Composable
internal fun DownloadAction(download: Download, beforeSave: () -> Unit) {
    if(download.status.busy) {
        CircularProgressIndicator(Modifier.size(24.dp).semantics {
            contentDescription = uiText("Saving audio", "Sparar ljud")
        }, strokeWidth = 2.dp, color = Sage)
    } else {
        PresetAction(Mark.DOWNLOAD, uiText("Download meditation audio", "Ladda ned meditationen som ljud")) {
            beforeSave()
            download.launch()
        }
    }
}

@Composable
internal fun DownloadError(download: Download) {
    val error = download.status.error ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(uiText("Couldn’t save WAV", "Kunde inte spara WAV") + " · " + error, Modifier.weight(1f),
            color = OverAllowance, maxLines = 3)
        TextButton(onClick = download.launch) { Text(uiText("Retry", "Försök igen")) }
    }
}
