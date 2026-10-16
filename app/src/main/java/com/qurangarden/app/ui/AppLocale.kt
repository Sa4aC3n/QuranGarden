package com.qurangarden.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/** Device language never becomes an implicit English choice for a new family. */
internal fun appLocaleConfiguration(device: Configuration, language: String?): Configuration =
    Configuration(device).apply {
        setLocale(Locale.forLanguageTag(if (language == "en") "en" else "ar"))
    }

/** All resource consumers, including Compose dialogs, share the explicit in-app language. */
@Composable
internal fun ProvideAppLocale(language: String?, content: @Composable () -> Unit) {
    val deviceContext = LocalContext.current
    val deviceConfiguration = LocalConfiguration.current
    val configuration = remember(deviceConfiguration, language) {
        appLocaleConfiguration(deviceConfiguration, language)
    }
    val context = remember(deviceContext, configuration) {
        deviceContext.createConfigurationContext(configuration)
    }
    CompositionLocalProvider(
        LocalContext provides context,
        LocalConfiguration provides configuration,
        // Dialogs own another Android view/context. Pin Resources rather than letting
        // stringResource recompute them from that window's original device language.
        LocalResources provides context.resources,
        LocalLayoutDirection provides if (configuration.locales[0].language == "ar")
            LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}
