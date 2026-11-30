package com.blueskk.narro.app.feature

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.blueskk.narro.app.R
import com.blueskk.narro.app.playback.voice.VoiceCatalogState
import com.blueskk.narro.app.playback.voice.VoiceOption
import java.util.Locale

@Composable
internal fun VoiceSettings(
    catalog: VoiceCatalogState,
    selectedName: String?,
    selectedLocale: String?,
    onSelect: (VoiceOption?) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    var showPicker by remember { mutableStateOf(false) }
    var settingsUnavailable by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        onRefresh()
        onPauseOrDispose { }
    }
    val defaultLabel = stringResource(R.string.voice_default)
    val selected = catalog.voices.firstOrNull { it.name == selectedName }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.speech_voice), style = MaterialTheme.typography.titleMedium)
        if (catalog.loading) CircularProgressIndicator()
        OutlinedButton(onClick = { showPicker = true }, enabled = !catalog.loading) {
            Text(selected?.let { voiceLabel(it) } ?: selectedLocale?.let {
                "${Locale.forLanguageTag(it).displayName} · $defaultLabel"
            } ?: defaultLabel)
        }
        if (catalog.unavailable || settingsUnavailable || (!catalog.loading && catalog.voices.isEmpty())) {
            Text(stringResource(R.string.voice_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row {
            TextButton(onClick = onRefresh, enabled = !catalog.loading) { Text(stringResource(R.string.voice_refresh)) }
            TextButton(onClick = {
                settingsUnavailable = runCatching {
                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                }.isFailure
            }) { Text(stringResource(R.string.voice_settings)) }
        }
    }
    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.speech_voice)) },
            text = {
                LazyColumn {
                    item {
                        VoiceRow(defaultLabel, selectedName == null) { onSelect(null); showPicker = false }
                    }
                    items(catalog.voices, key = VoiceOption::name) { voice ->
                        val label = voiceLabel(voice) + if (voice.requiresNetwork) {
                            " · ${stringResource(R.string.voice_network)}"
                        } else ""
                        VoiceRow(label, selectedName == voice.name) { onSelect(voice); showPicker = false }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

private fun voiceLabel(voice: VoiceOption): String = "${Locale.forLanguageTag(voice.localeTag).displayName} · ${voice.name}"

@Composable
private fun VoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}
