package com.example.coupontracker.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.CouponDedupUtils

@Database(
    entities = [
        Coupon::class,
        LearnedPattern::class,          // V2: Pattern storage
        ExtractionFeedback::class,      // V2: Feedback & telemetry
        ValidatorFeedbackRecord::class, // Validator override & correction dataset
        CouponProcessingSession::class,
        CouponProcessingCandidate::class,
        CouponCandidateFieldEvidence::class,
        CouponProcessingGlobalOcrSpan::class,
        CouponCandidateOcrSpan::class,
        CouponCandidateBoundaryEvidence::class,
        CouponProcessingStageLease::class,
        CouponProcessingStageEvent::class,
        CouponProcessingLayoutSnapshot::class
        ,CouponIntakeBatch::class,
        CouponIntakeItem::class
    ],
    version = 23,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class CouponDatabase : RoomDatabase() {
    abstract fun couponDao(): CouponDao
    abstract fun learnedPatternDao(): LearnedPatternDao              // V2: Pattern management
    abstract fun extractionFeedbackDao(): ExtractionFeedbackDao      // V2: Feedback management
    abstract fun validatorFeedbackDao(): ValidatorFeedbackDao        // Validator dataset management
    abstract fun couponProcessingSessionDao(): CouponProcessingSessionDao
    abstract fun couponProcessingCandidateDao(): CouponProcessingCandidateDao
    abstract fun couponCandidateFieldEvidenceDao(): CouponCandidateFieldEvidenceDao
    abstract fun couponProcessingGlobalOcrSpanDao(): CouponProcessingGlobalOcrSpanDao
    abstract fun couponCandidateOcrSpanDao(): CouponCandidateOcrSpanDao
    abstract fun couponCandidateBoundaryEvidenceDao(): CouponCandidateBoundaryEvidenceDao
    abstract fun couponProcessingStageLeaseDao(): CouponProcessingStageLeaseDao
    abstract fun couponProcessingStageEventDao(): CouponProcessingStageEventDao
    abstract fun couponProcessingLayoutSnapshotDao(): CouponProcessingLayoutSnapshotDao
    abstract fun couponIntakeDao(): CouponIntakeDao

    companion object {
        const val DATABASE_NAME = "coupon_database"

        // Migration from version 2 to 3 (adding new coupon fields)
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Add new columns to the coupons table
                database.execSQL("ALTER TABLE coupons ADD COLUMN minimumPurchase REAL")
                database.execSQL("ALTER TABLE coupons ADD COLUMN maximumDiscount REAL")
                database.execSQL("ALTER TABLE coupons ADD COLUMN isPriority INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupons ADD COLUMN paymentMethod TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN usageLimit INTEGER")
                database.execSQL("ALTER TABLE coupons ADD COLUMN usageCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupons ADD COLUMN reminderDate INTEGER")
                database.execSQL("ALTER TABLE coupons ADD COLUMN platformType TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupons ADD COLUMN normalizedDescription TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN imagePhash TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN imageSignature TEXT")

                database.query("SELECT id, description FROM coupons").use { cursor ->
                    val updateStatement = database.compileStatement(
                        "UPDATE coupons SET normalizedDescription = ? WHERE id = ?"
                    )
                    try {
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            val description = cursor.getString(1)
                            val normalized = CouponDedupUtils.normalizeDescription(description)
                            updateStatement.bindString(1, normalized)
                            updateStatement.bindLong(2, id)
                            updateStatement.executeUpdateDelete()
                            updateStatement.clearBindings()
                        }
                    } finally {
                        updateStatement.close()
                    }
                }

                // The legacy database only stored URIs to coupon images, so we cannot
                // backfill perceptual hashes or signatures for existing rows. The new
                // columns remain null until fresh image data is processed.
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupons_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `normalizedDescription` TEXT,
                        `expiryDate` INTEGER,
                        `cashbackAmount` REAL NOT NULL,
                        `redeemCode` TEXT,
                        `imageUri` TEXT,
                        `imagePhash` TEXT,
                        `imageSignature` TEXT,
                        `category` TEXT,
                        `status` TEXT,
                        `minimumPurchase` REAL,
                        `maximumDiscount` REAL,
                        `isPriority` INTEGER NOT NULL DEFAULT 0,
                        `paymentMethod` TEXT,
                        `usageLimit` INTEGER,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `reminderDate` INTEGER,
                        `platformType` TEXT,
                        `rating` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    INSERT INTO `coupons_new` (
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `imageUri`, `imagePhash`, `imageSignature`,
                        `category`, `status`, `minimumPurchase`, `maximumDiscount`, `isPriority`,
                        `paymentMethod`, `usageLimit`, `usageCount`, `reminderDate`, `platformType`,
                        `rating`, `createdAt`, `updatedAt`
                    )
                    SELECT
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `imageUri`, `imagePhash`, `imageSignature`,
                        `category`, `status`, `minimumPurchase`, `maximumDiscount`, `isPriority`,
                        `paymentMethod`, `usageLimit`, `usageCount`, `reminderDate`, `platformType`,
                        `rating`, `createdAt`, `updatedAt`
                    FROM `coupons`
                    """.trimIndent()
                )

                database.execSQL("DROP TABLE `coupons`")
                database.execSQL("ALTER TABLE `coupons_new` RENAME TO `coupons`")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Add new typed cashback fields
                database.execSQL("ALTER TABLE coupons ADD COLUMN cashbackType TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN cashbackValueNum REAL")
                database.execSQL("ALTER TABLE coupons ADD COLUMN cashbackCurrency TEXT DEFAULT 'INR'")

                // Migrate existing cashbackAmount data to typed fields
                // This query attempts to detect percentages vs amounts based on value and description
                database.execSQL("""
                    UPDATE coupons SET
                        cashbackType = CASE
                            WHEN cashbackAmount <= 100 AND (
                                description LIKE '%off%'
                                OR instr(description, '%') > 0
                                OR description LIKE '%percent%'
                            ) THEN 'percent'
                            ELSE 'amount'
                        END,
                        cashbackValueNum = cashbackAmount
                    WHERE cashbackType IS NULL
                """)
            }
        }
        
        /**
         * V2 Architecture Migration: Add pattern learning and feedback tables
         * Version 6 → 7
         * 
         * Changes:
         * - Creates learned_patterns_v1 table for storing extraction patterns
         * - Creates extraction_feedback_v1 table for user feedback and telemetry
         * - Adds indices for efficient queries
         * - Zero impact on existing coupons table
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Create learned_patterns_v1 table
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `learned_patterns_v1` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `brand` TEXT,
                        `fieldType` TEXT NOT NULL,
                        `regex` TEXT NOT NULL,
                        `weight` REAL NOT NULL DEFAULT 0.0,
                        `source` TEXT NOT NULL,
                        `sampleValue` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL DEFAULT 1,
                        `attemptCount` INTEGER NOT NULL DEFAULT 1
                    )
                """.trimIndent())
                
                // Create indices for learned_patterns_v1
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_learned_patterns_v1_fieldType` ON `learned_patterns_v1` (`fieldType`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_learned_patterns_v1_brand` ON `learned_patterns_v1` (`brand`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_learned_patterns_v1_weight` ON `learned_patterns_v1` (`weight` DESC)")
                
                // Create extraction_feedback_v1 table
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `extraction_feedback_v1` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `couponId` INTEGER,
                        `extractionStrategy` TEXT NOT NULL,
                        `feedbackType` TEXT NOT NULL,
                        `originalValues` TEXT NOT NULL,
                        `correctedValues` TEXT,
                        `signalsJson` TEXT NOT NULL,
                        `runPathJson` TEXT NOT NULL,
                        `deviceInfo` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `consentGiven` INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                
                // Create indices for extraction_feedback_v1
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_extraction_feedback_v1_timestamp` ON `extraction_feedback_v1` (`timestamp` DESC)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_extraction_feedback_v1_extractionStrategy` ON `extraction_feedback_v1` (`extractionStrategy`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_extraction_feedback_v1_feedbackType` ON `extraction_feedback_v1` (`feedbackType`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_extraction_feedback_v1_couponId` ON `extraction_feedback_v1` (`couponId`)")
                
                android.util.Log.d("CouponDatabase", "✅ V2 Migration 6→7 complete: Pattern learning and feedback tables created")
            }
        }

        // Main and gallery have different layouts under the same version number.
        private fun couponColumns(database: SupportSQLiteDatabase): Set<String> =
            database.query("PRAGMA table_info(coupons)").use { cursor ->
                val name = cursor.getColumnIndexOrThrow("name")
                buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(name))
                }
            }

        private fun archiveLegacyOffers(database: SupportSQLiteDatabase, columns: Set<String>) {
            if ("offerText" !in columns) return
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS legacy_coupon_offers " +
                    "(couponId INTEGER PRIMARY KEY NOT NULL, offerText TEXT NOT NULL)"
            )
            database.execSQL(
                "INSERT OR IGNORE INTO legacy_coupon_offers (couponId, offerText) " +
                    "SELECT id, offerText FROM coupons WHERE offerText IS NOT NULL"
            )
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = couponColumns(database)
                archiveLegacyOffers(database, columns)
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `coupons_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `normalizedDescription` TEXT,
                        `expiryDate` INTEGER,
                        `cashbackAmount` REAL NOT NULL,
                        `redeemCode` TEXT,
                        `cashbackType` TEXT,
                        `cashbackValueNum` REAL,
                        `cashbackCurrency` TEXT,
                        `imageUri` TEXT,
                        `imagePhash` TEXT,
                        `imageSignature` TEXT,
                        `category` TEXT,
                        `status` TEXT,
                        `minimumPurchase` REAL,
                        `maximumDiscount` REAL,
                        `isPriority` INTEGER NOT NULL DEFAULT 0,
                        `paymentMethod` TEXT,
                        `usageLimit` INTEGER,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `reminderDate` INTEGER,
                        `platformType` TEXT,
                        `rating` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                """.trimIndent())

                database.execSQL("""
                    INSERT INTO `coupons_new` (
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`, `rating`, `createdAt`, `updatedAt`
                    )
                    SELECT
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`, `rating`, `createdAt`, `updatedAt`
                    FROM `coupons`
                """.trimIndent())

                database.execSQL("DROP TABLE `coupons`")
                database.execSQL("ALTER TABLE `coupons_new` RENAME TO `coupons`")

                android.util.Log.d("CouponDatabase", "✅ Migration 7→8 complete: offerText column removed")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val columns = couponColumns(database)
                archiveLegacyOffers(database, columns)
                val confidence = if ("extractionConfidenceBreakdown" in columns) {
                    "COALESCE(`extractionConfidenceBreakdown`, '{}')"
                } else {
                    "'{}'"
                }
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupons_v9` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `normalizedDescription` TEXT,
                        `expiryDate` INTEGER,
                        `cashbackAmount` REAL NOT NULL,
                        `redeemCode` TEXT,
                        `cashbackType` TEXT,
                        `cashbackValueNum` REAL,
                        `cashbackCurrency` TEXT,
                        `imageUri` TEXT,
                        `imagePhash` TEXT,
                        `imageSignature` TEXT,
                        `category` TEXT,
                        `status` TEXT,
                        `minimumPurchase` REAL,
                        `maximumDiscount` REAL,
                        `isPriority` INTEGER NOT NULL DEFAULT 0,
                        `paymentMethod` TEXT,
                        `usageLimit` INTEGER,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `reminderDate` INTEGER,
                        `platformType` TEXT,
                        `extractionQualityScore` INTEGER,
                        `extractionConfidenceBreakdown` TEXT NOT NULL DEFAULT '{}',
                        `extractionStage` TEXT,
                        `extractionRunPath` TEXT,
                        `extractionTimestamp` INTEGER,
                        `rating` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                database.execSQL(
                    """
                    INSERT INTO `coupons_v9` (
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`, `extractionQualityScore`, `extractionConfidenceBreakdown`,
                        `extractionStage`, `extractionRunPath`, `extractionTimestamp`, `rating`, `createdAt`, `updatedAt`
                    )
                    SELECT
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`,
                        NULL AS `extractionQualityScore`,
                        $confidence AS `extractionConfidenceBreakdown`,
                        NULL AS `extractionStage`,
                        NULL AS `extractionRunPath`,
                        COALESCE(`updatedAt`, `createdAt`) AS `extractionTimestamp`,
                        `rating`, `createdAt`, `updatedAt`
                    FROM `coupons`
                    """.trimIndent()
                )

                database.execSQL("DROP TABLE `coupons`")
                database.execSQL("ALTER TABLE `coupons_v9` RENAME TO `coupons`")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupons_v10` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `normalizedDescription` TEXT,
                        `expiryDate` INTEGER,
                        `cashbackAmount` REAL NOT NULL,
                        `redeemCode` TEXT,
                        `cashbackType` TEXT,
                        `cashbackValueNum` REAL,
                        `cashbackCurrency` TEXT,
                        `imageUri` TEXT,
                        `imagePhash` TEXT,
                        `imageSignature` TEXT,
                        `category` TEXT,
                        `status` TEXT,
                        `minimumPurchase` REAL,
                        `maximumDiscount` REAL,
                        `isPriority` INTEGER NOT NULL DEFAULT 0,
                        `paymentMethod` TEXT,
                        `usageLimit` INTEGER,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `reminderDate` INTEGER,
                        `platformType` TEXT,
                        `extractionQualityScore` INTEGER,
                        `extractionConfidenceBreakdown` TEXT NOT NULL DEFAULT '{}',
                        `extractionStage` TEXT,
                        `extractionRunPath` TEXT,
                        `extractionTimestamp` INTEGER,
                        `rating` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `needsAttention` INTEGER NOT NULL DEFAULT 0,
                        `storeNameSource` TEXT,
                        `storeNameEvidence` TEXT NOT NULL DEFAULT '[]'
                    )
                    """.trimIndent()
                )

                database.execSQL(
                    """
                    INSERT INTO `coupons_v10` (
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`, `extractionQualityScore`, `extractionConfidenceBreakdown`,
                        `extractionStage`, `extractionRunPath`, `extractionTimestamp`, `rating`, `createdAt`, `updatedAt`,
                        `needsAttention`, `storeNameSource`, `storeNameEvidence`
                    )
                    SELECT
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`,
                        `extractionQualityScore`, `extractionConfidenceBreakdown`,
                        `extractionStage`, `extractionRunPath`, `extractionTimestamp`, `rating`, `createdAt`, `updatedAt`,
                        0 AS `needsAttention`,
                        NULL AS `storeNameSource`,
                        '[]' AS `storeNameEvidence`
                    FROM `coupons`
                    """.trimIndent()
                )

                database.execSQL("DROP TABLE `coupons`")
                database.execSQL("ALTER TABLE `coupons_v10` RENAME TO `coupons`")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupons_v11` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `normalizedDescription` TEXT,
                        `expiryDate` INTEGER,
                        `cashbackAmount` REAL NOT NULL,
                        `redeemCode` TEXT,
                        `cashbackType` TEXT,
                        `cashbackValueNum` REAL,
                        `cashbackCurrency` TEXT,
                        `imageUri` TEXT,
                        `imagePhash` TEXT,
                        `imageSignature` TEXT,
                        `category` TEXT,
                        `status` TEXT,
                        `minimumPurchase` REAL,
                        `maximumDiscount` REAL,
                        `isPriority` INTEGER NOT NULL DEFAULT 0,
                        `paymentMethod` TEXT,
                        `usageLimit` INTEGER,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `reminderDate` INTEGER,
                        `platformType` TEXT,
                        `extractionQualityScore` INTEGER,
                        `extractionConfidenceBreakdown` TEXT NOT NULL DEFAULT '{}',
                        `extractionStage` TEXT,
                        `extractionRunPath` TEXT,
                        `extractionTimestamp` INTEGER,
                        `rating` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `needsAttention` INTEGER NOT NULL DEFAULT 0,
                        `storeNameSource` TEXT,
                        `storeNameEvidence` TEXT NOT NULL DEFAULT '[]'
                    )
                    """.trimIndent()
                )

                database.execSQL(
                    """
                    INSERT INTO `coupons_v11` (
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`, `extractionQualityScore`, `extractionConfidenceBreakdown`,
                        `extractionStage`, `extractionRunPath`, `extractionTimestamp`, `rating`, `createdAt`, `updatedAt`,
                        `needsAttention`, `storeNameSource`, `storeNameEvidence`
                    )
                    SELECT
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `cashbackAmount`, `redeemCode`, `cashbackType`, `cashbackValueNum`, `cashbackCurrency`,
                        `imageUri`, `imagePhash`, `imageSignature`, `category`, `status`,
                        `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`, `usageLimit`,
                        `usageCount`, `reminderDate`, `platformType`,
                        `extractionQualityScore`, `extractionConfidenceBreakdown`,
                        `extractionStage`, `extractionRunPath`, `extractionTimestamp`, `rating`, `createdAt`, `updatedAt`,
                        `needsAttention`, `storeNameSource`, COALESCE(`storeNameEvidence`, '[]')
                    FROM `coupons`
                    """.trimIndent()
                )

                database.execSQL("DROP TABLE `coupons`")
                database.execSQL("ALTER TABLE `coupons_v11` RENAME TO `coupons`")

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `validator_feedback_v1` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `fieldOutcomesJson` TEXT NOT NULL,
                        `rationaleJson` TEXT NOT NULL,
                        `metadataJson` TEXT NOT NULL,
                        `ocrHash` TEXT,
                        `ocrPreview` TEXT,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_validator_feedback_v1_timestamp` ON `validator_feedback_v1` (`timestamp` DESC)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_validator_feedback_v1_eventType` ON `validator_feedback_v1` (`eventType`)"
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupons ADD COLUMN reminderLeadTimeMinutes INTEGER")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupons_v13` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storeName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `normalizedDescription` TEXT,
                        `expiryDate` INTEGER,
                        `redeemCode` TEXT,
                        `imageUri` TEXT,
                        `imagePhash` TEXT,
                        `imageSignature` TEXT,
                        `category` TEXT,
                        `status` TEXT,
                        `minimumPurchase` REAL,
                        `maximumDiscount` REAL,
                        `isPriority` INTEGER NOT NULL DEFAULT 0,
                        `paymentMethod` TEXT,
                        `usageLimit` INTEGER,
                        `usageCount` INTEGER NOT NULL DEFAULT 0,
                        `reminderDate` INTEGER,
                        `reminderLeadTimeMinutes` INTEGER,
                        `platformType` TEXT,
                        `extractionQualityScore` INTEGER,
                        `extractionConfidenceBreakdown` TEXT NOT NULL DEFAULT '{}',
                        `extractionStage` TEXT,
                        `extractionRunPath` TEXT,
                        `extractionTimestamp` INTEGER,
                        `rating` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `needsAttention` INTEGER NOT NULL DEFAULT 0,
                        `storeNameSource` TEXT,
                        `storeNameEvidence` TEXT NOT NULL DEFAULT '[]'
                    )
                    """.trimIndent()
                )

                database.execSQL(
                    """
                    WITH source AS (
                        SELECT
                            `id`,
                            `storeName`,
                            `description`,
                            `expiryDate`,
                            `redeemCode`,
                            `imageUri`,
                            `imagePhash`,
                            `imageSignature`,
                            `category`,
                            `status`,
                            `minimumPurchase`,
                            `maximumDiscount`,
                            `isPriority`,
                            `paymentMethod`,
                            `usageLimit`,
                            `usageCount`,
                            `reminderDate`,
                            `reminderLeadTimeMinutes`,
                            `platformType`,
                            `extractionQualityScore`,
                            `extractionConfidenceBreakdown`,
                            `extractionStage`,
                            `extractionRunPath`,
                            `extractionTimestamp`,
                            `rating`,
                            `createdAt`,
                            `updatedAt`,
                            `needsAttention`,
                            `storeNameSource`,
                            `storeNameEvidence`,
                            CASE
                                WHEN `cashbackType` = 'percent' AND `cashbackValueNum` IS NOT NULL AND `cashbackValueNum` > 0
                                    THEN printf('Cashback: %.0f%% off', `cashbackValueNum`)
                                WHEN `cashbackValueNum` IS NOT NULL AND `cashbackValueNum` > 0
                                    THEN printf(
                                        'Cashback: %s%.0f off',
                                        CASE
                                            WHEN `cashbackCurrency` IS NULL OR TRIM(`cashbackCurrency`) = '' THEN '₹'
                                            WHEN UPPER(`cashbackCurrency`) IN ('INR', '₹', 'RS', 'RS.') THEN '₹'
                                            WHEN UPPER(`cashbackCurrency`) IN ('USD', '$') THEN '$'
                                            WHEN UPPER(`cashbackCurrency`) IN ('EUR', '€') THEN '€'
                                            WHEN UPPER(`cashbackCurrency`) IN ('GBP', '£') THEN '£'
                                            ELSE `cashbackCurrency` || ' '
                                        END,
                                        `cashbackValueNum`
                                    )
                                WHEN `cashbackAmount` IS NOT NULL AND `cashbackAmount` > 0
                                    THEN printf('Cashback: ₹%.0f off', `cashbackAmount`)
                                ELSE NULL
                            END AS `cashbackDetail`
                        FROM `coupons`
                    ),
                    enriched AS (
                        SELECT
                            `id`,
                            `storeName`,
                            `description`,
                            `expiryDate`,
                            `redeemCode`,
                            `imageUri`,
                            `imagePhash`,
                            `imageSignature`,
                            `category`,
                            `status`,
                            `minimumPurchase`,
                            `maximumDiscount`,
                            `isPriority`,
                            `paymentMethod`,
                            `usageLimit`,
                            `usageCount`,
                            `reminderDate`,
                            `reminderLeadTimeMinutes`,
                            `platformType`,
                            `extractionQualityScore`,
                            `extractionConfidenceBreakdown`,
                            `extractionStage`,
                            `extractionRunPath`,
                            `extractionTimestamp`,
                            `rating`,
                            `createdAt`,
                            `updatedAt`,
                            `needsAttention`,
                            `storeNameSource`,
                            `storeNameEvidence`,
                            `cashbackDetail`,
                            CASE
                                WHEN TRIM(COALESCE(`description`, '')) = '' THEN COALESCE(`cashbackDetail`, 'Coupon offer')
                                ELSE TRIM(`description`) ||
                                    CASE
                                        WHEN `cashbackDetail` IS NOT NULL THEN char(10) || `cashbackDetail`
                                        ELSE ''
                                    END
                            END AS `newDescription`
                        FROM source
                    )
                    INSERT INTO `coupons_v13` (
                        `id`, `storeName`, `description`, `normalizedDescription`, `expiryDate`,
                        `redeemCode`, `imageUri`, `imagePhash`, `imageSignature`, `category`,
                        `status`, `minimumPurchase`, `maximumDiscount`, `isPriority`, `paymentMethod`,
                        `usageLimit`, `usageCount`, `reminderDate`, `reminderLeadTimeMinutes`, `platformType`,
                        `extractionQualityScore`, `extractionConfidenceBreakdown`, `extractionStage`, `extractionRunPath`,
                        `extractionTimestamp`, `rating`, `createdAt`, `updatedAt`, `needsAttention`,
                        `storeNameSource`, `storeNameEvidence`
                    )
                    SELECT
                        `id`,
                        `storeName`,
                        `newDescription`,
                        LOWER(`newDescription`),
                        `expiryDate`,
                        `redeemCode`,
                        `imageUri`,
                        `imagePhash`,
                        `imageSignature`,
                        `category`,
                        `status`,
                        `minimumPurchase`,
                        `maximumDiscount`,
                        `isPriority`,
                        `paymentMethod`,
                        `usageLimit`,
                        `usageCount`,
                        `reminderDate`,
                        `reminderLeadTimeMinutes`,
                        `platformType`,
                        `extractionQualityScore`,
                        `extractionConfidenceBreakdown`,
                        `extractionStage`,
                        `extractionRunPath`,
                        `extractionTimestamp`,
                        `rating`,
                        `createdAt`,
                        `updatedAt`,
                        `needsAttention`,
                        `storeNameSource`,
                        COALESCE(`storeNameEvidence`, '[]')
                    FROM enriched
                    """.trimIndent()
                )

                database.execSQL("DROP TABLE `coupons`")
                database.execSQL("ALTER TABLE `coupons_v13` RENAME TO `coupons`")

                // Earlier table rebuilds would drop this trigger along with the old coupons.
                val hasArchive = database.query(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'legacy_coupon_offers'"
                ).use { it.moveToFirst() }
                if (hasArchive) {
                    database.execSQL(
                        """
                        CREATE TRIGGER delete_legacy_coupon_offer AFTER DELETE ON coupons
                        BEGIN
                            DELETE FROM legacy_coupon_offers WHERE couponId = OLD.id;
                        END
                        """.trimIndent()
                    )
                }

                database.query("SELECT id, description FROM `coupons`").use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow("id")
                    val descriptionIndex = cursor.getColumnIndexOrThrow("description")
                    val updateStatement = database.compileStatement(
                        "UPDATE `coupons` SET `normalizedDescription` = ? WHERE `id` = ?"
                    )
                    try {
                        while (cursor.moveToNext()) {
                            val description = cursor.getString(descriptionIndex) ?: ""
                            val normalized = CouponDedupUtils.normalizeDescription(description)
                            updateStatement.bindString(1, normalized)
                            updateStatement.bindLong(2, cursor.getLong(idIndex))
                            updateStatement.executeUpdateDelete()
                            updateStatement.clearBindings()
                        }
                    } finally {
                        updateStatement.close()
                    }
                }
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Schema v2: additive optional columns. All nullable TEXT so
                // existing rows survive untouched and writes only happen when
                // SchemaVersionFlag.isV2Enabled() is true.
                database.execSQL("ALTER TABLE coupons ADD COLUMN redeemCodes TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN primaryRedeemCode TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN storeUrl TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN offerType TEXT")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupons ADD COLUMN cleanupStatus TEXT NOT NULL DEFAULT 'NONE'")
                database.execSQL("ALTER TABLE coupons ADD COLUMN cleanupStartedAt INTEGER")
                database.execSQL("ALTER TABLE coupons ADD COLUMN cleanupFinishedAt INTEGER")
                database.execSQL("ALTER TABLE coupons ADD COLUMN cleanupError TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN lastCleanedBy TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN rawOcrText TEXT")
                database.execSQL("ALTER TABLE coupons ADD COLUMN ocrConfidence REAL")
                database.execSQL("ALTER TABLE coupons ADD COLUMN extractionSource TEXT")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupons ADD COLUMN codeState TEXT NOT NULL DEFAULT 'UNKNOWN'")
                database.execSQL("ALTER TABLE coupons ADD COLUMN expiryState TEXT NOT NULL DEFAULT 'UNKNOWN'")
                database.execSQL("ALTER TABLE coupons ADD COLUMN layoutState TEXT NOT NULL DEFAULT 'LOW_CONFIDENCE'")
                database.execSQL("ALTER TABLE coupons ADD COLUMN debugVisionEvidence TEXT")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupons ADD COLUMN fieldTrustJson TEXT NOT NULL DEFAULT '{}'")
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupon_processing_sessions` (
                        `sessionId` TEXT NOT NULL,
                        `sourceUri` TEXT,
                        `sourceType` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `totalItems` INTEGER NOT NULL,
                        `processedItems` INTEGER NOT NULL,
                        `persistedCouponCount` INTEGER NOT NULL,
                        `failureReason` TEXT,
                        `metadataJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `completedAt` INTEGER,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_coupon_processing_sessions_status` " +
                        "ON `coupon_processing_sessions` (`status`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_coupon_processing_sessions_updatedAt` " +
                        "ON `coupon_processing_sessions` (`updatedAt` DESC)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_coupon_processing_sessions_sourceUri` " +
                        "ON `coupon_processing_sessions` (`sourceUri`)"
                )
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `coupon_processing_candidates` (`sessionId` TEXT NOT NULL, `candidateId` TEXT NOT NULL, `status` TEXT NOT NULL, `normalizedBoundsJson` TEXT NOT NULL, `ownershipProofJson` TEXT NOT NULL, `cropOcrText` TEXT, `selectedCouponId` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`sessionId`, `candidateId`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_candidates_sessionId` ON `coupon_processing_candidates` (`sessionId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_candidates_status` ON `coupon_processing_candidates` (`status`)")
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN pipelineVersion TEXT NOT NULL DEFAULT 'candidate-v1'")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN configuredMode TEXT NOT NULL DEFAULT 'OFF'")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN effectiveMode TEXT NOT NULL DEFAULT 'OFF'")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN modeDowngradeReason TEXT")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN rolloutMode TEXT NOT NULL DEFAULT 'OFF'")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN sourceWidth INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN sourceHeight INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN sourceOrientation INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN sourceContentHash TEXT")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN captureTimestamp INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN timestampSource TEXT NOT NULL DEFAULT 'IMPORT_TIME_LOW'")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN timestampConfidence REAL NOT NULL DEFAULT 0.0")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN detectedCandidateCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN readyCandidateCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN reviewCandidateCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN partialCandidateCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN rejectedCandidateCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN lastCompletedStage TEXT NOT NULL DEFAULT 'ACCEPTED'")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN failureCode TEXT")

                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN regionType TEXT NOT NULL DEFAULT 'FULL_IMAGE_SENTINEL'")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN completeness TEXT NOT NULL DEFAULT 'OCCLUDED'")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN normalizedLeft REAL")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN normalizedTop REAL")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN normalizedRight REAL")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN normalizedBottom REAL")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN pixelLeft INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN pixelTop INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN pixelRight INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN pixelBottom INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN foregroundRank INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN boundaryConfidence REAL NOT NULL DEFAULT 0.0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN ownershipSource TEXT NOT NULL DEFAULT 'NONE'")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN ownershipConfidence REAL NOT NULL DEFAULT 0.0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN ownershipAmbiguous INTEGER NOT NULL DEFAULT 1")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN boundaryValidated INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN cropArtifactUri TEXT")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN cropPixelLeft INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN cropPixelTop INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN cropPixelRight INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN cropPixelBottom INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN autoSaveEligible INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN rejectionReason TEXT")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN bundleValidationDecision TEXT NOT NULL DEFAULT 'PENDING'")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN bundleValidationReason TEXT")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN bundleValidationVersion TEXT")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN repeatedSectionCount INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN idempotencyKey TEXT")

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS coupon_candidate_field_evidence (
                        evidenceId TEXT NOT NULL,
                        sessionId TEXT NOT NULL,
                        candidateId TEXT NOT NULL,
                        fieldType TEXT NOT NULL,
                        proposedValue TEXT,
                        absenceState TEXT,
                        source TEXT NOT NULL,
                        ocrSpanIdsJson TEXT NOT NULL,
                        cropRelativeBoundsJson TEXT,
                        confidence REAL NOT NULL,
                        extractionStrategy TEXT NOT NULL,
                        status TEXT NOT NULL,
                        reason TEXT,
                        timestampSource TEXT,
                        timestampConfidence REAL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(evidenceId)
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS coupon_candidate_ocr_spans (
                        spanId TEXT NOT NULL,
                        sessionId TEXT NOT NULL,
                        candidateId TEXT NOT NULL,
                        text TEXT NOT NULL,
                        cropLeft INTEGER NOT NULL,
                        cropTop INTEGER NOT NULL,
                        cropRight INTEGER NOT NULL,
                        cropBottom INTEGER NOT NULL,
                        sourceLeft INTEGER NOT NULL,
                        sourceTop INTEGER NOT NULL,
                        sourceRight INTEGER NOT NULL,
                        sourceBottom INTEGER NOT NULL,
                        confidence REAL NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(spanId)
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS coupon_processing_global_ocr_spans (
                        spanId TEXT NOT NULL,
                        sessionId TEXT NOT NULL,
                        text TEXT NOT NULL,
                        pixelLeft INTEGER NOT NULL,
                        pixelTop INTEGER NOT NULL,
                        pixelRight INTEGER NOT NULL,
                        pixelBottom INTEGER NOT NULL,
                        confidence REAL NOT NULL,
                        engine TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(spanId)
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_processing_candidates_selectedCouponId ON coupon_processing_candidates(selectedCouponId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_processing_candidates_sessionId_status ON coupon_processing_candidates(sessionId, status)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_processing_candidates_idempotencyKey ON coupon_processing_candidates(idempotencyKey)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_candidate_field_evidence_sessionId_candidateId ON coupon_candidate_field_evidence(sessionId, candidateId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_candidate_field_evidence_fieldType ON coupon_candidate_field_evidence(fieldType)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_candidate_field_evidence_status ON coupon_candidate_field_evidence(status)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_processing_global_ocr_spans_sessionId ON coupon_processing_global_ocr_spans(sessionId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_coupon_candidate_ocr_spans_sessionId_candidateId ON coupon_candidate_ocr_spans(sessionId, candidateId)")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN homeDismissedAt INTEGER")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN layoutRevision INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN layoutRevision INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN parentCandidateId TEXT")
                database.execSQL("ALTER TABLE coupon_processing_candidates ADD COLUMN supersededByCandidateId TEXT")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupon_candidate_boundary_evidence` (
                        `evidenceId` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `candidateId` TEXT NOT NULL,
                        `layoutRevision` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `normalizedLeft` REAL NOT NULL,
                        `normalizedTop` REAL NOT NULL,
                        `normalizedRight` REAL NOT NULL,
                        `normalizedBottom` REAL NOT NULL,
                        `pixelLeft` INTEGER NOT NULL,
                        `pixelTop` INTEGER NOT NULL,
                        `pixelRight` INTEGER NOT NULL,
                        `pixelBottom` INTEGER NOT NULL,
                        `confidence` REAL NOT NULL,
                        `status` TEXT NOT NULL,
                        `reason` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`evidenceId`)
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_candidate_boundary_evidence_sessionId_candidateId` ON `coupon_candidate_boundary_evidence` (`sessionId`, `candidateId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_candidate_boundary_evidence_sessionId_layoutRevision` ON `coupon_candidate_boundary_evidence` (`sessionId`, `layoutRevision`)")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(database: SupportSQLiteDatabase) {
                createIntakeTables(database)
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN originalSourceUri TEXT")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN normalizedSourceUri TEXT")
                database.execSQL("ALTER TABLE coupon_processing_sessions ADD COLUMN intakeItemKey TEXT")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_coupon_processing_sessions_intakeItemKey` ON `coupon_processing_sessions` (`intakeItemKey`)")
                database.execSQL("ALTER TABLE coupon_processing_global_ocr_spans ADD COLUMN layoutRevision INTEGER NOT NULL DEFAULT 0")
                database.execSQL("DROP INDEX IF EXISTS index_coupon_processing_global_ocr_spans_sessionId")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_global_ocr_spans_sessionId_layoutRevision` ON `coupon_processing_global_ocr_spans` (`sessionId`, `layoutRevision`)")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupon_processing_layout_snapshots` (
                        `sessionId` TEXT NOT NULL,
                        `layoutRevision` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `candidateCount` INTEGER NOT NULL,
                        `boundaryEvidenceCount` INTEGER NOT NULL,
                        `cropArtifactCount` INTEGER NOT NULL,
                        `globalOcrSpanCount` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`sessionId`, `layoutRevision`)
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_layout_snapshots_state` ON `coupon_processing_layout_snapshots` (`state`)")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupon_processing_stage_leases` (
                        `scopeKey` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `candidateId` TEXT,
                        `layoutRevision` INTEGER NOT NULL,
                        `stage` TEXT NOT NULL,
                        `ownerId` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `leaseStartedAt` INTEGER NOT NULL,
                        `leaseExpiresAt` INTEGER NOT NULL,
                        `lastOutcome` TEXT,
                        `failureCode` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`scopeKey`, `layoutRevision`, `stage`)
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_leases_sessionId_layoutRevision` ON `coupon_processing_stage_leases` (`sessionId`, `layoutRevision`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_leases_candidateId_stage` ON `coupon_processing_stage_leases` (`candidateId`, `stage`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_leases_state` ON `coupon_processing_stage_leases` (`state`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_leases_leaseExpiresAt` ON `coupon_processing_stage_leases` (`leaseExpiresAt`)")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coupon_processing_stage_events` (
                        `eventId` TEXT NOT NULL,
                        `scopeKey` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `candidateId` TEXT,
                        `layoutRevision` INTEGER NOT NULL,
                        `stage` TEXT NOT NULL,
                        `attempt` INTEGER NOT NULL,
                        `engineIdentity` TEXT,
                        `outcome` TEXT NOT NULL,
                        `inputArtifactIdentity` TEXT,
                        `startedAt` INTEGER NOT NULL,
                        `completedAt` INTEGER,
                        `latencyMs` INTEGER,
                        `failureCode` TEXT,
                        PRIMARY KEY(`eventId`)
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_events_sessionId_layoutRevision_stage` ON `coupon_processing_stage_events` (`sessionId`, `layoutRevision`, `stage`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_events_candidateId_stage` ON `coupon_processing_stage_events` (`candidateId`, `stage`)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_coupon_processing_stage_events_scopeKey_layoutRevision_stage_attempt` ON `coupon_processing_stage_events` (`scopeKey`, `layoutRevision`, `stage`, `attempt`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_processing_stage_events_completedAt` ON `coupon_processing_stage_events` (`completedAt`)")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP INDEX index_coupon_intake_items_sessionId")
                database.execSQL("CREATE INDEX index_coupon_intake_items_sessionId ON coupon_intake_items (sessionId)")
            }
        }

        private fun createIntakeTables(database: SupportSQLiteDatabase) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `coupon_intake_batches` (`batchId` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `status` TEXT NOT NULL, `itemCount` INTEGER NOT NULL, `readyItemCount` INTEGER NOT NULL, `failedItemCount` INTEGER NOT NULL, `claimToken` TEXT, `claimedAt` INTEGER, `claimExpiresAt` INTEGER, `attempt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `completedAt` INTEGER, PRIMARY KEY(`batchId`))")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_intake_batches_status` ON `coupon_intake_batches` (`status`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_intake_batches_createdAt` ON `coupon_intake_batches` (`createdAt`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_intake_batches_claimExpiresAt` ON `coupon_intake_batches` (`claimExpiresAt`)")
            database.execSQL("CREATE TABLE IF NOT EXISTS `coupon_intake_items` (`batchId` TEXT NOT NULL, `itemId` TEXT NOT NULL, `ordinal` INTEGER NOT NULL, `originalUri` TEXT NOT NULL, `durableUri` TEXT, `mimeType` TEXT, `mediaKind` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `status` TEXT NOT NULL, `failureCode` TEXT, `sessionId` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`batchId`, `itemId`))")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_coupon_intake_items_batchId_ordinal` ON `coupon_intake_items` (`batchId`, `ordinal`)")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_coupon_intake_items_sessionId` ON `coupon_intake_items` (`sessionId`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_coupon_intake_items_status` ON `coupon_intake_items` (`status`)")
        }
    }
}
