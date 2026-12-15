package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoughLayoutEdgeMarkersTest {
    private fun image(w: Int, h: Int, vararg cards: PixelBounds): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
            val canvas = Canvas(this)
            val fill = Paint().apply { color = Color.WHITE }
            for (b in cards) canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), fill)
        }

    @Test fun labelsMoveWithTheCardAndStayOutsideTheScreenshot() {
        for ((w, h) in listOf(500 to 1000, 1000 to 500)) {
            for (top in listOf(10, 30, 55)) {
                val b = PixelBounds(w / 5, h * top / 100, w * 4 / 5, h * (top + 35) / 100)
                val source = image(w, h, b)
                val original = source.copy(Bitmap.Config.ARGB_8888, false)
                val frame = requireNotNull(RoughLayoutFrame.create(source, 384))
                frame.use {
                    assertEquals(384, frame.maxImageEdge)
                    assertEquals(RoughLayoutEdgeMarkers(listOf(20, 80), listOf(top, top + 35)), frame.markers)
                    val c = frame.transform.content
                    assertEquals(w.toDouble() / h, c.width.toDouble() / c.height, 0.01)
                    val expected = Bitmap.createScaledBitmap(source, c.width, c.height, true)
                    val inner = Bitmap.createBitmap(frame.bitmap, c.left, c.top, c.width, c.height)
                    assertTrue(expected.sameAs(inner))
                    assertTrue((0 until c.top).any { y ->
                        (c.left until c.right).any { x -> frame.bitmap.getPixel(x, y) == Color.BLACK }
                    })
                    expected.recycle()
                    inner.recycle()
                }
                assertTrue(frame.bitmap.isRecycled)
                assertTrue(source.sameAs(original))
                original.recycle()
                source.recycle()
            }
        }
    }

    @Test fun closeGridSeparatorsRetainDistinctTicksOnOppositeMargins() {
        val cards = listOf(100, 510).flatMap { top ->
            listOf(50, 520).map { left -> PixelBounds(left, top, left + 430, top + 390) }
        }
        val source = image(1000, 1000, *cards.toTypedArray())
        val expected = RoughLayoutEdgeMarkers(listOf(5, 48, 52, 95), listOf(10, 49, 51, 90))
        repeat(2) {
            requireNotNull(RoughLayoutFrame.create(source, 384)).use { frame ->
                assertEquals(expected, frame.markers)
                val c = frame.transform.content
                for (x in listOf(c.left - 2, c.right + 2)) {
                    assertTrue((c.top + c.height * 48 / 100..c.top + c.height * 52 / 100).any {
                        frame.bitmap.getPixel(x, it) == Color.BLACK
                    })
                }
            }
        }
        source.recycle()
    }

    @Test fun popupAndEnclosingPanelKeepSeparateEdges() {
        val source = image(500, 1000, PixelBounds(50, 150, 450, 750))
        Canvas(source).drawRect(100f, 300f, 400f, 550f, Paint().apply { color = Color.GRAY })
        requireNotNull(RoughLayoutFrame.create(source, 384)).use { frame ->
            assertEquals(RoughLayoutEdgeMarkers(listOf(10, 20, 80, 90), listOf(15, 30, 55, 75)), frame.markers)
        }
        source.recycle()
    }

    @Test fun repeatedFormRowsHaveBoundedChoicesAndAnEmptyAnswerStaysEmpty() {
        val rows = (1..8).map { PixelBounds(60, it * 100, 440, it * 100 + 50) }
        val source = image(500, 1000, *rows.toTypedArray())
        requireNotNull(RoughLayoutFrame.create(source, 384)).use { frame ->
            val markers = requireNotNull(frame.markers)
            assertEquals(8, markers.y.distinct().size)
            assertTrue(RoughLayoutSeedJsonParser().parse("""{"v":2,"s":[]}""", markers).seeds.isEmpty())
        }
        source.recycle()
    }

    @Test fun flatSmallSparseOrClippedInputsHaveNoInventedAxis() {
        for (source in listOf(
            image(400, 800), image(1, 400), image(400, 1),
            image(400, 800, PixelBounds(0, 0, 400, 200)),
            image(400, 800, PixelBounds(100, 0, 300, 400))
        )) {
            assertNull(RoughLayoutFrame.create(source, 384))
            assertFalse(source.isRecycled)
            source.recycle()
        }
    }
}
