package com.example.coupontracker.domain.usecase

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.*
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.FailedUploadArtifactCleaner
import com.example.coupontracker.domain.usecase.RemoveFailedUploadUseCase.Outcome
import com.example.coupontracker.ui.home.processingHomeDisplay
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoveFailedUploadUseCaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java).allowMainThreadQueries().build()
    private val sessions = db.couponProcessingSessionDao()
    private val candidates = db.couponProcessingCandidateDao()
    private val intake = db.couponIntakeDao()
    private val root = Files.createTempDirectory(context.cacheDir.toPath(), "removal").toFile().canonicalFile
    private val cleaner = FailedUploadArtifactCleaner(object : ContextWrapper(context) {
        override fun getFilesDir() = root
    }, db)
    private val remove = RemoveFailedUploadUseCase(db, cleaner)
    private val editable = IntakePresentationAdapter()::editableCount
    private val photo = file("gallery.png")
    private val original = file("candidate_sources/s/original.source")
    private val crop = file("candidate_crops/s/r1/c-owner.png")
    private val session = CouponProcessingSession(
        "s", sourceType = "GALLERY", status = "REVIEW_REQUIRED", effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        layoutRevision = 1, sourceWidth = 100, sourceHeight = 200, updatedAt = 10, sourceContentHash = "same",
        sourceUri = uri(original), normalizedSourceUri = uri(original), originalSourceUri = uri(original),
    )
    private val candidate = CouponProcessingCandidate(
        "s", "c", "REVIEW_REQUIRED", "CARD", "COMPLETE", layoutRevision = 1, cropArtifactUri = uri(crop),
        pixelLeft = 10, pixelTop = 20, pixelRight = 90, pixelBottom = 180,
        cropPixelLeft = 5, cropPixelTop = 15, cropPixelRight = 95, cropPixelBottom = 185,
    )
    private val lease = CouponProcessingStageLease(
        "scope", "s", "c", 0, "LAYOUT", "owner", "ACTIVE", 1, 0, 1, updatedAt = 1
    )

    private fun file(path: String) = root.resolve(path).apply { parentFile!!.mkdirs(); writeText("fixture") }
    private fun uri(f: File) = Uri.fromFile(f).toString()
    private fun key(s: CouponProcessingSession) = FailedUploadKey(s.sessionId, s.status, s.layoutRevision, s.updatedAt)
    private suspend fun preview(s: CouponProcessingSession = session) = requireNotNull(remove.prepare(key(s), editable))
    private suspend fun queue() = processingHomeDisplay(
        sessions.observeAuthoritativeLiveSessions().first(), sessions.observeAuthoritativeActionRequiredSessions().first()
    )

    @Before fun seed() = runBlocking {
        sessions.insert(session)
        candidates.insertAll(listOf(candidate))
    }

    @After fun close() {
        db.close()
        root.deleteRecursively()
    }

    private suspend fun evidence() {
        db.couponCandidateFieldEvidenceDao().insertAll(listOf(CouponCandidateFieldEvidence(
            "f", "s", "c", "RAW_CROP_OCR", "fixture", source = "OCR",
            confidence = 1.0, extractionStrategy = "OCR", status = "ACCEPTED",
        )))
        db.couponCandidateBoundaryEvidenceDao().insert(CouponCandidateBoundaryEvidence(
            "b", "s", "c", 1, "VISUAL_SURFACE", 0.1, 0.1, 0.9, 0.9, 10, 20, 90, 180, 0.9, "ACCEPTED"
        ))
    }

    @Test fun onlyConfirmedSessionIsRemovedAcrossAllRevisionsAndQueueRefreshes() = runBlocking {
        val oldCrop = file("candidate_crops/s/r0/c-old.jpg")
        val legacy = file("candidate_sources/s-normalized")
        val unrelated = file("candidate_crops/other/r0/keep.jpg")
        evidence()
        db.couponProcessingGlobalOcrSpanDao().insertAll(listOf(
            CouponProcessingGlobalOcrSpan("g", "s", 1, "test", 1, 2, 3, 4, 0.9, "test")
        ))
        db.couponProcessingLayoutSnapshotDao().insert(CouponProcessingLayoutSnapshot("s", 1, "READY", 1, 1, 1, 1))
        db.couponCandidateOcrSpanDao().insertAll(listOf(
            CouponCandidateOcrSpan("ocr", "s", "c", "test", 1, 2, 3, 4, 6, 7, 8, 9, 1.0)
        ))
        db.couponProcessingStageLeaseDao().insert(lease)
        db.couponProcessingStageEventDao().insert(
            CouponProcessingStageEvent("event", "scope", "s", "c", 1, "LAYOUT", 1, outcome = "FAILED", startedAt = 2)
        )
        val target = preview()
        assertEquals(1, queue().size)
        assertTrue(original.exists() && crop.exists())
        assertEquals(Outcome.REMOVED, remove.confirm(target, editable))
        assertEquals(Outcome.CHANGED, remove.confirm(target, editable))
        assertTrue(queue().isEmpty())
        assertTrue(unrelated.exists() && photo.exists())
        assertFalse(listOf(crop, oldCrop, original, legacy).any { it.exists() })
        for (suffix in listOf(
            "processing_sessions", "processing_candidates", "candidate_field_evidence", "candidate_boundary_evidence",
            "candidate_ocr_spans", "processing_global_ocr_spans", "processing_layout_snapshots",
            "processing_stage_events", "processing_stage_leases"
        )) db.openHelper.readableDatabase.query("SELECT * FROM coupon_$suffix WHERE sessionId='s'").use {
            assertEquals(suffix, 0, it.count)
        }
    }

    private suspend fun batch(id: String, vararg owners: String) {
        intake.insertBatch(CouponIntakeBatch(id, "GALLERY", "COMPLETED", owners.size, owners.size, createdAt = 1, completedAt = 2))
        owners.forEachIndexed { index, owner ->
            intake.insertItem(CouponIntakeItem(
                id, "item$index", index, uri(photo), uri(file("coupon_intake/$id/item$index.jpg")),
                mediaKind = "IMAGE", sourceType = "GALLERY", status = "SUBMITTED", sessionId = owner, createdAt = 1,
            ))
        }
    }

    @Test fun submittedLinksIncludeReusesAndDoNotPromoteRemainingSibling() = runBlocking {
        val failed = session.copy(status = "FAILED", intakeItemKey = "batch:item1")
        sessions.update(failed)
        sessions.insert(session.copy(sessionId = "other", updatedAt = 1, sourceUri = null,
            normalizedSourceUri = null, originalSourceUri = null, intakeItemKey = "batch:item0"))
        batch("batch", "other", "s")
        assertNull(remove.prepare(key(session.copy(sessionId = "other", updatedAt = 1)), editable))
        val beforeReuse = preview(failed)
        assertTrue(beforeReuse.sameSourceRetained)
        batch("again", "s")
        assertEquals(Outcome.CHANGED, remove.confirm(beforeReuse, editable))
        assertFalse(sessions.hasSubmittedGalleryImage("batch:item0", "other"))
        assertEquals(Outcome.REMOVED, remove.confirm(preview(failed), editable))
        assertFalse(sessions.hasSubmittedGalleryImage("batch:item0", "other"))
        assertEquals(2, intake.getBatch("batch")!!.itemCount)
        assertEquals("other", intake.getItems("batch").single().sessionId)
        assertNull(intake.getBatch("again"))
        assertFalse(root.resolve("coupon_intake/batch/item1.jpg").exists())
        assertFalse(root.resolve("coupon_intake/again/item0.jpg").exists())
        assertTrue(photo.exists() && root.resolve("coupon_intake/batch/item0.jpg").exists())
        assertEquals("other", queue().single().sessionId)
    }

    @Test fun changedLiveHiddenLinkedAndLeasedAreRefused() = runBlocking {
        val shown = preview()
        for (changed in listOf(
            session.copy(status = "EXTRACTING"), session.copy(effectiveMode = "SHADOW"),
            session.copy(homeDismissedAt = 1), session.copy(persistedCouponCount = 1),
            session.copy(intakeItemKey = "missing:item"), session.copy(updatedAt = 11),
        )) {
            sessions.update(changed)
            assertEquals(Outcome.CHANGED, remove.confirm(shown, editable))
        }
        sessions.update(session)
        candidates.insertAll(listOf(candidate.copy(candidateId = "old", layoutRevision = 0, selectedCouponId = 10L)))
        assertNull(remove.prepare(key(session), editable))
        candidates.update(candidate.copy(candidateId = "old", layoutRevision = 0))
        db.couponProcessingStageLeaseDao().insert(lease.copy(leaseExpiresAt = Long.MAX_VALUE))
        assertEquals(Outcome.CHANGED, remove.confirm(shown, editable))
        assertTrue(original.exists())
    }

    @Test fun draftGainingAcceptedEvidenceAfterPreviewProtectsUpload() = runBlocking {
        val shown = preview()
        candidates.update(candidate.copy(ownershipAmbiguous = false, boundaryValidated = true))
        evidence()
        assertEquals(Outcome.CHANGED, remove.confirm(shown, editable))
        assertNotNull(sessions.getById("s"))
    }

    @Test fun retryWinsAndClaimedOrUnsettledIntakesCannotBeRemoved() = runBlocking {
        batch("b", "s")
        val target = preview()
        val settled = intake.getBatch("b")!!
        intake.updateBatch(settled.copy(status = "CLAIMED", claimToken = "busy"))
        assertNull(remove.prepare(key(session), editable))
        intake.updateBatch(settled)
        val item = intake.getItems("b").single()
        intake.updateItem(item.copy(status = "STAGING"))
        assertNull(remove.prepare(key(session), editable))
        intake.updateItem(item)
        assertEquals(1, sessions.retryLayoutCas("s", 1, 12))
        assertEquals(Outcome.CHANGED, remove.confirm(target, editable))
        assertTrue(crop.exists())
    }

    @Test fun intakeCannotCrossClaimsOrDeleteUnrelatedFiles() = runBlocking {
        batch("b", "s")
        sessions.insert(session.copy(sessionId = "other", sourceContentHash = null, intakeItemKey = "b:item0"))
        assertNull(remove.prepare(key(session), editable))
        sessions.update(session.copy(sessionId = "other", sourceContentHash = null))
        val sibling = file("coupon_intake/b/item0.png")
        val arbitrary = file("candidate_crops/s/r1/unowned.jpg")
        val item = intake.getItems("b").single()
        intake.updateItem(item.copy(durableUri = uri(File(root, "coupon_intake/b/../../gallery.png"))))
        assertEquals(Outcome.REMOVED, remove.confirm(preview(), editable))
        assertTrue(photo.exists() && arbitrary.exists() && sibling.exists())
    }

    @Test fun sharedFilesAndOriginalPhotosAreProtectedEvenThroughAliases() = runBlocking {
        db.couponDao().insertCoupon(Coupon(42, "Store", "Offer", redeemCode = null, imageUri = uri(crop)))
        batch("b", "s")
        val item = intake.getItems("b").single()
        intake.updateItem(item.copy(originalUri = uri(original)))
        val peer = file("candidate_sources/s/normalized.jpg")
        sessions.insert(session.copy(sessionId = "peer", sourceContentHash = null,
            normalizedSourceUri = uri(File(peer.parentFile, "../s/normalized.jpg")), sourceUri = null, originalSourceUri = null))
        assertEquals(Outcome.REMOVED, remove.confirm(preview(), editable))
        assertTrue(original.exists() && crop.exists() && peer.exists() && photo.exists())
        assertEquals(uri(crop), db.couponDao().getCouponById(42)!!.imageUri)
    }

    @Test fun rollbackNeverUnlinksAndNeverPartiallyDeletes() = runBlocking {
        batch("b", "s")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER prevent_removal BEFORE DELETE ON coupon_processing_sessions BEGIN SELECT RAISE(ABORT,'test'); END"
        )
        val target = preview()
        assertTrue(runCatching { remove.confirm(target, editable) }.isFailure)
        assertEquals(1, candidates.getForSession("s").size)
        assertEquals("s", intake.getItems("b").single().sessionId)
        assertTrue(original.exists() && crop.exists() && root.resolve("coupon_intake/b/item0.jpg").exists())
    }

    @Test fun neverFollowSymlinksAndRetryAfterPartialCleanupIsFileOnly() = runBlocking {
        val link = root.resolve("candidate_sources/s/normalized.jpg")
        Files.createSymbolicLink(link.toPath(), photo.toPath())
        val target = preview()
        assertEquals(Outcome.CLEANUP_PENDING, remove.confirm(target, editable))
        assertNull(sessions.getById("s"))
        assertTrue(photo.exists() && Files.isSymbolicLink(link.toPath()))
        Files.delete(link.toPath())
        assertEquals(Outcome.REMOVED, remove.finishCleanup(target))
        assertTrue(photo.exists())
    }
}
