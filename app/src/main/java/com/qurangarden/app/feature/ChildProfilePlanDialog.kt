package com.qurangarden.app.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.app.R
import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.DayOfWeek
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Private form values; no persisted child is constructed before the final authorized save. */
internal class ChildProfileDraft(
    private val childId: String,
    initialAlias: String,
    initialAge: AgeBand,
    initialQuantity: Int,
    initialLanguage: AppLanguage?,
    initialAvatarRef: String?,
    private val priorPlan: MemorizationPlan?,
    catalog: QuranCatalog?,
) {
    var alias by mutableStateOf(initialAlias)
    var age by mutableStateOf(initialAge)
    var quantity by mutableStateOf(initialQuantity)
    var language by mutableStateOf(initialLanguage)
    var avatarRef by mutableStateOf(initialAvatarRef)
    var planEnabled by mutableStateOf(priorPlan != null)
    var surahNumber by mutableStateOf(priorPlan?.surah ?: catalog?.surahs?.lastOrNull()?.number ?: 114)
    var startText by mutableStateOf((priorPlan?.startAyah ?: 1).toString())
    var endText by mutableStateOf((priorPlan?.endAyah ?: catalog?.surahs?.lastOrNull()?.ayahCount ?: 1).toString())
    var memorizationDays by mutableStateOf(priorPlan?.memorizationDaysMask ?: MemorizationPlan.ALL_DAYS_MASK)
    var reviewDays by mutableStateOf(priorPlan?.reviewDaysMask ?: MemorizationPlan.ALL_DAYS_MASK)
    var weeklyTargetText by mutableStateOf(priorPlan?.weeklyTargetAyahs?.toString().orEmpty())
    var choosingSurah by mutableStateOf(false)

    val validAlias: Boolean get() = alias.trim().isNotEmpty() && alias.trim().length <= 40 && !alias.trim().any(Char::isISOControl)
    val weeklyTarget: Int? get() = weeklyTargetText.toIntOrNull()
    val validWeeklyTarget: Boolean get() = weeklyTargetText.isEmpty() ||
        (weeklyTarget?.let { it in 1..MemorizationPlan.MAX_WEEKLY_TARGET_AYAHS } == true)

    // The repository supplies committed timestamps, preserving the editor's old draft stamp.
    fun validatedPlan(catalog: QuranCatalog?): MemorizationPlan? = if (!planEnabled || catalog == null) null else runCatching {
        MemorizationPlan(ChildId.parse(childId), surahNumber, startText.toInt(), endText.toInt(),
            memorizationDays, reviewDays, weeklyTarget.takeIf { validWeeklyTarget }, priorPlan?.updatedAt ?: Instant.EPOCH)
            .validateCanonicalAyahs(catalog)
    }.getOrNull()

    fun validPlan(catalog: QuranCatalog?): Boolean = !planEnabled ||
        (validatedPlan(catalog) != null && validWeeklyTarget)

    fun changedFrom(configuration: ChildConfiguration, catalog: QuranCatalog?): Boolean =
        childId != configuration.child.id || alias.trim() != configuration.child.name || age != configuration.child.ageBand ||
            quantity != configuration.child.dailyAyahs || language != configuration.settings?.uiLanguage ||
            avatarRef != configuration.settings?.avatarRef || validatedPlan(catalog) != configuration.plan
}

/** An ephemeral draft owned by one child and one live parent authorization request. */
@Composable
internal fun ChildProfilePlanDialog(request: ChildProfileEditRequest, busy: Boolean,
    catalog: QuranCatalog?, actions: AppActions) {
    val configuration = request.configuration
    val child = configuration.child
    if (child.id != request.childId) return
    // No rememberSaveable: background/expiry closes the request and destroys these private drafts.
    val draft = remember(request.requestId, request.securityEpoch) {
        ChildProfileDraft(child.id, child.name, child.ageBand, child.dailyAyahs,
            configuration.settings?.uiLanguage, configuration.settings?.avatarRef, configuration.plan, catalog)
    }
    val draftPlan = draft.validatedPlan(catalog)
    val changed = draft.changedFrom(configuration, catalog)
    AlertDialog(onDismissRequest = { actions.cancelEditChild(request.requestId) },
        title = { Text(stringResource(R.string.p_edit_profile_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.p_edit_profile_body))
                Text(stringResource(R.string.cp_editor_future_journeys))
                EditorHeading(R.string.p_edit_profile)
                ChildIdentityFields(draft, !busy)
                ChildDailyQuantityFields(draft, !busy)
                ChildPreferenceFields(draft, !busy)
                ChildPlanFields(draft, !busy, catalog)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                actions.saveChildProfileAndPlan(child.id, draft.alias, draft.age, draft.quantity, draft.language, draft.avatarRef,
                    draftPlan, request.securityEpoch, request.requestId)
            }, enabled = !busy && draft.validAlias && draft.validPlan(catalog) && changed, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.p_save_profile))
            }
        },
        dismissButton = {
            TextButton(onClick = { actions.cancelEditChild(request.requestId) }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_cancel))
            }
        })
}

@Composable
internal fun EditorHeading(title: Int) = Text(stringResource(title), style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.semantics { heading() })

@Composable
internal fun ChildIdentityFields(draft: ChildProfileDraft, enabled: Boolean) {
    OutlinedTextField(draft.alias, { if (it.length <= 40) draft.alias = it },
        label = { Text(stringResource(R.string.f_alias)) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), enabled = enabled, isError = !draft.validAlias,
        supportingText = { Text(stringResource(R.string.p_alias_guidance)) })
    EditorHeading(R.string.f_age)
    AgeBand.entries.forEach { band ->
        FilterChip(draft.age == band, { draft.age = band }, label = { Text(stringResource(band.profileAgeTitle())) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled)
    }
}

@Composable
internal fun ChildDailyQuantityFields(draft: ChildProfileDraft, enabled: Boolean) {
    EditorHeading(R.string.cp_daily_quantity)
    AgeSessionSuggestionPanel(draft.age, enabled = enabled,
        onApplySuggestedQuantity = { draft.quantity = it })
    Text(pluralStringResource(R.plurals.cp_daily_ayahs, draft.quantity, draft.quantity))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton({ draft.quantity-- }, enabled = enabled && draft.quantity > 1,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.f_plan_less)) }
        OutlinedButton({ draft.quantity++ }, enabled = enabled && draft.quantity < 10,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.f_plan_more)) }
    }
}

@Composable
internal fun ChildPreferenceFields(draft: ChildProfileDraft, enabled: Boolean) {
    EditorHeading(R.string.cp_child_language)
    Text(stringResource(R.string.cp_language_parent_scope))
    FilterChip(draft.language == null, { draft.language = null }, label = { Text(stringResource(R.string.cp_inherit_language)) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled)
    AppLanguage.entries.forEach { option ->
        FilterChip(draft.language == option, { draft.language = option },
            label = { Text(stringResource(if (option == AppLanguage.ARABIC) R.string.f_arabic else R.string.f_english)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled)
    }
    EditorHeading(R.string.cp_avatar)
    FilterChip(draft.avatarRef == null, { draft.avatarRef = null }, label = { Text(stringResource(R.string.cp_default_avatar)) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled)
    LocalChildAvatar.entries.forEach { avatar ->
        FilterChip(draft.avatarRef == avatar.ref, { draft.avatarRef = avatar.ref },
            label = { Text(stringResource(avatar.title)) },
            leadingIcon = { Text(avatar.glyph, Modifier.clearAndSetSemantics { }) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled)
    }
}

@Composable
internal fun ChildPlanFields(draft: ChildProfileDraft, enabled: Boolean, catalog: QuranCatalog?) {
    val validRange = !draft.planEnabled || draft.validatedPlan(catalog) != null
    EditorHeading(R.string.cp_plan_title)
    val enablePlanLabel = stringResource(R.string.cp_enable_plan)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(draft.planEnabled, { draft.planEnabled = it }, enabled = enabled,
            modifier = Modifier.heightIn(min = 56.dp).semantics { contentDescription = enablePlanLabel })
        Text(enablePlanLabel, Modifier.weight(1f))
    }
    if (!draft.planEnabled) Text(stringResource(R.string.cp_plan_disabled))
    if (draft.planEnabled) {
        Text(stringResource(R.string.cp_single_surah))
        if (catalog == null) Text(stringResource(R.string.f_source_unavailable_body)) else {
            Column {
                val selectedSurah = catalog.surah(draft.surahNumber)
                val arabic = LocalConfiguration.current.locales[0].language == "ar"
                OutlinedButton({ draft.choosingSurah = true }, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.cp_choose_surah,
                        if (arabic) selectedSurah?.nameAr.orEmpty() else selectedSurah?.nameEn.orEmpty()))
                }
                DropdownMenu(draft.choosingSurah && enabled, { draft.choosingSurah = false }, Modifier.heightIn(max = 320.dp)) {
                    catalog.surahs.forEach { surah ->
                        DropdownMenuItem(text = { Text(if (arabic) surah.nameAr else surah.nameEn) }, onClick = {
                            draft.surahNumber = surah.number
                            draft.startText = "1"
                            draft.endText = surah.ayahCount.toString()
                            draft.choosingSurah = false
                        }, modifier = Modifier.heightIn(min = 56.dp))
                    }
                }
            }
        }
        PlanNumberInput(draft.startText, R.string.cp_start_ayah, enabled, !validRange) { draft.startText = it }
        PlanNumberInput(draft.endText, R.string.cp_end_ayah, enabled, !validRange) { draft.endText = it }
        if (catalog != null && !validRange) Text(stringResource(R.string.cp_invalid_range), color = MaterialTheme.colorScheme.error)
        EditorHeading(R.string.cp_memorization_days)
        WeekdayChoices(draft.memorizationDays, enabled) { draft.memorizationDays = it }
        if (draft.memorizationDays == 0) Text(stringResource(R.string.cp_review_only))
        EditorHeading(R.string.cp_review_days)
        WeekdayChoices(draft.reviewDays, enabled) { draft.reviewDays = it }
        Text(stringResource(R.string.cp_reviews_every_day))
        EditorHeading(R.string.cp_weekly_goal)
        PlanNumberInput(draft.weeklyTargetText, R.string.cp_weekly_optional, enabled, !draft.validWeeklyTarget) { draft.weeklyTargetText = it }
        Text(stringResource(R.string.cp_weekly_goal_guidance), color = if (draft.validWeeklyTarget)
            MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun PlanNumberInput(value: String, title: Int, enabled: Boolean, error: Boolean, change: (String) -> Unit) {
    OutlinedTextField(value, { entered ->
        if (entered.length <= 3 && entered.all { it.digitToIntOrNull() != null }) {
            change(entered.map { ('0'.code + it.digitToInt()).toChar() }.joinToString(""))
        }
    },
        label = { Text(stringResource(title)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        enabled = enabled, isError = error, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun WeekdayChoices(mask: Int, enabled: Boolean, change: (Int) -> Unit) {
    DayOfWeek.values().toList().chunked(2).forEach { days ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            days.forEach { day ->
                val bit = 1 shl (day.value - 1)
                FilterChip((mask and bit) != 0, { change(mask xor bit) }, label = { Text(stringResource(day.profileDayTitle())) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp), enabled = enabled)
            }
            if (days.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** Render only the selected owner's optional configuration; stale child-switch data stays hidden. */
@Composable
internal fun SelectedChildPlanSummary(state: AppState) {
    val configuration = state.selectedConfiguration ?: return
    val plan = configuration.plan ?: return
    val weekly = state.weeklyProgress?.takeIf { it.childId.toString() == state.selectedChildId &&
        it.childId == plan.childId && it.targetAyahs == plan.weeklyTargetAyahs }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.parentOpen) Text(stringResource(R.string.cp_parent_summary_title, configuration.child.name),
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        else EditorHeading(R.string.cp_summary_title)
        Text(stringResource(R.string.cp_summary_range, plan.surah, plan.startAyah, plan.endAyah))
        Text(stringResource(R.string.cp_summary_memorization_days, planDayNames(plan.memorizationDaysMask)))
        Text(stringResource(R.string.cp_summary_review_days, planDayNames(plan.reviewDaysMask)))
        if (plan.memorizationDaysMask == 0) Text(stringResource(R.string.cp_review_only))
        Text(stringResource(R.string.cp_reviews_every_day))
        if (weekly != null) {
            val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0])
            Text(stringResource(R.string.cp_week_dates, formatter.format(weekly.weekStart), formatter.format(weekly.weekEndExclusive.minusDays(1))))
            Text(pluralStringResource(R.plurals.cp_week_verified, weekly.verifiedAyahCount, weekly.verifiedAyahCount))
            weekly.targetAyahs?.let { target ->
                Text(pluralStringResource(R.plurals.cp_week_goal, target, target))
                Text(stringResource(R.string.cp_goal_no_credit))
            }
        }
    }
}

@Composable
internal fun planDayNames(mask: Int): String {
    val days = DayOfWeek.values().filter { (mask and (1 shl (it.value - 1))) != 0 }
    return if (days.isEmpty()) stringResource(R.string.cp_no_days)
    else days.map { stringResource(it.profileDayTitle()) }.joinToString(stringResource(R.string.cp_day_separator))
}

@Composable
internal fun SelectedChildAvatar(state: AppState, modifier: Modifier = Modifier) {
    val ref = state.selectedConfiguration?.settings?.avatarRef
    val avatar = LocalChildAvatar.entries.firstOrNull { it.ref == ref } ?: LocalChildAvatar.SEEDLING
    val description = stringResource(avatar.title)
    Text(avatar.glyph, modifier.clearAndSetSemantics { contentDescription = description }, fontSize = 56.sp)
}

internal enum class LocalChildAvatar(val ref: String, val glyph: String, val title: Int) {
    SEEDLING("seedling", "🌱", R.string.cp_avatar_seedling),
    LEAF("leaf", "🍃", R.string.cp_avatar_leaf),
    FLOWER("flower", "🌷", R.string.cp_avatar_flower),
    TREE("tree", "🌳", R.string.cp_avatar_tree),
}

internal fun AgeBand.profileAgeTitle() = when (this) {
    AgeBand.AGES_4_TO_6 -> R.string.f_age_4_6
    AgeBand.AGES_7_TO_9 -> R.string.f_age_7_9
    AgeBand.AGES_10_TO_12 -> R.string.f_age_10_12
    AgeBand.AGES_13_AND_UP -> R.string.f_age_13
}

private fun DayOfWeek.profileDayTitle() = when (this) {
    DayOfWeek.MONDAY -> R.string.cp_monday
    DayOfWeek.TUESDAY -> R.string.cp_tuesday
    DayOfWeek.WEDNESDAY -> R.string.cp_wednesday
    DayOfWeek.THURSDAY -> R.string.cp_thursday
    DayOfWeek.FRIDAY -> R.string.cp_friday
    DayOfWeek.SATURDAY -> R.string.cp_saturday
    DayOfWeek.SUNDAY -> R.string.cp_sunday
}
