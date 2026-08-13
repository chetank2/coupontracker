package com.example.coupontracker.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CouponDatabase21To22MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CouponDatabase::class.java.canonicalName,
        FrameworkSQLiteOpenHelperFactory()
    )

    @After fun cleanUp() {
        InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(DB_NAME)
    }

    @Test
    fun migration21To22PreservesRowsAndCreatesLeaseControlPlane() {
        helper.createDatabase(DB_NAME, 21).apply {
            execSQL(
                """INSERT INTO coupon_processing_sessions
                (sessionId,sourceUri,sourceType,status,pipelineVersion,configuredMode,effectiveMode,
                rolloutMode,timestampSource,timestampConfidence,totalItems,processedItems,
                persistedCouponCount,detectedCandidateCount,readyCandidateCount,reviewCandidateCount,
                partialCandidateCount,rejectedCandidateCount,lastCompletedStage,layoutRevision,
                metadataJson,createdAt,updatedAt)
                VALUES ('s',NULL,'GALLERY','ACCEPTED','candidate-v2','OFF','OFF','OFF',
                'IMPORT_TIME_LOW',0.0,1,0,0,0,0,0,0,0,'ACCEPTED',0,'{}',1,1)"""
            )
            close()
        }

        helper.runMigrationsAndValidate(DB_NAME, 22, true, CouponDatabase.MIGRATION_21_22).use { db ->
            db.query("SELECT COUNT(*) FROM coupon_processing_sessions WHERE sessionId='s'").use {
                assertTrue(it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }
            assertTable(db, "coupon_processing_stage_leases")
            assertTable(db, "coupon_processing_stage_events")
            assertTable(db, "coupon_processing_layout_snapshots")
            assertTable(db, "coupon_intake_batches")
            assertTable(db, "coupon_intake_items")
            val sessionColumns = tableColumns(db, "coupon_processing_sessions")
            assertTrue("originalSourceUri" in sessionColumns)
            assertTrue("normalizedSourceUri" in sessionColumns)
            assertTrue("intakeItemKey" in sessionColumns)
            assertTrue(
                tableColumns(db, "coupon_intake_batches").containsAll(
                    listOf("status", "claimToken", "claimedAt", "claimExpiresAt", "attempt")
                )
            )
            assertTrue(
                tableColumns(db, "coupon_intake_items").containsAll(
                    listOf("ordinal", "durableUri", "sourceType", "status", "sessionId")
                )
            )
            assertTrue(
                "layoutRevision" in tableColumns(db, "coupon_processing_global_ocr_spans")
            )
            val leaseIndexes = indexNames(db, "coupon_processing_stage_leases")
            assertTrue("index_coupon_processing_stage_leases_sessionId_layoutRevision" in leaseIndexes)
            assertTrue("index_coupon_processing_stage_leases_candidateId_stage" in leaseIndexes)
            val eventIndexes = indexNames(db, "coupon_processing_stage_events")
            assertTrue("index_coupon_processing_stage_events_scopeKey_layoutRevision_stage_attempt" in eventIndexes)
            assertTrue("index_coupon_processing_stage_events_sessionId_layoutRevision_stage" in eventIndexes)
            assertTrue(
                "index_coupon_processing_global_ocr_spans_sessionId_layoutRevision" in
                    indexNames(db, "coupon_processing_global_ocr_spans")
            )
            assertTrue("index_coupon_intake_batches_claimExpiresAt" in indexNames(db, "coupon_intake_batches"))
            assertTrue("index_coupon_intake_items_batchId_ordinal" in indexNames(db, "coupon_intake_items"))
            assertTrue("index_coupon_intake_items_sessionId" in indexNames(db, "coupon_intake_items"))
            assertTrue("index_coupon_processing_sessions_intakeItemKey" in indexNames(db, "coupon_processing_sessions"))
            assertTrue(isUniqueIndex(db, "coupon_processing_sessions", "index_coupon_processing_sessions_intakeItemKey"))
            assertTrue(isUniqueIndex(db, "coupon_intake_items", "index_coupon_intake_items_sessionId"))
            assertEquals(listOf("batchId", "itemId"), primaryKeyColumns(db, "coupon_intake_items"))
        }
    }

    private fun assertTable(db: androidx.sqlite.db.SupportSQLiteDatabase, name: String) {
        db.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='$name'").use {
            assertTrue(it.moveToFirst())
            assertEquals(1, it.getInt(0))
        }
    }

    private fun indexNames(db: androidx.sqlite.db.SupportSQLiteDatabase, table: String): Set<String> =
        db.query("PRAGMA index_list(`$table`)").use { cursor ->
            buildSet {
                val name = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) add(cursor.getString(name))
            }
        }

    private fun tableColumns(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String
    ): Set<String> = db.query("PRAGMA table_info(`$table`)").use { cursor ->
        buildSet {
            val name = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) add(cursor.getString(name))
        }
    }

    private fun isUniqueIndex(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        index: String
    ): Boolean = db.query("PRAGMA index_list(`$table`)").use { cursor ->
        val name = cursor.getColumnIndexOrThrow("name")
        val unique = cursor.getColumnIndexOrThrow("unique")
        while (cursor.moveToNext()) {
            if (cursor.getString(name) == index) return@use cursor.getInt(unique) == 1
        }
        false
    }

    private fun primaryKeyColumns(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String
    ): List<String> = db.query("PRAGMA table_info(`$table`)").use { cursor ->
        val name = cursor.getColumnIndexOrThrow("name")
        val pk = cursor.getColumnIndexOrThrow("pk")
        buildList {
            val ordered = mutableListOf<Pair<Int, String>>()
            while (cursor.moveToNext()) if (cursor.getInt(pk) > 0) {
                ordered += cursor.getInt(pk) to cursor.getString(name)
            }
            addAll(ordered.sortedBy { it.first }.map { it.second })
        }
    }

    private companion object { const val DB_NAME = "phase1-migration-test" }
}
