package com.example.coupontracker.data.preferences

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SecurePreferencesAndroidTest {
    @Test fun realEncryptedStoreIsHealthyAndMissingGatesRemainClosed() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileName = "secure_preferences_android_test"
        context.deleteSharedPreferences(fileName)
        val masterKey = MasterKey.Builder(context, "secure_preferences_android_test_key")
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val manager = SecurePreferencesManager(
            context,
            encryptedStoreFactory = {
                EncryptedSharedPreferences.create(
                    context,
                    fileName,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            }
        )

        assertEquals(SecurePreferencesManager.SecureStoreResult.AVAILABLE, manager.initialize())
        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_CAPTURE_VALIDATION_DATA, true))
        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_GEMMA_VISION_VERIFIER_ENABLED, true))
    }
}
