package com.example.coupontracker.data.local

import android.content.ContentValues
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.util.CouponDedupUtils
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainVersion8MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val databaseName = "pr185-migration-test.db"
    private val schemaDirectory = CouponDatabase::class.java.name
    private val ids = listOf(3, 27, 52)
    private val confidence = listOf("""{ "store": 0.75 }""", "", "{}")
    private val offers = mapOf(3 to "  synthetic offer\n", 27 to "")

    @Test
    fun mainVersion8() = verifyUpgrade("main-v8.json", hasOffers = true, hasConfidence = true)

    @Test
    fun galleryVersion8() = verifyUpgrade("$schemaDirectory/8.json", hasOffers = false)

    @Test
    fun version7() = verifyUpgrade("$schemaDirectory/7.json", hasOffers = true)

    private fun verifyUpgrade(asset: String, hasOffers: Boolean, hasConfidence: Boolean = false) {
        context.deleteDatabase(databaseName)
        try {
            seed(asset, hasOffers, hasConfidence)
            withRoom { room ->
                assertEquals(23, room.openHelper.writableDatabase.version)
            }
            withRoom { room ->
                val db = room.openHelper.writableDatabase
                db.query("SELECT * FROM coupons ORDER BY id").use { rows ->
                    fun field(name: String) = rows.getString(rows.getColumnIndexOrThrow(name))
                    for ((index, id) in ids.withIndex()) {
                        assertTrue(rows.moveToNext())
                        assertEquals(id.toString(), field("id"))
                        assertEquals("Store $id", field("storeName"))
                        assertEquals("TEST$id", field("redeemCode"))
                        assertEquals("1900000000000", field("expiryDate"))
                        assertEquals("image-$id", field("imageUri"))
                        assertEquals("100", field("createdAt"))
                        assertEquals("150", field("updatedAt"))
                        assertEquals(if (hasConfidence) confidence[index] else "{}", field("extractionConfidenceBreakdown"))
                        val description = "Offer $id\nCashback: ₹10 off"
                        assertEquals(description, field("description"))
                        assertEquals(CouponDedupUtils.normalizeDescription(description), field("normalizedDescription"))
                    }
                    assertFalse(rows.moveToNext())
                }
                if (hasOffers) {
                    assertArchive(db, offers)
                    db.execSQL("DELETE FROM coupons WHERE id = 3")
                    assertArchive(db, offers - 3)
                    db.execSQL("DELETE FROM coupons")
                    assertArchive(db, emptyMap())
                } else {
                    db.query("SELECT 1 FROM sqlite_master WHERE name IN ('legacy_coupon_offers', 'delete_legacy_coupon_offer')").use {
                        assertFalse(it.moveToFirst())
                    }
                }
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    private fun assertArchive(db: SupportSQLiteDatabase, expected: Map<Int, String>) {
        db.query("SELECT couponId, offerText FROM legacy_coupon_offers ORDER BY couponId").use { rows ->
            for ((id, text) in expected) {
                assertTrue(rows.moveToNext())
                assertEquals(id, rows.getInt(0))
                assertEquals(text, rows.getString(1))
            }
            assertFalse(rows.moveToNext())
        }
    }

    private fun seed(asset: String, hasOffers: Boolean, hasConfidence: Boolean) {
        // Main's export has a placeholder identity hash. Exercise its actual tables and indices.
        val schema = instrumentation.context.assets.open(asset).bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
        context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                fun create(definition: JSONObject) {
                    db.execSQL(definition.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                }
                create(entity)
                val indices = entity.getJSONArray("indices")
                for (j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            for ((index, id) in ids.withIndex()) {
                db.insertOrThrow("coupons", null, ContentValues().apply {
                    put("id", id)
                    put("storeName", "Store $id")
                    put("description", "Offer $id")
                    put("cashbackAmount", 10.0)
                    put("expiryDate", 1900000000000L)
                    put("redeemCode", "TEST$id")
                    put("imageUri", "image-$id")
                    put("isPriority", 1)
                    put("usageCount", 2)
                    put("createdAt", 100)
                    put("updatedAt", 150)
                    if (hasOffers) put("offerText", offers[id])
                    if (hasConfidence) put("extractionConfidenceBreakdown", confidence[index])
                })
            }
            db.version = schema.getInt("version")
        }
    }

    private fun withRoom(check: (CouponDatabase) -> Unit) {
        val room = openRoom()
        try {
            check(room)
        } finally {
            room.close()
        }
    }

    private fun openRoom() = Room.databaseBuilder(context, CouponDatabase::class.java, databaseName)
        .addMigrations(
            CouponDatabase.MIGRATION_7_8,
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
            CouponDatabase.MIGRATION_22_23,
        ).build()
}
