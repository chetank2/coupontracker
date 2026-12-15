package com.example.coupontracker.data.processing

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShadowSessionArtifactCleanerTest {
    private lateinit var context: Context
    private val sessionId = "shadow-cleaner"

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After fun tearDown() {
        File(context.filesDir, "candidate_crops/$sessionId").deleteRecursively()
        File(context.filesDir, "candidate_crops/sibling").deleteRecursively()
        File(context.filesDir, "outside-shadow.jpg").delete()
    }

    @Test
    fun `cleanup deletes only files contained by exact session`() = runTest {
        val owned = File(context.filesDir, "candidate_crops/$sessionId/r0/owned.jpg")
            .apply { parentFile?.mkdirs(); writeText("owned") }
        val sibling = File(context.filesDir, "candidate_crops/sibling/r0/sibling.jpg")
            .apply { parentFile?.mkdirs(); writeText("sibling") }
        val outside = File(context.filesDir, "outside-shadow.jpg").apply { writeText("outside") }

        val deleted = ShadowSessionArtifactCleaner(context).deleteOwnedCrops(
            sessionId,
            listOf(Uri.fromFile(owned).toString(), Uri.fromFile(sibling).toString(), Uri.fromFile(outside).toString())
        )

        assertEquals(1, deleted)
        assertFalse(owned.exists())
        assertTrue(sibling.exists())
        assertTrue(outside.exists())
    }
}
