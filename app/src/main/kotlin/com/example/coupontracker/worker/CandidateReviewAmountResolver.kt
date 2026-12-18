package com.example.coupontracker.worker

import android.graphics.Rect
import com.example.coupontracker.extraction.candidate.CandidateOcrSpanRef
import com.example.coupontracker.extraction.candidate.ReviewReading
import com.example.coupontracker.extraction.candidate.toBoxedSpan
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import kotlin.math.abs

/** Locate disputed price words, never infer their value. The reader must prove the mark and digits. */
internal object CandidateReviewAmountResolver {
    private val qualifier = Regex("""(?i)(?:flat|get(?: up ?to)?|up ?to|save)""")
    private val price = Regex("""([^\p{N}\p{Sc}\s]?)([0-9]{1,6})""")
    private val discount = Regex("""(?i)(?:(?:flat|get(?: up ?to)?|up ?to|save) )?(?:[^\p{N}\p{Sc}\s] ?)?\d{1,6} (?:off|back|cashback)""")
    private val gridDiscount = Regex("""(?i)\p{L}{2,16} [^\p{N}\p{Sc}\s]?\d{1,6} (?:off|back)""")
    private val minimum = Regex("""(?i)(?:min(?:imum)? order(?: value)?|on orders? (?:above|over)):? (?:[^\p{N}\p{Sc}\s] ?)?\d{1,6}""")
    private val save = Regex("""(?i)save \d{1,6}""")
    private val offerSignal = Regex("""(?i)\d[^\n]*?\b(?:off|back|cashback)\b""")

    private data class Slot(val token: String, val ids: Set<String>, val bounds: Rect, val digits: String, val hasMark: Boolean)

    suspend fun resolve(
        refs: List<CandidateOcrSpanRef>, offer: String, parserConflict: Boolean, mixedGrid: Boolean = false,
        read: suspend (Rect, String) -> String?
    ): ReviewReading? {
        if (refs.any { it.id.isBlank() } || refs.distinctBy { it.id }.size != refs.size) return null
        val lines = BoundedOcrTextReconstructor.lines(refs.map { it.toBoxedSpan() })
        val index = lines.indices.singleOrNull {
            offerSignal.containsMatchIn(lines[it].text) || save.matches(lines[it].text)
        } ?: return null
        val row = lines[index]
        if (!discount.matches(row.text) && !save.matches(row.text) && !(mixedGrid && gridDiscount.matches(row.text))) return null
        val first = if (index > 0 && qualifier.matches(lines[index - 1].text)) index - 1 else index
        val conditions = lines.indices.filter { minimum.matches(lines[it].text) }
        if (conditions.isNotEmpty() && conditions.singleOrNull() != index + 1) return null
        val last = conditions.singleOrNull() ?: index
        val selected = lines.subList(first, last + 1)
        if (selected.joinToString(" ") { it.text } != offer) return null
        if (selected.zipWithNext().any { (a, b) ->
                val h = maxOf(a.bounds.height(), b.bounds.height())
                b.bounds.top - a.bounds.bottom !in -h / 4..h ||
                    minOf(abs(a.bounds.left - b.bounds.left), abs(a.bounds.centerX() - b.bounds.centerX())) > h
            }) return null
        val words = selected.flatMap { it.spanIndexes.map(refs::get) }
        val slots = (index..last).map { position ->
            val line = lines[position]
            val parts = line.spanIndexes.map(refs::get)
            if (parts.zipWithNext().any { (a, b) -> b.left - a.right !in 0..line.bounds.height() }) return null
            val token = parts.singleOrNull { price.matches(it.text) } ?: return null
            val (mark, digits) = price.matchEntire(token.text)!!.destructured
            val at = parts.indexOf(token)
            val prefix = parts.getOrNull(at - 1)?.takeIf { it.text.length == 1 }
            if (prefix != null && mark.isNotEmpty()) return null
            // An aligned qualifier can overlap just the OCR box margin. Exclude its entire extent.
            val top = if (position == index && first < index) maxOf(lines[first].bounds.bottom, line.bounds.top)
                else line.bounds.top
            val bounds = Rect(prefix?.left ?: token.left, top,
                parts.getOrNull(at + 1)?.left ?: token.right, line.bounds.bottom)
            val ids = setOfNotNull(prefix?.id, token.id)
            if (refs.any { it.id !in ids && Rect.intersects(bounds, Rect(it.left, it.top, it.right, it.bottom)) }) return null
            Slot(token.id, ids, bounds, digits, prefix != null || mark.isNotEmpty())
        }
        if (!parserConflict && slots.none { it.hasMark }) return null
        val replacements = mutableMapOf<String, String>()
        for (slot in slots) {
            val value = read(slot.bounds, slot.digits) ?: return null
            if (value != "₹${slot.digits}" &&
                (slot.hasMark || slot.digits.length == 1 || value != "₹${slot.digits.drop(1)}")) return null
            replacements[slot.token] = value
        }
        val text = words.mapNotNull { word ->
            replacements[word.id] ?: word.text.takeUnless { slots.any { word.id in it.ids } }
        }.joinToString(" ")
        return ReviewReading("OFFER", text, words.map { it.id }, visualAmount = true)
    }
}
