package com.example.couponprototype

import android.graphics.Bitmap
import android.graphics.Rect
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

internal enum class OwnedCropRejection {
    SOURCE_RECYCLED,
    SOURCE_CONFIG,
    PROPOSAL_ID,
    BOUNDS_UNUSABLE,
    ALLOCATION_FAILED,
    ALIAS_UNRESOLVED,
    DIMENSION_MISMATCH,
    CONFIG_MISMATCH
}

internal sealed class OwnedCropResult {
    data class Owned(val crop: OwnedCrop) : OwnedCropResult()
    data class Rejected(val reason: OwnedCropRejection) : OwnedCropResult()
}

/**
 * A crop that owns a distinct ARGB_8888 bitmap holding exactly the half-open source
 * rectangle [left, right) x [top, bottom). It never shares or recycles the source.
 */
internal class OwnedCrop private constructor(
    val sourceSha256: String,
    val proposal: RegionProposal,
    val bounds: Rect,
    val bitmap: Bitmap,
    val aliasCopied: Boolean
) : AutoCloseable {
    val identity: String =
        "$sourceSha256:${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"

    private val closes = AtomicInteger(0)

    @Volatile
    var recycledByClose: Boolean = false
        private set

    val closeCalls: Int get() = closes.get()

    override fun close() {
        if (closes.getAndIncrement() == 0) {
            if (!bitmap.isRecycled) bitmap.recycle()
            recycledByClose = true
        }
    }

    companion object {
        /** The caller has already persisted and validated this source-space rectangle. */
        fun fromPersisted(bitmap: Bitmap, hash: String, measured: RegionProposal): OwnedCrop {
            require(!bitmap.isRecycled && measured.fieldAdmission == FieldAdmission.TRUSTED)
            require(bitmap.width == measured.bounds.width() && bitmap.height == measured.bounds.height())
            require(bitmap.config == Bitmap.Config.ARGB_8888)
            return OwnedCrop(hash, measured, Rect(measured.bounds), bitmap, false)
        }

        private val PROPOSAL_ID = Regex("[A-Za-z0-9_-]{1,32}")

        internal val defaultCutter: (Bitmap, Rect) -> Bitmap = { source, box ->
            Bitmap.createBitmap(source, box.left, box.top, box.width(), box.height())
        }
        internal val defaultCopier: (Bitmap) -> Bitmap? = { it.copy(Bitmap.Config.ARGB_8888, false) }

        fun create(source: Bitmap, sourceSha256: String, proposal: RegionProposal): OwnedCrop? =
            (createChecked(source, sourceSha256, proposal) as? OwnedCropResult.Owned)?.crop

        internal fun createChecked(
            source: Bitmap,
            sourceSha256: String,
            proposal: RegionProposal,
            cutter: (Bitmap, Rect) -> Bitmap = defaultCutter,
            copier: (Bitmap) -> Bitmap? = defaultCopier
        ): OwnedCropResult = cutOwned(
            source = source,
            sourceSha256 = sourceSha256,
            proposal = proposal,
            boundsAccepted = { box -> box.isUsable(source.width, source.height) },
            originLeft = 0,
            originTop = 0,
            cutter = cutter,
            copier = copier
        )

        /**
         * Minimum side of a sub-crop cut from an existing [OwnedCrop]. It is reachable only
         * from a parent that already passed the [isUsable] 80 px gate; the detector minimum
         * and [Rect.isUsable] are unchanged.
         */
        const val MIN_SUB_CROP_SIDE_PX = 32

        /**
         * Cuts an owned sub-crop from [parent]. [proposal] bounds are in parent-crop
         * coordinates; the stored bounds and identity are in source coordinates.
         */
        fun createSubCrop(parent: OwnedCrop, proposal: RegionProposal): OwnedCrop? =
            (createSubCropChecked(parent, proposal) as? OwnedCropResult.Owned)?.crop

        internal fun createSubCropChecked(
            parent: OwnedCrop,
            proposal: RegionProposal,
            cutter: (Bitmap, Rect) -> Bitmap = defaultCutter,
            copier: (Bitmap) -> Bitmap? = defaultCopier
        ): OwnedCropResult = cutOwned(
            source = parent.bitmap,
            sourceSha256 = parent.sourceSha256,
            proposal = proposal,
            boundsAccepted = { box -> isSubCropUsable(box, parent.bitmap.width, parent.bitmap.height) },
            originLeft = parent.bounds.left,
            originTop = parent.bounds.top,
            cutter = cutter,
            copier = copier
        )

        private fun isSubCropUsable(box: Rect, parentWidth: Int, parentHeight: Int): Boolean =
            box.left >= 0 && box.top >= 0 &&
                box.right <= parentWidth && box.bottom <= parentHeight &&
                box.width() >= MIN_SUB_CROP_SIDE_PX && box.height() >= MIN_SUB_CROP_SIDE_PX

        private fun cutOwned(
            source: Bitmap,
            sourceSha256: String,
            proposal: RegionProposal,
            boundsAccepted: (Rect) -> Boolean,
            originLeft: Int,
            originTop: Int,
            cutter: (Bitmap, Rect) -> Bitmap,
            copier: (Bitmap) -> Bitmap?
        ): OwnedCropResult {
            if (source.isRecycled) return rejected(OwnedCropRejection.SOURCE_RECYCLED)
            if (source.config != Bitmap.Config.ARGB_8888) return rejected(OwnedCropRejection.SOURCE_CONFIG)
            if (!PROPOSAL_ID.matches(proposal.id)) return rejected(OwnedCropRejection.PROPOSAL_ID)
            val box = Rect(proposal.bounds)
            if (!boundsAccepted(box)) {
                return rejected(OwnedCropRejection.BOUNDS_UNUSABLE)
            }
            val cut = runCatching { cutter(source, box) }.getOrNull()
                ?: return rejected(OwnedCropRejection.ALLOCATION_FAILED)
            var aliasCopied = false
            val owned = if (cut === source) {
                // Bitmap.createBitmap returns the immutable source itself for a full rectangle.
                aliasCopied = true
                val copy = runCatching { copier(source) }.getOrNull()
                if (copy == null || copy === source) return rejected(OwnedCropRejection.ALIAS_UNRESOLVED)
                copy
            } else {
                cut
            }
            if (owned.isRecycled) return rejected(OwnedCropRejection.ALLOCATION_FAILED)
            if (owned.width != box.width() || owned.height != box.height()) {
                return discard(owned, OwnedCropRejection.DIMENSION_MISMATCH)
            }
            if (owned.config != Bitmap.Config.ARGB_8888) {
                return discard(owned, OwnedCropRejection.CONFIG_MISMATCH)
            }
            val stored = Rect(box).apply { offset(originLeft, originTop) }
            return OwnedCropResult.Owned(OwnedCrop(sourceSha256, proposal, stored, owned, aliasCopied))
        }

        private fun discard(candidate: Bitmap, reason: OwnedCropRejection): OwnedCropResult {
            if (!candidate.isRecycled) candidate.recycle()
            return rejected(reason)
        }

        private fun rejected(reason: OwnedCropRejection) = OwnedCropResult.Rejected(reason)
    }
}

/** SHA-256 over big-endian width, height, then each ARGB pixel as a big-endian int. */
internal fun argbPixelSha256(bitmap: Bitmap): String {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val bytes = ByteBuffer.allocate(8 + pixels.size * Int.SIZE_BYTES)
        .putInt(bitmap.width)
        .putInt(bitmap.height)
    pixels.forEach(bytes::putInt)
    return MessageDigest.getInstance("SHA-256").digest(bytes.array())
        .joinToString("") { "%02x".format(it) }
}
