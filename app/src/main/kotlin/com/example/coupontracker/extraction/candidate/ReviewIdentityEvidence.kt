package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.util.StoreCandidateValidator

/** Hints only. Require a unique rating caption with a second merchant witness. */
internal object ReviewIdentityEvidence {
    private val rating = Regex("""^(.+?\p{L})\s*[★|]?\s*[0-4]\.\d{1,2}$""")
    private val award = Regex("""(?i)^you(?:['’]ve| have)? won\b""")

    data class Identity(val merchant: String, val caption: Int, val offer: List<Int>)

    fun separated(target: CouponProcessingCandidate, active: List<CouponProcessingCandidate>): Boolean {
        if (active.size < 2 || active.count { it == target } != 1 || target.regionType != "CARD" ||
            !target.boundaryValidated || target.ownershipAmbiguous || target.completeness != "COMPLETE") return false
        fun footprint(c: CouponProcessingCandidate): PixelBounds? {
            val l = c.cropPixelLeft ?: return null
            val t = c.cropPixelTop ?: return null
            val r = c.cropPixelRight ?: return null
            val b = c.cropPixelBottom ?: return null
            if (l < 0 || t < 0 || l >= r || t >= b) return null
            return PixelBounds(l, t, r, b)
        }
        val a = footprint(target) ?: return false
        return active.filterNot { it == target }.all { peer ->
            val b = footprint(peer) ?: return false
            peer.sessionId == target.sessionId && peer.layoutRevision == target.layoutRevision &&
                peer.supersededByCandidateId == null && peer.candidateId != target.candidateId &&
                (a.right < b.left || a.left > b.right || a.bottom < b.top || a.top > b.bottom)
        }
    }

    fun find(spans: List<OcrTextSpan>): Identity? {
        val caption = spans.indices.singleOrNull { rating.matches(spans[it].text.trim()) } ?: return null
        val merchant = rating.matchEntire(spans[caption].text.trim())?.groupValues?.get(1)?.trim() ?: return null
        if (!StoreCandidateValidator.isAcceptable(merchant)) return null
        val label = spans[caption].boundingBox
        val start = spans.singleOrNull { award.containsMatchIn(it.text.trim()) }?.boundingBox ?: return null
        if (start.bottom >= label.top || start.right <= label.left || start.left >= label.right) return null
        val offer = spans.indices.filter {
            val b = spans[it].boundingBox
            b.top >= start.top && b.bottom <= label.top && b.right > label.left && b.left < label.right
        }.sortedBy { spans[it].boundingBox.top }
        if (offer.isEmpty() || offer.any { CouponOcrRoleClassifier.isOfferExcluded(spans[it].text) ||
                CouponOcrRoleClassifier.redemptionAction(spans[it].text) != null }) return null
        if ((offer + caption).zipWithNext().any { (i, j) ->
                val a = spans[i].boundingBox
                val b = spans[j].boundingBox
                b.top - a.bottom !in 0..(a.height() + b.height())
            }) return null
        val words = offer.joinToString(" ") { spans[it].text }
        val witness = spans.any {
            it.boundingBox.right <= label.left && it.boundingBox.bottom >= label.top &&
                it.boundingBox.top <= label.bottom && it.text.equals(merchant, true)
        }
        if (!words.any(Char::isDigit) ||
            (!witness && !Regex("""(?i)\b${Regex.escape(merchant)}\b""").containsMatchIn(words))) return null
        return Identity(merchant, caption, offer)
    }
}
