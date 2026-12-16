package com.example.coupontracker.data.processing

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponIntakeItem
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only generated names are deletion targets. URI values can protect files, never nominate them. */
class FailedUploadArtifactCleaner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: CouponDatabase,
) {
    internal suspend fun remove(id: String, links: List<CouponIntakeItem>): Boolean = withContext(Dispatchers.IO) {
        try {
            // This is a separate owner check after the removal transaction has committed.
            db.withTransaction {
                val sessions = db.couponProcessingSessionDao()
                if (sessions.getById(id) != null) return@withTransaction false
                val protected = (sessions.retainedUploadUris() + links.map { it.originalUri })
                    .mapNotNullTo(hashSetOf(), ::privatePath)
                clean(context.filesDir.canonicalFile, id, links, protected)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun privatePath(value: String): File? {
        val uri = Uri.parse(value)
        return when {
            value.startsWith("/") -> File(value)
            uri.scheme == "file" -> uri.path?.let(::File)
            uri.scheme == "content" && uri.path?.startsWith("/files/") == true ->
                File(context.filesDir, uri.path!!.removePrefix("/files/"))
            else -> null
        }?.canonicalFile
    }

    private fun clean(root: File, id: String, links: List<CouponIntakeItem>, protected: Set<File>): Boolean {
        if (!id.matches(safeId)) return false
        var complete = true
        fun unlink(file: File) {
            if (!file.exists() || file in protected) return
            if (file.canonicalFile != file || !file.isFile || !file.delete()) complete = false
        }
        fun visit(dir: File, consume: (File) -> Unit) {
            if (!dir.exists()) return
            val entries = if (dir.canonicalFile == dir && dir.isDirectory) dir.listFiles() else null
            if (entries == null) {
                complete = false
                return
            }
            entries.forEach(consume)
            if (dir.list()?.isEmpty() == true) dir.delete()
        }
        visit(root.resolve("candidate_sources/$id")) {
            if (it.name == "original.source" || it.name == "normalized.jpg") unlink(it)
        }
        unlink(root.resolve("candidate_sources/$id-original"))
        unlink(root.resolve("candidate_sources/$id-normalized"))
        visit(root.resolve("candidate_crops/$id")) { revision ->
            if (revision.name.matches(revisionName)) visit(revision) { crop ->
                if (crop.name.matches(cropName)) unlink(crop)
            }
        }
        for (item in links) {
            if (!item.batchId.matches(safeId) || !item.itemId.matches(safeId) || item.sessionId != id) {
                complete = false
                continue
            }
            val batch = root.resolve("coupon_intake/${item.batchId}")
            val staged = listOf("jpg", "png", "webp").map { batch.resolve("${item.itemId}.$it") }
            val owned = staged.singleOrNull { file ->
                item.durableUri == Uri.fromFile(file).toString() ||
                    item.durableUri == Uri.fromFile(context.filesDir.resolve(file.relativeTo(root))).toString()
            }
            if (owned != null) unlink(owned)
            if (batch.canonicalFile == batch && batch.list()?.isEmpty() == true) batch.delete()
        }
        return complete
    }

    private companion object {
        val safeId = Regex("[A-Za-z0-9_-]+")
        val revisionName = Regex("r[0-9]+")
        val cropName = Regex("[A-Za-z0-9._-]+-[A-Za-z0-9._-]+[.](jpg|png)")
    }
}
