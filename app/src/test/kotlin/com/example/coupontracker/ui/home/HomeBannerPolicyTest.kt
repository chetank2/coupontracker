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
            HomeBannerPolicy.select("fatal", "notice", setOf(HomeBannerKind.FATAL_STARTUP))
        )
        assertEquals(HomeBannerKind.FATAL_STARTUP, banner.kind)
        assertFalse(banner.dismissible)
    }

    @Test
    fun `startup notice is dismissible`() {
        val banner = requireNotNull(HomeBannerPolicy.select(null, "notice", emptySet()))
        assertEquals(HomeBannerKind.STARTUP_NOTICE, banner.kind)
        assertEquals("notice", banner.message)
        assertTrue(banner.dismissible)
    }

    @Test
    fun `dismissed nonfatal notice leaves no banner`() {
        assertNull(
            HomeBannerPolicy.select(null, "notice", setOf(HomeBannerKind.STARTUP_NOTICE))
        )
    }

    @Test
    fun `healthy startup leaves Vault free of banners`() {
        assertNull(HomeBannerPolicy.select(null, null, emptySet()))
    }
}
