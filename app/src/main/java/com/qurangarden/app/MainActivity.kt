package com.qurangarden.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.qurangarden.app.ui.BaselineScreen
import com.qurangarden.app.ui.QuranGardenTheme
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BaselineApp() }
    }
}

@Composable
private fun BaselineApp() {
    var language by rememberSaveable { mutableStateOf("ar") }
    val context = LocalContext.current
    val deviceConfiguration = LocalConfiguration.current
    val localizedConfiguration = remember(deviceConfiguration, language) {
        Configuration(deviceConfiguration).apply { setLocale(Locale.forLanguageTag(language)) }
    }
    val localizedContext = remember(context, localizedConfiguration) {
        context.createConfigurationContext(localizedConfiguration)
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfiguration,
        LocalLayoutDirection provides if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        QuranGardenTheme {
            BaselineScreen(language = language, onLanguageChange = { language = it })
        }
    }
}
