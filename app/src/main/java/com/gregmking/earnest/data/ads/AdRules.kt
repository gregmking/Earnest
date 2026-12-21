package com.gregmking.earnest.data.ads

import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.TranscriptLineEntity

/** Part of an episode that's an ad, [startMs] to [endMs]. */
data class AdBreak(val startMs: Long, val endMs: Long, val source: String) {
    val lengthMs get() = endMs - startMs
    operator fun contains(positionMs: Long) = positionMs in startMs until endMs
    fun overlaps(other: AdBreak) = startMs < other.endMs && other.startMs < endMs

    companion object {
        const val FROM_CHAPTERS = "chapters"
        const val FROM_TRANSCRIPT = "transcript"
        const val FROM_MODEL = "model"
    }
}

/**
 * Finds ad breaks with plain rules, on the phone: chapters named as ads or sponsors, and stretches of
 * a timed transcript that read like an ad read ("brought to you by", "use code", "dot com slash").
 * Rules miss some and the model pass ([AdModel]) finds more; the two are merged by [merge].
 */
object AdRules {
    private val AdChapter = Regex(
        """(?i)\b(ads?|advert\w*|sponsor\w*|commercials?|promo(tion)?s?|ad break|paid (promotion|partnership)|word from our sponsors?|midroll|pre-?roll|post-?roll)\b""",
    )

    // A line that starts an ad read.
    private val Opener = Regex(
        """(?i)\b(brought to you by|sponsored by|(this|today's) (episode|show|podcast) is (supported|sponsored|brought to you) by|(this message|support for (this|the) (show|podcast|episode)|support for [\w ]{1,40}) comes from|thanks to our sponsors?|a word from our sponsors?|our sponsor (today|this week)|we'll be right back|after (this|these) (short )?(message|break)s?|let's take a (quick|short) break)\b""",
    )

    // A line that sounds like an ad.
    private val Signal = Regex(
        """(?i)\b(promo code|offer code|use (the )?code|discount code|percent off|\d+ ?% off|free trial|first (month|order|box)|dot com slash|\.com/\w+|terms (and conditions )?apply|limited time|sign up (today|now)|(go to|visit|learn more at|more at) [\w-]+ ?(dot ?com|\.com)|download the app|money-back guarantee|free shipping|exclusive offer|special offer|sponsor|brought to you by)\b""",
    )

    // A line that says the show is back.
    private val Closer = Regex("""(?i)\b(and now,? back to|back to the (show|episode|interview|conversation)|now,? back to)\b""")

    /** Chapters named as ads: each runs until the next chapter, or the end of the episode. */
    fun fromChapters(chapters: List<ChapterEntity>, durationMs: Long?): List<AdBreak> = chapters.mapIndexedNotNull { i, c ->
        if (!AdChapter.containsMatchIn(c.title)) return@mapIndexedNotNull null
        val end = chapters.getOrNull(i + 1)?.startMs ?: durationMs?.takeIf { it > c.startMs } ?: return@mapIndexedNotNull null
        AdBreak(c.startMs, end, AdBreak.FROM_CHAPTERS).takeIf { it.lengthMs in MIN_MS..MAX_CHAPTER_MS }
    }

    /**
     * Ad reads in a timed transcript: an opening line, then lines within [GAP_MS] of each other that
     * still sound like an ad, ending at the last such line or at a line saying the show is back.
     */
    fun fromTranscript(lines: List<TranscriptLineEntity>): List<AdBreak> {
        val timed = lines.filter { it.startMs != null }
        val found = mutableListOf<AdBreak>()
        var i = 0
        while (i < timed.size) {
            val first = timed[i]
            if (!Opener.containsMatchIn(first.text)) { i++; continue }
            var last = i
            var j = i + 1
            while (j < timed.size) {
                val line = timed[j]
                if (Closer.containsMatchIn(line.text)) break
                if (line.startMs!! - first.startMs!! > MAX_MS) break
                if (Signal.containsMatchIn(line.text) || Opener.containsMatchIn(line.text)) last = j
                else if (line.startMs - end(timed[last]) > GAP_MS) break
                j++
            }
            val ad = AdBreak(first.startMs!!, end(timed[last]), AdBreak.FROM_TRANSCRIPT)
            // One stray "sponsored by" in conversation isn't an ad: it takes a second sign. A phone's own
            // transcript can hold a whole ad in one long line, so the rest of the opening line counts too.
            val second = last > i || Signal.containsMatchIn(Opener.replace(first.text, " "))
            if (second && ad.lengthMs in MIN_MS..MAX_MS) found += ad
            i = last + 1
        }
        return found
    }

    /**
     * All the ad breaks found, overlapping ones joined, without any you said weren't ads. Chapters
     * win: when a chapter marks an ad, its edges are kept, though one sponsor chapter right after
     * another makes a single break.
     */
    fun merge(found: List<AdBreak>, notAds: List<AdBreak>): List<AdBreak> {
        val sorted = found.filter { ad -> notAds.none { it.overlaps(ad) } }.sortedBy { it.startMs }
        val out = mutableListOf<AdBreak>()
        for (ad in sorted) {
            val prev = out.lastOrNull()
            if (prev != null && ad.startMs <= prev.endMs + JOIN_MS) {
                out[out.lastIndex] = when {
                    prev.source == AdBreak.FROM_CHAPTERS && ad.source == AdBreak.FROM_CHAPTERS -> prev.copy(endMs = maxOf(prev.endMs, ad.endMs))
                    prev.source == AdBreak.FROM_CHAPTERS -> prev
                    ad.source == AdBreak.FROM_CHAPTERS -> ad
                    else -> prev.copy(endMs = maxOf(prev.endMs, ad.endMs))
                }
            } else {
                out += ad
            }
        }
        return out
    }

    private fun end(line: TranscriptLineEntity) = line.endMs ?: (line.startMs!! + 3_000)

    const val MIN_MS = 10_000L
    const val MAX_MS = 4 * 60_000L
    private const val MAX_CHAPTER_MS = 8 * 60_000L
    private const val GAP_MS = 25_000L
    private const val JOIN_MS = 5_000L
}
