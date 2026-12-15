package com.example.coupontracker.data.processing

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Deletes only crop files physically contained by the named SHADOW session. */
class ShadowSessionArtifactCleaner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun deleteOwnedCrops(sessionId: String, uris: List<String>): Int =
        withContext(Dispatchers.IO) {
            if (!sessionId.matches(SAFE_ID)) return@withContext 0
            val sessionRoot = File(context.filesDir, "candidate_crops/$sessionId")
                .canonicalFile
            val prefix = sessionRoot.path + File.separator
            val deleted = uris.distinct().count { uri ->
                val file = runCatching {
                    Uri.parse(uri).takeIf { it.scheme == "file" }?.path?.let(::File)?.canonicalFile
                }.getOrNull() ?: return@count false
                file.isFile && file.path.startsWith(prefix) && file.delete()
            }
            sessionRoot.listFiles().orEmpty()
                .filter { it.isDirectory && it.listFiles().orEmpty().isEmpty() }
                .forEach(File::delete)
            if (sessionRoot.listFiles().orEmpty().isEmpty()) sessionRoot.delete()
            deleted
        }

    private companion object {
        val SAFE_ID = Regex("[A-Za-z0-9._-]+")
    }
}
