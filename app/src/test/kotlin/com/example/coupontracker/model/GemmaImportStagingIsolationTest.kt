package com.example.coupontracker.model

import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaImportStagingIsolationTest {
    @Test fun `concurrent imports own distinct staging directories and cleanup is isolated`() {
        val root = Files.createTempDirectory("gemma-imports").toFile()
        val executor = Executors.newFixedThreadPool(2)
        val futures = List(2) {
            executor.submit(Callable {
                ModelImportManager.gemmaImportStagingDirectory(root).apply {
                    mkdirs()
                    resolve("owned.task").writeText(name)
                }
            })
        }
        val first = futures[0].get()
        val second = futures[1].get()

        assertNotEquals(first.canonicalPath, second.canonicalPath)
        assertTrue(first.resolve("owned.task").isFile)
        assertTrue(second.resolve("owned.task").isFile)
        first.deleteRecursively()
        assertFalse(first.exists())
        assertTrue(second.resolve("owned.task").isFile)

        executor.shutdownNow()
        root.deleteRecursively()
    }
}
