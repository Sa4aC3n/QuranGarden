package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import com.qurangarden.app.R
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.core.content.DailyPurposeCard
import com.qurangarden.core.content.ReviewedContentUse
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId

/** All selections are bound to the current child, source eligibility, language and security epoch. */
data class ReviewedContentScope(val childId: ChildId, val securityEpoch: Int,
    val ageBand: AgeBand, val language: AppLanguage) {
    fun belongsTo(state: AppState, foreground: Boolean): Boolean {
        val child = state.child ?: return false
        return foreground && !state.loading &&
        child.id == childId.toString() && child.ageBand == ageBand &&
        state.securityEpoch == securityEpoch && state.displayLanguage == language.languageTag &&
        !state.parentOpen && state.gateAction == null && !state.settingsOpen && !state.fatalStorageError &&
        state.practice == null && state.passageRecall == null && state.sourceMeaningOverlay == null &&
        state.content.guidedAudio == null && state.content.journeyMeanings == null &&
        (!state.sessionVisible || state.session?.step !in setOf("RECALL", "CONNECT", "VERIFY"))
    }
}

data class ReviewedLibraryPanelModel(val scope: ReviewedContentScope,
    val availableCounts: Map<ReviewedContentUse, Int> = emptyMap(), val contentVersion: String? = null,
    val sourceReadingOnly: Boolean = false)

data class ReviewedCardPanelModel(val requestId: String, val scope: ReviewedContentScope,
    val use: ReviewedContentUse, val cards: List<DailyPurposeCard>, val selectedAyah: AyahKey? = null,
    val journeyActivity: Boolean = false, val position: Int = 0) {
    init {
        require(cards.isNotEmpty() && cards.size <= 10_000)
        require(position in cards.indices && (!journeyActivity || cards.size == 1))
        require(cards.all { it.verificationStatus == com.qurangarden.core.model.VerificationStatus.VERIFIED &&
            use in it.uses && it.coversAgeBand(scope.ageBand) &&
            (selectedAyah == null || selectedAyah in it.ayahReferences) })
    }
}

@Composable
fun ReviewedLibraryPanel(model: ReviewedLibraryPanelModel, onOpen: (ReviewedContentUse, AyahKey?) -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(if (model.sourceReadingOnly) R.string.annual_source_library_title
            else R.string.reviewed_library_title), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(if (model.sourceReadingOnly) R.string.annual_source_library_scope
            else R.string.reviewed_library_scope))
        val available = ReviewedContentUse.entries.filter { (model.availableCounts[it] ?: 0) > 0 }
        if (available.isEmpty()) Text(stringResource(R.string.reviewed_library_unavailable))
        available.forEach { use ->
            OutlinedButton({ onOpen(use, null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                enabled = enabled) {
                Text(stringResource(use.titleResource(model.sourceReadingOnly)))
            }
        }
    }
}

/** Exact supplied copy only. Reading acknowledgement creates no memorization, stars or review proof. */
@Composable
fun ReviewedCardDialog(model: ReviewedCardPanelModel, busy: Boolean,
    onClose: () -> Unit, onAcknowledge: (String) -> Unit, onSelect: (String, Int) -> Unit) {
    AlertDialog(onDismissRequest = onClose,
        title = { Text(stringResource(model.use.titleResource(model.cards[model.position].sourceReading != null))) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val card = model.cards[model.position]
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(card.originalArabic, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Right,
                    style = if (card.type == com.qurangarden.core.content.PurposeCardType.QURAN)
                        LocalQuranTypography.current else MaterialTheme.typography.bodyLarge)
                val source = card.sourceReading
                if (source != null) {
                    Text(stringResource(R.string.annual_source_quran_attribution),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.annual_source_guidance))
                    Text(source.meaning(model.scope.language))
                    source.footnotes(model.scope.language)?.let { notes ->
                        if (notes.isNotEmpty()) {
                            Text(stringResource(R.string.annual_source_footnotes),
                                style = MaterialTheme.typography.labelLarge)
                            Text(notes)
                        }
                    }
                    val arabic = model.scope.language == AppLanguage.ARABIC
                    Text(stringResource(R.string.reviewed_card_source,
                        if (arabic) source.arabicSourceName else source.englishSourceName,
                        card.sourceReference,
                        if (arabic) source.arabicSourceVersion else source.englishSourceVersion),
                        style = MaterialTheme.typography.bodySmall)
                    Text(if (arabic) source.arabicSourceUrl else source.englishSourceUrl,
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.annual_source_owner_approval),
                        style = MaterialTheme.typography.bodySmall)
                    // A neutral reading instruction is UI copy, not a claimed reviewed explanation.
                    Text(stringResource(R.string.annual_source_action))
                } else {
                    if (model.scope.language == AppLanguage.ENGLISH) card.englishTranslation?.let { Text(it) }
                    Text(card.explanation(model.scope.language))
                    Text(card.practicalAction(model.scope.language))
                    Text(stringResource(R.string.reviewed_card_source, card.sourceName, card.sourceReference,
                        card.contentVersion), style = MaterialTheme.typography.bodySmall)
                    card.sourceUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    card.reviewer?.let { review -> Text(stringResource(R.string.reviewed_card_review,
                        review.name, review.approvedAt.toString()), style = MaterialTheme.typography.bodySmall) }
                    card.rights?.let { rights -> Text(stringResource(R.string.reviewed_card_rights,
                        rights.documentPath), style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (!model.journeyActivity && model.cards.size > 1) {
                Text(stringResource(R.string.reviewed_card_position, model.position + 1, model.cards.size))
                OutlinedButton({ onSelect(model.requestId, model.position - 1) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy && model.position > 0) {
                    Text(stringResource(R.string.x_companion_previous)) }
                OutlinedButton({ onSelect(model.requestId, model.position + 1) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy && model.position < model.cards.lastIndex) {
                    Text(stringResource(R.string.x_companion_next)) }
            }
            Text(stringResource(R.string.reviewed_card_no_credit), style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton({ onAcknowledge(model.requestId) },
            Modifier.heightIn(min = 56.dp), enabled = !busy) { Text(stringResource(R.string.reviewed_card_read)) } },
        dismissButton = { TextButton(onClose, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.f_cancel)) } })
}

private fun ReviewedContentUse.titleResource(sourceReadingOnly: Boolean = false): Int = when {
    sourceReadingOnly && this == ReviewedContentUse.WHY -> R.string.annual_source_use_daily
    sourceReadingOnly && this == ReviewedContentUse.CLOSING -> R.string.annual_source_use_closing
    else -> when (this) {
        ReviewedContentUse.WHY -> R.string.reviewed_use_why
        ReviewedContentUse.CLOSING -> R.string.reviewed_use_closing
        ReviewedContentUse.VOCABULARY -> R.string.reviewed_use_vocabulary
        ReviewedContentUse.CHILD_MEANING -> R.string.reviewed_use_child_meaning
        ReviewedContentUse.LESSON -> R.string.reviewed_use_lesson
    }
}
