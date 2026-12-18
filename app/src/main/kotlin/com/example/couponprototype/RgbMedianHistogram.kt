package com.example.couponprototype

/** One ring of RGB samples. Alpha is irrelevant, and repeated pixels count each time. */
internal class RgbMedianHistogram {
    private val red = IntArray(256)
    private val green = IntArray(256)
    private val blue = IntArray(256)
    private var size = 0

    fun add(color: Int) {
        red[(color ushr 16) and 0xff]++
        green[(color ushr 8) and 0xff]++
        blue[color and 0xff]++
        size++
    }

    fun median(): Int? {
        if (size == 0) return null
        return (upperMedian(red) shl 16) or (upperMedian(green) shl 8) or upperMedian(blue)
    }

    // Same rank as sorted()[size / 2], including even sample counts.
    private fun upperMedian(counts: IntArray): Int {
        var rank = size / 2
        for (value in counts.indices) {
            rank -= counts[value]
            if (rank < 0) return value
        }
        error("Missing median in a nonempty channel")
    }
}
