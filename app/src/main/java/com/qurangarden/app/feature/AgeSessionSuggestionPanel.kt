package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.settings.LearningAgePolicy

/** The optional action edits a parent-owned draft; this panel never writes a plan or evidence. */
@Composable
fun AgeSessionSuggestionPanel(ageBand: AgeBand, modifier: Modifier = Modifier,
    enabled: Boolean = true, onApplySuggestedQuantity: ((Int) -> Unit)? = null) {
    val policy = LearningAgePolicy.forAge(ageBand)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.age_learning_suggestion,
            policy.suggestedSessionMinutes, policy.suggestedNewAyahs))
        Text(stringResource(if (policy.useSimpleChoices) R.string.age_learning_simple_instruction
            else R.string.age_learning_independent_instruction))
        Text(stringResource(R.string.age_learning_parent_plan), style = MaterialTheme.typography.bodySmall)
        if (onApplySuggestedQuantity != null) {
            OutlinedButton({ onApplySuggestedQuantity(policy.suggestedNewAyahs) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
                Text(stringResource(R.string.age_learning_apply_quantity))
            }
            Text(stringResource(R.string.age_learning_draft_only), style = MaterialTheme.typography.bodySmall)
        }
    }
}
