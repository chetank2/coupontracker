package com.example.couponprototype

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RgbMedianHistogramTest {
    @Test fun upperMedianIgnoresAlphaAndRetainsRepeatedSamples() {
        val colors = RgbMedianHistogram()
        assertNull(colors.median())
        colors.add(0xff00ff00.toInt())
        colors.add(0x00ff00ff)
        assertEquals(0xffffff, colors.median())
        colors.add(0x80ff00ff.toInt())
        assertEquals(0xff00ff, colors.median())
    }

    @Test fun matchesChannelSortOnRandomAndLowDiversityRings() {
        val random = Random(721)
        for (length in listOf(1, 2, 3, 4, 255, 256, 257, 4096, 4097)) {
            for (palette in listOf(2, 16, length)) {
                val samples = IntArray(palette) { random.nextInt() }
                val ring = IntArray(length) { samples.random(random) }
                val histogram = RgbMedianHistogram()
                ring.forEach(histogram::add)
                fun channel(shift: Int) = ring.map { (it ushr shift) and 255 }.sorted()[length / 2]
                assertEquals((channel(16) shl 16) or (channel(8) shl 8) or channel(0), histogram.median())
            }
        }
    }
}
