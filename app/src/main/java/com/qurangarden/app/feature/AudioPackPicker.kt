package com.qurangarden.app.feature

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.downloads.AudioPackKind
import com.qurangarden.core.downloads.AudioPackPlan

/** A pack requests source-bound whole chapters through the same durable parent-consent queue. */
@Composable
fun AudioPackPicker(model: AudioDownloadsPanelModel, securityEpoch: Int, actions: AudioDownloadPanelActions) {
    var choosing by remember(securityEpoch, model.reader, model.consentScope) { mutableStateOf(false) }
    var pending by remember(securityEpoch, model.reader, model.consentScope) { mutableStateOf<AudioPackPlan?>(null) }
    val present = model.downloads.filter { it.reader == model.reader }.map { it.surah }.toSet()
    val choices = model.packs.filter { pack -> pack.surahs.any { it !in present } }
    if (!model.parentAuthorized || !model.sourceAvailable) return
    if (choices.isNotEmpty()) {
        OutlinedButton({ choosing = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !model.busy) {
            Text(stringResource(R.string.audio_pack_choose))
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.audio_pack_choose)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(choices, key = { "${it.kind}:${it.juz}" }) { pack ->
                    OutlinedButton({ pending = pack; choosing = false }, Modifier.fillMaxWidth().heightIn(min = 64.dp),
                        enabled = !model.busy) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(pack.title(model.reciterName))
                            Text(stringResource(R.string.audio_pack_chapter_count, pack.surahs.size))
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton({ choosing = false }, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.f_cancel))
        } },
    )
    val selected = pending?.takeIf { it in model.packs && choices.any { choice -> choice == it } } ?: return
    var wifiOnly by remember(securityEpoch, selected, model.reader, model.consentScope) { mutableStateOf(true) }
    var consent by remember(securityEpoch, selected, model.reader, model.consentScope) { mutableStateOf(false) }
    val context = LocalContext.current
    val remaining = model.choices.filter { it.number in selected.surahs && it.number !in present }
        .sumOf { it.estimateBytes }
    AlertDialog(
        onDismissRequest = { pending = null },
        title = { Text(selected.title(model.reciterName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                model.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
                Text(stringResource(R.string.audio_pack_whole_chapters))
                if (selected.kind == AudioPackKind.JUZ && selected.includesAyahsOutsideJuz) {
                    Text(stringResource(R.string.audio_pack_juz_boundary))
                }
                Text(stringResource(R.string.audio_pack_chapter_count, selected.surahs.size))
                Text(stringResource(R.string.audio_pack_total_estimate,
                    Formatter.formatFileSize(context, selected.estimateBytes)))
                Text(stringResource(R.string.audio_pack_new_estimate, Formatter.formatFileSize(context, remaining)))
                Text(stringResource(R.string.audio_pack_existing))
                Text(stringResource(R.string.x_download_confirm_body))
                PackCheckbox(wifiOnly, { wifiOnly = it }, stringResource(R.string.x_download_wifi_only), !model.busy)
                if (!wifiOnly) Text(stringResource(R.string.x_download_mobile_warning))
                PackCheckbox(consent, { consent = it }, stringResource(R.string.audio_pack_consent), !model.busy)
            }
        },
        confirmButton = { TextButton({
            val consentScope = model.consentScope
            if (consentScope != null) actions.requestScopedDownloadPack(consentScope, selected.surahs.toSet(), wifiOnly)
            else actions.requestDownloadPack(selected.surahs.toSet(), wifiOnly)
            pending = null
        }, Modifier.heightIn(min = 56.dp), enabled = !model.busy && consent) {
            Text(stringResource(R.string.audio_pack_approve))
        } },
        dismissButton = { TextButton({ pending = null }, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.f_cancel))
        } },
    )
}

@Composable
private fun AudioPackPlan.title(reciterName: String?): String = when (kind) {
    AudioPackKind.JUZ -> stringResource(R.string.audio_pack_juz, checkNotNull(juz))
    AudioPackKind.FULL_RECITER -> stringResource(R.string.audio_pack_full,
        reciterName ?: stringResource(R.string.audio_pack_current_reciter))
}

@Composable
private fun PackCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, enabled: Boolean) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(
            value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label)
    }
}
