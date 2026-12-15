package com.example.coupontracker.extraction

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Temporary physical-device corpus feeder.
 *
 * The test APK owns the fixture URI. Production intake is reached only through
 * the exported ACTION_SEND contract; this code never calls extraction, OCR,
 * Gemma, workers, repositories, DAOs, or feature preferences.
 */
@RunWith(AndroidJUnit4::class)
class TemporaryCorpusUiFeederTest {
    @Test
    fun staged_fixture_is_exactly_exposed_by_the_test_file_provider() {
        val arguments = InstrumentationRegistry.getArguments()
        val fixtureName = requireNotNull(arguments.getString(ARG_FIXTURE)) {
            "Missing -e $ARG_FIXTURE"
        }
        val expectedSha256 = requireNotNull(arguments.getString(ARG_EXPECTED_SHA256)) {
            "Missing -e $ARG_EXPECTED_SHA256"
        }
        requireFixtureName(fixtureName)
        requireSha256(expectedSha256)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val completed = CountDownLatch(1)
        var resultCode = Activity.RESULT_CANCELED
        val resultReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                resultCode = getResultCode()
                completed.countDown()
            }
        }
        val verify = Intent(ACTION_VERIFY_FIXTURE).apply {
            setClassName(TEST_PACKAGE, TemporaryCorpusShareReceiver::class.java.name)
            putExtra(EXTRA_FIXTURE, fixtureName)
            putExtra(EXTRA_EXPECTED_SHA256, expectedSha256)
        }

        context.sendOrderedBroadcast(
            verify,
            null,
            resultReceiver,
            null,
            Activity.RESULT_CANCELED,
            null,
            null
        )

        assertTrue("Provider verification broadcast timed out", completed.await(10, TimeUnit.SECONDS))
        assertEquals(Activity.RESULT_OK, resultCode)
    }

    companion object {
        internal const val ACTION_VERIFY_FIXTURE =
            "com.example.coupontracker.test.TEMPORARY_CORPUS_VERIFY"
        internal const val EXTRA_FIXTURE = "fixture"
        internal const val EXTRA_EXPECTED_SHA256 = "sha256"
        internal const val TEST_PACKAGE = "com.example.coupontracker.test"
        private const val ARG_FIXTURE = "temporaryCorpusFixture"
        private const val ARG_EXPECTED_SHA256 = "temporaryCorpusSha256"

        internal fun requireFixtureName(value: String) {
            require(value.matches(Regex("[A-Za-z0-9._-]+\\.(png|jpg|jpeg|webp)"))) {
                "Unsafe temporary fixture name: $value"
            }
        }

        internal fun requireSha256(value: String) {
            require(value.matches(Regex("[a-f0-9]{64}"))) { "Invalid SHA-256: $value" }
        }

    }
}
