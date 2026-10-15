package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.quran.meanings.MeaningLanguage
import com.qurangarden.core.settings.InlineMeaningPreferences

/**
 * Place immediately below the original Quran Text in its VerseCard. This panel never receives
 * or rewrites Quran text. The owner persists preferences and rechecks the scope for callbacks.
 * Pass InlineMeaningAccess.canShow(...) as allowExplanation; hidden recall has no source text
 * or explanation controls in composition or accessibility semantics.
 */
@Composable
fun InlineMeaningPanel(
    scope: InlineMeaningScope,
    model: InlineMeaningPanelModel?,
    preferences: InlineMeaningPreferences,
    allowExplanation: Boolean,
    onPreferencesChange: (InlineMeaningScope, InlineMeaningPreferences) -> Unit,
    onRetry: (InlineMeaningScope) -> Unit,
    onOpenSource: (InlineMeaningScope, String) -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    if (!allowExplanation) return
    if (model != null && !model.belongsTo(scope)) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.inline_meaning_heading), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        InlineMeaningChoice(preferences.showArabicOriginal, R.string.inline_meaning_arabic, !busy) {
            onPreferencesChange(scope, preferences.copy(showArabicOriginal = it))
        }
        InlineMeaningChoice(preferences.showEnglishTranslation, R.string.inline_meaning_english, !busy) {
            onPreferencesChange(scope, preferences.copy(showEnglishTranslation = it))
        }
        if (preferences.showArabicOriginal || preferences.showEnglishTranslation) {
            Text(stringResource(R.string.inline_meaning_parent_guidance),
                style = MaterialTheme.typography.bodyMedium)
        }
        if (preferences.showArabicOriginal) {
            InlineMeaningContent(scope, model?.arabicOriginal, MeaningLanguage.AR, busy, onRetry, onOpenSource)
        }
        if (preferences.showEnglishTranslation) {
            InlineMeaningContent(scope, model?.englishTranslation, MeaningLanguage.EN, busy, onRetry, onOpenSource)
        }
    }
}

@Composable
private fun InlineMeaningChoice(checked: Boolean, labelResource: Int, enabled: Boolean,
    onChange: (Boolean) -> Unit) {
    val label = stringResource(labelResource)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(
        value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled,
            modifier = Modifier.size(56.dp).clearAndSetSemantics { })
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun InlineMeaningContent(scope: InlineMeaningScope, entry: InlineMeaningEntry?,
    language: MeaningLanguage, busy: Boolean, onRetry: (InlineMeaningScope) -> Unit,
    onOpenSource: (InlineMeaningScope, String) -> Unit) {
    Text(stringResource(if (language == MeaningLanguage.AR) R.string.inline_meaning_arabic
        else R.string.inline_meaning_english), style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() })
    when (entry?.availability ?: InlineMeaningAvailability.LOADING) {
        InlineMeaningAvailability.LOADING -> Text(stringResource(R.string.inline_meaning_loading))
        InlineMeaningAvailability.UNAVAILABLE -> {
            Text(stringResource(R.string.inline_meaning_unavailable))
            OutlinedButton({ onRetry(scope) }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                Text(stringResource(R.string.inline_meaning_retry))
            }
        }
        InlineMeaningAvailability.AVAILABLE -> {
            val available = checkNotNull(entry)
            val original = checkNotNull(available.original)
            val provenance = checkNotNull(available.provenance)
            Text(stringResource(R.string.f_ayah_reference, original.key.surah, original.key.ayah))
            InlineOriginalText(original.text, language)
            original.footnotes?.takeIf { it.isNotEmpty() }?.let {
                Text(stringResource(R.string.inline_meaning_footnotes), style = MaterialTheme.typography.titleMedium)
                InlineOriginalText(it, language)
            }
            Text(stringResource(R.string.inline_meaning_source, provenance.title))
            Text(stringResource(R.string.inline_meaning_publisher, provenance.publisher))
            Text(stringResource(R.string.inline_meaning_version, provenance.contentVersion))
            TextButton({ onOpenSource(scope, provenance.sourceUrl) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                Text(stringResource(R.string.inline_meaning_open_source))
            }
            TextButton({ onOpenSource(scope, provenance.rightsUrl) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                Text(stringResource(R.string.inline_meaning_rights))
            }
        }
    }
}

@Composable
private fun InlineOriginalText(original: String, language: MeaningLanguage) {
    Text(original, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge.copy(
        textDirection = if (language == MeaningLanguage.AR) TextDirection.Rtl else TextDirection.Ltr),
        textAlign = if (language == MeaningLanguage.AR) TextAlign.Right else TextAlign.Left)
}
