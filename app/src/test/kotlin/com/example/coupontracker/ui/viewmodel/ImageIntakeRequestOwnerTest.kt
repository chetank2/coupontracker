package com.example.coupontracker.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageIntakeRequestOwnerTest {
    @Test
    fun `same uri is claimed once while a new uri starts a new request`() {
        val owner = ImageIntakeRequestOwner()

        assertTrue(owner.claim("content://coupon/one"))
        assertFalse(owner.claim("content://coupon/one"))
        assertTrue(owner.claim("content://coupon/two"))
        assertFalse(owner.claim("content://coupon/one"))
    }
}
