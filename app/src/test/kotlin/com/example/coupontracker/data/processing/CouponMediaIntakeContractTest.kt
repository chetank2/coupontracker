package com.example.coupontracker.data.processing

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.*
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.CouponProcessingResult
import com.example.coupontracker.domain.processing.SessionStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponMediaIntakeContractTest {
    private lateinit var context: Context
    private lateinit var database: CouponDatabase
    private lateinit var orchestrator: CouponMediaIntakeOrchestrator

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        orchestrator = CouponMediaIntakeOrchestrator(
            context, database, database.couponIntakeDao(),
            mockk<CouponProcessingCoordinator>(), mockk<CandidatePipelineModeProvider>()
        )
    }

    @After fun tearDown() = database.close()

    @Test fun `magic bytes win over declared or extension hints and garbage is unsupported`() {
        assertEquals("application/pdf", orchestrator.detectMime("%PDFgarbage".toByteArray()))
        assertEquals("image/jpeg", orchestrator.detectMime(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0)))
        assertEquals("image/png", orchestrator.detectMime(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)))
        assertEquals("image/webp", orchestrator.detectMime("RIFF1234WEBP".toByteArray()))
        assertNull(orchestrator.detectMime("not media".toByteArray()))
    }

    @Test fun `PDF pages preserve order and reject page and dimension limits`() {
        assertEquals(listOf(7, 8, 9), (0..2).map { orchestrator.pdfPageOrdinal(7, it) })
        orchestrator.validatePdfShape(50, 8192, 4000)
        assertThrows(IllegalArgumentException::class.java) { orchestrator.validatePdfShape(51, 1, 1) }
        assertThrows(IllegalArgumentException::class.java) { orchestrator.validatePdfShape(1, 8193, 1) }
        assertThrows(IllegalArgumentException::class.java) { orchestrator.validatePdfShape(1, 7000, 7000) }
    }

    @Test fun `failed sibling does not prevent ready sibling claim and stale recovery`() = runTest {
        val dao = database.couponIntakeDao()
        dao.insertBatch(CouponIntakeBatch("batch", "BATCH", "PARTIAL_FAILURE", 2, 1, 1, createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "good", 0, "a", "file:///a", "image/png", "IMAGE", "GALLERY", "READY", createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "bad", 1, "b", mediaKind = "UNKNOWN", sourceType = "SHARE_INTENT", status = "FAILED", failureCode = "UNSUPPORTED_MEDIA", createdAt = 1L))

        val first = orchestrator.claimOnce("batch", now = 2L)
        assertEquals(listOf("good", "bad"), first?.items?.map { it.itemId })
        assertNull(orchestrator.claimOnce("batch", now = 3L))
        val recovered = orchestrator.claimOnce("batch", now = 300_002L)
        assertEquals(2, recovered?.batch?.attempt)
        assertEquals("GALLERY", recovered?.items?.first()?.sourceType)
        assertEquals("SHARE_INTENT", recovered?.items?.last()?.sourceType)
    }

    @Test fun `staging lease rejects stale owner mutations and can be reclaimed`() = runTest {
        val dao = database.couponIntakeDao()
        dao.insertBatch(CouponIntakeBatch("batch", "GALLERY", "STAGING", 1, createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "one", 0, "a", mediaKind = "UNKNOWN", sourceType = "GALLERY", createdAt = 1L))

        assertEquals(1, dao.claimStagingCas("batch", "old", 2L, 20L))
        assertEquals(0, dao.claimStagingCas("batch", "new", 3L, 30L))
        assertEquals(1, dao.claimStagingCas("batch", "new", 20L, 40L))
        assertEquals(0, dao.readyOwned("batch", "one", "file:///old", "image/png", "IMAGE", "GALLERY", "old", 21L))
        assertEquals(1, dao.readyOwned("batch", "one", "file:///new", "image/png", "IMAGE", "GALLERY", "new", 21L))
    }

    @Test fun `session links are idempotent and can share a durable session`() = runTest {
        val dao = database.couponIntakeDao()
        dao.insertBatch(CouponIntakeBatch("batch", "BATCH", "READY", 2, 2, createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "one", 0, "a", "file:///a", "image/png", "IMAGE", "BATCH", "READY", createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "two", 1, "b", "file:///b", "image/png", "IMAGE", "BATCH", "READY", createdAt = 1L))
        assertEquals(1, dao.claimCas("batch", "token", 2L, 20L))
        assertEquals(1, dao.linkSessionOwned("batch", "one", "session", "token", 3L))
        assertEquals(1, dao.linkSessionOwned("batch", "one", "session", "token", 4L))
        assertEquals(1, dao.linkSessionOwned("batch", "two", "session", "token", 5L))
        assertEquals(0, dao.linkSessionOwned("batch", "two", "other-session", "token", 6L))
        assertEquals(listOf("session", "session"), dao.getItems("batch").map { it.sessionId })
    }

    @Test fun `new orchestrator recovers expired staging and submits exactly one session`() = runTest {
        val source = File(context.cacheDir, "restart-source.png")
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
        bitmap.recycle()
        val dao = database.couponIntakeDao()
        dao.insertBatch(
            CouponIntakeBatch(
                "restart", "GALLERY", "STAGING", 1,
                claimToken = "dead-process", claimedAt = 1L, claimExpiresAt = 2L,
                createdAt = 1L
            )
        )
        dao.insertItem(
            CouponIntakeItem(
                "restart", "item", 0, Uri.fromFile(source).toString(),
                mediaKind = "UNKNOWN", sourceType = "GALLERY", createdAt = 1L
            )
        )
        val coordinator = mockk<CouponProcessingCoordinator>()
        val modeProvider = mockk<CandidatePipelineModeProvider>()
        every { modeProvider.current() } returns CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        coEvery { coordinator.start(any()) } returns CouponProcessingResult(
            "session", SessionStatus.ACCEPTED,
            CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, 0, emptyList(), 0
        )
        val restarted = CouponMediaIntakeOrchestrator(
            context, database, dao, coordinator, modeProvider
        )

        assertEquals(listOf("session"), restarted.processClaimed("restart").map { it.sessionId })
        assertEquals("COMPLETED", dao.getBatch("restart")?.status)
        assertEquals("session", dao.getItems("restart").single().sessionId)
        assertTrue(restarted.processClaimed("restart").isEmpty())
        coVerify(exactly = 1) { coordinator.start(match { it.intakeItemKey == "restart:item" }) }
    }

    @Test fun `staging settlement records expanded page item count`() = runTest {
        val dao = database.couponIntakeDao()
        dao.insertBatch(CouponIntakeBatch("pdf", "PDF_PAGE", "STAGING", 1, createdAt = 1L))
        repeat(3) { page ->
            dao.insertItem(
                CouponIntakeItem(
                    "pdf", "page-$page", page, "pdf", "file:///page-$page", "image/png",
                    "PDF_PAGE", "PDF_PAGE", "READY", createdAt = 1L
                )
            )
        }
        assertEquals(1, dao.claimStagingCas("pdf", "owner", 2L, 20L))
        assertEquals(1, dao.settleOwned("pdf", "owner", "STAGING", "READY", 3, 3, 0, 3L, null))
        assertEquals(3, dao.getBatch("pdf")?.itemCount)
    }
}
