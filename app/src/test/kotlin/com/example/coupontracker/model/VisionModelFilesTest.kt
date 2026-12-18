package com.example.coupontracker.model

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VisionModelFilesTest {
    @get:Rule val storage = TemporaryFolder()
    private val digest = "ad".repeat(32)
    private val name = "$digest.litertlm"

    @Test
    fun onlyGeneratedNamesCanAddressPrivateModelsAndCaches() {
        val root = storage.root
        val directory = File(root.canonicalFile, "coupon-vision")
        assertEquals(File(directory, name), VisionModelFiles.model(root, name))
        assertEquals(File(directory, "cache/$digest"), VisionModelFiles.cache(root, name))
        for (bad in listOf("../$name", "/$name", name.uppercase(), name.drop(1), digest, "$name\n")) {
            assertThrows(IllegalArgumentException::class.java) { VisionModelFiles.model(root, bad) }
            assertThrows(IllegalArgumentException::class.java) { VisionModelFiles.cache(root, bad) }
        }
    }

    @Test
    fun rejectsLinksAtEveryPrivateDirectoryBoundary() {
        val root = storage.newFolder()
        val directory = VisionModelFiles.directory(root)
        val target = storage.newFolder().toPath()
        for (dir in listOf(directory, File(directory, "cache"))) {
            Files.createSymbolicLink(dir.toPath(), target)
            assertThrows(IllegalArgumentException::class.java) { VisionModelFiles.cache(root, name) }
            Files.delete(dir.toPath())
            Files.createDirectory(dir.toPath())
        }
        Files.createSymbolicLink(VisionModelFiles.cache(root, name).toPath(), target)
        Files.createSymbolicLink(VisionModelFiles.model(root, name).toPath(), storage.newFile().toPath())
        assertThrows(IllegalArgumentException::class.java) { VisionModelFiles.cache(root, name) }
        assertThrows(IllegalArgumentException::class.java) { VisionModelFiles.model(root, name) }
    }
}
