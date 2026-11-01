package com.qurangarden.app.feature

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.app.R
import com.qurangarden.app.ui.DecorativeBadge
import com.qurangarden.app.ui.GardenCard
import com.qurangarden.app.ui.GardenCardTone
import com.qurangarden.app.ui.LivingGardenBackdrop
import com.qurangarden.app.ui.LocalReadingPreferences
import com.qurangarden.app.ui.QgPalette

/** First-run presentation only; storage readiness and existing-PIN bypass belong to the controller. */
@Composable
internal fun FirstRunWelcome(busy: Boolean, onContinue: () -> Unit) {
    IntroductionLayout(heroSymbol = "🌳", stepIndicator = "1 / 2") {
        Text(
            text = stringResource(R.string.ob_welcome_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
            color = QgPalette.EmeraldDeep,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.ob_welcome_body),
            style = MaterialTheme.typography.bodyLarge,
            color = QgPalette.SlateInk,
        )
        Text(
            text = stringResource(R.string.ob_welcome_local),
            style = MaterialTheme.typography.bodyMedium,
            color = QgPalette.EmeraldDark,
            fontWeight = FontWeight.Bold,
        )
        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp),
            enabled = !busy,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = QgPalette.EmeraldPrimary,
                contentColor = Color.White,
            ),
        ) {
            Text(
                text = stringResource(R.string.ob_continue),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
            )
        }
    }
}

@Composable
internal fun FirstRunParentIntroduction(
    busy: Boolean,
    onContinue: () -> Unit,
    onBack: () -> Unit,
) {
    IntroductionLayout(heroSymbol = "🛡️", stepIndicator = "2 / 2") {
        Text(
            text = stringResource(R.string.ob_parent_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
            color = QgPalette.EmeraldDeep,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.ob_parent_body),
            style = MaterialTheme.typography.bodyLarge,
            color = QgPalette.SlateInk,
        )
        Text(
            text = stringResource(R.string.ob_parent_pin),
            style = MaterialTheme.typography.bodyMedium,
            color = QgPalette.GoldDeep,
            fontWeight = FontWeight.Bold,
        )
        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp),
            enabled = !busy,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = QgPalette.EmeraldPrimary,
                contentColor = Color.White,
            ),
        ) {
            Text(
                text = stringResource(R.string.ob_continue),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
            )
        }
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            enabled = !busy,
            shape = RoundedCornerShape(50),
            border = BorderStroke(2.dp, QgPalette.EmeraldBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = QgPalette.EmeraldDeep,
            ),
        ) {
            Text(
                text = stringResource(R.string.ob_back),
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun IntroductionLayout(
    heroSymbol: String,
    stepIndicator: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val prefs = LocalReadingPreferences.current
    LivingGardenBackdrop(
        reducedMotion = prefs.reducedMotion,
        highContrast = prefs.highContrast,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                DecorativeBadge(
                    symbol = heroSymbol,
                    backgroundColor = QgPalette.GoldSoft,
                    borderColor = QgPalette.GoldSun,
                    size = 84.dp,
                    fontSizeSp = 42,
                )
                GardenCard(
                    tone = GardenCardTone.EMERALD,
                    iconSymbol = "✨",
                    subtitle = stepIndicator,
                    content = content,
                )
            }
        }
    }
}
