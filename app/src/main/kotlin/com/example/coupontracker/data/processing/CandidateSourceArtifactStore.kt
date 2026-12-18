package com.example.coupontracker.data.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.example.coupontracker.util.ImageMetadataExtractor
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CandidateSourceArtifact(
    val originalUri: String,
    val normalizedUri: String,
    val width: Int,
    val height: Int,
    val orientationDegrees: Int,
    val contentHash: String,
    val captureTimestamp: Long,
    val timestampSource: String,
    val timestampConfidence: Double
)

/** Owns source bytes before a processing session is made visible to workers. */
@Singleton
class CandidateSourceArtifactStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun stage(
        sessionId: String,
        sourceUri: Uri,
        importTime: Long
    ): CandidateSourceArtifact =
        withContext(Dispatchers.IO) {
            val directory = sessionDirectory(sessionId)
            val createdDirectory = !directory.exists()
            check(directory.exists() || directory.mkdirs())
            val timestampEvidence = ImageMetadataExtractor.extractCaptureTimestampEvidence(
                context,
                sourceUri
            )
            val rawTemp = File(directory, ".source-${UUID.randomUUID()}.tmp")
            var normalizedTemp: File? = null
            try {
                context.contentResolver.openInputStream(sourceUri).use { input ->
                    requireNotNull(input) { "Source URI is unavailable" }
                    FileOutputStream(rawTemp).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                        output.fd.sync()
                    }
                }
                check(rawTemp.length() > 0L) { "Source image is empty" }
                val contentHash = sha256(rawTemp)
                val orientation = readOrientationDegrees(rawTemp)
                val normalizedStagingFile = if (orientation == 0) {
                    null
                } else {
                    File(directory, ".normalized-${UUID.randomUUID()}.tmp").also {
                        normalizedTemp = it
                        normalize(rawTemp, it, orientation)
                    }
                }
                val bounds = decodeBounds(normalizedStagingFile ?: rawTemp)
                val resolvedTimestamp = timestampEvidence ?: ImageMetadataExtractor
                    .extractCaptureTimestampEvidence(context, Uri.fromFile(rawTemp))
                val originalTarget = File(directory, ORIGINAL_FILE)
                publish(rawTemp, originalTarget, expectedHash = contentHash)
                val normalizedTarget = normalizedStagingFile?.let { staging ->
                    File(directory, NORMALIZED_FILE).also { publish(staging, it) }
                } ?: originalTarget
                CandidateSourceArtifact(
                    originalUri = Uri.fromFile(originalTarget).toString(),
                    normalizedUri = Uri.fromFile(normalizedTarget).toString(),
                    width = bounds.first,
                    height = bounds.second,
                    orientationDegrees = orientation,
                    contentHash = contentHash,
                    captureTimestamp = resolvedTimestamp?.timestamp?.time ?: importTime,
                    timestampSource = resolvedTimestamp?.source ?: "IMPORT_TIME_LOW",
                    timestampConfidence = resolvedTimestamp?.confidence ?: 0.1
                )
            } catch (error: Throwable) {
                if (createdDirectory) deleteContainedDirectory(directory)
                throw error
            } finally {
                rawTemp.delete()
                normalizedTemp?.delete()
            }
        }

    suspend fun isValid(artifact: CandidateSourceArtifact): Boolean = withContext(Dispatchers.IO) {
        val original = artifactFile(artifact.originalUri) ?: return@withContext false
        val normalized = artifactFile(artifact.normalizedUri) ?: return@withContext false
        if (!original.isFile || original.length() <= 0L ||
            !normalized.isFile || normalized.length() <= 0L
        ) return@withContext false
        val bounds = runCatching { decodeBounds(normalized) }.getOrNull() ?: return@withContext false
        bounds.first == artifact.width && bounds.second == artifact.height &&
            sha256(original) == artifact.contentHash
    }

    /** Permit an alias of filesDir itself, but no alternate path below that private root. */
    internal suspend fun matchesReviewSource(sessionId: String, artifact: CandidateSourceArtifact): Boolean =
        withContext(Dispatchers.IO) {
            if (!sessionId.matches(SAFE_ID) || sessionId == "." || sessionId == "..") return@withContext false
            val stored = sessionDirectory(sessionId)
            val canonical = File(File(context.filesDir.canonicalFile, DIRECTORY), sessionId)
            fun matches(uri: String, name: String): Boolean {
                val staged = File(stored, name)
                val expected = File(canonical, name)
                return (uri == Uri.fromFile(staged).toString() || uri == Uri.fromFile(expected).toString()) &&
                    staged.canonicalFile == expected && expected.canonicalFile == expected
            }

            val normalizedName = when (artifact.orientationDegrees) {
                0 -> ORIGINAL_FILE
                90, 180, 270 -> NORMALIZED_FILE
                else -> return@withContext false
            }
            matches(artifact.originalUri, ORIGINAL_FILE) && matches(artifact.normalizedUri, normalizedName) &&
                readableSourceUri(sessionId, artifact.normalizedUri) == Uri.fromFile(File(canonical, normalizedName)).toString()
        }

    /** Read only the complete, readable source file owned by this exact session. */
    suspend fun readableSourceUri(sessionId: String, uri: String?): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = uri?.let(::artifactFile) ?: return@runCatching null
                val expectedDirectory = File(sourceDirectory().canonicalFile, sessionDirectory(sessionId).name)
                if (file.parentFile != expectedDirectory ||
                    file.name !in setOf(ORIGINAL_FILE, NORMALIZED_FILE) ||
                    !file.isFile || !file.canRead() || file.length() == 0L
                ) return@runCatching null
                decodeBounds(file)
                Uri.fromFile(file).toString()
            }.getOrNull()
        }

    /** Crop coordinates use the stored, untransformed pixels of the normalized file. */
    suspend fun canAlignCrop(uri: String, width: Int, height: Int): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = artifactFile(uri) ?: return@runCatching false
                val orientation = ExifInterface(file).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
                val untransformed = orientation == ExifInterface.ORIENTATION_NORMAL ||
                    orientation == ExifInterface.ORIENTATION_UNDEFINED
                untransformed && decodeBounds(file) == (width to height)
            }.getOrDefault(false)
        }

    suspend fun release(sessionId: String) = withContext(Dispatchers.IO) {
        deleteContainedDirectory(sessionDirectory(sessionId))
    }

    /**
     * Deletes only persisted source URIs owned by [sessionId]. This supports the current
     * per-session directory and the legacy flat `<sessionId>-original`/`-normalized` files.
     */
    suspend fun releaseOwned(sessionId: String, uris: List<String>): Int =
        withContext(Dispatchers.IO) {
            if (!sessionId.matches(PRODUCTION_SESSION_ID)) return@withContext 0
            val root = sourceDirectory().canonicalFile
            val sessionRoot = File(root, sessionId).canonicalFile
            if (sessionRoot.parentFile != root) return@withContext 0
            val legacyNames = setOf(
                "$sessionId-original",
                "$sessionId-normalized"
            )
            val deleted = uris.distinct().count { uri ->
                val file = runCatching {
                    Uri.parse(uri)
                        .takeIf { it.scheme == "file" }
                        ?.path
                        ?.let(::File)
                        ?.canonicalFile
                }.getOrNull() ?: return@count false
                val currentLayout = file.parentFile == sessionRoot
                val legacyLayout = file.parentFile == root && file.name in legacyNames
                file.isFile && (currentLayout || legacyLayout) && file.delete()
            }
            if (sessionRoot.listFiles().orEmpty().isEmpty()) sessionRoot.delete()
            deleted
        }

    private fun artifactFile(uri: String): File? {
        val parsed = Uri.parse(uri)
        if (parsed.scheme != "file") return null
        val file = parsed.path?.let(::File)?.canonicalFile ?: return null
        val directory = sourceDirectory().canonicalFile
        return file.takeIf { it.parentFile?.parentFile == directory }
    }

    private fun sourceDirectory(): File = File(context.filesDir, DIRECTORY)

    private fun sessionDirectory(sessionId: String): File {
        require(sessionId.matches(SAFE_ID)) { "Invalid session identity" }
        return File(sourceDirectory(), sessionId)
    }

    private fun publish(staging: File, target: File, expectedHash: String? = null) {
        if (target.exists()) {
            check(target.isFile && target.length() > 0L) { "Durable source is unavailable" }
            if (expectedHash != null) check(sha256(target) == expectedHash) {
                "Session source identity already belongs to different bytes"
            }
            return
        }
        check(staging.renameTo(target)) { "Durable source could not be finalized" }
    }

    private fun deleteContainedDirectory(directory: File) {
        val root = sourceDirectory().canonicalFile
        val canonical = directory.canonicalFile
        if (canonical.parentFile != root) return
        canonical.listFiles().orEmpty().forEach { child ->
            if (child.canonicalFile.parentFile == canonical) child.delete()
        }
        canonical.delete()
    }

    private fun normalize(source: File, target: File, orientationDegrees: Int) {
        val decoded = requireNotNull(BitmapFactory.decodeFile(source.absolutePath)) {
            "Source image could not be decoded for orientation normalization"
        }
        val normalized = Bitmap.createBitmap(
            decoded,
            0,
            0,
            decoded.width,
            decoded.height,
            Matrix().apply { postRotate(orientationDegrees.toFloat()) },
            true
        )
        try {
            FileOutputStream(target).use { output ->
                check(normalized.compress(Bitmap.CompressFormat.JPEG, 98, output)) {
                    "Normalized source could not be persisted"
                }
                output.fd.sync()
            }
        } finally {
            if (normalized !== decoded && !normalized.isRecycled) normalized.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    private fun decodeBounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth > 0 && options.outHeight > 0) {
            "Source image could not be decoded"
        }
        return options.outWidth to options.outHeight
    }

    private fun readOrientationDegrees(file: File): Int = runCatching {
        when (
            ExifInterface(file).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val DIRECTORY = "candidate_sources"
        const val ORIGINAL_FILE = "original.source"
        const val NORMALIZED_FILE = "normalized.jpg"
        val SAFE_ID = Regex("[A-Za-z0-9._-]+")
        val PRODUCTION_SESSION_ID = Regex(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-" +
                "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
        )
    }
}
