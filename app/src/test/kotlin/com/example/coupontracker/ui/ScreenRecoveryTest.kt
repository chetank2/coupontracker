package com.example.coupontracker.ui

import com.example.coupontracker.data.local.ClaimedCouponIntakeBatch
import com.example.coupontracker.data.local.CouponIntakeBatch
import com.example.coupontracker.data.local.CouponIntakeItem
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CouponIntakeSubmission
import com.example.coupontracker.extraction.capture.ExternalCouponIntent
import com.example.coupontracker.ui.activity.showShareFailure
import com.example.coupontracker.ui.components.*
import com.example.coupontracker.ui.screen.analyticsReads
import com.example.coupontracker.ui.screen.canStartSave
import com.example.coupontracker.ui.screen.stopScan
import com.example.coupontracker.ui.viewmodel.*
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ScreenRecoveryTest {
    @Test fun collectionWaitsForActualEmptyAndRetriesOnlyTheRead() = runTest {
        var calls = 0
        val reads = screenReads {
            if (++calls == 1) error("unavailable")
            flowOf(emptyList<String>())
        }
        assertEquals(listOf(ScreenRead.Loading, ScreenRead.Failed), reads.toList())
        assertEquals(listOf(ScreenRead.Loading, ScreenRead.Loaded(emptyList<String>())), reads.toList())
        assertEquals(2, calls)
        assertEquals(ScreenRead.Failed, screenReads { emptyFlow<String>() }.last())
    }

    @Test fun detailDistinguishesMissingFromFailedAndObservesDeletion() = runTest {
        val states = screenReads { flowOf<Long?>(null, 11L, null) }.toList()
        assertEquals(listOf(ScreenRead.Loading, ScreenRead.Loaded(null), ScreenRead.Loaded(11L), ScreenRead.Loaded(null)), states)
        val failed = screenReads { flow<Long> { emit(11L); error("deleted") } }
        assertEquals(ScreenRead.Failed, failed.last())
    }

    @Test fun failedAnalyticsNeverPublishesAPartialSnapshot() = runTest {
        val calls = IntArray(3)
        val reads = analyticsReads(
            { calls[0]++; mapOf("event" to 2) },
            { calls[1]++; emptyMap() },
            { if (++calls[2] == 1) error("read failed"); emptyList() },
        )
        assertEquals(listOf(ScreenRead.Loading, ScreenRead.Failed), reads.toList())
        assertTrue(reads.last() is ScreenRead.Loaded)
        assertArrayEquals(intArrayOf(2, 2, 2), calls)
        assertEquals(ScreenRead.Failed, analyticsReads({ emptyMap() }, { mapOf("event" to 1L) }, { emptyList() }).last())
    }

    @Test fun cancellationPropagatesWithoutASecondAttempt() = runTest {
        var calls = 0
        try {
            screenReads { flow<Unit> { calls++; throw CancellationException() } }.collect()
            fail()
        } catch (_: CancellationException) {
            assertEquals(1, calls)
        }
    }

    @Test fun blockedLaunchRetryOnlyReopensPickerAndDismissalNeverRestores() {
        val choice = FileChoice()
        var opens = 0
        var writes = 0
        choice.open { if (++opens == 1) throw SecurityException("private") }
        assertTrue(choice.unavailable)
        choice.reopen()
        assertFalse(choice.unavailable)
        choice.receive<String>(null) { writes++ }
        assertTrue(choice.dismissed)
        choice.receive(emptyList<String>()) { writes++ }
        choice.reopen()
        assertEquals(2, opens)
        assertEquals(0, writes)
        choice.receive("new-choice") { writes++ }
        assertFalse(choice.dismissed)
        assertEquals(1, writes)
    }

    @Test fun failedShareShowsNoticeButOrdinaryLaunchAndAcceptedIntakeDoNot() {
        assertFalse(showShareFailure(ExternalCouponIntent.None, isShare = false))
        assertTrue(showShareFailure(ExternalCouponIntent.None, isShare = true))
        assertFalse(showShareFailure(ExternalCouponIntent.SharedText("coupon"), isShare = true))
        assertFalse(showShareFailure(ExternalCouponIntent.MediaBatch("id", 1), isShare = true))
        assertTrue(showShareFailure(ExternalCouponIntent.Failed("private"), isShare = false))
    }

    @Test fun sharedFilesDistinguishStagingFailurePartialAndConsumedWithoutClaiming() {
        fun staged(status: String, vararg items: String) = ClaimedCouponIntakeBatch(
            CouponIntakeBatch("id", "SHARE_INTENT", status, items.size, createdAt = 0L),
            items.mapIndexed { index, item ->
                CouponIntakeItem(
                    "id", index.toString(), index, "source", if (item == "UNREADABLE") null else "copy",
                    mediaKind = "IMAGE", sourceType = "SHARE_INTENT",
                    status = if (item == "UNREADABLE") "READY" else item, createdAt = 0L,
                )
            },
        )
        assertEquals(SharedRead.Unavailable, sharedRead(null))
        assertEquals(SharedRead.Unavailable, sharedRead(staged("FAILED", "FAILED")))
        assertEquals(SharedRead.Unavailable, sharedRead(staged("READY", "UNREADABLE")))
        assertEquals(SharedRead.Available(2), sharedRead(staged("PARTIAL_FAILURE", "FAILED", "READY", "UNREADABLE")))
        assertEquals(SharedRead.Available(0), sharedRead(staged("READY", "READY")))
        assertEquals(SharedRead.Handled, sharedRead(staged("COMPLETED", "SUBMITTED")))
        assertEquals(SharedRead.Handled, sharedRead(staged("CLAIMED", "READY")))
        assertEquals(SharedRead.Handled, sharedRead(staged("PARTIAL_FAILURE", "FAILED", "SUBMITTED")))
    }

    @Test fun onlyPreparedNonemptyCameraBatchCanNavigate() {
        val ready = CouponIntakeSubmission("id", 2, 1, 1)
        assertEquals("id", ready.preparedId())
        assertNull(ready.copy(readyItemCount = 0).preparedId())
        assertNull(ready.copy(batchId = "").preparedId())
        assertNull(ready.copy(itemCount = 0).preparedId())
    }

    @Test fun rapidTapsCannotRepeatProcessingOrPartialSave() {
        val selection = BatchScannerUiState(selectedImages = listOf(mockk<SelectedImage>()))
        val processing = requireNotNull(selection.beginScan())
        assertNull(processing.beginScan())
        assertNull(processing.beginSave())
        assertNotNull(processing.copy(isProcessing = false, error = "failed").beginScan())
        val result = selection.copy(processedCoupons = listOf(mockk<Coupon>()))
        val writing = requireNotNull(result.beginSave())
        assertNull(writing.beginSave())
        assertNull(writing.copy(isSaving = false, saveFailed = true).beginSave())
        assertNull(writing.copy(isSaving = false, saved = true).beginSave())
    }

    @Test fun lateCameraCallbacksCannotPublishOrCloseTwice() {
        val first = CameraAttempt()
        var releases = 0
        var closes = 0
        var captures = 0
        var completions = 0
        first.release = { releases++ }
        val frame = FrameLease { closes++ }
        repeat(2) { first.take { captures++ } }
        repeat(2) { first.dispose() }
        val second = CameraAttempt()
        second.take { captures++ }
        first.complete { completions++ }
        first.fail(CameraIssue.DECODE)
        repeat(2) { frame.close() }
        repeat(2) { second.complete { completions++ } }
        assertFalse(first.current)
        assertNull(first.issue)
        assertTrue(second.current)
        assertEquals(1, completions)
        assertEquals(1, releases)
        assertEquals(1, closes)
        assertEquals(2, captures)
        second.take { error("camera unavailable") }
        assertEquals(CameraIssue.PHOTO, second.issue)
    }

    @Test fun restoredScanOrSaveCannotResumeAfterInputLoss() {
        val blank = QRScannerUiState()
        assertFalse(blank.stopScan(false, false))
        assertTrue(blank.stopScan(true, false))
        assertTrue(blank.stopScan(false, true))
        assertFalse(blank.canStartSave(true))
        val detected = blank.copy(coupon = mockk<Coupon>())
        assertTrue(detected.canStartSave(false))
        assertFalse(detected.canStartSave(true))
        assertFalse(detected.copy(isSaving = true).canStartSave(false))
        assertFalse(detected.copy(isSaved = true).canStartSave(false))
        assertFalse(detected.copy(error = "failed").canStartSave(false))
    }

    @Test fun delayedQrFrameClosesWithoutPublishingAfterRebind() {
        var closes = 0
        var accepted = 0
        val original = CameraAttempt()
        val old = FrameLease { closes++ }
        original.dispose()
        val retry = CameraAttempt()
        val fresh = FrameLease { closes++ }
        repeat(2) {
            old.finish(original) { accepted++ }
            fresh.finish(retry) { accepted++ }
        }
        assertEquals(2, closes)
        assertEquals(1, accepted)
    }
}
