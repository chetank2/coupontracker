package com.example.couponprototype
import android.graphics.BitmapFactory
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
internal enum class RawTesseractPageMode(val label: String, val value: Int) {
    AUTO("PSM_AUTO", 3),
    SINGLE_LINE("PSM_SINGLE_LINE", 7),
    SINGLE_WORD("PSM_SINGLE_WORD", 8),
    SPARSE_TEXT("PSM_SPARSE_TEXT", 11)
}

internal data class RawOcrNode(
    val text: String,
    val bounds: Rect?,
    val confidence: Float?,
    val blockIndex: Int? = null,
    val lineIndex: Int? = null,
    val wordIndex: Int? = null
) {
    fun json(): JSONObject = JSONObject()
        .put("text", text)
        .put("bounds", bounds?.json() ?: JSONObject.NULL)
        .put("confidence", confidence ?: JSONObject.NULL)
        .put("block_index", blockIndex ?: JSONObject.NULL)
        .put("line_index", lineIndex ?: JSONObject.NULL)
        .put("word_index", wordIndex ?: JSONObject.NULL)
}

internal data class RawOcrEngineCapture(
    val engineId: String,
    val version: String,
    val configuration: JSONObject,
    val verificationMs: Long?,
    val loadMs: Long,
    val inferenceMs: Long,
    val fullText: String,
    val blocks: List<RawOcrNode>,
    val lines: List<RawOcrNode>,
    val words: List<RawOcrNode>,
    val symbols: List<RawOcrNode>
) {
    fun json(): JSONObject = JSONObject()
        .put("engine_id", engineId)
        .put("version", version)
        .put("configuration", configuration)
        .put("verification_ms", verificationMs ?: JSONObject.NULL)
        .put("load_ms", loadMs)
        .put("inference_ms", inferenceMs)
        .put("full_text", fullText)
        .put("blocks", JSONArray(blocks.map(RawOcrNode::json)))
        .put("lines", JSONArray(lines.map(RawOcrNode::json)))
        .put("words", JSONArray(words.map(RawOcrNode::json)))
        .put("symbols", JSONArray(symbols.map(RawOcrNode::json)))
}
