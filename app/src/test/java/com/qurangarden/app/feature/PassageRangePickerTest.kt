package com.qurangarden.app.feature

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.quran.QuranCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real packaged canonical bounds, without claiming installed-device or Compose acceptance. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PassageRangePickerTest {
    private lateinit var catalog: QuranCatalog
    @Before fun loadCanonicalSource() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @Test fun allFourDirectionsSelectTheIntendedCanonicalOrderedRange() {
        val continuous = pick(PassageRecallKind.CONTINUOUS, "2", "6", "3")!!
        assertEquals(2, continuous.startAyah); assertEquals(6, continuous.endAyah); assertEquals(6, continuous.anchorAyah)
        val previous = pick(PassageRecallKind.PREVIOUS_TO_CURRENT, "1", "6", "3")!!
        assertEquals(2, previous.startAyah); assertEquals(3, previous.endAyah); assertEquals(3, previous.anchorAyah)
        val next = pick(PassageRecallKind.CURRENT_TO_NEXT, "1", "6", "3")!!
        assertEquals(3, next.startAyah); assertEquals(4, next.endAyah); assertEquals(3, next.anchorAyah)
        val start = pick(PassageRecallKind.RANGE_START_TO_CURRENT, "1", "6", "3")!!
        assertEquals(1, start.startAyah); assertEquals(3, start.endAyah); assertEquals(3, start.anchorAyah)
    }

    @Test fun adjacentLinksNeverCrossSurahBoundaries() {
        assertNull(pick(PassageRecallKind.PREVIOUS_TO_CURRENT, "1", "6", "1"))
        assertNull(pick(PassageRecallKind.CURRENT_TO_NEXT, "1", "6", "6"))
        assertNotNull(pick(PassageRecallKind.PREVIOUS_TO_CURRENT, "1", "6", "6"))
        assertNotNull(pick(PassageRecallKind.CURRENT_TO_NEXT, "1", "6", "1"))
    }

    @Test fun malformedSingleAyahReversedAndNoncanonicalRangesNeverEnableSubmission() {
        for ((start, end) in listOf("0" to "2", "1" to "1", "3" to "2", "1" to "7", "" to "2", "x" to "2", "1" to "999999999999")) {
            assertNull(pick(PassageRecallKind.CONTINUOUS, start, end, "2"))
        }
        assertNull(pick(PassageRecallKind.RANGE_START_TO_CURRENT, "3", "6", "3"))
        assertNull(pick(PassageRecallKind.PREVIOUS_TO_CURRENT, "1", "6", ""))
        assertNull(passagePickerTarget(PassageRecallKind.CONTINUOUS, 115, "1", "2", "2", catalog))
    }

    private fun pick(kind: PassageRecallKind, start: String, end: String, anchor: String) =
        passagePickerTarget(kind, 114, start, end, anchor, catalog)
}
