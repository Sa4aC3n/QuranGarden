package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.learning.ParentLearningReport
import com.qurangarden.core.quran.QuranCatalog
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The caller renders this only inside a live parent grant for the selected report owner. */
@Composable
fun ParentReportPanel(report: ParentLearningReport, catalog: QuranCatalog?) {
    val locale = LocalConfiguration.current.locales[0]
    var showAllCare by remember(report.childId) { mutableStateOf(false) }
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)
    val times = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale)
        .withZone(ZoneId.of(report.zoneId))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.pr_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.pr_basis))
            Text(stringResource(R.string.pr_totals, report.learnedAyahs, report.stableAyahs, report.dueReviewAyahs))
            Text(stringResource(R.string.pr_activity), modifier = Modifier.semantics { heading() })
            val maxAttempts = report.days.maxOfOrNull { it.ayahAttempts + it.passageAttempts }?.coerceAtLeast(1) ?: 1
            report.days.forEach { day ->
                Text(stringResource(R.string.pr_day, dates.format(day.date), day.firstLearnedAyahs,
                    day.ayahAttempts, day.verifiedAyahAttempts, day.passageAttempts, day.verifiedPassageAttempts))
                LinearProgressIndicator(progress = { (day.ayahAttempts + day.passageAttempts).toFloat() / maxAttempts },
                    modifier = Modifier.fillMaxWidth())
            }
            Text(stringResource(R.string.pr_chart_basis), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.pr_care), modifier = Modifier.semantics { heading() })
            if (report.difficultAyahs.isEmpty()) Text(stringResource(R.string.pr_no_care))
            report.difficultAyahs.take(if (showAllCare) report.difficultAyahs.size else 20).forEach { item ->
                catalog?.surah(item.ayah.surah)?.let { surah ->
                    Text(if (locale.language == "ar") surah.nameAr else surah.nameEn)
                }
                Text(stringResource(R.string.pr_care_ayah, item.ayah.surah, item.ayah.ayah, item.recentAyahFailures))
                if (item.latestPassageNeedsPractice) Text(stringResource(R.string.pr_passage_care))
            }
            if (!showAllCare && report.difficultAyahs.size > 20) {
                Text(stringResource(R.string.pr_more_care, report.difficultAyahs.size))
                TextButton({ showAllCare = true }) { Text(stringResource(R.string.pr_show_all_care)) }
            }
            Text(stringResource(R.string.pr_history), modifier = Modifier.semantics { heading() })
            if (report.recentHistory.isEmpty()) Text(stringResource(R.string.pr_no_history))
            report.recentHistory.forEach { item ->
                Text(if (item.passageKind == null) stringResource(R.string.pr_ayah_history,
                    item.surah, item.startAyah, times.format(item.occurredAt))
                    else stringResource(R.string.pr_passage_history,
                        item.surah, item.startAyah, item.endAyah, times.format(item.occurredAt)))
                Text(stringResource(if (item.verified) R.string.pr_verified else R.string.pr_practice))
            }
            Text(stringResource(R.string.pr_limits), style = MaterialTheme.typography.bodySmall)
        }
    }
}
