package com.example.coupontracker.domain.usecase

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Date
import org.json.JSONArray
import org.json.JSONObject

internal data class GalleryCrop(
    val session: String, val id: String, val digest: String, val index: Int, val timestamp: Date, val grid: Boolean,
    val width: Int, val height: Int, val bounds: Rect, val crop: Rect, val source: File,
    val words: List<OcrTextSpan>, val lines: List<OcrTextSpan>
) {
    fun jpeg(): ByteArray {
        val image = BitmapFactory.decodeFile(source.path)
        val w = crop.width()
        val h = crop.height()
        val bitmap = Bitmap.createBitmap(image, crop.left, crop.top, w, h)
        if (image !== bitmap) image.recycle()
        return try {
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out))
            out.toByteArray()
        } finally { bitmap.recycle() }
    }
}

/** Offline layout replay. Neither recorded text stream is live Android OCR of the selected JPEG. */
internal class GalleryFiveReplayFixtures(private val root: File) {
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun JSONObject.box(key: String) = getJSONArray(key).let {
        Rect(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3))
    }
    private fun File.verified(digest: String): File = apply {
        val hash = MessageDigest.getInstance("SHA-256").digest(readBytes())
        check(hash.joinToString("") { "%02x".format(it) } == digest)
    }

    fun load(): List<GalleryCrop> {
        val inputs = JSONArray(root.resolve("inputs.json").readText()).objects()
        val layout = JSONObject(root.resolve("layout.json").readText()).getJSONArray("cases").objects()
        val times = JSONObject(root.resolve("timestamps.json").readText())
        val measured = JSONArray(root.resolve("crop-input.json").readText()).objects()
        check(layout.size == 5 && inputs.size == 5 && measured.size == 7)
        return inputs.flatMap { input ->
            val session = input.getString("case")
            val hash = input.getString("digest")
            val source = File(input.getString("file")).verified(hash)
            val image = BitmapFactory.decodeFile(source.path)
            val width = image.width
            val height = image.height
            image.recycle()
            val row = layout.single { it.getString("sha256") == hash }
            val selected = row.getJSONArray("regions").objects().filter { it.getBoolean("selected") }
            val recordings = input.getJSONArray("recordings").objects()
            check(row.getInt("selected") == selected.size && selected.size == recordings.size)
            selected.mapIndexed { index, region ->
                check(region.getBoolean("owned") && region.getString("complete") == "COMPLETE" &&
                    region.getString("disposition") == "CLEAN_CROP")
                val crop = region.box("crop")
                val bounds = region.box("box")
                check(crop.contains(bounds) && Rect(0, 0, width, height).contains(crop))
                val frame = measured.single { it.box("crop") == crop && it.getString("file") == source.path }
                val label = frame.getString("label")
                check(session.matches(Regex("[a-zA-Z0-9_-]+")) && label == "$session-${index + 1}")
                val words = JSONArray(root.resolve("$label-words.json").readText()).objects()
                val recording = recordings[index]
                val file = File(recording.getString("path")).verified(recording.getString("sha256"))
                val device = JSONObject(file.readText()).getJSONObject("raw").getJSONObject("device")
                check(device.getString("sha256") == hash)
                val origin = device.getJSONObject("user_crop").box("bounds")
                val lines = device.getJSONArray("evidence").objects().single().getJSONArray("mlkit").objects()
                fun spans(rows: List<JSONObject>, x: Int, y: Int) = rows.mapNotNull { line ->
                    val box = line.box("bounds").apply { offset(x, y) }
                    if (!crop.contains(box)) return@mapNotNull null
                    box.offset(-crop.left, -crop.top)
                    OcrTextSpan(line.getString("text"), box, line.getDouble("confidence").toFloat(),
                        line.optDouble("angle", 0.0).toFloat())
                }
                GalleryCrop(session, label, hash, index, Date(times.getLong(hash)), row.getBoolean("reviewGrid"),
                    width, height, bounds, crop, source,
                    spans(words, crop.left, crop.top), spans(lines, origin.left, origin.top))
            }
        }.also { rows ->
            check(rows.size == 7 && rows.map { it.id }.distinct().size == 7 && rows.groupBy { it.session }.size == 4)
        }
    }
}
