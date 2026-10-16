package com.qurangarden.app.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Dialog
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.R
import java.util.Locale
import java.time.Duration
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class AppLocaleTest {
    private fun englishContext(): Context {
        val app = ApplicationProvider.getApplicationContext<Context>()
        return app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.US)
        })
    }

    @Test fun unsetLanguageShowsArabicChildSetupOnAnEnglishDeviceAndNestedWindow() {
        val device = englishContext()
        assertEquals("Set up a new child profile", device.getString(R.string.ob_create_title))
        var rootTitle: String? = null
        var windowTitle: String? = null
        var direction: LayoutDirection? = null
        compose(device) {
            ProvideAppLocale(null) {
                rootTitle = stringResource(R.string.ob_create_title)
                direction = LocalLayoutDirection.current
                // A dialog's Android view may provide the original activity Context/config.
                CompositionLocalProvider(LocalContext provides device,
                    LocalConfiguration provides device.resources.configuration) {
                    windowTitle = stringResource(R.string.ob_create_title)
                }
            }
        }
        assertEquals("إعداد ملف طفل جديد", rootTitle)
        assertEquals("إعداد ملف طفل جديد", windowTitle)
        assertEquals(LayoutDirection.Rtl, direction)
        assertEquals("en", device.resources.configuration.locales[0].language)
    }

    @Test fun explicitEnglishRemainsEnglishInBothRootAndNestedWindow() {
        val device = englishContext()
        val arabicWindow = device.createConfigurationContext(appLocaleConfiguration(device.resources.configuration, "ar"))
        var rootTitle: String? = null
        var windowTitle: String? = null
        var direction: LayoutDirection? = null
        compose(device) {
            ProvideAppLocale("en") {
                rootTitle = stringResource(R.string.ob_create_title)
                direction = LocalLayoutDirection.current
                CompositionLocalProvider(LocalContext provides arabicWindow,
                    LocalConfiguration provides arabicWindow.resources.configuration) {
                    windowTitle = stringResource(R.string.ob_create_title)
                }
            }
        }
        assertEquals("Set up a new child profile", rootTitle)
        assertEquals(rootTitle, windowTitle)
        assertEquals(LayoutDirection.Ltr, direction)
    }

    @Test fun localeOverridePreservesDeviceFontScaleAndDoesNotMutateItsConfiguration() {
        val original = Configuration(englishContext().resources.configuration).apply { fontScale = 1.7f }
        val changed = appLocaleConfiguration(original, "ar")
        assertEquals("ar", changed.locales[0].language)
        assertEquals(1.7f, changed.fontScale, 0f)
        assertEquals(original.orientation, changed.orientation)
        assertEquals("en", original.locales[0].language)
    }

    @Test fun actualComposeDialogUsesArabicByDefaultAndKeepsAnExplicitEnglishChoice() {
        for ((language, expected) in listOf(null to "إعداد ملف طفل جديد", "en" to "Set up a new child profile")) {
            // A bare host Activity has no app ViewModel or family data to initialize/reset.
            val host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            try {
                var title: String? = null
                var resourceLanguage: String? = null
                host.get().setContent {
                    ProvideAppLocale(language) {
                        Dialog(onDismissRequest = {}) {
                            title = stringResource(R.string.ob_create_title)
                            resourceLanguage = LocalResources.current.configuration.locales[0].language
                            Text(checkNotNull(title))
                        }
                    }
                }
                val decor = host.get().window.decorView
                decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, 1080, 1920)
                repeat(4) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32)) }
                assertEquals(expected, title)
                assertEquals(language ?: "ar", resourceLanguage)
            } finally {
                host.pause().stop().destroy()
            }
        }
    }

    /** Runs real Compose resource readers without a screen, activity, or test-family reset. */
    private fun compose(device: Context, content: @Composable () -> Unit) {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun onClear() = Unit
        }, recomposer)
        try {
            composition.setContent {
                CompositionLocalProvider(LocalContext provides device,
                    LocalConfiguration provides device.resources.configuration,
                    LocalLayoutDirection provides LayoutDirection.Ltr,
                    content = content)
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }
}
