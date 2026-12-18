package com.example.coupontracker.llm.gemma

import android.graphics.BitmapFactory
import com.example.coupontracker.model.VisionModelFiles
import java.io.File

internal class LiteRtVisionRequest(
    val filename: String,
    val prompt: String,
    val reply: LiteRtVisionReply,
    val maxOutputTokens: Int = reply.maxTokens,
    val maxImageEdge: Int = LiteRtVisionRunner.MAX_EDGE
) {
    init {
        require(maxImageEdge in 1..LiteRtVisionRunner.MAX_EDGE)
        VisionModelFiles.requireName(filename)
        reply.validate(prompt, maxOutputTokens)
    }
}

internal enum class LiteRtVisionReply(val maxTokens: Int, private val maxChars: Int) {
    JSON(1024, StrictJsonEnvelopeNormalizer.MAX_JSON_CHARS),
    IMAGE_PROBE(32, 64),
    OFFER_LINE(96, 256);

    fun validate(prompt: String, outputTokens: Int) {
        require(outputTokens in 1..maxTokens)
        require(prompt.isNotBlank() && prompt.length <= 8192 && prompt.toByteArray().size <= 8192)
    }

    fun parse(raw: String): String {
        require(raw.length in 1..maxChars)
        if (this == JSON) {
            val framed = StrictJsonEnvelopeNormalizer.inspect(raw)
            require(framed is StrictJsonEnvelopeResult.Complete)
            return framed.canonicalJson
        }
        val line = raw.trim(' ', '\t', '\r', '\n')
        require(line.isNotEmpty() && line.none {
            it.isISOControl() || it in "{}[]`" || it == '\u2028' || it == '\u2029'
        })
        return line
    }
}

internal interface LiteRtImageSession : AutoCloseable {
    fun generate(png: ByteArray, prompt: String, outputTokens: Int): String
}

/** Confined to the private service's serial executor. Each file identifies immutable model bytes. */
internal class LiteRtVisionRunner(
    private val noBackup: File,
    private val open: (File, File) -> LiteRtImageSession = ::LiteRtVisionEngine
) : AutoCloseable {
    private var current: Pair<File, LiteRtImageSession>? = null

    fun infer(
        name: String, png: ByteArray, prompt: String, reply: LiteRtVisionReply, outputTokens: Int
    ): String {
        reply.validate(prompt, outputTokens)
        require(png.size in 1..MAX_IMAGE_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(png, 0, png.size, bounds)
        require(bounds.outMimeType == "image/png" &&
            bounds.outWidth in 1..MAX_EDGE && bounds.outHeight in 1..MAX_EDGE)
        val file = VisionModelFiles.model(noBackup, name)
        require(file.isFile && file.length() > 0)
        val engine = current?.takeIf { it.first == file }?.second ?: run {
            close()
            val cache = VisionModelFiles.cache(noBackup, name)
            check(cache.isDirectory || cache.mkdirs())
            open(file, cache).also { current = file to it }
        }
        val raw = try {
            engine.generate(png, prompt, outputTokens)
        } catch (error: Throwable) {
            close()
            throw error
        }
        return reply.parse(raw)
    }

    fun closeIfCurrent(filename: String) {
        VisionModelFiles.requireName(filename)
        if (current?.first?.name == filename) close()
    }

    override fun close() {
        val previous = current
        current = null
        previous?.second?.close()
    }

    companion object {
        const val MAX_EDGE = 512
        const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    }
}
