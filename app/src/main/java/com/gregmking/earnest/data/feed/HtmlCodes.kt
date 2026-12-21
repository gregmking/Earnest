package com.gregmking.earnest.data.feed

import java.io.InputStream

/**
 * A feed with HTML's named codes ("&nbsp;", "&eacute;") turned into the numbered ones XML has too.
 * XML itself knows only five names, and a parser gives up on the whole feed at the first it doesn't
 * know. Inside CDATA a code is just text, so it's left as it is. Works on bytes, which is safe in
 * UTF-8 and every other encoding that contains ASCII; in UTF-16 nothing matches.
 */
internal class HtmlCodes(input: InputStream) : InputStream() {
    private val input = input.buffered()

    /** What's left to hand out of a code just replaced. */
    private var ready = ByteArray(0)
    private var at = 0

    private var inCdata = false
    private var brackets = 0

    override fun read(): Int {
        if (at < ready.size) return ready[at++].toInt()
        val b = input.read()
        when {
            inCdata -> {
                if (b == '>'.code && brackets >= 2) inCdata = false
                brackets = if (b == ']'.code) brackets + 1 else 0
            }
            b == '<'.code -> inCdata = nextIs(CDATA)
            b == '&'.code -> number()?.let {
                ready = "#$it;".toByteArray(Charsets.US_ASCII)
                at = 0
            }
        }
        return b
    }

    override fun close() = input.close()

    private fun nextIs(text: String): Boolean {
        input.mark(text.length)
        val same = text.all { input.read() == it.code }
        input.reset()
        return same
    }

    /** The character number of the code after a "&", which is then used up; null leaves it for the parser. */
    private fun number(): Int? {
        input.mark(LONGEST + 1)
        val name = StringBuilder()
        while (name.length <= LONGEST) {
            val c = input.read()
            if (c == ';'.code) {
                NUMBERS[name.toString()]?.let { return it }
                break
            }
            if (c < 0 || c > 127 || !c.toChar().isLetterOrDigit()) break
            name.append(c.toChar())
        }
        input.reset()
        return null
    }

    private companion object {
        const val CDATA = "![CDATA["

        /** Latin-1's letters and signs have their names in order, from 160 to 255. */
        val LATIN = (
            "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr " +
                "deg plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest " +
                "Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml " +
                "ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig " +
                "agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml " +
                "eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml"
            ).split(' ')

        val NUMBERS: Map<String, Int> = LATIN.withIndex().associate { (i, name) -> name to 160 + i } + mapOf(
            "OElig" to 338, "oelig" to 339, "Scaron" to 352, "scaron" to 353, "Yuml" to 376, "fnof" to 402,
            "circ" to 710, "tilde" to 732, "ensp" to 8194, "emsp" to 8195, "thinsp" to 8201, "zwnj" to 8204,
            "zwj" to 8205, "lrm" to 8206, "rlm" to 8207, "ndash" to 8211, "mdash" to 8212, "lsquo" to 8216,
            "rsquo" to 8217, "sbquo" to 8218, "ldquo" to 8220, "rdquo" to 8221, "bdquo" to 8222, "dagger" to 8224,
            "Dagger" to 8225, "bull" to 8226, "hellip" to 8230, "permil" to 8240, "prime" to 8242, "Prime" to 8243,
            "lsaquo" to 8249, "rsaquo" to 8250, "euro" to 8364, "trade" to 8482, "larr" to 8592, "uarr" to 8593,
            "rarr" to 8594, "darr" to 8595, "harr" to 8596, "minus" to 8722, "infin" to 8734, "ne" to 8800,
            "le" to 8804, "ge" to 8805, "hearts" to 9829,
        )
        val LONGEST = NUMBERS.keys.maxOf { it.length }
    }
}
