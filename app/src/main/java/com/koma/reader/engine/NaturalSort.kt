package com.koma.reader.engine

import java.math.BigInteger

/**
 * Natural numeric comparator that compares consecutive digit runs as integers (BigInteger)
 * and non-digit runs case-insensitively.
 *
 * Examples:
 * - "001__001.jpg" < "001__002.jpg" < "001__010.jpg" < "002.webp" < "003__001.jpg"
 * - "Chapter 2.cbz" < "Chapter 10.cbz" < "Chapter 10.5.cbz" < "Chapter 22.cbz"
 */
object NaturalSort : Comparator<String> {

    override fun compare(a: String?, b: String?): Int {
        if (a === b) return 0
        if (a == null) return -1
        if (b == null) return 1
        return compareNatural(a, b)
    }

    fun compareNatural(a: String, b: String): Int {
        val (stemA, extA) = splitStemAndExtension(a)
        val (stemB, extB) = splitStemAndExtension(b)

        val stemCmp = compareRawNatural(stemA, stemB)
        if (stemCmp != 0) return stemCmp

        val extCmp = compareRawNatural(extA, extB)
        if (extCmp != 0) return extCmp

        return a.compareTo(b)
    }

    private fun splitStemAndExtension(path: String): Pair<String, String> {
        val lastSlash = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
        val lastDot = path.lastIndexOf('.')
        return if (lastDot > lastSlash + 1 && lastDot < path.lastIndex) {
            path.substring(0, lastDot) to path.substring(lastDot)
        } else {
            path to ""
        }
    }

    private fun compareRawNatural(a: String, b: String): Int {
        val lenA = a.length
        val lenB = b.length
        var ia = 0
        var ib = 0

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isAsciiDigit() && cb.isAsciiDigit()) {
                val startA = ia
                while (ia < lenA && a[ia].isAsciiDigit()) ia++
                val startB = ib
                while (ib < lenB && b[ib].isAsciiDigit()) ib++

                val numA = a.substring(startA, ia)
                val numB = b.substring(startB, ib)

                val cmp = compareNumericRuns(numA, numB)
                if (cmp != 0) return cmp
            } else {
                val la = ca.lowercaseChar()
                val lb = cb.lowercaseChar()
                if (la != lb) {
                    return la.compareTo(lb)
                }
                ia++
                ib++
            }
        }

        val lengthCmp = (lenA - ia).compareTo(lenB - ib)
        if (lengthCmp != 0) return lengthCmp

        // Stable tie-breaker when numeric values match (e.g. "01" vs "1" or case differences)
        return a.compareTo(b)
    }

    private fun compareNumericRuns(numA: String, numB: String): Int {
        val strippedA = numA.trimStart('0').ifEmpty { "0" }
        val strippedB = numB.trimStart('0').ifEmpty { "0" }
        if (strippedA.length != strippedB.length) {
            return strippedA.length.compareTo(strippedB.length)
        }
        val cmp = if (strippedA.length <= 18) {
            strippedA.toLong().compareTo(strippedB.toLong())
        } else {
            BigInteger(strippedA).compareTo(BigInteger(strippedB))
        }
        if (cmp != 0) return cmp
        return 0
    }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
}
