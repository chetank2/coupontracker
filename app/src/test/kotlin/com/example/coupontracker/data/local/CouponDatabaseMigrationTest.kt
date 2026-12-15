package com.example.coupontracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.example.coupontracker.data.util.CouponDedupUtils

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CouponDatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "migration-test-db"

    @Before
    fun skipWhenSqliteNativeMissing() {
        val arch = System.getProperty("os.arch", "").lowercase()
        assumeFalse(
            "Skipping Room migration tests on unsupported architecture: $arch",
            arch.contains("aarch64") || arch.contains("arm64")
        )
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun migration8To9_preservesConfidenceBreakdownWithDefault() {
        createVersion8DatabaseWithSampleRow()

        val database = Room.databaseBuilder(context, CouponDatabase::class.java, dbName)
            .addMigrations(
                CouponDatabase.MIGRATION_8_9,
                CouponDatabase.MIGRATION_9_10,
                CouponDatabase.MIGRATION_10_11,
                CouponDatabase.MIGRATION_11_12,
                CouponDatabase.MIGRATION_12_13,
                CouponDatabase.MIGRATION_13_14,
                CouponDatabase.MIGRATION_14_15,
                CouponDatabase.MIGRATION_15_16,
                CouponDatabase.MIGRATION_16_17,
                CouponDatabase.MIGRATION_17_18,
                CouponDatabase.MIGRATION_18_19,
                CouponDatabase.MIGRATION_19_20,
                CouponDatabase.MIGRATION_20_21,
                CouponDatabase.MIGRATION_21_22,
                CouponDatabase.MIGRATION_22_23
            )
            .allowMainThreadQueries()
            .build()

        database.openHelper.writableDatabase.use { migratedDb ->
            assertColumnExistsWithDefault(migratedDb)
            assertExistingRowsReceiveDefault(migratedDb)
            assertCashbackColumnsRemoved(migratedDb)
            assertFieldTrustColumnExistsWithDefault(migratedDb)
        }

        database.close()
    }

    @Test
    fun migration12To13_mergesCashbackIntoDescription() {
        createVersion12DatabaseWithCashbackRow()

        val database = Room.databaseBuilder(context, CouponDatabase::class.java, dbName)
            .addMigrations(
                CouponDatabase.MIGRATION_12_13,
                CouponDatabase.MIGRATION_13_14,
                CouponDatabase.MIGRATION_14_15,
                CouponDatabase.MIGRATION_15_16,
                CouponDatabase.MIGRATION_16_17,
                CouponDatabase.MIGRATION_17_18,
                CouponDatabase.MIGRATION_18_19,
                CouponDatabase.MIGRATION_19_20,
                CouponDatabase.MIGRATION_20_21,
                CouponDatabase.MIGRATION_21_22,
                CouponDatabase.MIGRATION_22_23
            )
            .allowMainThreadQueries()
            .build()

        database.openHelper.writableDatabase.use { migratedDb ->
            migratedDb.query("SELECT description, normalizedDescription FROM coupons WHERE storeName = 'Cashback Store'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                val expectedDescription = "Limited time deal\nCashback: 30% off"
                assertEquals(expectedDescription, cursor.getString(0))
                assertEquals(
                    CouponDedupUtils.normalizeDescription(expectedDescription),
                    cursor.getString(1)
                )
            }
            assertFieldTrustColumnExistsWithDefault(migratedDb)
        }

        database.close()
    }

    @Test
    fun migration17To18_createsCouponProcessingSessionsTable() {
        createVersion17Database()

        val database = Room.databaseBuilder(context, CouponDatabase::class.java, dbName)
            .addMigrations(
                CouponDatabase.MIGRATION_17_18,
                CouponDatabase.MIGRATION_18_19,
                CouponDatabase.MIGRATION_19_20,
                CouponDatabase.MIGRATION_20_21,
                CouponDatabase.MIGRATION_21_22,
                CouponDatabase.MIGRATION_22_23
            )
            .allowMainThreadQueries()
            .build()

        database.openHelper.writableDatabase.use { migratedDb ->
            migratedDb.query("PRAGMA table_info(`coupon_processing_sessions`)").use { cursor ->
                val columnNames = buildList {
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        add(cursor.getString(nameIndex))
                    }
                }
                assertTrue("Expected coupon_processing_sessions table", columnNames.isNotEmpty())
                assertTrue("Expected sessionId column", "sessionId" in columnNames)
                assertTrue("Expected status column", "status" in columnNames)
                assertTrue("Expected metadataJson column", "metadataJson" in columnNames)
                assertTrue("Expected completedAt column", "completedAt" in columnNames)
                assertTrue("Expected sourceContentHash column", "sourceContentHash" in columnNames)
                assertTrue("Expected lastCompletedStage column", "lastCompletedStage" in columnNames)
            }
        }

        database.close()
    }

    @Test
    fun migration18To20_preservesSessionsAndAddsTypedCandidatesAndEvidence() {
        createVersionDatabase(18)
        migrateCandidateSchema(
            CouponDatabase.MIGRATION_18_19,
            CouponDatabase.MIGRATION_19_20,
            CouponDatabase.MIGRATION_20_21,
            CouponDatabase.MIGRATION_21_22,
            CouponDatabase.MIGRATION_22_23
        )
    }

    @Test
    fun migration19To20_preservesLegacyCouponsAndAddsCandidateEvidence() {
        createVersionDatabase(19)
        migrateCandidateSchema(
            CouponDatabase.MIGRATION_19_20,
            CouponDatabase.MIGRATION_20_21,
            CouponDatabase.MIGRATION_21_22,
            CouponDatabase.MIGRATION_22_23
        )

    }

    @Test
    fun migration20To21_addsRevisionLineageDismissalAndBoundaryEvidence() {
        createVersionDatabase(20)
        migrateCandidateSchema(
            CouponDatabase.MIGRATION_20_21,
            CouponDatabase.MIGRATION_21_22,
            CouponDatabase.MIGRATION_22_23
        )
    }

    private fun migrateCandidateSchema(vararg migrations: androidx.room.migration.Migration) {
        val database = Room.databaseBuilder(context, CouponDatabase::class.java, dbName)
            .addMigrations(*migrations)
            .allowMainThreadQueries()
            .build()

        database.openHelper.writableDatabase.use { migratedDb ->
            val sessionColumns = tableColumns(migratedDb, "coupon_processing_sessions")
            assertTrue("sourceContentHash" in sessionColumns)
            assertTrue("timestampConfidence" in sessionColumns)
            assertTrue("reviewCandidateCount" in sessionColumns)
            assertTrue("lastCompletedStage" in sessionColumns)
            assertTrue("configuredMode" in sessionColumns)
            assertTrue("effectiveMode" in sessionColumns)
            assertTrue("modeDowngradeReason" in sessionColumns)
            assertTrue("homeDismissedAt" in sessionColumns)
            assertTrue("layoutRevision" in sessionColumns)
            assertTrue("originalSourceUri" in sessionColumns)
            assertTrue("normalizedSourceUri" in sessionColumns)

            val candidateColumns = tableColumns(migratedDb, "coupon_processing_candidates")
            assertTrue("regionType" in candidateColumns)
            assertTrue("boundaryValidated" in candidateColumns)
            assertTrue("cropArtifactUri" in candidateColumns)
            assertTrue("cropPixelLeft" in candidateColumns)
            assertTrue("idempotencyKey" in candidateColumns)
            assertTrue("bundleValidationDecision" in candidateColumns)
            assertTrue("bundleValidationReason" in candidateColumns)
            assertTrue("bundleValidationVersion" in candidateColumns)
            assertTrue("layoutRevision" in candidateColumns)
            assertTrue("parentCandidateId" in candidateColumns)
            assertTrue("supersededByCandidateId" in candidateColumns)

            assertTrue(
                tableColumns(migratedDb, "coupon_candidate_field_evidence")
                    .containsAll(listOf("evidenceId", "candidateId", "fieldType", "status"))
            )
            assertTrue(
                tableColumns(migratedDb, "coupon_processing_global_ocr_spans")
                    .containsAll(listOf("spanId", "sessionId", "layoutRevision", "pixelLeft", "confidence"))
            )
            assertTrue(tableColumns(migratedDb, "coupon_processing_layout_snapshots").containsAll(
                listOf("sessionId", "layoutRevision", "state", "candidateCount")
            ))
            assertTrue(
                tableColumns(migratedDb, "coupon_candidate_boundary_evidence").containsAll(
                    listOf("evidenceId", "layoutRevision", "source", "status")
                )
            )
            assertTrue(
                tableColumns(migratedDb, "coupon_candidate_ocr_spans")
                    .containsAll(listOf("spanId", "candidateId", "cropLeft", "sourceLeft"))
            )
        }
        database.close()
    }

    private fun tableColumns(db: SupportSQLiteDatabase, table: String): Set<String> =
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            buildSet {
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) add(cursor.getString(nameIndex))
            }
        }

    private fun createVersion8DatabaseWithSampleRow() {
        context.deleteDatabase(dbName)

        val schema = loadSchemaJson(8)
        val openHelperFactory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    applySchema(schema, db)
                    seedCouponRow(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    // Not needed for tests
                }
            })
            .build()

        val helper = openHelperFactory.create(configuration)
        helper.writableDatabase.close()
        helper.close()
    }

    private fun createVersion12DatabaseWithCashbackRow() {
        context.deleteDatabase(dbName)

        val schema = loadSchemaJson(12)
        val openHelperFactory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(12) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    applySchema(schema, db)
                    seedTypedCashbackRow(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    // Not needed for tests
                }
            })
            .build()

        val helper = openHelperFactory.create(configuration)
        helper.writableDatabase.close()
        helper.close()
    }

    private fun createVersion17Database() {
        createVersionDatabase(17)
    }

    private fun createVersionDatabase(version: Int) {
        context.deleteDatabase(dbName)

        val schema = loadSchemaJson(version)
        val openHelperFactory = FrameworkSQLiteOpenHelperFactory()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    applySchema(schema, db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    // Not needed for tests
                }
            })
            .build()

        val helper = openHelperFactory.create(configuration)
        helper.writableDatabase.close()
        helper.close()
    }

    private fun applySchema(schema: JSONObject, db: SupportSQLiteDatabase) {
        val database = schema.getJSONObject("database")
        val entities = database.getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            db.execSQL(createSql)
            val indices = entity.optJSONArray("indices") ?: JSONArray()
            for (i in 0 until indices.length()) {
                val indexSql = indices.getJSONObject(i)
                    .getString("createSql")
                    .replace("\${TABLE_NAME}", tableName)
                db.execSQL(indexSql)
            }
        }

        val setupQueries = database.optJSONArray("setupQueries") ?: JSONArray()
        for (i in 0 until setupQueries.length()) {
            val rawQuery = setupQueries.getString(i)
            val resolvedQuery = if (rawQuery.contains("\${TABLE_NAME}")) {
                val tableName = database.getJSONArray("entities")
                    .getJSONObject(0)
                    .getString("tableName")
                rawQuery.replace("\${TABLE_NAME}", tableName)
            } else {
                rawQuery
            }
            db.execSQL(resolvedQuery)
        }
    }

    private fun seedCouponRow(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO coupons (
                storeName,
                description,
                cashbackAmount,
                isPriority,
                usageCount,
                createdAt,
                updatedAt
            ) VALUES (
                'Just',
                'Sample description',
                0.0,
                0,
                0,
                0,
                0
            )
            """.trimIndent()
        )
    }

    private fun seedTypedCashbackRow(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO coupons (
                storeName,
                description,
                cashbackAmount,
                cashbackType,
                cashbackValueNum,
                cashbackCurrency,
                isPriority,
                usageCount,
                extractionConfidenceBreakdown,
                createdAt,
                updatedAt,
                needsAttention,
                storeNameEvidence
            ) VALUES (
                'Cashback Store',
                'Limited time deal',
                0.0,
                'percent',
                30.0,
                'INR',
                0,
                0,
                '{}',
                0,
                0,
                0,
                '[]'
            )
            """.trimIndent()
        )
    }

    private fun assertColumnExistsWithDefault(db: SupportSQLiteDatabase) {
        db.query("PRAGMA table_info(`coupons`)").use { cursor ->
            var found = false
            val nameIndex = cursor.getColumnIndex("name")
            val notNullIndex = cursor.getColumnIndex("notnull")
            val defaultIndex = cursor.getColumnIndex("dflt_value")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex).equals("extractionConfidenceBreakdown", ignoreCase = true)) {
                    found = true
                    val isNotNull = cursor.getInt(notNullIndex)
                    val defaultValue = cursor.getString(defaultIndex)
                    assertEquals(1, isNotNull)
                    assertEquals("'{}'", defaultValue)
                }
            }
            assertTrue("Expected extractionConfidenceBreakdown column to exist", found)
        }
    }

    private fun assertExistingRowsReceiveDefault(db: SupportSQLiteDatabase) {
        db.query("SELECT extractionConfidenceBreakdown FROM coupons").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("{}", cursor.getString(0))
        }
    }

    private fun assertCashbackColumnsRemoved(db: SupportSQLiteDatabase) {
        db.query("PRAGMA table_info(`coupons`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            val columnNames = buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getString(nameIndex))
                }
            }
            assertTrue("cashbackAmount column should be removed", "cashbackAmount" !in columnNames)
            assertTrue("cashbackType column should be removed", "cashbackType" !in columnNames)
            assertTrue("cashbackValueNum column should be removed", "cashbackValueNum" !in columnNames)
            assertTrue("cashbackCurrency column should be removed", "cashbackCurrency" !in columnNames)
        }
    }

    private fun assertFieldTrustColumnExistsWithDefault(db: SupportSQLiteDatabase) {
        db.query("PRAGMA table_info(`coupons`)").use { cursor ->
            var found = false
            val nameIndex = cursor.getColumnIndex("name")
            val notNullIndex = cursor.getColumnIndex("notnull")
            val defaultIndex = cursor.getColumnIndex("dflt_value")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex).equals("fieldTrustJson", ignoreCase = true)) {
                    found = true
                    assertEquals(1, cursor.getInt(notNullIndex))
                    assertEquals("'{}'", cursor.getString(defaultIndex))
                }
            }
            assertTrue("Expected fieldTrustJson column to exist", found)
        }
        db.query("SELECT fieldTrustJson FROM coupons").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("{}", cursor.getString(0))
        }
    }

    private fun loadSchemaJson(version: Int): JSONObject {
        val directPath = File("schemas/com.example.coupontracker.data.local.CouponDatabase/$version.json")
        if (directPath.exists()) {
            return JSONObject(directPath.readText())
        }
        val modulePath = File("app/schemas/com.example.coupontracker.data.local.CouponDatabase/$version.json")
        if (modulePath.exists()) {
            return JSONObject(modulePath.readText())
        }
        throw IllegalStateException("Schema file for version $version not found")
    }
}
