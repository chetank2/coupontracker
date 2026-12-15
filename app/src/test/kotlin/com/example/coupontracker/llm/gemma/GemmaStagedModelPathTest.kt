package com.example.coupontracker.llm.gemma

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GemmaStagedModelPathTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun acceptsNestedRegularFile() {
        val root = temp.newFolder("files")
        val model = temp.newFolder("files", "staging").resolve("model.task").apply { createNewFile() }
        assertEquals(model.canonicalFile, resolveStagedGemmaModel(root, model.path))
    }

    @Test fun rejectsMissingDirectorySiblingTraversalAndSymlinkEscape() {
        val root = temp.newFolder("files")
        val outside = temp.newFolder("files-old").resolve("model.task").apply { createNewFile() }
        val link = Files.createSymbolicLink(root.resolve("link").toPath(), outside.toPath()).toFile()
        listOf(
            root.resolve("missing"), root.resolve("directory").apply { mkdir() },
            outside, File(root, "../files-old/model.task"), link
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                resolveStagedGemmaModel(root, invalid.path)
            }
        }
    }
}
