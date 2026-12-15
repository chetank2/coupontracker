package com.example.coupontracker.model

import com.example.coupontracker.data.preferences.SecureWriteResult
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock as withCoroutineLock

object ModelMutationGuard {
    private val mutex = Mutex()

    suspend fun <T> locked(block: suspend () -> T): T = mutex.withCoroutineLock { block() }
}

/** Keeps model files and their secure metadata on the same commit boundary. */
object ModelDirectoryTransactions {
    private val mutationLock = ReentrantLock()

    fun <T> locked(block: () -> T): T = mutationLock.withLock(block)

    fun install(
        staging: File,
        target: File,
        persistMetadata: () -> SecureWriteResult
    ): Boolean = locked {
        val transaction = ModelDirectoryTransaction(target)
        if (!transaction.begin()) return@locked false
        if (!staging.renameTo(target)) {
            transaction.rollback()
            return@locked false
        }
        val metadataResult = runCatching(persistMetadata).getOrElse {
            transaction.rollback()
            return@locked false
        }
        if (metadataResult != SecureWriteResult.SUCCESS) {
            transaction.rollback()
            return@locked false
        }
        transaction.commit()
    }

    fun delete(
        target: File,
        clearMetadata: () -> SecureWriteResult
    ): Boolean = locked {
        val transaction = ModelDirectoryTransaction(target)
        if (!transaction.begin()) return@locked false
        if (clearMetadata() != SecureWriteResult.SUCCESS) {
            transaction.rollback()
            return@locked false
        }
        transaction.commit()
    }
}

class ModelDirectoryTransaction(
    private val target: File,
    private val deleteDirectory: (File) -> Boolean = { it.deleteRecursively() }
) {
    private val backup = File(
        requireNotNull(target.parentFile),
        ".${target.name}.backup-${UUID.randomUUID()}"
    )
    private var open = false
    private val cleanupDebt = File(requireNotNull(target.parentFile), ".model-backup-cleanup-debt")

    fun begin(): Boolean {
        check(!open)
        reconcileCleanupDebt()
        if (backup.exists() && !deleteDirectory(backup)) return false
        if (target.exists() && !target.renameTo(backup)) return false
        open = true
        return true
    }

    fun commit(): Boolean {
        check(open)
        open = false
        if (backup.exists() && !deleteDirectory(backup)) {
            cleanupDebt.appendText("${backup.absolutePath}\n")
        }
        return true
    }

    fun rollback(): Boolean {
        if (!open) return true
        if (target.exists() && !deleteDirectory(target)) return false
        val restored = !backup.exists() || backup.renameTo(target)
        if (restored) open = false
        return restored
    }

    fun reconcileCleanupDebt() {
        if (!cleanupDebt.isFile) return
        val remaining = cleanupDebt.readLines().filter { path ->
            val orphan = File(path)
            orphan.exists() && !deleteDirectory(orphan)
        }
        if (remaining.isEmpty()) cleanupDebt.delete()
        else cleanupDebt.writeText(remaining.joinToString("\n", postfix = "\n"))
    }
}
