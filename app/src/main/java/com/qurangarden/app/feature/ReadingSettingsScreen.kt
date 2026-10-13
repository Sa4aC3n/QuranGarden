package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.ui.quranTextStyle
import com.qurangarden.core.settings.ReadingPreferences
import kotlin.math.roundToInt

/** Display preferences are local and contain neither learning progress nor religious content. */
@Composable
fun ReadingSettingsScreen(
    preferences: ReadingPreferences,
    language: String,
    onUpdate: (ReadingPreferences) -> Unit,
    onBack: () -> Unit,
    busy: Boolean = false,
    previewAyahText: String? = null,
) {
    var draftFontSize by remember(preferences.quranFontSizeSp) {
        mutableFloatStateOf(preferences.quranFontSizeSp.toFloat())
    }
    val fontSizeStep = ReadingPreferences.QURAN_FONT_SIZE_STEP_SP
    val previewSize = draftFontSize.roundToInt()
        .let { size -> ReadingPreferences.MIN_QURAN_FONT_SIZE_SP +
            ((size - ReadingPreferences.MIN_QURAN_FONT_SIZE_SP) / fontSizeStep.toFloat()).roundToInt() * fontSizeStep }
        .coerceIn(ReadingPreferences.MIN_QURAN_FONT_SIZE_SP, ReadingPreferences.MAX_QURAN_FONT_SIZE_SP)
    val fontSizeLabel = stringResource(R.string.reading_font_size)

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                stringResource(R.string.reading_settings_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.reading_settings_description))
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(fontSizeLabel, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    Text(stringResource(R.string.reading_selected_size, previewSize))
                    Slider(
                        value = draftFontSize,
                        onValueChange = { draftFontSize = it },
                        onValueChangeFinished = {
                            if (preferences.quranFontSizeSp != previewSize) {
                                onUpdate(preferences.copy(quranFontSizeSp = previewSize))
                            }
                        },
                        enabled = !busy,
                        valueRange = ReadingPreferences.MIN_QURAN_FONT_SIZE_SP.toFloat()..
                            ReadingPreferences.MAX_QURAN_FONT_SIZE_SP.toFloat(),
                        steps = (ReadingPreferences.MAX_QURAN_FONT_SIZE_SP -
                            ReadingPreferences.MIN_QURAN_FONT_SIZE_SP) / fontSizeStep - 1,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics {
                            contentDescription = fontSizeLabel
                        },
                    )
                    Text(stringResource(R.string.reading_preview), style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = previewAyahText ?: stringResource(R.string.reading_preview_fallback),
                        style = quranTextStyle(preferences.copy(quranFontSizeSp = previewSize)),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(R.string.reading_font_description), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            ReadingToggle(
                label = stringResource(R.string.reading_high_contrast),
                description = stringResource(R.string.reading_high_contrast_description),
                checked = preferences.highContrast,
                enabled = !busy,
                onCheckedChange = { onUpdate(preferences.copy(highContrast = it)) },
            )
        }
        item {
            ReadingToggle(
                label = stringResource(R.string.reading_reduced_motion),
                description = stringResource(R.string.reading_reduced_motion_description),
                checked = preferences.reducedMotion,
                enabled = !busy,
                onCheckedChange = { onUpdate(preferences.copy(reducedMotion = it)) },
            )
        }
        item {
            ReadingToggle(
                label = stringResource(R.string.reading_focus_mode),
                description = stringResource(R.string.reading_focus_mode_description),
                checked = preferences.focusMode,
                enabled = !busy,
                onCheckedChange = { onUpdate(preferences.copy(focusMode = it)) },
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onUpdate(ReadingPreferences()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    enabled = !busy && preferences != ReadingPreferences(),
                ) { Text(stringResource(R.string.reading_restore_defaults)) }
                Button(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.reading_back))
                }
            }
        }
    }
}

@Composable
private fun ReadingToggle(
    label: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val valueDescription = stringResource(if (checked) R.string.reading_toggle_on else R.string.reading_toggle_off)
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                .semantics(mergeDescendants = true) { stateDescription = valueDescription }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodyMedium)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}
