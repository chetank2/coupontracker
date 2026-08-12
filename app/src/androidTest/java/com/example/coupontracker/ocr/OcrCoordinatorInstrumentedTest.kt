package com.example.coupontracker.ocr

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class OcrCoordinatorInstrumentedTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var engine: OcrEngine

    @Test
    fun recognizesTextFromRealCanaryFixture() = runBlocking {
        hiltRule.inject()
        val ctx = InstrumentationRegistry.getInstrumentation().context
        val bitmap = ctx.assets.open("canary/swiggy_scratchwin_timesprime_550off.png").use { input ->
            requireNotNull(BitmapFactory.decodeStream(input))
        }
        val text = engine.recognize(bitmap)
        assertTrue("expected non-empty text from coordinator", text.isNotBlank())
    }
}
