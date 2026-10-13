package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Collections
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler

enum class GardenDecoration { SPROUT, FLOWER, TREE, POND, GATE }
enum class GardenStationStatus { FUTURE, GROWING, REVIEW, COMPLETE }
enum class GardenSectionKind { JUZ, PAGE }

data class GardenInventoryItem(val ruleId: String, val decoration: GardenDecoration, val verifiedAyahThreshold: Int)

data class GardenSurahStation(
    val surah: Int,
    val ayahCount: Int,
    val practicedAyahs: Int,
    val memorizedAyahs: Int,
    val stableAyahs: Int,
    val reviewAyahs: Int,
    val status: GardenStationStatus,
    val nextAyah: AyahKey,
)

data class GardenSectionStart(val kind: GardenSectionKind, val index: Int, val ayah: AyahKey)

data class GardenSectionStation(
    val kind: GardenSectionKind,
    val index: Int,
    val ayahCount: Int,
    val memorizedAyahs: Int,
    val stableAyahs: Int,
    val reviewAyahs: Int,
    val status: GardenStationStatus,
    val nextAyah: AyahKey,
)

/**
 * Original publisher navigation references, never inferred from surah lengths. The importing
 * boundary must checksum metadata against the acquisition manifest before calling the parser.
 */
class GardenSourceSections private constructor(juzStarts: List<GardenSectionStart>, pageStarts: List<GardenSectionStart>,
    private val catalogShape: List<Pair<Int, Int>>) {
    val juzStarts: List<GardenSectionStart> = Collections.unmodifiableList(ArrayList(juzStarts))
    val pageStarts: List<GardenSectionStart> = Collections.unmodifiableList(ArrayList(pageStarts))

    fun validateAgainst(catalog: QuranCatalog): GardenSourceSections {
        require(catalog.surahs.map { it.number to it.ayahCount } == catalogShape) {
            "Publisher navigation must use the same canonical catalog that validated its references."
        }
        return this
    }

    companion object {
        fun fromPublisherMetadata(metadata: ByteArray, catalog: QuranCatalog): GardenSourceSections {
            require(metadata.size in 1..1_048_576) { "Publisher navigation metadata size is invalid." }
            val source = try {
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(metadata)).toString()
            } catch (exception: Exception) {
                throw IllegalArgumentException("Publisher navigation metadata must be valid UTF-8.", exception)
            }
            require(!Regex("<!\\s*(?:DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE).containsMatchIn(source)) {
                "Publisher navigation metadata cannot declare external entities."
            }
            try {
                val factory = DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = false; isValidating = false; isExpandEntityReferences = false
                }
                runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
                runCatching { factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "") }
                val builder = factory.newDocumentBuilder()
                builder.setEntityResolver { _, _ -> throw IllegalArgumentException("External navigation metadata resolution is forbidden.") }
                builder.setErrorHandler(object : DefaultHandler() {
                    override fun error(exception: SAXParseException) = throw exception
                    override fun fatalError(exception: SAXParseException) = throw exception
                })
                val root = builder.parse(InputSource(StringReader(source))).documentElement
                require(root.tagName == "quran") { "Publisher navigation metadata root must be quran." }
                val ordered = catalog.surahs.flatMap { catalog.verses(it.number).map { verse -> verse.key } }
                val offsets = ordered.withIndex().associate { it.value to it.index }
                fun parse(group: String, tag: String, count: Int, kind: GardenSectionKind): List<GardenSectionStart> {
                    val groups = children(root).filter { it.tagName == group }
                    require(groups.size == 1) { "Publisher navigation group is missing or duplicated." }
                    val entries = children(groups.single())
                    require(entries.size == count && entries.all { it.tagName == tag }) { "Publisher navigation count is invalid." }
                    val starts = entries.mapIndexed { index, entry ->
                        require(integer(entry.getAttribute("index")) == index + 1) { "Publisher navigation indexes must be ordered and unique." }
                        val ayah = AyahKey(integer(entry.getAttribute("sura")), integer(entry.getAttribute("aya")))
                        require(ayah in offsets) { "Publisher navigation references an unavailable canonical ayah." }
                        GardenSectionStart(kind, index + 1, ayah)
                    }
                    require(starts.first().ayah == ordered.first()) { "Publisher navigation must begin at the first canonical ayah." }
                    require(starts.zipWithNext().all { (a, b) -> offsets.getValue(a.ayah) < offsets.getValue(b.ayah) }) {
                        "Publisher navigation starts must be unique and increase through the catalog."
                    }
                    return starts
                }
                return GardenSourceSections(parse("juzs", "juz", 30, GardenSectionKind.JUZ),
                    parse("pages", "page", 604, GardenSectionKind.PAGE), catalog.surahs.map { it.number to it.ayahCount })
            } catch (exception: IllegalArgumentException) {
                throw exception
            } catch (exception: Exception) {
                throw IllegalArgumentException("Publisher navigation metadata is invalid.", exception)
            }
        }

        private fun integer(value: String): Int {
            require(value.matches(Regex("[1-9][0-9]*"))) { "Publisher navigation reference must be a positive integer." }
            return requireNotNull(value.toIntOrNull()) { "Publisher navigation reference exceeds supported size." }
        }

        private fun children(element: Element): List<Element> = buildList {
            val nodes = element.childNodes
            for (index in 0 until nodes.length) (nodes.item(index) as? Element)?.let(::add)
        }
    }
}

data class GardenMapOverview(
    val childId: ChildId,
    val stations: List<GardenSurahStation>,
    val inventory: List<GardenInventoryItem>,
    val memorizedAyahs: Int,
    val stableAyahs: Int,
    val reviewAyahs: Int,
    val completedSurahs: Int,
    val nextAyah: AyahKey?,
    val growthStage: Int,
    val juzStations: List<GardenSectionStation> = emptyList(),
    val pageStations: List<GardenSectionStation> = emptyList(),
)

/**
 * Read-only presentation of durable child progress and already earned cosmetic unlocks.
 * It does not manufacture unlocks from a display count, mutate memorization truth or erase
 * an earned decoration after a difficult review. Every station uses canonical source counts.
 */
object GardenMap {
    private val inventoryRules = listOf(
        GardenInventoryItem("verified-ayahs-1", GardenDecoration.SPROUT, 1),
        GardenInventoryItem("verified-ayahs-3", GardenDecoration.FLOWER, 3),
        GardenInventoryItem("verified-ayahs-5", GardenDecoration.TREE, 5),
        GardenInventoryItem("verified-ayahs-10", GardenDecoration.POND, 10),
        GardenInventoryItem("verified-ayahs-25", GardenDecoration.GATE, 25),
    )

    fun overview(
        childId: ChildId,
        progress: List<AyahProgress>,
        earnedRuleIds: Collection<String>,
        catalog: QuranCatalog,
        now: Instant,
        plannedAyah: AyahKey? = null,
        sections: GardenSourceSections? = null,
    ): GardenMapOverview {
        require(now >= Instant.EPOCH) { "Garden comparison time cannot precede the epoch." }
        require(progress.all { it.childId == childId }) { "Garden progress belongs to another child." }
        require(progress.map { it.key }.distinct().size == progress.size) { "Garden progress must be unique." }
        require(progress.all { catalog.verse(it.ayah) != null }) { "Garden progress has an unavailable canonical ayah." }
        require(plannedAyah == null || catalog.verse(plannedAyah) != null) { "Planned garden station is unavailable." }
        sections?.validateAgainst(catalog)
        val byAyah = progress.associateBy { it.ayah }
        val recommendations = ReviewQueue.recommendations(progress, now)
        val reviewBySurah = recommendations.groupBy { it.progress.ayah.surah }
        val stations = catalog.surahs.map { surah ->
            val records = progress.filter { it.ayah.surah == surah.number }
            val reviewed = reviewBySurah[surah.number].orEmpty()
            val memorized = records.count(::hasVerifiedRecall)
            val stable = records.count(::isStable)
            val practiced = records.count { it.status != MemorizationStatus.NEW || it.successfulRecallCount > 0 || it.recentFailureCount > 0 }
            val next = reviewed.firstOrNull()?.progress?.ayah ?: catalog.verses(surah.number)
                .firstOrNull { verse -> byAyah[verse.key]?.let(::hasVerifiedRecall) != true }?.key ?: AyahKey(surah.number, 1)
            GardenSurahStation(surah.number, surah.ayahCount, practiced, memorized, stable,
                reviewed.size, when {
                    reviewed.isNotEmpty() -> GardenStationStatus.REVIEW
                    memorized == surah.ayahCount -> GardenStationStatus.COMPLETE
                    practiced > 0 -> GardenStationStatus.GROWING
                    else -> GardenStationStatus.FUTURE
                }, next)
        }
        val earned = earnedRuleIds.toSet()
        val inventory = inventoryRules.filter { it.ruleId in earned }
        val growthStage = inventoryRules.indexOfLast { it.ruleId in earned } + 1
        val next = plannedAyah ?: recommendations.firstOrNull()?.progress?.ayah ?: stations
            .firstOrNull { it.memorizedAyahs < it.ayahCount }?.nextAyah
        val ordered by lazy { catalog.surahs.flatMap { catalog.verses(it.number).map { verse -> verse.key } } }
        val offsets by lazy { ordered.withIndex().associate { it.value to it.index } }
        fun sectionStations(starts: List<GardenSectionStart>): List<GardenSectionStation> = starts.mapIndexed { index, start ->
            val first = requireNotNull(offsets[start.ayah]) { "Publisher section is unavailable in the current catalog." }
            val end = starts.getOrNull(index + 1)?.ayah?.let { requireNotNull(offsets[it]) } ?: ordered.size
            require(end > first) { "Publisher sections must increase through the current catalog." }
            val keys = ordered.subList(first, end)
            val records = keys.mapNotNull { byAyah[it] }
            val review = recommendations.filter { offsets.getValue(it.progress.ayah) in first until end }
            val memorized = records.count(::hasVerifiedRecall)
            val stable = records.count(::isStable)
            val practiced = records.any { it.status != MemorizationStatus.NEW || it.successfulRecallCount > 0 || it.recentFailureCount > 0 }
            val target = review.firstOrNull()?.progress?.ayah ?: keys.firstOrNull { byAyah[it]?.let(::hasVerifiedRecall) != true } ?: start.ayah
            GardenSectionStation(start.kind, start.index, keys.size, memorized, stable, review.size,
                when {
                    review.isNotEmpty() -> GardenStationStatus.REVIEW
                    memorized == keys.size -> GardenStationStatus.COMPLETE
                    practiced -> GardenStationStatus.GROWING
                    else -> GardenStationStatus.FUTURE
                }, target)
        }
        return GardenMapOverview(childId, stations, inventory, stations.sumOf { it.memorizedAyahs },
            stations.sumOf { it.stableAyahs }, recommendations.size,
            stations.count { it.memorizedAyahs == it.ayahCount }, next, growthStage,
            sectionStations(sections?.juzStarts.orEmpty()), sectionStations(sections?.pageStarts.orEmpty()))
    }

    private fun hasVerifiedRecall(progress: AyahProgress): Boolean = progress.successfulRecallCount > 0 &&
        progress.firstLearnedAt != null && progress.lastRecallAt != null &&
        progress.status !in setOf(MemorizationStatus.NEW, MemorizationStatus.LEARNING)

    private fun isStable(progress: AyahProgress): Boolean = hasVerifiedRecall(progress) &&
        progress.successfulRecallCount >= 3 &&
        progress.status in setOf(MemorizationStatus.STABLE, MemorizationStatus.MASTERED)
}
