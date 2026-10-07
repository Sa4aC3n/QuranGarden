package com.qurangarden.core.quran

import com.qurangarden.core.model.AyahKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TanzilQuranParserTest {
    // Deliberately synthetic secular fixtures; these are not scripture or approved source data.
    private fun metadata(countAtFirst: Int = 1): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><quran><suras>")
        var offset = 0
        for (surah in 1..114) {
            val count = if (surah == 1) countAtFirst else 1
            append("<sura index=\"$surah\" ayas=\"$count\" start=\"$offset\" ")
            append("name=\"Synthetic secular label $surah\" tname=\"Test label $surah\"/>")
            offset += count
        }
        append("</suras></quran>")
    }

    private fun text(countAtFirst: Int = 1): String = buildString {
        append("# Synthetic unit-test fixture; never production content.\n")
        for (surah in 1..114) {
            val count = if (surah == 1) countAtFirst else 1
            for (ayah in 1..count) append("$surah|$ayah|Synthetic river station $surah/$ayah\n")
        }
    }

    private fun parse(text: String = text(), metadata: String = metadata()): QuranCatalog =
        TanzilQuranParser.parse(text.toByteArray(Charsets.UTF_8), metadata.toByteArray(Charsets.UTF_8))

    @Test
    fun sourceTextAndPublisherNamesArePreservedExactly() {
        val raw = "  café\u2009river|station  "
        val catalog = parse(text().replace("Synthetic river station 1/1", raw))
        assertEquals(raw, catalog.verse(AyahKey(1, 1))!!.arabic)
        assertEquals("Synthetic secular label 1", catalog.surah(1)!!.nameAr)
        assertEquals("Test label 1", catalog.surah(1)!!.nameEn)
    }

    @Test
    fun transportCommentsAndCrLfDoNotChangeVerseText() {
        val catalog = parse(text().replace("\n", "\r\n") + "# Copyright fixture\r\n")
        assertEquals(114, catalog.verseCount)
        assertEquals("Synthetic river station 114/1", catalog.verse(AyahKey(114, 1))!!.arabic)
    }

    @Test
    fun keysAndListsAreChildIndependentImmutableCatalogLookups() {
        val catalog = parse(text(2), metadata(2))
        assertEquals(115, catalog.verseCount)
        assertEquals(2, catalog.verses(1).size)
        assertNotNull(catalog.verse(AyahKey(1, 2)))
        assertNull(catalog.verse(AyahKey(1, 3)))
        assertEquals(emptyList<QuranVerse>(), catalog.verses(115))
        assertThrows(UnsupportedOperationException::class.java) {
            (catalog.surahs as MutableList<SurahInfo>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (catalog.verses(1) as MutableList<QuranVerse>).clear()
        }
    }

    @Test
    fun missingDuplicateAndOutOfOrderRecordsAreRejected() {
        val records = text()
        val invalid = listOf(
            records.replace("2|1|Synthetic river station 2/1\n", ""),
            records.replace("2|1|", "1|1|"),
            records.replace("2|1|", "2|2|"),
            records + "114|2|Synthetic extra station\n",
        )
        invalid.forEach { assertThrows(QuranDataException::class.java) { parse(it) } }
    }

    @Test
    fun mismatchedPublisherCountsAndOffsetsAreRejected() {
        assertThrows(QuranDataException::class.java) { parse(text(), metadata(2)) }
        assertThrows(QuranDataException::class.java) {
            parse(metadata = metadata().replace("start=\"1\"", "start=\"0\""))
        }
        assertThrows(QuranDataException::class.java) {
            parse(metadata = metadata().replace("ayas=\"1\"", "ayas=\"0\""))
        }
    }

    @Test
    fun metadataMustContainExactly114OrderedSurahsWithSourcedNames() {
        listOf(
            metadata().replace("index=\"114\"", "index=\"113\""),
            metadata().replace("<suras>", "<suras><sura index=\"115\" ayas=\"1\" name=\"Test\" tname=\"Test\"/>"),
            metadata().replace("name=\"Synthetic secular label 1\"", "name=\"\""),
        ).forEach { xml -> assertThrows(QuranDataException::class.java) { parse(metadata = xml) } }
    }

    @Test
    fun malformedKeysBlankTextAndMalformedUtf8AreRejected() {
        listOf(
            text().replace("1|1|", "01|1|"),
            text().replace("1|1|", "1|0|"),
            text().replace("1|1|", "1|"),
            text().replace("Synthetic river station 1/1", "  "),
        ).forEach { assertThrows(QuranDataException::class.java) { parse(it) } }
        assertThrows(QuranDataException::class.java) {
            TanzilQuranParser.parse(byteArrayOf(0xc3.toByte(), 0x28), metadata().toByteArray(Charsets.UTF_8))
        }
    }

    @Test
    fun externalXmlDeclarationsAreRejectedBeforeDocumentParsing() {
        val dtd = "<!DOCTYPE quran [<!ENTITY external SYSTEM \"file:///must-not-be-read\">]>"
        assertThrows(QuranDataException::class.java) { parse(metadata = metadata().replace("<quran>", "$dtd<quran>")) }
        assertThrows(QuranDataException::class.java) { parse(metadata = "<!ENTITY x \"synthetic\">" + metadata()) }
        assertThrows(QuranDataException::class.java) { parse(metadata = "<quran>") }
    }
}
