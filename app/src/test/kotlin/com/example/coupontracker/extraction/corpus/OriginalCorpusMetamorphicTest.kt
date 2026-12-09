package com.example.coupontracker.extraction.corpus

import android.graphics.BitmapFactory
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.candidate.CouponEnclosureCompletenessPolicy
import com.example.coupontracker.extraction.candidate.DirectGeometryMeasurement
import com.example.coupontracker.extraction.candidate.FullSurfaceClosure
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.example.coupontracker.extraction.candidate.RegionProposal
import com.example.coupontracker.extraction.candidate.RegionProposalSource
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OriginalCorpusMetamorphicTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `generic derivatives preserve declared ownership geometry and remain separate artifacts`() {
        val repo = repositoryRoot()
        val oracle = OriginalCorpusMetamorphicManifest.readOracle(
            File(repo, "app/src/androidTest/assets/oracle/original_coupon_corpus.json")
        ).associateBy(OriginalCorpusCase::catalogNumber)
        val specs = OriginalCorpusMetamorphicManifest.readSpecs(
            requireNotNull(javaClass.classLoader?.getResourceAsStream(
                "corpus/original_corpus_metamorphic_cases.json"
            )).bufferedReader().use { it.readText() }
        )
        val requestedOutput = System.getenv(OUTPUT_ENV)?.takeIf(String::isNotBlank)
        val output = requestedOutput?.let(::File)?.apply {
            check(mkdirs() || isDirectory) { "Cannot create metamorphic output directory: $this" }
        } ?: temporary.newFolder("derivatives")
        val factory = OriginalCorpusMetamorphicFixtureFactory(File(repo, "Coupons "), output)
        val generated = mutableListOf<GeneratedMetamorphicFixture>()

        try {
            specs.forEach { spec ->
                val fixture = factory.generate(requireNotNull(oracle[spec.catalogNumber]), spec)
                generated += fixture
                try {
                    assertTrue(fixture.derivativeFile.isFile)
                    assertTrue(fixture.derivativeFile.toPath().startsWith(output.toPath()))
                    assertFalse(fixture.originalFile.toPath().startsWith(output.toPath()))
                    assertEquals(fixture.original.sha256, fileDigest(fixture.originalFile))
                    assertEquals(fixture.bitmap.width, BitmapFactory.decodeFile(fixture.derivativeFile.path).useWidth())
                    assertTrue(fixture.surfaces.all { it.bounds.within(fixture.bitmap.width, fixture.bitmap.height) })
                    assertTransformInvariant(fixture, factory)
                } finally {
                    fixture.bitmap.recycle()
                }
            }

            val report = factory.report(generated)
            assertEquals(specs.map { it.catalogNumber }.toSet().size, report.originals.size)
            assertEquals(specs.size, report.derivatives.size)
            assertTrue(report.originals.none { it.toPath().startsWith(output.toPath()) })
            assertTrue(report.derivatives.all { it.toPath().startsWith(output.toPath()) })
            val deviceManifest = File(output, "device-manifest.json")
            factory.writeDeviceManifest(generated, deviceManifest)
            val manifestJson = org.json.JSONObject(deviceManifest.readText())
            assertEquals(report.originals.size, manifestJson.getJSONArray("originals").length())
            assertEquals(report.derivatives.size, manifestJson.getJSONArray("derivatives").length())
        } finally {
            generated.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        }
    }

    private fun assertTransformInvariant(
        fixture: GeneratedMetamorphicFixture,
        factory: OriginalCorpusMetamorphicFixtureFactory
    ) {
        val originalTarget = fixture.original.surfaces.firstOrNull {
            it.completeness == "COMPLETE" && it.action == "EXTRACT"
        }
        when (fixture.spec.transform) {
            "SCALE" -> {
                assertEquals(fixture.original.surfaces.size, fixture.surfaces.size)
                val before = requireNotNull(originalTarget).bounds.normalized(
                    fixture.original.width,
                    fixture.original.height
                )
                val after = fixture.surfaces.first { it.id == originalTarget.id }.bounds.normalized(
                    fixture.bitmap.width,
                    fixture.bitmap.height
                )
                assertEquals(before.left, after.left, 0.002)
                assertEquals(before.top, after.top, 0.002)
                assertEquals(before.right, after.right, 0.002)
                assertEquals(before.bottom, after.bottom, 0.002)
            }
            "ROTATE_90" -> {
                val before = requireNotNull(originalTarget).bounds
                val after = fixture.surfaces.first { it.id == originalTarget.id }.bounds
                assertEquals(PixelBounds(
                    fixture.original.height - before.bottom,
                    before.left,
                    fixture.original.height - before.top,
                    before.right
                ), after)
            }
            "ADD_CHROME" -> {
                val before = requireNotNull(originalTarget).bounds
                val after = fixture.surfaces.first { it.id == originalTarget.id }.bounds
                assertEquals(PixelBounds(before.left, before.top + fixture.spec.top, before.right, before.bottom + fixture.spec.top), after)
            }
            "CONTRAST" -> {
                assertEquals(fixture.original.surfaces, fixture.surfaces)
            }
            "REORDER_CARDS" -> {
                assertEquals(fixture.original.surfaces.size, fixture.surfaces.size)
                assertEquals(
                    fixture.original.surfaces.map { it.bounds }.toSet(),
                    fixture.surfaces.map { it.bounds }.toSet()
                )
                assertNotEquals(
                    fixture.original.surfaces.associate { it.id to it.bounds },
                    fixture.surfaces.associate { it.id to it.bounds }
                )
            }
            "ADD_NEIGHBOR" -> assertEquals(fixture.original.surfaces.size + 1, fixture.surfaces.size)
            "REPLACE_BACKGROUND" -> {
                val target = requireNotNull(originalTarget)
                assertEquals(
                    regionDigest(fixture.originalFile, target.bounds),
                    regionDigest(fixture.derivativeFile, target.bounds)
                )
            }
            "ADD_PARTIAL_NEIGHBOR" -> {
                val partial = fixture.surfaces.last()
                assertEquals("PARTIAL", partial.completeness)
                assertEquals("IGNORE", partial.action)
                assertEquals(
                    CandidateCompleteness.PARTIAL_BOTTOM,
                    CouponEnclosureCompletenessPolicy.classify(
                        measured(partial.bounds),
                        PixelBounds(0, 0, fixture.bitmap.width, fixture.bitmap.height),
                        PixelBounds(0, 0, fixture.bitmap.width, fixture.bitmap.height)
                    )
                )
            }
            "MODAL_OVERLAY" -> {
                val modal = fixture.surfaces.last()
                assertEquals(
                    CandidateCompleteness.COMPLETE,
                    CouponEnclosureCompletenessPolicy.classify(
                        measured(modal.bounds, RegionProposalSource.MODAL_FOREGROUND),
                        PixelBounds(0, 0, fixture.bitmap.width, fixture.bitmap.height),
                        PixelBounds(0, 0, fixture.bitmap.width, fixture.bitmap.height)
                    )
                )
            }
            "CAROUSEL_CLIP" -> {
                val clipped = fixture.surfaces.single()
                assertEquals("PARTIAL", clipped.completeness)
                assertNotEquals(
                    CandidateCompleteness.COMPLETE,
                    CouponEnclosureCompletenessPolicy.classify(
                        measured(clipped.bounds),
                        PixelBounds(0, 0, fixture.bitmap.width, fixture.bitmap.height),
                        PixelBounds(0, 0, fixture.bitmap.width, fixture.bitmap.height)
                    )
                )
            }
            "SEED_PERTURBATION" -> {
                val repeated = factory.generate(fixture.original, fixture.spec.copy(id = "seed-repeat"))
                val changed = factory.generate(
                    fixture.original,
                    fixture.spec.copy(id = "seed-changed", seed = requireNotNull(fixture.spec.seed) + 1)
                )
                try {
                    assertEquals(fixture.surfaces.map { it.bounds }, repeated.surfaces.map { it.bounds })
                    assertNotEquals(fixture.surfaces.map { it.bounds }, changed.surfaces.map { it.bounds })
                } finally {
                    repeated.bitmap.recycle()
                    changed.bitmap.recycle()
                }
            }
        }
    }

    private fun measured(
        bounds: PixelBounds,
        source: RegionProposalSource = RegionProposalSource.VISUAL_SURFACE
    ) = RegionProposal(
        proposalId = "metamorphic",
        source = source,
        bounds = bounds,
        regionType = if (source == RegionProposalSource.MODAL_FOREGROUND) {
            CandidateRegionType.MODAL
        } else CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 1.0,
        boundaryProvenance = setOf(source.name),
        boundarySupported = true,
        directMeasurement = DirectGeometryMeasurement(
            source,
            bounds,
            "TEST_METAMORPHIC_TRANSFORM",
            FullSurfaceClosure.FULL_SURFACE
        )
    )

    private fun regionDigest(file: File, bounds: PixelBounds): String {
        val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path))
        return try {
            val pixels = IntArray(bounds.width * bounds.height)
            bitmap.getPixels(pixels, 0, bounds.width, bounds.left, bounds.top, bounds.width, bounds.height)
            val bytes = ByteBuffer.allocate(pixels.size * Int.SIZE_BYTES)
            pixels.forEach(bytes::putInt)
            MessageDigest.getInstance("SHA-256")
                .digest(bytes.array())
                .joinToString("") { "%02x".format(it) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun fileDigest(file: File): String = MessageDigest.getInstance("SHA-256")
        .digest(file.readBytes())
        .joinToString("") { "%02x".format(it) }

    private fun repositoryRoot(): File = generateSequence(
        File(requireNotNull(System.getProperty("user.dir")))
    ) {
        it.parentFile
    }.first { File(it, "app/src/androidTest/assets/oracle/original_coupon_corpus.json").isFile }

    private fun PixelBounds.within(width: Int, height: Int): Boolean =
        left >= 0 && top >= 0 && right <= width && bottom <= height

    private fun android.graphics.Bitmap.useWidth(): Int = try {
        width
    } finally {
        recycle()
    }

    private companion object {
        const val OUTPUT_ENV = "COUPON_METAMORPHIC_OUTPUT"
    }
}
