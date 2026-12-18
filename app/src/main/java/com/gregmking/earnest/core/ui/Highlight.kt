package com.gregmking.earnest.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import java.text.Normalizer

private val Marks = Regex("\\p{Mn}+")

/** [text] as it's compared in search: lowercase, without accents. */
private fun searchKey(text: String): String = Marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()

/** The words of a query, for [highlight]. */
fun queryWords(query: String): List<String> = searchKey(query).split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()

/**
 * Bolds each place in [text] that a query word matches, ignoring case and
 * accents, anywhere in the text ("light" in "Lanternlight").
 */
fun highlight(text: String, words: List<String>, color: Color): AnnotatedString {
    if (words.isEmpty()) return AnnotatedString(text)
    // Fold each character as search does, remembering where each folded character came from:
    // folding can drop characters (accents typed separately) or turn one into several.
    val folded = StringBuilder()
    val origin = ArrayList<Int>(text.length)
    var at = 0
    while (at < text.length) {
        val n = Character.charCount(text.codePointAt(at))
        val from = at
        searchKey(text.substring(at, at + n)).forEach { folded.append(it); origin += from }
        at += n
    }
    val marks = BooleanArray(text.length)
    for (word in words) {
        var from = 0
        while (true) {
            val at = folded.indexOf(word, from)
            if (at < 0) break
            val first = origin[at]
            val last = origin[at + word.length - 1]
            // Through the end of the last matched character, including marks that follow it.
            var end = last + Character.charCount(text.codePointAt(last))
            while (end < text.length && Character.getType(text[end]) == Character.NON_SPACING_MARK.toInt()) end++
            for (k in first until end) marks[k] = true
            from = at + 1
        }
    }
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val bold = marks[i]
            var j = i
            while (j < text.length && marks[j] == bold) j++
            if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(text, i, j) } else append(text, i, j)
            i = j
        }
    }
}
