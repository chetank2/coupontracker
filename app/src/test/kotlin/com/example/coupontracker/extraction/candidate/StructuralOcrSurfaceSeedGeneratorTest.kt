package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ml.BoundedOcrSpatialSegmenter
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class StructuralOcrSurfaceSeedGeneratorTest {
    @Test
    fun `seed geometry is invariant to text and span order`() {
        val original = repeatedBodiesWithContinuations()
        val changedText = original.mapIndexed { index, span ->
            span.copy(text = "unrelated-$index")
        }

        val expected = generate(original).map { it.bounds }
        assertEquals(expected, generate(changedText).map { it.bounds })
        assertEquals(expected, generate(original.reversed()).map { it.bounds })
    }

    @Test
    fun `a uniquely aligned continuation extends only its matching base`() {
        val spans = repeatedBodiesWithContinuations()
        val components = raw(spans)
        val seeds = generate(spans)

        assertEquals(4, components.size)
        assertEquals(listOf(3, 3, 1, 1), components.map { it.spanIndexes.size }.sortedDescending())
        assertEquals(2, seeds.size)
        assertTrue(seeds[0].bounds.bottom > 245)
        assertTrue(seeds[1].bounds.bottom > 245)
        assertEquals(4, seeds[0].ocrSpanIds.size)
        assertEquals(4, seeds[1].ocrSpanIds.size)
    }

    @Test
    fun `ambiguous continuation is not assigned to either base`() {
        val spans = buildList {
            addAll(body(0, 20, 100, 200))
            addAll(body(3, 240, 100, 420))
            add(span(6, "fragment", 170, 230, 270, 245))
        }

        assertEquals(3, raw(spans).size)
        val seeds = generate(spans)

        assertEquals(2, seeds.size)
        assertTrue(seeds.all { it.ocrSpanIds.size == 3 })
        assertTrue(seeds.all { it.bounds.bottom < 230 })
    }

    @Test
    fun `standalone multi span chrome and singleton fragments create no seeds`() {
        val spans = listOf(
            span(0, "header", 20, 20, 300, 35),
            span(1, "subtitle", 20, 45, 280, 60),
            span(2, "navigation", 20, 70, 260, 85),
            span(3, "button", 120, 200, 180, 215)
        )

        assertTrue(generate(spans).isEmpty())
    }

    @Test
    fun `empty and degenerate spans create no seeds`() {
        assertTrue(generate(emptyList()).isEmpty())
        assertTrue(
            generate(listOf(OcrTextSpan("ignored", Rect(20, 20, 20, 20), 0.9f))).isEmpty()
        )
    }

    private fun repeatedBodiesWithContinuations(): List<OcrTextSpan> = buildList {
        addAll(body(0, 40, 100, 190))
        addAll(body(3, 310, 100, 460))
        add(span(6, "left action", 80, 230, 150, 245))
        add(span(7, "right action", 350, 230, 420, 245))
    }

    private fun body(startIndex: Int, left: Int, top: Int, right: Int) = listOf(
        span(startIndex, "first", left, top, right, top + 15),
        span(startIndex + 1, "second", left, top + 25, right, top + 40),
        span(startIndex + 2, "third", left, top + 50, right, top + 65)
    )

    private fun generate(spans: List<OcrTextSpan>) = StructuralOcrSurfaceSeedGenerator.generate(
        spans = spans,
        sourceWidth = 500,
        sourceHeight = 800,
        evidenceId = { index -> "evidence-$index" }
    )

    private fun raw(spans: List<OcrTextSpan>) = BoundedOcrSpatialSegmenter().rawComponents(
        sourceWidth = 500,
        sourceHeight = 800,
        spans = spans.mapIndexed { index, span ->
            BoundedOcrSpatialSegmenter.Span(
                index,
                span.text,
                span.boundingBox.left,
                span.boundingBox.top,
                span.boundingBox.right,
                span.boundingBox.bottom
            )
        }
    )

    private fun span(
        index: Int,
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ) = OcrTextSpan(text, Rect(left, top, right, bottom), 0.9f).also {
        require(index >= 0)
    }
}
