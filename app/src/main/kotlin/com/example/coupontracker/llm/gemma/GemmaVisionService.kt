package com.example.coupontracker.llm.gemma

import com.example.couponprototype.CouponFieldRequest
import com.example.couponprototype.FieldReply
import android.app.Service
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.util.concurrent.Executors

/** Private bound service hosted in `:gemma`; no Coupon or candidate state is available here. */
class GemmaVisionService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var engine: GemmaVisionNativeEngine

    override fun onCreate() {
        super.onCreate()
        engine = GemmaVisionNativeEngine(applicationContext)
    }

    private val binder = object : IGemmaVisionService.Stub() {
        override fun getProcessId(): Int = Process.myPid()

        override fun prepare(
            requestId: Long,
            stage: String?,
            requestKind: String?,
            contextCapacityTokens: Int,
            callback: IGemmaVisionCallback?
        ) {
            val safeCallback = callback ?: return
            executor.execute {
                respond(requestId, safeCallback) {
                    engine.prepare(requestKind.orEmpty(), contextCapacityTokens)
                    "READY"
                }
            }
        }

        override fun validateModel(
            requestId: Long,
            stagedModelPath: String?,
            contextCapacityTokens: Int,
            callback: IGemmaVisionCallback?
        ) {
            val safeCallback = callback ?: return
            executor.execute {
                respond(requestId, safeCallback) {
                    engine.validateModel(requireNotNull(stagedModelPath), contextCapacityTokens)
                    "READY"
                }
            }
        }

        override fun inferText(
            requestId: Long, filename: String?, format: String?, prompt: String?, callback: IGemmaVisionCallback?
        ) {
            val target = callback ?: return
            executor.execute {
                respond(requestId, target) {
                    require(format == FieldReply.NUMBER.name)
                    engine.inferText(requireNotNull(filename), CouponFieldRequest(FieldReply.NUMBER, requireNotNull(prompt)))
                }
            }
        }

        override fun infer(
            requestId: Long,
            image: ParcelFileDescriptor?,
            prompt: String?,
            stage: String?,
            requestKind: String?,
            contextCapacityTokens: Int,
            maxOutputTokens: Int,
            callback: IGemmaVisionCallback?
        ) {
            val safeCallback = callback ?: run {
                image?.close()
                return
            }
            if (image == null) {
                runCatching { safeCallback.onFailed(requestId, "IllegalArgumentException", "Missing image") }
                return
            }
            executor.execute {
                image.use { descriptor ->
                    respond(requestId, safeCallback) {
                        val bitmap = BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor)
                            ?: throw IllegalArgumentException("Could not decode Gemma request image")
                        try {
                            Log.i(TAG, "GEMMA_REMOTE_PHASE request=$requestId phase=IMAGE_DECODED")
                            Log.i(
                                TAG,
                                "GEMMA_REMOTE_STAGE_STARTED stage=${stage.orEmpty()} " +
                                    "requestKind=${requestKind.orEmpty()} " +
                                    "contextCapacityTokens=$contextCapacityTokens " +
                                    "maxOutputTokens=$maxOutputTokens " +
                                    "image=${bitmap.width}x${bitmap.height} promptChars=${prompt.orEmpty().length}"
                            )
                            engine.infer(
                                bitmap, prompt.orEmpty(), stage.orEmpty(),
                                requestKind.orEmpty(), contextCapacityTokens, maxOutputTokens
                            )
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private inline fun respond(
        requestId: Long,
        callback: IGemmaVisionCallback,
        block: () -> String
    ) {
        try {
            callback.onCompleted(requestId, block())
        } catch (error: Throwable) {
            val message = generateSequence(error) { it.cause }
                .mapNotNull { it.message }
                .joinToString(" | ")
                .ifBlank { error.javaClass.simpleName }
            val typedDiagnostic = (error as? GemmaVisionGenerationException)?.message
                ?.let { " diagnostic=$it" }
                .orEmpty()
            Log.w(
                TAG,
                "GEMMA_REMOTE_PHASE request=$requestId phase=FAILED " +
                    "type=${error.javaClass.simpleName}$typedDiagnostic"
            )
            runCatching { callback.onFailed(requestId, error.javaClass.name, message) }
        }
    }

    companion object {
        private const val TAG = "GemmaVisionService"
    }
}
