package com.example.coupontracker.ui.intake

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.ui.navigation.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PendingSharedImageStoreTest {
    private val preferences by lazy {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("pending-shared-image-test", Context.MODE_PRIVATE)
    }

    private lateinit var store: PendingSharedImageStore

    @Before
    fun setUp() {
        preferences.edit().clear().commit()
        store = PendingSharedImageStore(preferences)
    }

    @Test
    fun `request is consumed exactly once by its route id`() {
        store.enqueue(uri = "file:///cache/coupon.png", id = "request-1")

        assertNull(store.consume("different-request"))
        assertEquals(
            PendingSharedImage("request-1", "file:///cache/coupon.png"),
            store.consume("request-1")
        )
        assertNull(store.consume("request-1"))
    }

    @Test
    fun `legacy pending uri is upgraded without losing the image`() {
        preferences.edit()
            .putString("shared_image_uri", "content://legacy/coupon")
            .commit()

        val request = store.peek()

        assertEquals("content://legacy/coupon", request?.uri)
        assertEquals(request, store.consume(request?.id))
        assertNull(store.peek())
    }

    @Test
    fun `scanner route carries the request identity`() {
        assertEquals("scanner", Screen.Scanner.createRoute())
        assertEquals(
            "scanner?sharedInputId=request-1",
            Screen.Scanner.createRoute("request-1")
        )
    }
}
