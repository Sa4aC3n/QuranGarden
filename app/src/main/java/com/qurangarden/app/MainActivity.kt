package com.qurangarden.app

import android.Manifest
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import com.qurangarden.app.feature.FirstRunStep
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qurangarden.app.feature.AppScreen
import com.qurangarden.app.feature.AppViewModel
import com.qurangarden.app.feature.DocumentKind
import com.qurangarden.app.ui.QuranGardenTheme
import java.util.Locale
import kotlinx.coroutines.flow.collect

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { QuranGardenApp(model) }
    }

    override fun onStart() {
        super.onStart()
        model.onForeground()
    }

    override fun onStop() {
        model.onBackground()
        super.onStop()
    }
}

@Composable
private fun QuranGardenApp(model: AppViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    // Only opaque operation IDs survive a configuration change. Passphrases stay in the
    // bounded controller request and are never written to saved instance state.
    var exportRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    var importRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    var notificationRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationRequestId?.let { id ->
            notificationRequestId = null
            model.onNotificationPermissionResult(id, granted)
        }
    }
    LaunchedEffect(state.content.notificationPermissionRequest?.id) {
        val request = state.content.notificationPermissionRequest ?: return@LaunchedEffect
        if (model.claimNotificationPermissionRequest(request.id)) {
            if (Build.VERSION.SDK_INT >= 33) {
                notificationRequestId = request.id
                try { requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
                catch (_: RuntimeException) {
                    notificationRequestId = null
                    model.onNotificationPermissionResult(request.id, false)
                }
            } else model.onNotificationPermissionResult(request.id, false)
        }
    }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        exportRequestId?.let { id -> exportRequestId = null; model.onDocumentResult(id, uri) }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        importRequestId?.let { id -> importRequestId = null; model.onDocumentResult(id, uri) }
    }
    LaunchedEffect(model) {
        model.documentRequests.collect { request ->
            when (request.kind) {
                DocumentKind.EXPORT -> {
                    exportRequestId = request.id
                    try { createBackup.launch(request.filename) }
                    catch (_: RuntimeException) { exportRequestId = null; model.onDocumentResult(request.id, null) }
                }
                DocumentKind.IMPORT -> {
                    importRequestId = request.id
                    // Providers may assign encrypted files different MIME types. The controller
                    // checks format, size, authentication and family ownership before mutation.
                    try { openBackup.launch(arrayOf("*/*")) }
                    catch (_: RuntimeException) { importRequestId = null; model.onDocumentResult(request.id, null) }
                }
            }
        }
    }
    val context = LocalContext.current
    val deviceConfiguration = LocalConfiguration.current
    val localizedConfiguration = remember(deviceConfiguration, state.displayLanguage) {
        Configuration(deviceConfiguration).apply { setLocale(Locale.forLanguageTag(state.displayLanguage)) }
    }
    val localizedContext = remember(context, localizedConfiguration) {
        context.createConfigurationContext(localizedConfiguration)
    }
    BackHandler(enabled = !state.pinReady && state.firstRunStep != FirstRunStep.WELCOME ||
        state.gateAction != null || state.settingsOpen || state.parentOpen || state.sessionVisible ||
        state.passageRecall != null || state.practice != null ||
        state.selectedSurah != null || state.content.companion != null || state.content.guidedAudio != null) {
        model.goBack()
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfiguration,
        LocalLayoutDirection provides if (state.displayLanguage == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        QuranGardenTheme(readingPreferences = state.readingPreferences) { AppScreen(state, model) }
    }
}
