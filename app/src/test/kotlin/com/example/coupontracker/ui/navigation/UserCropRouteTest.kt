package com.example.coupontracker.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UserCropRouteTest {
    @Test
    fun `user crop route preserves encoded session and expected revision`() {
        assertEquals(
            "candidate_crop/session%2Fwith%20space/7",
            Screen.UserCrop.createRoute("session/with space", 7)
        )
        assertEquals(
            "candidate_crop/{sessionId}/{expectedRevision}",
            Screen.UserCrop.route
        )
    }
}
