package com.example.coupontracker.data.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.room.withTransaction
import com.example.coupontracker.data.local.*
import com.example.coupontracker.domain.processing.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CouponMediaInput(val uri: Uri, val sourceType: SourceType)
data class CouponIntakeSubmission(val batchId: String, val itemCount: Int, val readyItemCount: Int, val failedItemCount: Int)

@Singleton
class CouponMediaIntakeOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: CouponDatabase,
    private val intakeDao: CouponIntakeDao,
    private val processingCoordinator: CouponProcessingCoordinator,
    private val modeProvider: CandidatePipelineModeProvider
) {
    suspend fun getPrepared(batchId: String): ClaimedCouponIntakeBatch? {
        val batch = recoverStagingIfNeeded(batchId) ?: return null
        return ClaimedCouponIntakeBatch(batch, intakeDao.getItems(batchId))
    }

    private suspend fun recoverStagingIfNeeded(batchId: String): CouponIntakeBatch? {
        val current = intakeDao.getBatch(batchId) ?: return null
        if (current.status == "STAGING") resumeStaging(batchId)
        return intakeDao.getBatch(batchId)
    }
    suspend fun prepare(inputs: List<CouponMediaInput>): CouponIntakeSubmission {
        require(inputs.isNotEmpty()) { "Intake requires at least one source" }
        val batchId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        database.withTransaction {
            intakeDao.insertBatch(CouponIntakeBatch(batchId, inputs.first().sourceType.name, "STAGING", inputs.size, createdAt = now))
            inputs.forEachIndexed { ordinal, input ->
                intakeDao.insertItem(
                    CouponIntakeItem(
                        batchId, UUID.randomUUID().toString(), ordinal * MAX_PDF_PAGES,
                        input.uri.toString(), mediaKind = "UNKNOWN",
                        sourceType = input.sourceType.name, createdAt = now
                    )
                )
            }
        }
        resumeStaging(batchId, now)
        val items = intakeDao.getItems(batchId)
        val ready = items.count { it.status == "READY" }
        val failed = items.count { it.status == "FAILED" }
        return CouponIntakeSubmission(batchId, items.size, ready, failed)
    }

    suspend fun resumeStaging(batchId: String, now: Long = System.currentTimeMillis()): Boolean {
        val token = UUID.randomUUID().toString()
        if (intakeDao.claimStagingCas(batchId, token, now, now + CLAIM_LEASE_MS) != 1) return false
        intakeDao.getItems(batchId).filter { it.status == "STAGING" }.forEach { descriptor ->
            val input = CouponMediaInput(Uri.parse(descriptor.originalUri), SourceType.valueOf(descriptor.sourceType))
            val staged = withContext(Dispatchers.IO) {
                runCatching { stageInput(batchId, input, descriptor.ordinal, descriptor.createdAt, descriptor.itemId) }
                    .getOrElse { listOf(failedItem(batchId, input, descriptor.ordinal, descriptor.createdAt, failureCode(it), descriptor.itemId)) }
            }
            database.withTransaction {
                val mutationNow = System.currentTimeMillis()
                if (intakeDao.ownedCount(batchId, token, mutationNow) != 1) return@withTransaction
                val first = staged.first()
                if (first.status == "READY") {
                    check(intakeDao.readyOwned(batchId, descriptor.itemId, requireNotNull(first.durableUri), requireNotNull(first.mimeType), first.mediaKind, first.sourceType, token, mutationNow) == 1)
                } else {
                    check(intakeDao.failItemOwned(batchId, descriptor.itemId, first.failureCode ?: "STAGING_FAILED", token, mutationNow) == 1)
                }
                staged.drop(1).forEach { item -> intakeDao.insertItem(item) }
            }
        }
        val items = intakeDao.getItems(batchId)
        val ready = items.count { it.status == "READY" }
        val failed = items.count { it.status == "FAILED" }
        val state = when { ready == 0 -> "FAILED"; failed > 0 -> "PARTIAL_FAILURE"; else -> "READY" }
        val settleNow = System.currentTimeMillis()
        return intakeDao.settleOwned(batchId, token, "STAGING", state, items.size, ready, failed, settleNow, if (ready == 0) settleNow else null) == 1
    }

    suspend fun claimOnce(batchId: String, now: Long = System.currentTimeMillis()): ClaimedCouponIntakeBatch? {
        val token = UUID.randomUUID().toString()
        return database.withTransaction {
            if (intakeDao.claimCas(batchId, token, now, now + CLAIM_LEASE_MS) != 1) return@withTransaction null
            ClaimedCouponIntakeBatch(requireNotNull(intakeDao.getBatch(batchId)), intakeDao.getItems(batchId))
        }
    }

    suspend fun processClaimed(batchId: String): List<CouponProcessingResult> {
        recoverStagingIfNeeded(batchId)
        val claimed = claimOnce(batchId) ?: return emptyList()
        val token = requireNotNull(claimed.batch.claimToken)
        val results = mutableListOf<CouponProcessingResult>()
        claimed.items.filter { it.status in setOf("READY", "SUBMITTED") }.forEach { item ->
            val durableUri = item.durableUri ?: return@forEach
            runCatching {
                processingCoordinator.start(
                    CouponProcessingRequest(
                        Uri.parse(durableUri),
                        SourceType.valueOf(item.sourceType),
                        modeProvider.current(),
                        item.idempotencyKey
                    )
                )
            }.onSuccess { result ->
                val linked = intakeDao.linkSessionOwned(
                    batchId, item.itemId, result.sessionId, token, System.currentTimeMillis()
                )
                if (linked == 1) results += result
            }.onFailure { error ->
                intakeDao.failItemOwned(
                    batchId, item.itemId, failureCode(error), token, System.currentTimeMillis()
                )
            }
        }
        settleBatch(batchId, token)
        return results
    }

    private suspend fun settleBatch(batchId: String, token: String) {
        val items = intakeDao.getItems(batchId)
        val submitted = items.count { it.status == "SUBMITTED" }
        val failed = items.count { it.status == "FAILED" }
        val state = when { submitted == 0 -> "FAILED"; failed > 0 -> "PARTIAL_FAILURE"; else -> "COMPLETED" }
        val now = System.currentTimeMillis()
        intakeDao.settleOwned(batchId, token, "CLAIMED", state, items.size, submitted, failed, now, now)
    }

    private fun stageInput(batchId: String, input: CouponMediaInput, ordinal: Int, now: Long, itemId: String): List<CouponIntakeItem> =
        when (val mime = resolveMime(input.uri)) {
            PDF_MIME -> renderPdf(batchId, input, ordinal, now, itemId)
            JPEG_MIME, PNG_MIME, WEBP_MIME -> listOf(stageImage(batchId, input, ordinal, mime, now, itemId))
            else -> listOf(failedItem(batchId, input, ordinal, now, "UNSUPPORTED_MEDIA", itemId))
        }

    private fun stageImage(batchId: String, input: CouponMediaInput, ordinal: Int, mime: String, now: Long, itemId: String): CouponIntakeItem {
        val target = File(batchDirectory(batchId), "$itemId.${extension(mime)}")
        copyImage(input.uri, target)
        return CouponIntakeItem(batchId, itemId, ordinal, input.uri.toString(), Uri.fromFile(target).toString(), mime, "IMAGE", input.sourceType.name, "READY", createdAt = now)
    }

    private fun renderPdf(batchId: String, input: CouponMediaInput, startOrdinal: Int, now: Long, firstItemId: String): List<CouponIntakeItem> {
        val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(input.uri, "r"))
        return descriptor.use { fd -> PdfRenderer(fd).use { renderer ->
            validatePdfShape(renderer.pageCount, 1, 1)
            (0 until renderer.pageCount).map { pageIndex ->
                val itemId = if (pageIndex == 0) firstItemId else UUID.randomUUID().toString()
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        validatePdfShape(renderer.pageCount, page.width, page.height)
                        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        try {
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val target = File(batchDirectory(batchId), "$itemId.png")
                            FileOutputStream(target).use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); output.fd.sync() }
                            require(target.length() <= MAX_PAGE_OUTPUT_BYTES) { "PDF_PAGE_OUTPUT_LIMIT" }
                            CouponIntakeItem(batchId, itemId, pdfPageOrdinal(startOrdinal, pageIndex), input.uri.toString(), Uri.fromFile(target).toString(), PNG_MIME, "PDF_PAGE", SourceType.PDF_PAGE.name, "READY", createdAt = now)
                        } finally { bitmap.recycle() }
                    }
                }.getOrElse { error -> failedItem(batchId, input, pdfPageOrdinal(startOrdinal, pageIndex), now, failureCode(error), itemId, "PDF_PAGE") }
            }
        } }
    }

    internal fun resolveMime(uri: Uri): String? {
        val header = ByteArray(12)
        val count = context.contentResolver.openInputStream(uri).use { input ->
            var length = 0
            while (input != null && length < header.size) {
                val read = input.read(header, length, header.size - length)
                if (read <= 0) break
                length += read
            }
            length
        }
        return detectMime(header, count)
    }

    internal fun detectMime(header: ByteArray, count: Int = header.size): String? {
        return when {
            count >= 4 && header.copyOfRange(0, 4).contentEquals("%PDF".toByteArray()) -> PDF_MIME
            count >= 3 && header[0] == 0xff.toByte() && header[1] == 0xd8.toByte() && header[2] == 0xff.toByte() -> JPEG_MIME
            count >= 8 && header.copyOfRange(0, 8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) -> PNG_MIME
            count >= 12 && header.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) && header.copyOfRange(8, 12).contentEquals("WEBP".toByteArray()) -> WEBP_MIME
            else -> null
        }
    }

    internal fun validatePdfShape(pageCount: Int, width: Int, height: Int) {
        require(pageCount in 1..MAX_PDF_PAGES) { "PDF_PAGE_LIMIT" }
        require(width in 1..MAX_PAGE_EDGE && height in 1..MAX_PAGE_EDGE && width.toLong() * height <= MAX_PAGE_PIXELS) { "PDF_PAGE_DIMENSION_LIMIT" }
    }

    internal fun pdfPageOrdinal(startOrdinal: Int, pageIndex: Int): Int = startOrdinal + pageIndex

    private fun failedItem(batchId: String, input: CouponMediaInput, ordinal: Int, now: Long, code: String, itemId: String = UUID.randomUUID().toString(), kind: String = "UNKNOWN") =
        CouponIntakeItem(batchId, itemId, ordinal, input.uri.toString(), mediaKind = kind, sourceType = input.sourceType.name, status = "FAILED", failureCode = code, createdAt = now)

    private fun requireImageWithinLimits(file: File) {
        require(file.length() <= MAX_IMAGE_BYTES) { "IMAGE_OUTPUT_LIMIT" }
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth in 1..MAX_PAGE_EDGE && options.outHeight in 1..MAX_PAGE_EDGE && options.outWidth.toLong() * options.outHeight <= MAX_PAGE_PIXELS) { "IMAGE_DIMENSION_LIMIT" }
    }

    private fun copyImage(uri: Uri, target: File) {
        val temp = File.createTempFile("intake-", ".tmp", target.parentFile)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input)
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        copied += read
                        require(copied <= MAX_IMAGE_BYTES) { "IMAGE_OUTPUT_LIMIT" }
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            requireImageWithinLimits(temp)
            check(temp.renameTo(target)) { "IMAGE_PUBLISH_FAILED" }
        } finally {
            temp.delete()
        }
    }
    private fun batchDirectory(batchId: String) = File(context.filesDir, "coupon_intake/$batchId").apply { mkdirs() }
    private fun extension(mime: String) = when (mime) { PNG_MIME -> "png"; WEBP_MIME -> "webp"; else -> "jpg" }
    private fun failureCode(error: Throwable) = error.message?.takeIf { it.matches(Regex("[A-Z0-9_]+")) } ?: error.javaClass.simpleName.uppercase()

    private companion object {
        const val PDF_MIME = "application/pdf"; const val JPEG_MIME = "image/jpeg"; const val PNG_MIME = "image/png"; const val WEBP_MIME = "image/webp"
        const val CLAIM_LEASE_MS = 300_000L; const val MAX_PDF_PAGES = 50; const val MAX_PAGE_EDGE = 8_192; const val MAX_PAGE_PIXELS = 40_000_000L; const val MAX_PAGE_OUTPUT_BYTES = 32L * 1024 * 1024; const val MAX_IMAGE_BYTES = 40L * 1024 * 1024
    }
}
