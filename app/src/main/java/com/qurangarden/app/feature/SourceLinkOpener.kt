package com.qurangarden.app.feature

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R

/** Call only after the owning screen has checked the current source and child scope. */
internal class SourceLinkOpener(private val openUri: (String) -> Unit) {
    var unavailableUrl: String? by mutableStateOf(null)
        private set

    /** A missing or restricted browser must not interrupt learning or modify progress. */
    fun open(url: String) {
        try {
            openUri(url)
            unavailableUrl = null
        } catch (_: ActivityNotFoundException) {
            unavailableUrl = url
        } catch (_: SecurityException) {
            unavailableUrl = url
        } catch (_: IllegalArgumentException) {
            // Android's Compose UriHandler can wrap ActivityNotFoundException in this type.
            unavailableUrl = url
        }
    }
}

/** The fallback belongs to this screen request, not a different child or session. */
@Composable
internal fun rememberSourceLinkOpener(vararg scope: Any?): SourceLinkOpener {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler, *scope) { SourceLinkOpener { uriHandler.openUri(it) } }
}

/** Selection is explicit; nothing is copied to the clipboard or opened automatically. */
@Composable
internal fun SourceLinkFallback(opener: SourceLinkOpener, modifier: Modifier = Modifier) {
    val url = opener.unavailableUrl ?: return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.source_link_no_browser))
        SelectionContainer { Text(url, style = MaterialTheme.typography.bodySmall) }
    }
}
