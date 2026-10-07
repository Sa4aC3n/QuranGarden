package com.qurangarden.core.quran

import com.qurangarden.core.model.AyahKey
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler

class QuranDataException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

/**
 * Accepts original Tanzil `surah|ayah|text` bytes and its publisher metadata.
 * Only transport line endings and metadata are parsed. Verse text is never trimmed,
 * normalized, corrected, translated, or combined with generated religious content.
 * Authenticity/checksums must be checked by the importing boundary before calling this parser.
 */
object TanzilQuranParser {
    fun parse(textBytes: ByteArray, metadataBytes: ByteArray): QuranCatalog {
        val surahs = parseMetadata(decodeUtf8(metadataBytes))
        val verses = parseVerses(decodeUtf8(textBytes), surahs)
        return QuranCatalog(surahs, verses)
    }

    private fun parseMetadata(xml: String): List<SurahInfo> {
        // This check also applies on Android implementations that omit individual JAXP features.
        ensure(!Regex("<!\\s*(?:DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE).containsMatchIn(xml)) {
            "Publisher metadata must not contain a DTD or entity declaration."
        }
        try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                isExpandEntityReferences = false
            }
            // Android's factory does not support every desktop JAXP option. No external declaration
            // is allowed above, and the entity resolver below rejects any external resolution.
            runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
            runCatching { factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "") }
            val builder = factory.newDocumentBuilder()
            builder.setEntityResolver { _, _ -> throw QuranDataException("External XML content is forbidden.") }
            builder.setErrorHandler(object : DefaultHandler() {
                override fun error(exception: SAXParseException) = throw exception
                override fun fatalError(exception: SAXParseException) = throw exception
            })
            val root = builder.parse(InputSource(StringReader(xml))).documentElement
            ensure(root.tagName == "quran") { "Publisher metadata root must be quran." }
            val groups = childElements(root).filter { it.tagName == "suras" }
            ensure(groups.size == 1) { "Publisher metadata must have exactly one suras group." }
            val entries = childElements(groups.single())
            ensure(entries.size == 114 && entries.all { it.tagName == "sura" }) {
                "Publisher metadata must describe all 114 surahs."
            }
            var start = 0
            return entries.mapIndexed { index, entry ->
                val number = positiveInteger(entry.getAttribute("index"), "surah index")
                val count = positiveInteger(entry.getAttribute("ayas"), "ayah count")
                ensure(number == index + 1) { "Publisher surahs must be unique and ordered from 1 through 114." }
                if (entry.hasAttribute("start")) {
                    ensure(entry.getAttribute("start") == start.toString()) { "Publisher ayah offsets are inconsistent." }
                }
                ensure(count <= Int.MAX_VALUE - start) { "Publisher ayah count exceeds supported size." }
                start += count
                val arabic = entry.getAttribute("name")
                val transliteration = entry.getAttribute("tname")
                ensure(arabic.isNotBlank() && transliteration.isNotBlank()) { "Publisher surah names must be present." }
                SurahInfo(number, arabic, transliteration, count)
            }
        } catch (exception: QuranDataException) {
            throw exception
        } catch (exception: Exception) {
            throw QuranDataException("Publisher metadata is not valid XML.", exception)
        }
    }

    private fun parseVerses(text: String, surahs: List<SurahInfo>): List<QuranVerse> {
        val result = ArrayList<QuranVerse>()
        var expectedSurah = 1
        var expectedAyah = 1
        StringReader(text).buffered().useLines { lines ->
            lines.forEachIndexed { lineIndex, line ->
                if (line.isEmpty() || line.startsWith('#')) return@forEachIndexed
                val first = line.indexOf('|')
                val second = if (first > 0) line.indexOf('|', first + 1) else -1
                ensure(first > 0 && second > first + 1) { "Invalid source record at line ${lineIndex + 1}." }
                val surah = positiveInteger(line.substring(0, first), "surah number")
                val ayah = positiveInteger(line.substring(first + 1, second), "ayah number")
                ensure(expectedSurah <= 114 && surah == expectedSurah && ayah == expectedAyah) {
                    "Source keys must be unique, complete, and in publisher order (line ${lineIndex + 1})."
                }
                val arabic = line.substring(second + 1)
                ensure(arabic.isNotBlank()) { "Source text must not be empty (line ${lineIndex + 1})." }
                result += QuranVerse(AyahKey(surah, ayah), arabic)
                if (expectedAyah == surahs[expectedSurah - 1].ayahCount) {
                    expectedSurah += 1
                    expectedAyah = 1
                } else {
                    expectedAyah += 1
                }
            }
        }
        ensure(expectedSurah == 115) { "Source payload does not contain all publisher-declared verses." }
        return result
    }

    private fun childElements(element: Element): List<Element> = buildList {
        val children = element.childNodes
        for (index in 0 until children.length) {
            val child = children.item(index)
            if (child is Element) add(child)
        }
    }

    private fun positiveInteger(value: String, field: String): Int {
        ensure(value.matches(Regex("[1-9][0-9]*"))) { "Invalid $field." }
        return value.toIntOrNull() ?: throw QuranDataException("Invalid $field.")
    }

    private fun decodeUtf8(bytes: ByteArray): String = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (exception: Exception) {
        throw QuranDataException("Source must be valid UTF-8.", exception)
    }

    private inline fun ensure(valid: Boolean, message: () -> String) {
        if (!valid) throw QuranDataException(message())
    }
}
