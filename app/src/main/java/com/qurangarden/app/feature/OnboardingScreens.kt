package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R

/** First-run presentation only; storage readiness and existing-PIN bypass belong to the controller. */
@Composable
internal fun FirstRunWelcome(busy: Boolean, onContinue: () -> Unit) {
    IntroductionLayout {
        Text(stringResource(R.string.ob_welcome_title), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.ob_welcome_body), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.ob_welcome_local))
        Button(onContinue, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
            Text(stringResource(R.string.ob_continue))
        }
    }
}

@Composable
internal fun FirstRunParentIntroduction(busy: Boolean, onContinue: () -> Unit, onBack: () -> Unit) {
    IntroductionLayout {
        Text(stringResource(R.string.ob_parent_title), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.ob_parent_body), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.ob_parent_pin))
        Button(onContinue, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
            Text(stringResource(R.string.ob_continue))
        }
        OutlinedButton(onBack, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
            Text(stringResource(R.string.ob_back))
        }
    }
}

@Composable
private fun IntroductionLayout(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            content()
        }
    }
}
