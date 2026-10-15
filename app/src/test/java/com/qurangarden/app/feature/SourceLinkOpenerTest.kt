package com.qurangarden.app.feature

import android.content.ActivityNotFoundException
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceLinkOpenerTest {
    private val url = "https://quranenc.com/en/browse/english_rwwad"

    @Test fun constructingTheHandlerDoesNotOpenAnythingAndAnExplicitTapUsesTheExactUrl() {
        val opened = mutableListOf<String>()
        val opener = SourceLinkOpener { opened += it }
        assertTrue(opened.isEmpty())
        assertNull(opener.unavailableUrl)
        opener.open(url)
        assertEquals(listOf(url), opened)
        assertNull(opener.unavailableUrl)
    }

    @Test fun missingBrowserPreservesTheExactUrlForManualSelectionWithoutCrashing() {
        val opener = SourceLinkOpener { throw ActivityNotFoundException("No browser fixture") }
        opener.open(url)
        assertEquals(url, opener.unavailableUrl)
    }

    @Test fun composeWrappedMissingBrowserAndRestrictedBrowserUseTheSameManualFallback() {
        val failures = listOf(
            IllegalArgumentException("Wrapped missing browser fixture", ActivityNotFoundException()),
            SecurityException("Restricted browser fixture"),
        )
        failures.forEach { failure ->
            val opener = SourceLinkOpener { throw failure }
            opener.open(url)
            assertEquals(url, opener.unavailableUrl)
        }
    }

    @Test fun successfulExplicitRetryClearsTheEarlierFailureAndDoesNotRetryAutomatically() {
        var available = false
        var attempts = 0
        val opener = SourceLinkOpener {
            attempts++
            if (!available) throw ActivityNotFoundException()
        }
        opener.open(url)
        assertEquals(url, opener.unavailableUrl)
        available = true
        assertEquals(1, attempts)
        assertEquals(url, opener.unavailableUrl)
        opener.open(url)
        assertEquals(2, attempts)
        assertNull(opener.unavailableUrl)
    }

    @Test fun cancellationAndUnexpectedProgrammingErrorsAreNeverSwallowedAsBrowserFailures() {
        val cancelled = CancellationException("Cancelled fixture")
        val cancellationOpener = SourceLinkOpener { throw cancelled }
        assertSame(cancelled, assertThrows(CancellationException::class.java) { cancellationOpener.open(url) })
        assertNull(cancellationOpener.unavailableUrl)
        val bug = IllegalStateException("Unexpected fixture")
        val brokenOpener = SourceLinkOpener { throw bug }
        assertSame(bug, assertThrows(IllegalStateException::class.java) { brokenOpener.open(url) })
        assertNull(brokenOpener.unavailableUrl)
    }
}
