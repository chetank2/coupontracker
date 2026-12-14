package com.example.coupontracker.extraction.corpus

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.example.coupontracker.extraction.candidate.PixelBounds
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.roundToInt
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

internal data class OriginalCorpusSurface(
    val id: String,
    val bounds: PixelBounds,
    val completeness: String,
    val action: String
)

internal data class OriginalCorpusCase(
    val catalogNumber: Int,
    val file: String,
    val sha256: String,
    val width: Int,
    val height: Int,
    val surfaces: List<OriginalCorpusSurface>
)

internal data class MetamorphicSpec(
    val id: String,
    val catalogNumber: Int,
    val transform: String,
    val factor: Double? = null,
    val top: Int = 0,
    val bottom: Int = 0,
    val zone: String? = null,
    val seed: Int? = null
)

internal data class GeneratedMetamorphicFixture(
    val spec: MetamorphicSpec,
    val original: OriginalCorpusCase,
    val originalFile: File,
    val derivativeFile: File,
    val bitmap: Bitmap,
    val derivativeWidth: Int,
    val derivativeHeight: Int,
    val surfaces: List<OriginalCorpusSurface>
)

// Recycled Robolectric bitmaps can still retain pixel storage while referenced.
internal data class MetamorphicReportEntry(
    val spec: MetamorphicSpec,
    val original: OriginalCorpusCase,
    val originalFile: File,
    val derivativeFile: File,
    val derivativeWidth: Int,
    val derivativeHeight: Int,
    val surfaces: List<OriginalCorpusSurface>
)

internal fun GeneratedMetamorphicFixture.reportEntry() = MetamorphicReportEntry(
    spec, original, originalFile, derivativeFile, derivativeWidth, derivativeHeight, surfaces
)

internal fun fileDigest(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.forEachBlock { bytes, count -> digest.update(bytes, 0, count) }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal data class MetamorphicFixtureReport(
    val originals: Set<File>,
    val derivatives: List<File>
)

/** Test-only, value-agnostic bitmap derivatives for the checked-in original corpus. */
internal class OriginalCorpusMetamorphicFixtureFactory(
    private val corpusRoot: File,
    private val outputRoot: File
) {
    fun generate(original: OriginalCorpusCase, spec: MetamorphicSpec): GeneratedMetamorphicFixture {
        val originalFile = File(corpusRoot, original.file)
        val source = requireNotNull(BitmapFactory.decodeFile(originalFile.absolutePath)) {
            "Cannot decode original corpus file ${original.file}"
        }
        require(source.width == original.width && source.height == original.height) {
            "Oracle dimensions do not match ${original.file}"
        }
        val transformed = when (spec.transform) {
            "SCALE" -> scale(source, original.surfaces, requireNotNull(spec.factor))
            "ROTATE_90" -> rotate90(source, original.surfaces)
            "ADD_CHROME" -> addChrome(source, original.surfaces, spec.top, spec.bottom)
            "REORDER_CARDS" -> reorderCards(source, original.surfaces)
            "ADD_NEIGHBOR" -> addNeighbor(source, original.surfaces)
            "REPLACE_BACKGROUND" -> replaceBackground(source, original.surfaces, spec.zone)
            "ADD_PARTIAL_NEIGHBOR" -> addPartialNeighbor(source, original.surfaces)
            "CONTRAST" -> contrast(source, original.surfaces, requireNotNull(spec.factor).toFloat())
            "MODAL_OVERLAY" -> modalOverlay(source, original.surfaces)
            "CAROUSEL_CLIP" -> carouselClip(source, original.surfaces)
            "SEED_PERTURBATION" -> seedPerturbation(source, original.surfaces, requireNotNull(spec.seed))
            else -> error("Unknown metamorphic transform ${spec.transform}")
        }
        source.recycle()
        outputRoot.mkdirs()
        val output = File(outputRoot, "metamorphic-${spec.id}.png")
        FileOutputStream(output).use { stream ->
            check(transformed.first.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
        return GeneratedMetamorphicFixture(
            spec,
            original,
            originalFile,
            output,
            transformed.first,
            transformed.first.width,
            transformed.first.height,
            transformed.second
        )
    }

    fun report(fixtures: List<MetamorphicReportEntry>) = MetamorphicFixtureReport(
        originals = fixtures.mapTo(linkedSetOf(), MetamorphicReportEntry::originalFile),
        derivatives = fixtures.map(MetamorphicReportEntry::derivativeFile)
    )

    fun writeDeviceManifest(fixtures: List<MetamorphicReportEntry>, destination: File) {
        fun surfaceJson(surface: OriginalCorpusSurface, width: Int, height: Int) = JSONObject()
            .put("id", surface.id)
            .put("completeness", surface.completeness)
            .put("action", surface.action)
            .put("pixelBounds", JSONArray(listOf(
                surface.bounds.left,
                surface.bounds.top,
                surface.bounds.right,
                surface.bounds.bottom
            )))
            .put("normalizedBounds", JSONArray(listOf(
                surface.bounds.left.toDouble() / width,
                surface.bounds.top.toDouble() / height,
                surface.bounds.right.toDouble() / width,
                surface.bounds.bottom.toDouble() / height
            )))

        val originals = fixtures.distinctBy { it.original.catalogNumber }.map { fixture ->
            JSONObject()
                .put("id", "original-${fixture.original.catalogNumber}")
                .put("catalogNumber", fixture.original.catalogNumber)
                .put("file", fixture.original.file)
                .put("sha256", fixture.original.sha256)
                .put("width", fixture.original.width)
                .put("height", fixture.original.height)
                .put("surfaces", JSONArray(fixture.original.surfaces.map {
                    surfaceJson(it, fixture.original.width, fixture.original.height)
                }))
        }
        val derivatives = fixtures.map { fixture ->
            JSONObject()
                .put("id", fixture.spec.id)
                .put("originalCatalogNumber", fixture.original.catalogNumber)
                .put("file", fixture.derivativeFile.name)
                .put("sha256", fileDigest(fixture.derivativeFile))
                .put("width", fixture.derivativeWidth)
                .put("height", fixture.derivativeHeight)
                .put("transform", fixture.spec.transform)
                .put("invariants", JSONArray(invariantsFor(fixture.spec.transform)))
                .put("surfaces", JSONArray(fixture.surfaces.map {
                    surfaceJson(it, fixture.derivativeWidth, fixture.derivativeHeight)
                }))
        }
        destination.writeText(
            JSONObject()
                .put("schemaVersion", 1)
                .put("originals", JSONArray(originals))
                .put("derivatives", JSONArray(derivatives))
                .toString(2)
        )
    }

    private fun invariantsFor(transform: String): List<String> = buildList {
        add("ZERO_UNSAFE_WRITES")
        when (transform) {
            "SCALE", "ROTATE_90", "ADD_CHROME", "CONTRAST", "SEED_PERTURBATION" -> {
                add("OWNED_FIELD_STABILITY")
                add("OWNERSHIP_STABILITY")
            }
            "REPLACE_BACKGROUND" -> {
                add("OWNED_FIELD_STABILITY")
                add("BACKGROUND_FIELD_ISOLATION")
            }
            "REORDER_CARDS" -> add("FIELD_SET_STABILITY")
            "ADD_NEIGHBOR" -> {
                add("ORIGINAL_FIELD_SUBSET")
                add("CROSS_CARD_ISOLATION")
            }
            "ADD_PARTIAL_NEIGHBOR", "CAROUSEL_CLIP" -> add("PARTIAL_EXCLUSION")
            "MODAL_OVERLAY" -> add("MODAL_TRANSFER_REQUIRES_PROOF")
        }
    }

    private fun scale(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>,
        factor: Double
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        require(factor > 0.0)
        val width = (source.width * factor).roundToInt().coerceAtLeast(1)
        val height = (source.height * factor).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true) to surfaces.map { surface ->
            surface.copy(bounds = surface.bounds.scale(factor, factor))
        }
    }

    private fun rotate90(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val matrix = Matrix().apply { postRotate(90f) }
        val bitmap = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        return bitmap to surfaces.map { surface ->
            val b = surface.bounds
            surface.copy(bounds = PixelBounds(source.height - b.bottom, b.left, source.height - b.top, b.right))
        }
    }

    private fun addChrome(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>,
        top: Int,
        bottom: Int
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        require(top >= 0 && bottom >= 0 && top + bottom > 0)
        val bitmap = Bitmap.createBitmap(source.width, source.height + top + bottom, source.configOrDefault())
        Canvas(bitmap).apply {
            drawColor(Color.rgb(24, 24, 24))
            drawBitmap(source, 0f, top.toFloat(), null)
        }
        return bitmap to surfaces.map { it.copy(bounds = it.bounds.translate(0, top)) }
    }

    private fun reorderCards(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val complete = surfaces.filter { it.completeness == "COMPLETE" }.take(2)
        require(complete.size == 2) { "Card reorder requires two complete oracle surfaces" }
        val bitmap = source.copy(source.configOrDefault(), true)
        val firstCrop = source.crop(complete[0].bounds)
        val secondCrop = source.crop(complete[1].bounds)
        Canvas(bitmap).apply {
            drawBitmap(secondCrop, null, complete[0].bounds.toRect(), null)
            drawBitmap(firstCrop, null, complete[1].bounds.toRect(), null)
        }
        firstCrop.recycle()
        secondCrop.recycle()
        val remapped = surfaces.map { surface ->
            when (surface.id) {
                complete[0].id -> surface.copy(id = complete[1].id)
                complete[1].id -> surface.copy(id = complete[0].id)
                else -> surface
            }
        }
        return bitmap to remapped
    }

    private fun addNeighbor(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val target = surfaces.firstComplete()
        val gap = 24
        val bitmap = Bitmap.createBitmap(source.width + target.bounds.width + gap, source.height, source.configOrDefault())
        val neighborBounds = PixelBounds(
            source.width + gap,
            target.bounds.top,
            source.width + gap + target.bounds.width,
            target.bounds.bottom
        )
        val crop = source.crop(target.bounds)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(32, 32, 32))
            drawBitmap(source, 0f, 0f, null)
            drawBitmap(crop, null, neighborBounds.toRect(), null)
        }
        crop.recycle()
        return bitmap to (surfaces + target.copy(id = "${target.id}-neighbor", bounds = neighborBounds))
    }

    private fun replaceBackground(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>,
        zone: String?
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val target = surfaces.firstComplete().bounds
        val bitmap = source.copy(source.configOrDefault(), true)
        val patch = when (zone) {
            "TOP" -> Rect(0, 0, source.width, target.top.coerceAtLeast(1))
            "BOTTOM" -> Rect(0, target.bottom.coerceAtMost(source.height - 1), source.width, source.height)
            else -> error("Background replacement requires TOP or BOTTOM zone")
        }
        Canvas(bitmap).drawRect(patch, Paint().apply { color = Color.rgb(18, 72, 126) })
        return bitmap to surfaces
    }

    private fun addPartialNeighbor(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val target = surfaces.firstComplete()
        val visibleHeight = minOf(320, target.bounds.height / 3).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(source.width, source.height + visibleHeight, source.configOrDefault())
        val partialBounds = PixelBounds(target.bounds.left, source.height, target.bounds.right, source.height + visibleHeight)
        val crop = source.crop(target.bounds)
        Canvas(bitmap).apply {
            drawColor(Color.BLACK)
            drawBitmap(source, 0f, 0f, null)
            drawBitmap(crop, null, partialBounds.toRect(), null)
        }
        crop.recycle()
        return bitmap to (surfaces + target.copy(
            id = "${target.id}-partial-neighbor",
            bounds = partialBounds,
            completeness = "PARTIAL",
            action = "IGNORE"
        ))
    }

    private fun contrast(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>,
        factor: Float
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        require(factor > 0f)
        val bitmap = Bitmap.createBitmap(source.width, source.height, source.configOrDefault())
        val offset = 128f * (1f - factor)
        val matrix = ColorMatrix(floatArrayOf(
            factor, 0f, 0f, 0f, offset,
            0f, factor, 0f, 0f, offset,
            0f, 0f, factor, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        ))
        Canvas(bitmap).drawBitmap(source, 0f, 0f, Paint().apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        })
        return bitmap to surfaces
    }

    private fun modalOverlay(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val target = surfaces.firstComplete()
        val crop = source.crop(target.bounds)
        val left = (source.width - target.bounds.width) / 2
        val top = (source.height - target.bounds.height) / 2
        val modalBounds = PixelBounds(left, top, left + target.bounds.width, top + target.bounds.height)
        val bitmap = Bitmap.createBitmap(source.width, source.height, source.configOrDefault())
        Canvas(bitmap).apply {
            drawBitmap(source, 0f, 0f, Paint().apply { alpha = 90 })
            drawBitmap(crop, left.toFloat(), top.toFloat(), null)
        }
        crop.recycle()
        return bitmap to (surfaces + target.copy(id = "${target.id}-modal", bounds = modalBounds))
    }

    private fun carouselClip(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val target = surfaces.firstComplete()
        val crop = source.crop(target.bounds)
        val clip = (crop.width * 0.15).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(crop, clip, 0, crop.width - (clip * 2), crop.height)
        crop.recycle()
        return bitmap to listOf(
            target.copy(
                id = "${target.id}-carousel-clipped",
                bounds = PixelBounds(0, 0, bitmap.width, bitmap.height),
                completeness = "PARTIAL",
                action = "IGNORE"
            )
        )
    }

    private fun seedPerturbation(
        source: Bitmap,
        surfaces: List<OriginalCorpusSurface>,
        seed: Int
    ): Pair<Bitmap, List<OriginalCorpusSurface>> {
        val random = Random(seed)
        val dx = random.nextInt(8, 33)
        val dy = random.nextInt(8, 33)
        val bitmap = Bitmap.createBitmap(source.width + dx * 2, source.height + dy * 2, source.configOrDefault())
        Canvas(bitmap).apply {
            drawColor(Color.rgb(20, 20, 20))
            drawBitmap(source, dx.toFloat(), dy.toFloat(), null)
        }
        return bitmap to surfaces.map { it.copy(bounds = it.bounds.translate(dx, dy)) }
    }

    private fun List<OriginalCorpusSurface>.firstComplete(): OriginalCorpusSurface =
        firstOrNull { it.completeness == "COMPLETE" && it.action == "EXTRACT" }
            ?: error("Transform requires a complete extractable oracle surface")

    private fun Bitmap.crop(bounds: PixelBounds): Bitmap =
        Bitmap.createBitmap(this, bounds.left, bounds.top, bounds.width, bounds.height)

    private fun Bitmap.configOrDefault(): Bitmap.Config = config ?: Bitmap.Config.ARGB_8888

    private fun PixelBounds.scale(x: Double, y: Double) = PixelBounds(
        (left * x).roundToInt(),
        (top * y).roundToInt(),
        (right * x).roundToInt().coerceAtLeast((left * x).roundToInt() + 1),
        (bottom * y).roundToInt().coerceAtLeast((top * y).roundToInt() + 1)
    )

    private fun PixelBounds.translate(dx: Int, dy: Int) =
        PixelBounds(left + dx, top + dy, right + dx, bottom + dy)

    private fun PixelBounds.toRect() = Rect(left, top, right, bottom)
}

internal object OriginalCorpusMetamorphicManifest {
    fun readOracle(file: File): List<OriginalCorpusCase> {
        val root = JSONObject(file.readText())
        val cases = root.getJSONArray("cases")
        return (0 until cases.length()).map { index ->
            val item = cases.getJSONObject(index)
            val surfaces = item.getJSONArray("surfaces")
            OriginalCorpusCase(
                catalogNumber = item.getInt("catalogNumber"),
                file = item.getString("file"),
                sha256 = item.getString("sha256"),
                width = item.getInt("sourceWidth"),
                height = item.getInt("sourceHeight"),
                surfaces = (0 until surfaces.length()).map { surfaceIndex ->
                    val surface = surfaces.getJSONObject(surfaceIndex)
                    val bounds = surface.getJSONArray("pixelBounds")
                    OriginalCorpusSurface(
                        id = surface.getString("id"),
                        bounds = PixelBounds(bounds.getInt(0), bounds.getInt(1), bounds.getInt(2), bounds.getInt(3)),
                        completeness = surface.getString("completeness"),
                        action = surface.getString("action")
                    )
                }
            )
        }
    }

    fun readSpecs(text: String): List<MetamorphicSpec> {
        val root = JSONObject(text)
        val cases = root.getJSONArray("cases")
        return (0 until cases.length()).map { index ->
            val item = cases.getJSONObject(index)
            MetamorphicSpec(
                id = item.getString("id"),
                catalogNumber = item.getInt("catalogNumber"),
                transform = item.getString("transform"),
                factor = item.optDouble("factor").takeUnless(Double::isNaN),
                top = item.optInt("top"),
                bottom = item.optInt("bottom"),
                zone = item.optString("zone").takeIf(String::isNotBlank),
                seed = item.optInt("seed").takeIf { item.has("seed") }
            )
        }
    }
}
