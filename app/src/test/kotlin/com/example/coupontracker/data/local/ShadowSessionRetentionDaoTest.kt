package com.example.coupontracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.data.processing.ShadowSessionArtifactCleaner
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.usecase.ShadowPurgeConfirmation
import com.example.coupontracker.domain.usecase.ShadowSessionRetentionUseCase
import com.example.coupontracker.domain.usecase.ShadowRetentionSafetyException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShadowSessionRetentionDaoTest {
    private lateinit var database: CouponDatabase

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CouponDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After fun tearDown() = database.close()

    @Test
    fun `selection is shadow with candidate only and transaction deletes children`() = runTest {
        val dao = database.couponProcessingSessionDao()
        dao.insert(session("shadow"))
        dao.insert(session("empty-shadow"))
        dao.insert(session("authoritative").copy(effectiveMode = "AUTHORITATIVE_REVIEW_ONLY"))
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                candidate("shadow"),
                candidate("authoritative")
            )
        )
        insertAllChildren("shadow")

        assertEquals(listOf("shadow"), dao.shadowRetentionRows(NOW).map { it.session.sessionId })
        val deleted = dao.deleteRetainedShadowSessions(
            listOf("shadow"),
            terminalCutoff = NOW - 72 * HOUR_MS,
            nonterminalCutoff = NOW - 30 * MINUTE_MS,
            now = NOW
        )

        assertEquals(listOf("shadow"), deleted.sessionIds)
        assertNull(dao.getById("shadow"))
        assertNull(database.couponProcessingCandidateDao().get("shadow", "candidate"))
        CHILD_TABLES.forEach { table -> assertEquals(table, 0, rowCount(table, "shadow")) }
        assertNotNull(dao.getById("authoritative"))
    }

    @Test
    fun `database failure after child deletion rolls back all child tables`() = runTest {
        val dao = database.couponProcessingSessionDao()
        dao.insert(session("rollback"))
        database.couponProcessingCandidateDao().insertAll(listOf(candidate("rollback")))
        insertAllChildren("rollback")
        database.couponIntakeDao().insertItem(
            CouponIntakeItem(
                batchId = "rollback-batch",
                itemId = "rollback-item",
                ordinal = 0,
                originalUri = "content://rollback",
                mediaKind = "IMAGE",
                sourceType = "GALLERY",
                sessionId = "rollback",
                createdAt = NOW
            )
        )
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER block_shadow_delete
            BEFORE DELETE ON coupon_processing_sessions
            WHEN OLD.sessionId = 'rollback'
            BEGIN
              SELECT RAISE(ABORT, 'forced rollback after child deletion');
            END
            """.trimIndent()
        )

        val failure = runCatching {
            dao.deleteRetainedShadowSessions(
                listOf("rollback"),
                terminalCutoff = NOW - 72 * HOUR_MS,
                nonterminalCutoff = NOW - 30 * MINUTE_MS,
                now = NOW
            )
        }.exceptionOrNull()

        assertNotNull(failure)
        assertNotNull(dao.getById("rollback"))
        CHILD_TABLES.forEach { table -> assertEquals(table, 1, rowCount(table, "rollback")) }
        assertEquals(
            "rollback",
            database.couponIntakeDao().getItems("rollback-batch").single().sessionId
        )
    }

    @Test
    fun `retention use case is idempotent and leaves newest one hundred`() = runTest {
        val dao = database.couponProcessingSessionDao()
        repeat(101) { index ->
            val id = "retained-$index"
            dao.insert(
                session(id).copy(
                    updatedAt = NOW - 100 * HOUR_MS + index,
                    completedAt = NOW - 100 * HOUR_MS + index
                )
            )
            database.couponProcessingCandidateDao().insertAll(listOf(candidate(id)))
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val retention = ShadowSessionRetentionUseCase(
            dao,
            CandidateSourceArtifactStore(context),
            ShadowSessionArtifactCleaner(context)
        )

        val first = retention(now = NOW)
        val second = retention(now = NOW)

        assertEquals(1, first.deletedCount)
        assertEquals(0, second.deletedCount)
        assertEquals(100, dao.shadowRetentionRows(NOW).size)
    }

    @Test
    fun `shared artifact preflight aborts before database deletion`() = runTest {
        val dao = database.couponProcessingSessionDao()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedFile = java.io.File(
            context.filesDir,
            "candidate_sources/shadow-0-original"
        ).apply { parentFile?.mkdirs(); writeText("shared") }
        val sharedUri = android.net.Uri.fromFile(sharedFile).toString()
        repeat(101) { index ->
            val id = "shadow-$index"
            dao.insert(
                session(id).copy(
                    sourceUri = if (index == 0) sharedUri else null,
                    updatedAt = NOW - 100 * HOUR_MS + index,
                    completedAt = NOW - 100 * HOUR_MS + index
                )
            )
            database.couponProcessingCandidateDao().insertAll(listOf(candidate(id)))
        }
        dao.insert(
            session("authoritative").copy(
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                sourceUri = sharedUri
            )
        )
        val retention = ShadowSessionRetentionUseCase(
            dao,
            CandidateSourceArtifactStore(context),
            ShadowSessionArtifactCleaner(context)
        )

        val plan = retention.preview(NOW)
        val failure = runCatching { retention(NOW) }.exceptionOrNull()

        assertEquals(1, plan.sharedArtifactReferenceCount)
        assertTrue(failure is ShadowRetentionSafetyException)
        assertEquals(101, dao.shadowRetentionRows(NOW).size)
        assertTrue(sharedFile.exists())
        sharedFile.delete()
    }

    @Test
    fun `coupon and intake artifact owners are included in purge preflight`() = runTest {
        val dao = database.couponProcessingSessionDao()
        val couponUri = "file:///shared/coupon.jpg"
        val intakeUri = "file:///shared/intake.jpg"
        listOf(couponUri, intakeUri).forEachIndexed { index, uri ->
            val id = "shadow-owner-$index"
            dao.insert(session(id).copy(sourceUri = uri))
            database.couponProcessingCandidateDao().insertAll(listOf(candidate(id)))
        }
        database.couponDao().insertCoupon(
            Coupon(
                storeName = "Store",
                description = "Offer",
                redeemCode = null,
                imageUri = couponUri
            )
        )
        database.couponIntakeDao().insertItem(
            CouponIntakeItem(
                batchId = "batch",
                itemId = "item",
                ordinal = 0,
                originalUri = intakeUri,
                durableUri = intakeUri,
                mediaKind = "IMAGE",
                sourceType = "GALLERY",
                sessionId = "shadow-owner-1",
                createdAt = NOW
            )
        )
        val retention = retention(dao)

        val preview = retention.preview(NOW)
        val failure = runCatching {
            retention.purgeConfirmedTarget(confirmation(preview), NOW)
        }.exceptionOrNull()

        assertEquals(2, preview.sharedArtifactReferenceCount)
        assertTrue(failure is ShadowRetentionSafetyException)
        assertEquals(2, dao.shadowRetentionRows(NOW).size)
    }

    @Test
    fun `deleting shadow session detaches linked intake without deleting intake artifact owner`() = runTest {
        val dao = database.couponProcessingSessionDao()
        dao.insert(session("linked-intake"))
        database.couponProcessingCandidateDao().insertAll(listOf(candidate("linked-intake")))
        database.couponIntakeDao().insertItem(
            CouponIntakeItem(
                batchId = "linked-batch",
                itemId = "linked-item",
                ordinal = 0,
                originalUri = "content://original",
                durableUri = "file:///durable",
                mediaKind = "IMAGE",
                sourceType = "GALLERY",
                sessionId = "linked-intake",
                createdAt = NOW
            )
        )

        dao.deleteRetainedShadowSessions(
            sessionIds = listOf("linked-intake"),
            terminalCutoff = NOW - 72 * HOUR_MS,
            nonterminalCutoff = NOW - 30 * MINUTE_MS,
            now = NOW
        )

        assertNull(dao.getById("linked-intake"))
        assertNull(database.couponIntakeDao().getItems("linked-batch").single().sessionId)
        assertEquals(
            listOf("intake:linked-batch:linked-item"),
            dao.artifactReferenceOwners("file:///durable")
        )
    }

    @Test
    fun `explicit exact purge is separate from ongoing newest one hundred retention`() = runTest {
        val dao = database.couponProcessingSessionDao()
        repeat(3) { index ->
            val id = "explicit-$index"
            dao.insert(session(id).copy(updatedAt = NOW, completedAt = NOW))
            database.couponProcessingCandidateDao().insertAll(listOf(candidate(id)))
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val retention = ShadowSessionRetentionUseCase(
            dao,
            CandidateSourceArtifactStore(context),
            ShadowSessionArtifactCleaner(context)
        )

        assertEquals(0, retention(NOW).deletedCount)
        val purged = retention.purgeConfirmedTarget(
            confirmation(retention.preview(NOW)),
            now = NOW
        )

        assertEquals(3, purged.deletedCount)
        assertEquals(0, retention.preview(NOW).targetCount)
    }

    @Test
    fun `explicit purge rejects inserted target identity drift without deleting confirmed rows`() = runTest {
        val dao = database.couponProcessingSessionDao()
        listOf("confirmed-a", "confirmed-b").forEach { id ->
            dao.insert(session(id))
            database.couponProcessingCandidateDao().insertAll(listOf(candidate(id)))
        }
        val retention = retention(dao)
        val confirmation = confirmation(retention.preview(NOW))
        dao.insert(session("drifted"))
        database.couponProcessingCandidateDao().insertAll(listOf(candidate("drifted")))

        val failure = runCatching {
            retention.purgeConfirmedTarget(confirmation, NOW)
        }.exceptionOrNull()

        assertTrue(failure is ShadowRetentionSafetyException)
        assertEquals(3, dao.shadowRetentionRows(NOW).size)
    }

    @Test
    fun `concurrent exact purge can commit only once`() = runTest {
        val dao = database.couponProcessingSessionDao()
        listOf("concurrent-a", "concurrent-b").forEach { id ->
            dao.insert(session(id))
            database.couponProcessingCandidateDao().insertAll(listOf(candidate(id)))
        }
        val first = retention(dao)
        val second = retention(dao)
        val confirmation = confirmation(first.preview(NOW))

        val outcomes = listOf(first, second).map { useCase ->
            async { runCatching { useCase.purgeConfirmedTarget(confirmation, NOW) } }
        }.awaitAll()

        assertEquals(1, outcomes.count { it.isSuccess })
        assertEquals(1, outcomes.count { it.exceptionOrNull() is ShadowRetentionSafetyException })
        assertEquals(0, dao.shadowRetentionRows(NOW).size)
    }

    private fun session(id: String) = CouponProcessingSession(
        sessionId = id,
        sourceType = "GALLERY",
        status = "COMPLETED",
        effectiveMode = "SHADOW",
        createdAt = NOW - 100 * HOUR_MS,
        updatedAt = NOW - 100 * HOUR_MS,
        completedAt = NOW - 100 * HOUR_MS
    )

    private fun candidate(sessionId: String) = CouponProcessingCandidate(
        sessionId = sessionId,
        candidateId = "candidate",
        status = "FAILED"
    )

    private fun lease(sessionId: String, state: String, expiresAt: Long) =
        CouponProcessingStageLease(
            scopeKey = sessionId,
            sessionId = sessionId,
            layoutRevision = 0,
            stage = "LAYOUT",
            ownerId = "owner",
            state = state,
            attemptCount = 1,
            leaseStartedAt = 0,
            leaseExpiresAt = expiresAt,
            updatedAt = 0
        )

    private fun retention(dao: CouponProcessingSessionDao): ShadowSessionRetentionUseCase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return ShadowSessionRetentionUseCase(
            dao,
            CandidateSourceArtifactStore(context),
            ShadowSessionArtifactCleaner(context)
        )
    }

    private fun confirmation(plan: com.example.coupontracker.domain.usecase.ShadowRetentionPlan) =
        ShadowPurgeConfirmation(
            sortedSessionIds = plan.exactTargetSessionIds,
            identityDigest = plan.exactTargetDigest
        )

    private suspend fun insertAllChildren(sessionId: String) {
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(
                CouponCandidateFieldEvidence(
                    evidenceId = "field-$sessionId",
                    sessionId = sessionId,
                    candidateId = "candidate",
                    fieldType = "STORE",
                    proposedValue = "Store",
                    source = "OCR",
                    confidence = 0.9,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
                )
            )
        )
        database.couponCandidateOcrSpanDao().insertAll(
            listOf(
                CouponCandidateOcrSpan(
                    spanId = "candidate-ocr-$sessionId",
                    sessionId = sessionId,
                    candidateId = "candidate",
                    text = "Store",
                    cropLeft = 0,
                    cropTop = 0,
                    cropRight = 10,
                    cropBottom = 10,
                    sourceLeft = 0,
                    sourceTop = 0,
                    sourceRight = 10,
                    sourceBottom = 10,
                    confidence = 0.9
                )
            )
        )
        database.couponCandidateBoundaryEvidenceDao().insert(
            CouponCandidateBoundaryEvidence(
                evidenceId = "boundary-$sessionId",
                sessionId = sessionId,
                candidateId = "candidate",
                layoutRevision = 0,
                source = "TEST",
                normalizedLeft = 0.0,
                normalizedTop = 0.0,
                normalizedRight = 1.0,
                normalizedBottom = 1.0,
                pixelLeft = 0,
                pixelTop = 0,
                pixelRight = 10,
                pixelBottom = 10,
                confidence = 0.9,
                status = "ACCEPTED"
            )
        )
        database.couponProcessingGlobalOcrSpanDao().insertAll(
            listOf(
                CouponProcessingGlobalOcrSpan(
                    spanId = "global-$sessionId",
                    sessionId = sessionId,
                    text = "Store",
                    pixelLeft = 0,
                    pixelTop = 0,
                    pixelRight = 10,
                    pixelBottom = 10,
                    confidence = 0.9,
                    engine = "TEST"
                )
            )
        )
        database.couponProcessingLayoutSnapshotDao().insert(
            CouponProcessingLayoutSnapshot(
                sessionId = sessionId,
                layoutRevision = 0,
                state = "COMPLETE",
                candidateCount = 1,
                boundaryEvidenceCount = 1,
                cropArtifactCount = 0,
                globalOcrSpanCount = 1
            )
        )
        database.couponProcessingStageEventDao().insert(
            CouponProcessingStageEvent(
                eventId = "event-$sessionId",
                scopeKey = sessionId,
                sessionId = sessionId,
                layoutRevision = 0,
                stage = "LAYOUT",
                attempt = 1,
                outcome = "SUCCEEDED",
                startedAt = 0,
                completedAt = 1
            )
        )
        database.couponProcessingStageLeaseDao().insert(
            lease(sessionId, state = "SUCCEEDED", expiresAt = 1L)
        )
    }

    private fun rowCount(table: String, sessionId: String): Int =
        database.openHelper.writableDatabase.query(
            "SELECT COUNT(*) FROM $table WHERE sessionId=?",
            arrayOf(sessionId)
        ).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private companion object {
        const val NOW = 1_000_000_000L
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS
        val CHILD_TABLES = listOf(
            "coupon_candidate_field_evidence",
            "coupon_candidate_ocr_spans",
            "coupon_candidate_boundary_evidence",
            "coupon_processing_global_ocr_spans",
            "coupon_processing_layout_snapshots",
            "coupon_processing_stage_events",
            "coupon_processing_stage_leases",
            "coupon_processing_candidates"
        )
    }
}
