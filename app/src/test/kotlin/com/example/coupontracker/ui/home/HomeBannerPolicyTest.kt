package com.example.coupontracker.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeBannerPolicyTest {
    @Test
    fun `fatal has priority and cannot be dismissed`() {
        val banner = requireNotNull(
            HomeBannerPolicy.select("fatal", 3, "notice", setOf(HomeBannerKind.FATAL_STARTUP))
        )
        assertEquals(HomeBannerKind.FATAL_STARTUP, banner.kind)
        assertFalse(banner.dismissible)
    }

    @Test
    fun `action required outranks startup notice and is dismissible`() {
        val banner = requireNotNull(HomeBannerPolicy.select(null, 2, "notice", emptySet()))
        assertEquals(HomeBannerKind.PROCESSING_ACTION_REQUIRED, banner.kind)
        assertTrue(banner.dismissible)
        assertEquals("2 coupon uploads need attention.", banner.message)
        assertEquals(
            "1 coupon upload needs attention.",
            HomeBannerPolicy.select(null, 1, "notice", emptySet())?.message
        )
        assertEquals(
            HomeBannerKind.STARTUP_NOTICE,
            HomeBannerPolicy.select(
                null,
                2,
                "notice",
                setOf(HomeBannerKind.PROCESSING_ACTION_REQUIRED)
            )?.kind
        )
    }

    @Test
    fun `dismissed nonfatal notice leaves no banner`() {
        assertNull(
            HomeBannerPolicy.select(null, 0, "notice", setOf(HomeBannerKind.STARTUP_NOTICE))
        )
    }

    @Test
    fun `higher priority banner suppresses model setup advisory`() {
        val decision = HomeBannerPolicy.decide(
            fatalStartup = null,
            actionRequiredCount = 8,
            startupNotice = null,
            dismissed = emptySet(),
            modelSetupRequired = true
        )

        assertEquals(HomeBannerKind.PROCESSING_ACTION_REQUIRED, decision.banner?.kind)
        assertFalse(decision.showModelSetup)
    }

    @Test
    fun `model setup advisory appears after nonfatal banner dismissal`() {
        val decision = HomeBannerPolicy.decide(
            fatalStartup = null,
            actionRequiredCount = 8,
            startupNotice = null,
            dismissed = setOf(HomeBannerKind.PROCESSING_ACTION_REQUIRED),
            modelSetupRequired = true
        )

        assertNull(decision.banner)
        assertTrue(decision.showModelSetup)
    }
}
