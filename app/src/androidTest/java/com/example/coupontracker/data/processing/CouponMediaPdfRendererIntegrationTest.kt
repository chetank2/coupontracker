package com.example.coupontracker.data.processing

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.SourceType
import io.mockk.mockk
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CouponMediaPdfRendererIntegrationTest {
    private lateinit var context: Context
    private lateinit var database: CouponDatabase
    private lateinit var orchestrator: CouponMediaIntakeOrchestrator

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        orchestrator = CouponMediaIntakeOrchestrator(
            context,
            database,
            database.couponIntakeDao(),
            mockk<CouponProcessingCoordinator>(),
            mockk<CandidatePipelineModeProvider>()
        )
    }

    @After fun tearDown() = database.close()

    @Test fun generatedTwoPagePdfStagesEveryPageInOrder() = kotlinx.coroutines.runBlocking {
        val source = File(context.cacheDir, "two-pages.pdf")
        val document = PdfDocument()
        try {
            repeat(2) { index ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(120, 160, index + 1).create())
                page.canvas.drawText("coupon page ${index + 1}", 10f, 30f, android.graphics.Paint())
                document.finishPage(page)
            }
            FileOutputStream(source).use(document::writeTo)
        } finally {
            document.close()
        }

        val submission = orchestrator.prepare(
            listOf(CouponMediaInput(Uri.fromFile(source), SourceType.PDF_PAGE))
        )
        val persisted = orchestrator.getPrepared(submission.batchId)!!

        assertEquals(2, submission.itemCount)
        assertEquals(2, persisted.batch.itemCount)
        assertEquals(listOf(0, 1), persisted.items.map { it.ordinal })
        assertTrue(persisted.items.all { it.mediaKind == "PDF_PAGE" && it.status == "READY" })
        assertTrue(persisted.items.all { File(requireNotNull(Uri.parse(it.durableUri).path)).isFile })
    }

    @Test fun corruptPdfSettlesTypedFailureWithoutPublishingAPage() = kotlinx.coroutines.runBlocking {
        val source = File(context.cacheDir, "corrupt.pdf").apply { writeText("%PDF broken") }

        val submission = orchestrator.prepare(
            listOf(CouponMediaInput(Uri.fromFile(source), SourceType.PDF_PAGE))
        )
        val persisted = orchestrator.getPrepared(submission.batchId)!!

        assertEquals(0, submission.readyItemCount)
        assertEquals(1, submission.failedItemCount)
        assertEquals("FAILED", persisted.batch.status)
        assertEquals("FAILED", persisted.items.single().status)
    }
}
