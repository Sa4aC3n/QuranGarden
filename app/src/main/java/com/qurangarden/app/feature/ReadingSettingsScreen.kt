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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val arabic = language == "ar"
    fun label(ar: String, en: String) = if (arabic) ar else en
    var draftFontSize by remember(preferences.quranFontSizeSp) {
        mutableFloatStateOf(preferences.quranFontSizeSp.toFloat())
    }
    val fontSizeStep = ReadingPreferences.QURAN_FONT_SIZE_STEP_SP
    val previewSize = draftFontSize.roundToInt()
        .let { size -> ReadingPreferences.MIN_QURAN_FONT_SIZE_SP +
            ((size - ReadingPreferences.MIN_QURAN_FONT_SIZE_SP) / fontSizeStep.toFloat()).roundToInt() * fontSizeStep }
        .coerceIn(ReadingPreferences.MIN_QURAN_FONT_SIZE_SP, ReadingPreferences.MAX_QURAN_FONT_SIZE_SP)
    val fontSizeLabel = label("حجم خط القرآن", "Quran text size")

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                label("إعدادات القراءة", "Reading settings"),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(label(
                "تُحفظ اختيارات العرض على هذا الجهاز. حجم خط القرآن مستقل عن نصوص الواجهة، ويستجيب أيضًا لتكبير الخط في إعدادات الجهاز.",
                "Display choices are saved on this device. Quran text size is independent of the interface text and also follows your device's font scaling.",
            ))
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(fontSizeLabel, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    Text(label("الحجم المختار: $previewSize", "Selected size: $previewSize"))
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
                    Text(label("معاينة", "Preview"), style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = previewAyahText ?: "معاينة حجم النص العربي",
                        style = quranTextStyle(preferences.copy(quranFontSizeSp = previewSize)),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(label(
                        "يُستخدم الخط العربي المتاح في النظام؛ لا تتغير كتابة الآيات.",
                        "The device's Arabic font is used. The original ayah spelling stays unchanged.",
                    ), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            ReadingToggle(
                label = label("تباين مرتفع", "High contrast"),
                description = label("نص داكن وخلفية فاتحة وحدود أوضح للأزرار.",
                    "Dark text, a light background and clearer control outlines."),
                checked = preferences.highContrast,
                enabled = !busy,
                arabic = arabic,
                onCheckedChange = { onUpdate(preferences.copy(highContrast = it)) },
            )
        }
        item {
            ReadingToggle(
                label = label("تقليل الحركة", "Reduced motion"),
                description = label("تقليل الحركات والزخارف الاختيارية في تجربة التعلم.",
                    "Reduce optional movement and decoration in the learning experience."),
                checked = preferences.reducedMotion,
                enabled = !busy,
                arabic = arabic,
                onCheckedChange = { onUpdate(preferences.copy(reducedMotion = it)) },
            )
        }
        item {
            ReadingToggle(
                label = label("وضع التركيز", "Focus mode"),
                description = label("إخفاء الزينة الاختيارية أثناء الجلسة، مع إبقاء أدوات التعلم ومساعدة الوالد.",
                    "Hide optional decoration during a session while keeping learning tools and parent help available."),
                checked = preferences.focusMode,
                enabled = !busy,
                arabic = arabic,
                onCheckedChange = { onUpdate(preferences.copy(focusMode = it)) },
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onUpdate(ReadingPreferences()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    enabled = !busy && preferences != ReadingPreferences(),
                ) { Text(label("استعادة إعدادات العرض الافتراضية", "Restore default display settings")) }
                Button(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(label("رجوع", "Back"))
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
    arabic: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val valueDescription = if (checked) {
        if (arabic) "مفعّل" else "On"
    } else {
        if (arabic) "غير مفعّل" else "Off"
    }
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
