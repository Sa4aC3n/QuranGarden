package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.quran.QuranCatalog

/** Three private draft steps. Only the last button requests one atomic, authorized creation. */
@Composable
internal fun ChildOnboardingDialog(request: ChildProfileCreateRequest, busy: Boolean,
    catalog: QuranCatalog?, actions: AppActions, errorMessage: String? = null) {
    // No rememberSaveable and no placeholder ChildRecord: an empty alias is a draft, not a child.
    val draft = remember(request.requestId, request.securityEpoch) {
        ChildProfileDraft(request.childId, "", AgeBand.AGES_7_TO_9, 3, null, null, null, catalog)
    }
    var step by remember(request.requestId, request.securityEpoch) { mutableStateOf(0) }
    val canAdvance = when (step) {
        0 -> draft.validAlias
        1 -> draft.validPlan(catalog)
        else -> draft.validAlias && draft.validPlan(catalog)
    }
    AlertDialog(
        onDismissRequest = { actions.cancelAddChild(request.requestId) },
        title = { Text(stringResource(R.string.ob_create_title), Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.ob_step_progress, step + 1, 3))
                errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when (step) {
                    0 -> {
                        EditorHeading(R.string.ob_identity_step)
                        Text(stringResource(R.string.ob_add_child_body))
                        ChildIdentityFields(draft, !busy)
                        ChildPreferenceFields(draft, !busy)
                    }
                    1 -> {
                        EditorHeading(R.string.ob_plan_step)
                        ChildDailyQuantityFields(draft, !busy)
                        ChildPlanFields(draft, !busy, catalog)
                        EditorHeading(R.string.ob_audio_title)
                        Text(stringResource(R.string.ob_audio_reader))
                        Text(stringResource(R.string.ob_audio_source))
                    }
                    else -> {
                        EditorHeading(R.string.ob_review_step)
                        Text(stringResource(R.string.ob_review_body))
                        ChildDraftConfirmation(draft, catalog)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (step < 2) {
                    draft.choosingSurah = false
                    step++
                } else {
                    actions.createChildProfileAndPlan(childId = request.childId, name = draft.alias,
                        age = draft.age, dailyAyahs = draft.quantity, uiLanguage = draft.language,
                        avatarRef = draft.avatarRef, plan = draft.validatedPlan(catalog),
                        securityEpoch = request.securityEpoch, requestId = request.requestId)
                }
            }, enabled = !busy && canAdvance, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(if (step < 2) R.string.ob_next else R.string.ob_save_child))
            }
        },
        dismissButton = {
            Column {
                if (step > 0) TextButton(onClick = {
                    draft.choosingSurah = false
                    step--
                }, enabled = !busy, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.ob_back))
                }
                // Remains available during save so cancellation invalidates the in-flight request.
                TextButton(onClick = { actions.cancelAddChild(request.requestId) }, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.f_cancel))
                }
            }
        },
    )
}

@Composable
private fun ChildDraftConfirmation(draft: ChildProfileDraft, catalog: QuranCatalog?) {
    val languageTitle = when (draft.language) {
        AppLanguage.ARABIC -> R.string.f_arabic
        AppLanguage.ENGLISH -> R.string.f_english
        null -> R.string.cp_inherit_language
    }
    val avatarTitle = LocalChildAvatar.entries.firstOrNull { it.ref == draft.avatarRef }?.title ?: R.string.cp_default_avatar
    Text(stringResource(R.string.ob_summary_alias, draft.alias.trim()))
    Text(stringResource(R.string.ob_summary_age, stringResource(draft.age.profileAgeTitle())))
    Text(stringResource(R.string.ob_summary_language, stringResource(languageTitle)))
    Text(stringResource(R.string.ob_summary_avatar, stringResource(avatarTitle)))
    Text(pluralStringResource(R.plurals.cp_daily_ayahs, draft.quantity, draft.quantity))
    val plan = draft.validatedPlan(catalog)
    if (!draft.planEnabled) {
        Text(stringResource(R.string.ob_summary_no_plan))
        Text(stringResource(R.string.cp_plan_disabled))
    } else if (plan != null) {
        val surah = catalog?.surah(plan.surah)
        val name = if (LocalResources.current.configuration.locales[0].language == "ar")
            surah?.nameAr.orEmpty() else surah?.nameEn.orEmpty()
        Text(stringResource(R.string.ob_summary_surah, name))
        Text(stringResource(R.string.cp_summary_range, plan.surah, plan.startAyah, plan.endAyah))
        Text(stringResource(R.string.cp_summary_memorization_days, planDayNames(plan.memorizationDaysMask)))
        Text(stringResource(R.string.cp_summary_review_days, planDayNames(plan.reviewDaysMask)))
        if (plan.memorizationDaysMask == 0) Text(stringResource(R.string.cp_review_only))
        Text(stringResource(R.string.cp_reviews_every_day))
        plan.weeklyTargetAyahs?.let { target ->
            Text(pluralStringResource(R.plurals.cp_week_goal, target, target))
            Text(stringResource(R.string.cp_goal_no_credit))
        } ?: Text(stringResource(R.string.ob_summary_no_goal))
    } else {
        Text(stringResource(if (catalog == null) R.string.f_source_unavailable_body else R.string.cp_invalid_range),
            color = MaterialTheme.colorScheme.error)
    }
    Text(stringResource(R.string.ob_audio_reader))
    Text(stringResource(R.string.ob_audio_source))
}
