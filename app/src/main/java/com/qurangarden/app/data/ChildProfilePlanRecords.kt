package com.qurangarden.app.data

import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import java.time.Instant

internal fun ChildSettingsEntity.toSettings() = ChildSettings(
    childId = ChildId.parse(childId),
    uiLanguage = uiLanguageTag?.let { tag ->
        requireNotNull(AppLanguage.entries.firstOrNull { it.languageTag == tag }) {
            "Unsupported child language."
        }
    },
    avatarRef = avatarRef,
    updatedAt = Instant.ofEpochMilli(updatedAtMillis),
)

internal fun MemorizationPlanEntity.toPlan() = MemorizationPlan(
    childId = ChildId.parse(childId), surah = surah, startAyah = startAyah, endAyah = endAyah,
    memorizationDaysMask = memorizationDaysMask, reviewDaysMask = reviewDaysMask,
    weeklyTargetAyahs = weeklyTargetAyahs, updatedAt = Instant.ofEpochMilli(updatedAtMillis),
    planAlgorithmVersion = planAlgorithmVersion,
)
