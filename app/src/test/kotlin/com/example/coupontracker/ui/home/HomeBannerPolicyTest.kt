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
    fun `healthy startup leaves Vault free of banners`() {
        assertNull(HomeBannerPolicy.select(null, 0, null, emptySet()))
    }

    @Test
    fun `dismissing the only upload alert leaves no advisory`() {
        assertNull(
            HomeBannerPolicy.select(null, 8, null, setOf(HomeBannerKind.PROCESSING_ACTION_REQUIRED))
        )
    }
}
