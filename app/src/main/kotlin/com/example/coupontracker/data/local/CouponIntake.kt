package com.example.coupontracker.data.local

import androidx.room.*

@Entity(tableName = "coupon_intake_batches", indices = [Index("status"), Index("createdAt"), Index("claimExpiresAt")])
data class CouponIntakeBatch(
    @PrimaryKey val batchId: String,
    val sourceType: String,
    val status: String,
    val itemCount: Int,
    val readyItemCount: Int = 0,
    val failedItemCount: Int = 0,
    val claimToken: String? = null,
    val claimedAt: Long? = null,
    val claimExpiresAt: Long? = null,
    val attempt: Int = 0,
    val createdAt: Long,
    val completedAt: Long? = null
)

@Entity(
    tableName = "coupon_intake_items",
    primaryKeys = ["batchId", "itemId"],
    indices = [
        Index(value = ["batchId", "ordinal"], unique = true),
        Index(value = ["sessionId"]),
        Index("status")
    ]
)
data class CouponIntakeItem(
    val batchId: String,
    val itemId: String,
    val ordinal: Int,
    val originalUri: String,
    val durableUri: String? = null,
    val mimeType: String? = null,
    val mediaKind: String,
    val sourceType: String,
    val status: String = "STAGING",
    val failureCode: String? = null,
    val sessionId: String? = null,
    val createdAt: Long
) { val idempotencyKey: String get() = "$batchId:$itemId" }

data class ClaimedCouponIntakeBatch(val batch: CouponIntakeBatch, val items: List<CouponIntakeItem>)

@Dao
interface CouponIntakeDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertBatch(batch: CouponIntakeBatch)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertItem(item: CouponIntakeItem)
    @Update suspend fun updateBatch(batch: CouponIntakeBatch)
    @Update suspend fun updateItem(item: CouponIntakeItem)
    @Query("SELECT * FROM coupon_intake_batches WHERE batchId = :batchId") suspend fun getBatch(batchId: String): CouponIntakeBatch?
    @Query("SELECT * FROM coupon_intake_items WHERE batchId = :batchId ORDER BY ordinal") suspend fun getItems(batchId: String): List<CouponIntakeItem>

    @Query("SELECT * FROM coupon_intake_items WHERE sessionId=:id ORDER BY batchId, itemId")
    suspend fun linkedItems(id: String): List<CouponIntakeItem>

    @Query("DELETE FROM coupon_intake_items WHERE sessionId=:id AND status='SUBMITTED'")
    suspend fun deleteSubmittedLinks(id: String): Int

    // Keep original counts on surviving batches. A sibling must not gain single-image admission.
    @Query("""
        DELETE FROM coupon_intake_batches WHERE batchId=:batchId
        AND NOT EXISTS (SELECT 1 FROM coupon_intake_items WHERE batchId=:batchId)
    """)
    suspend fun deleteEmptyBatch(batchId: String): Int

    @Query("UPDATE coupon_intake_batches SET status='CLAIMED', claimToken=:token, claimedAt=:now, claimExpiresAt=:expiresAt, attempt=attempt+1 WHERE batchId=:batchId AND (status='READY' OR (status='PARTIAL_FAILURE' AND EXISTS (SELECT 1 FROM coupon_intake_items i WHERE i.batchId=:batchId AND i.status='READY')) OR (status='CLAIMED' AND claimExpiresAt <= :now))")
    suspend fun claimCas(batchId: String, token: String, now: Long, expiresAt: Long): Int
    @Query("UPDATE coupon_intake_batches SET claimToken=:token, claimedAt=:now, claimExpiresAt=:expiresAt, attempt=attempt+1 WHERE batchId=:batchId AND status='STAGING' AND (claimToken IS NULL OR claimExpiresAt <= :now)")
    suspend fun claimStagingCas(batchId: String, token: String, now: Long, expiresAt: Long): Int
    @Query("SELECT COUNT(*) FROM coupon_intake_batches WHERE batchId=:batchId AND claimToken=:token AND claimExpiresAt > :now AND status IN ('STAGING','CLAIMED')")
    suspend fun ownedCount(batchId: String, token: String, now: Long): Int
    @Query("UPDATE coupon_intake_items SET status='READY', durableUri=:durableUri, mimeType=:mimeType, mediaKind=:mediaKind, sourceType=:sourceType, failureCode=NULL WHERE batchId=:batchId AND itemId=:itemId AND status='STAGING' AND EXISTS (SELECT 1 FROM coupon_intake_batches b WHERE b.batchId=:batchId AND b.claimToken=:token AND b.claimExpiresAt > :now AND b.status='STAGING')")
    suspend fun readyOwned(batchId: String, itemId: String, durableUri: String, mimeType: String, mediaKind: String, sourceType: String, token: String, now: Long): Int
    @Query("UPDATE coupon_intake_items SET status='SUBMITTED', sessionId=:sessionId, failureCode=NULL WHERE batchId=:batchId AND itemId=:itemId AND status IN ('READY','SUBMITTED') AND (sessionId IS NULL OR sessionId=:sessionId) AND EXISTS (SELECT 1 FROM coupon_intake_batches b WHERE b.batchId=:batchId AND b.claimToken=:token AND b.claimExpiresAt > :now AND b.status='CLAIMED')")
    suspend fun linkSessionOwned(batchId: String, itemId: String, sessionId: String, token: String, now: Long): Int
    @Query("UPDATE coupon_intake_items SET status='FAILED', failureCode=:code WHERE batchId=:batchId AND itemId=:itemId AND status IN ('READY','STAGING') AND EXISTS (SELECT 1 FROM coupon_intake_batches b WHERE b.batchId=:batchId AND b.claimToken=:token AND b.claimExpiresAt > :now AND b.status IN ('STAGING','CLAIMED'))")
    suspend fun failItemOwned(batchId: String, itemId: String, code: String, token: String, now: Long): Int
    @Query("UPDATE coupon_intake_batches SET status=:status, itemCount=:itemCount, readyItemCount=:ready, failedItemCount=:failed, claimToken=NULL, claimedAt=NULL, claimExpiresAt=NULL, completedAt=:completedAt WHERE batchId=:batchId AND claimToken=:token AND claimExpiresAt > :now AND status=:expectedStatus")
    suspend fun settleOwned(batchId: String, token: String, expectedStatus: String, status: String, itemCount: Int, ready: Int, failed: Int, now: Long, completedAt: Long?): Int
}
