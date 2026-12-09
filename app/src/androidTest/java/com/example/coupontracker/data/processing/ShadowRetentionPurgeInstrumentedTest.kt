package com.example.coupontracker.data.processing

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.domain.usecase.ShadowSessionRetentionUseCase
import com.example.coupontracker.domain.usecase.ShadowPurgeConfirmation
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit operator harness. It is skipped unless the destructive confirmation is exact. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ShadowRetentionPurgeInstrumentedTest {
    @get:Rule val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var retention: ShadowSessionRetentionUseCase

    @Before fun inject() = hiltRule.inject()

    @Test
    fun purgeExactPreflightedShadowTarget() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString(CONFIRM_ARGUMENT) == CONFIRM_VALUE)
        val expectedCount = requireNotNull(arguments.getString(EXPECTED_COUNT_ARGUMENT))
            .toInt()
        val expectedIds = requireNotNull(arguments.getString(EXPECTED_IDS_ARGUMENT))
            .split(',')
            .filter(String::isNotBlank)
        val expectedDigest = requireNotNull(arguments.getString(EXPECTED_DIGEST_ARGUMENT))

        val before = retention.preview()
        assertEquals(expectedCount, before.targetCount)
        assertEquals(0, before.selectedCouponLinkCount)
        assertEquals(0, before.sharedArtifactReferenceCount)
        assertEquals(expectedIds, before.exactTargetSessionIds)
        assertEquals(expectedDigest, before.exactTargetDigest)

        val result = retention.purgeConfirmedTarget(
            ShadowPurgeConfirmation(
                sortedSessionIds = expectedIds,
                identityDigest = expectedDigest
            )
        )

        assertEquals(expectedCount, result.deletedCount)
        assertEquals(0, retention.preview().targetCount)
    }

    private companion object {
        const val CONFIRM_ARGUMENT = "confirm_shadow_purge"
        const val CONFIRM_VALUE = "PURGE_EXACT_SHADOW_TARGET"
        const val EXPECTED_COUNT_ARGUMENT = "expected_shadow_count"
        const val EXPECTED_IDS_ARGUMENT = "expected_shadow_session_ids"
        const val EXPECTED_DIGEST_ARGUMENT = "expected_shadow_digest"
    }
}
