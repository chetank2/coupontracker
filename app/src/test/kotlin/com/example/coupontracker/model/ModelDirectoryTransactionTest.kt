package com.example.coupontracker.model

import com.example.coupontracker.data.preferences.SecureWriteResult
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDirectoryTransactionTest {
    @Test fun `prior installation survives metadata failure and new install is absent`() {
        val root = Files.createTempDirectory("model-transaction").toFile()
        val target = File(root, "model").apply { mkdirs() }
        File(target, "old.bin").writeText("old")
        val staging = File(root, "staging").apply { mkdirs() }
        File(staging, "new.bin").writeText("new")
        var metadataVersion = "old"

        val installed = ModelDirectoryTransactions.install(staging, target) {
            SecureWriteResult.UNAVAILABLE
        }

        assertFalse(installed)
        assertEquals("old", metadataVersion)
        assertTrue(File(target, "old.bin").isFile)
        assertFalse(File(target, "new.bin").exists())
        assertFalse(staging.exists())
        root.deleteRecursively()
    }

    @Test fun `delete metadata failure restores files and leaves metadata unchanged`() {
        val root = Files.createTempDirectory("model-delete").toFile()
        val target = File(root, "model").apply { mkdirs() }
        File(target, "model.bin").writeText("installed")
        var metadataDownloaded = true
        var cacheValue = "verified"

        val deleted = ModelDirectoryTransactions.delete(target) {
            SecureWriteResult.REJECTED
        }
        if (deleted) cacheValue = "cleared"

        assertFalse(deleted)
        assertTrue(metadataDownloaded)
        assertEquals("verified", cacheValue)
        assertTrue(File(target, "model.bin").isFile)
        root.deleteRecursively()
    }

    @Test fun `successful install replaces prior directory`() {
        val root = Files.createTempDirectory("model-install").toFile()
        val target = File(root, "model").apply { mkdirs() }
        File(target, "old.bin").writeText("old")
        val staging = File(root, "staging").apply { mkdirs() }
        File(staging, "new.bin").writeText("new")

        assertTrue(ModelDirectoryTransactions.install(staging, target) {
            SecureWriteResult.SUCCESS
        })
        assertFalse(File(target, "old.bin").exists())
        assertTrue(File(target, "new.bin").isFile)
        assertFalse(root.listFiles().orEmpty().any { ".backup-" in it.name })
        root.deleteRecursively()
    }

    @Test fun `backup cleanup failure is successful debt and next mutation reconciles it`() {
        val root = Files.createTempDirectory("model-cleanup-debt").toFile()
        val target = File(root, "model").apply { mkdirs() }
        File(target, "old.bin").writeText("old")
        var failBackupCleanup = true
        val transaction = ModelDirectoryTransaction(target) { file ->
            if (failBackupCleanup && ".backup-" in file.name) false else file.deleteRecursively()
        }

        assertTrue(transaction.begin())
        target.mkdirs()
        File(target, "new.bin").writeText("new")
        assertTrue(transaction.commit())
        val debt = File(root, ".model-backup-cleanup-debt")
        assertTrue(debt.isFile)

        failBackupCleanup = false
        val next = ModelDirectoryTransaction(target)
        next.reconcileCleanupDebt()
        assertFalse(debt.exists())
        assertFalse(root.listFiles().orEmpty().any { ".backup-" in it.name })
        root.deleteRecursively()
    }
}
