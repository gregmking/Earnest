package com.gregmking.earnest.feature.episode

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.TextLinkStyles

/** A time written in show notes, such as "18:40" or "1:02:15", and where it is in the text. */
data class Timestamp(val start: Int, val end: Int, val ms: Long)

// Not part of a longer number or ratio, and not a time of day ("10:30 am").
private val Time = Regex("""(?<![\d:.])(?:(\d{1,2}):)?(\d{1,3}):([0-5]\d)(?![\d:]|\s?[ap]\.?m\b)""", RegexOption.IGNORE_CASE)

/** The times in [text] that fall within an episode of [durationMs] (or any, if that isn't known). */
fun timestamps(text: String, durationMs: Long?): List<Timestamp> = Time.findAll(text).mapNotNull { match ->
    val (h, m, s) = match.destructured
    if (h.isNotEmpty() && m.toInt() > 59) return@mapNotNull null
    val ms = ((h.toLongOrNull() ?: 0) * 3600 + m.toLong() * 60 + s.toLong()) * 1000
    if (durationMs != null && ms >= durationMs) null else Timestamp(match.range.first, match.range.last + 1, ms)
}.toList()

/** These show notes with each time in them a link that calls [onTime]. Times inside the notes' own links are left alone. */
fun AnnotatedString.withTimestamps(durationMs: Long?, styles: TextLinkStyles, onTime: (Long) -> Unit): AnnotatedString {
    val found = timestamps(text, durationMs).filter { !hasLinkAnnotations(it.start, it.end) }
    if (found.isEmpty()) return this
    return AnnotatedString.Builder(this).apply {
        for (t in found) addLink(LinkAnnotation.Clickable("time:${t.ms}", styles, LinkInteractionListener { onTime(t.ms) }), t.start, t.end)
    }.toAnnotatedString()
}
