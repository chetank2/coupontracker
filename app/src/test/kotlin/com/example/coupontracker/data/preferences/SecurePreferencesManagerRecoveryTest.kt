package com.example.coupontracker.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.feedback.FeedbackFeatureToggle
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SecurePreferencesManagerRecoveryTest {
    private lateinit var context: Context

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun `corrupt encrypted store is reset once and returns recovered empty`() {
        val attempts = AtomicInteger()
        val recovered = context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE)
        val recovery = RecordingRecoveryOperations()
        val manager = SecurePreferencesManager(
            context = context,
            encryptedStoreFactory = {
                if (attempts.incrementAndGet() == 1) throw AEADBadTagException("corrupt")
                recovered
            },
            recoveryOperations = recovery
        )

        assertEquals(
            SecurePreferencesManager.SecureStoreRecoveryReason.CRYPTO_CORRUPTION,
            (manager.initialize() as SecurePreferencesManager.SecureStoreResult.RECOVERED_EMPTY).reason
        )
        assertEquals(2, attempts.get())
        assertEquals("secure_coupon_tracker_prefs", recovery.quarantinedName)
        assertEquals(1, recovery.aliasDeletes)
        assertFalse(manager.isGemmaVisionVerifierEnabled())
        assertFalse(manager.isQwenTextCleanerEnabled())
    }

    @Test fun `unavailable store remains gates closed and writes are no ops`() {
        val manager = SecurePreferencesManager(context, encryptedStoreFactory = {
            throw GeneralSecurityException("unavailable")
        })

        assertEquals(
            SecurePreferencesManager.SecureStoreRecoveryReason.SECURITY_UNAVAILABLE,
            (manager.initialize() as SecurePreferencesManager.SecureStoreResult.UNAVAILABLE).reason
        )
        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_GEMMA_VISION_VERIFIER_ENABLED, true))
        manager.saveString(SecurePreferencesManager.KEY_MISTRAL_API_KEY, "secret")
        assertNull(manager.getString(SecurePreferencesManager.KEY_MISTRAL_API_KEY))
        assertFalse(manager.checkAdminPassword("coupontracker123"))
    }

    @Test fun `generic security failure is unavailable and never performs destructive recovery`() {
        val recovery = RecordingRecoveryOperations()
        val attempts = AtomicInteger()
        val manager = SecurePreferencesManager(
            context,
            encryptedStoreFactory = {
                attempts.incrementAndGet()
                throw GeneralSecurityException("provider temporarily unavailable")
            },
            recoveryOperations = recovery
        )

        val result = manager.initialize() as SecurePreferencesManager.SecureStoreResult.UNAVAILABLE

        assertEquals(SecurePreferencesManager.SecureStoreRecoveryReason.SECURITY_UNAVAILABLE, result.reason)
        assertEquals(1, attempts.get())
        assertEquals(0, recovery.aliasDeletes)
        assertNull(recovery.quarantinedName)
    }

    @Test fun `failed quarantine preserves key alias and leaves store unavailable`() {
        val recovery = RecordingRecoveryOperations(quarantineSucceeds = false)
        val manager = SecurePreferencesManager(
            context,
            encryptedStoreFactory = { throw AEADBadTagException("corrupt") },
            recoveryOperations = recovery
        )

        val result = manager.initialize() as SecurePreferencesManager.SecureStoreResult.UNAVAILABLE

        assertEquals(SecurePreferencesManager.SecureStoreRecoveryReason.RECOVERY_LOCKED, result.reason)
        assertEquals("secure_coupon_tracker_prefs", recovery.quarantinedName)
        assertEquals(0, recovery.aliasDeletes)
    }

    @Test fun `validation feedback defaults closed when secure store is unavailable`() {
        val manager = SecurePreferencesManager(
            context,
            encryptedStoreFactory = { throw GeneralSecurityException("unavailable") }
        )

        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_CAPTURE_VALIDATION_DATA, true))
        assertFalse(FeedbackFeatureToggle(manager).isValidationDatasetEnabled())
    }

    @Test fun `transient io does not delete or retry encrypted store`() {
        val attempts = AtomicInteger()
        val marker = context.getSharedPreferences("secure_coupon_tracker_prefs", Context.MODE_PRIVATE)
        marker.edit().putString("marker", "preserve").commit()
        val manager = SecurePreferencesManager(context, encryptedStoreFactory = {
            attempts.incrementAndGet()
            throw java.io.IOException("temporarily unavailable")
        })

        val result = manager.initialize() as SecurePreferencesManager.SecureStoreResult.UNAVAILABLE

        assertEquals(SecurePreferencesManager.SecureStoreRecoveryReason.TRANSIENT_IO, result.reason)
        assertEquals(1, attempts.get())
        assertEquals("preserve", marker.getString("marker", null))
    }

    @Test fun `legacy plaintext secrets are never migrated`() {
        context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
            .edit().putString(SecurePreferencesManager.KEY_MISTRAL_API_KEY, "legacy-secret").commit()
        val encrypted = context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE)
        val manager = SecurePreferencesManager(context, encryptedStoreFactory = { encrypted })

        assertEquals(SecurePreferencesManager.SecureStoreResult.AVAILABLE, manager.initialize())
        assertNull(manager.getString(SecurePreferencesManager.KEY_MISTRAL_API_KEY))
        assertEquals("legacy-secret", context.getSharedPreferences(
            "coupon_tracker_prefs",
            Context.MODE_PRIVATE
        ).getString(SecurePreferencesManager.KEY_MISTRAL_API_KEY, null))
    }

    @Test fun `secure writes report success and reject blank password provisioning`() {
        val encrypted = context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE)
        val manager = SecurePreferencesManager(context, encryptedStoreFactory = { encrypted })

        assertEquals(SecureWriteResult.SUCCESS, manager.saveBoolean("safe", true))
        assertEquals(SecureWriteResult.SUCCESS, manager.saveString("value", "stored"))
        assertEquals(SecureWriteResult.REJECTED, manager.setAdminPassword(""))
        assertFalse(manager.checkAdminPassword(""))
    }

    @Test fun `model metadata is committed and cleared as one secure bundle`() {
        val encrypted = context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE)
        val manager = SecurePreferencesManager(context, encryptedStoreFactory = { encrypted })

        assertEquals(
            SecureWriteResult.SUCCESS,
            manager.setLlmModelMetadata(true, "v1", 42f, "checksum")
        )
        assertEquals(true, manager.getLlmModelDownloaded())
        assertEquals("v1", manager.getLlmModelVersion())
        assertEquals(42f, manager.getLlmModelSizeMB())
        assertEquals("checksum", manager.getLlmModelChecksum())

        assertEquals(SecureWriteResult.SUCCESS, manager.clearLlmModelMetadata())
        assertFalse(manager.getLlmModelDownloaded())
        assertEquals("", manager.getLlmModelVersion())
        assertEquals(0f, manager.getLlmModelSizeMB())
        assertEquals("", manager.getLlmModelChecksum())
    }

    @Test fun `missing gated value defaults false even when secure store is healthy`() {
        val encrypted = context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE)
        val manager = SecurePreferencesManager(context, encryptedStoreFactory = { encrypted })

        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_CAPTURE_VALIDATION_DATA, true))
        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_GEMMA_VISION_VERIFIER_ENABLED, true))
    }

    @Test fun `failed gates-closed recovery commit leaves store locked`() {
        val attempts = AtomicInteger()
        val delegate = context.getSharedPreferences("phase6-encrypted", Context.MODE_PRIVATE)
        val recovered = FailNthCommitPreferences(delegate, failAt = 1)
        val manager = SecurePreferencesManager(
            context,
            encryptedStoreFactory = {
                if (attempts.incrementAndGet() == 1) throw AEADBadTagException("corrupt")
                recovered
            },
            recoveryOperations = RecordingRecoveryOperations()
        )

        val result = manager.initialize() as SecurePreferencesManager.SecureStoreResult.UNAVAILABLE
        assertEquals(SecurePreferencesManager.SecureStoreRecoveryReason.RECOVERY_LOCKED, result.reason)
        assertFalse(manager.getBoolean(SecurePreferencesManager.KEY_CAPTURE_VALIDATION_DATA, true))
    }

    private class RecordingRecoveryOperations(
        private val quarantineSucceeds: Boolean = true,
        private val aliasDeleteSucceeds: Boolean = true
    ) : SecureStoreRecoveryOperations {
        var quarantinedName: String? = null
        var aliasDeletes: Int = 0

        override fun quarantine(preferencesFileName: String, timestampMillis: Long): Boolean {
            quarantinedName = preferencesFileName
            return quarantineSucceeds
        }

        override fun deleteMasterKeyAlias(alias: String): Boolean {
            aliasDeletes++
            return aliasDeleteSucceeds
        }

        override fun clearCanonicalPreferences(preferencesFileName: String): Boolean = true
    }

    private class FailNthCommitPreferences(
        private val delegate: SharedPreferences,
        private val failAt: Int
    ) : SharedPreferences by delegate {
        private val commits = AtomicInteger()

        override fun edit(): SharedPreferences.Editor {
            val editor = delegate.edit()
            return object : SharedPreferences.Editor by editor {
                override fun commit(): Boolean =
                    if (commits.incrementAndGet() == failAt) false else editor.commit()
            }
        }
    }
}
