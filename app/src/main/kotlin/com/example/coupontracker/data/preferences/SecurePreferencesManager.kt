package com.example.coupontracker.data.preferences

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.coupontracker.util.ApiType
import com.example.coupontracker.BuildConfig
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import java.util.Calendar
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton
import javax.crypto.AEADBadTagException

enum class SecureWriteResult { SUCCESS, UNAVAILABLE, REJECTED }

interface SecureStoreRecoveryOperations {
    fun quarantine(preferencesFileName: String, timestampMillis: Long): Boolean
    fun clearCanonicalPreferences(preferencesFileName: String): Boolean
    fun deleteMasterKeyAlias(alias: String): Boolean
}

private class AndroidSecureStoreRecoveryOperations(
    private val context: Context
) : SecureStoreRecoveryOperations {
    override fun quarantine(preferencesFileName: String, timestampMillis: Long): Boolean {
        val directory = java.io.File(context.applicationInfo.dataDir, "shared_prefs")
        val source = java.io.File(directory, "$preferencesFileName.xml")
        if (!source.exists()) return true
        val target = java.io.File(directory, "$preferencesFileName.xml.corrupt-$timestampMillis")
        if (source.renameTo(target)) return true
        return runCatching {
            source.copyTo(target, overwrite = false)
            val copied = target.length() == source.length()
            copied && source.delete()
        }.getOrDefault(false)
    }

    override fun deleteMasterKeyAlias(alias: String): Boolean = runCatching {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        true
    }.getOrDefault(false)

    override fun clearCanonicalPreferences(preferencesFileName: String): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.deleteSharedPreferences(preferencesFileName)
        } else {
            context.getSharedPreferences(preferencesFileName, Context.MODE_PRIVATE)
                .edit().clear().commit()
        }
}

private inline fun <reified T : Throwable> Throwable.hasCause(): Boolean {
    var current: Throwable? = this
    while (current != null) {
        if (current is T) return true
        current = current.cause
    }
    return false
}

/**
 * Secure preferences manager for storing sensitive information like API keys
 * Uses EncryptedSharedPreferences for secure storage
 */
@Singleton
open class SecurePreferencesManager @Inject constructor(
    private val context: Context,
    private val encryptedStoreFactory: () -> SharedPreferences = {
        createEncryptedStore(context)
    },
    private val recoveryOperations: SecureStoreRecoveryOperations =
        AndroidSecureStoreRecoveryOperations(context)
) {
    enum class SecureStoreRecoveryReason {
        CRYPTO_CORRUPTION,
        INVALID_KEY,
        CORRUPT_XML,
        TRANSIENT_IO,
        SECURITY_UNAVAILABLE,
        RECOVERY_LOCKED
    }
    sealed interface SecureStoreResult {
        data object AVAILABLE : SecureStoreResult
        data class RECOVERED_EMPTY(val reason: SecureStoreRecoveryReason) : SecureStoreResult
        data class UNAVAILABLE(val reason: SecureStoreRecoveryReason) : SecureStoreResult
    }

    companion object {
        private const val TAG = "SecurePrefsManager"

        // Preference file names
        private const val SECURE_PREFS_FILE = "secure_coupon_tracker_prefs"
        private const val HEALTH_KEY = "__secure_store_health__"
        private const val MASTER_KEY_ALIAS = "_androidx_security_master_key_"
        private const val RECOVERY_MARKER_KEY = "__secure_store_recovered__"

        // Key names
        const val KEY_GOOGLE_CLOUD_VISION_API_KEY = "google_cloud_vision_api_key"
        const val KEY_MISTRAL_API_KEY = "mistral_api_key"
        const val KEY_SELECTED_API = "selected_api"
        const val KEY_SELECTED_API_TYPE = "selected_api_type"
        const val KEY_USE_MISTRAL_API = "use_mistral_api"
        const val KEY_API_KEY_ROTATION_DATE = "api_key_rotation_date"
        const val KEY_SELECTED_TESSERACT_LANGUAGE = "selected_tesseract_language"
        const val KEY_USE_CUSTOM_TESSERACT_MODEL = "use_custom_tesseract_model"
        const val KEY_ADMIN_PASSWORD = "admin_password"
        const val KEY_PROTECTED_FEATURES_UNLOCKED = "protected_features_unlocked"

        // LLM-specific keys
        // Removed KEY_USE_LOCAL_LLM - now using ApiType enum
        const val KEY_LLM_MODEL_DOWNLOADED = "llm_model_downloaded"
        const val KEY_LLM_MODEL_VERSION = "llm_model_version"
        const val KEY_LLM_MODEL_SIZE_MB = "llm_model_size_mb"
        const val KEY_LLM_MODEL_CHECKSUM = "llm_model_checksum"
        const val KEY_LLM_AUTO_DOWNLOAD_ENABLED = "llm_auto_download_enabled"
        const val KEY_LLM_DOWNLOAD_WIFI_ONLY = "llm_download_wifi_only"
        const val KEY_LLM_MODEL_BASE_URL_OVERRIDE = "llm_model_base_url_override"
        const val KEY_QWEN25_MODEL_BASE_URL_OVERRIDE = "qwen25_model_base_url_override"
        const val KEY_GEMMA_VISION_MODEL_BASE_URL_OVERRIDE = "gemma_vision_model_base_url_override"
        const val KEY_MINICPM_LICENSE_ACCEPTED = "minicpm_license_accepted"
        const val KEY_GEMMA_VISION_LICENSE_ACCEPTED = "gemma_vision_license_accepted"
        const val KEY_QWEN_TEXT_CLEANER_ENABLED = "qwen_text_cleaner_enabled"
        const val KEY_GEMMA_VISION_VERIFIER_ENABLED = "gemma_vision_verifier_enabled"
        const val KEY_CAPTURE_VALIDATION_DATA = "feature_capture_validation_feedback"

        // Key rotation period in days
        private const val KEY_ROTATION_PERIOD_DAYS = 90

        private fun createEncryptedStore(context: Context): SharedPreferences {
            if (BuildConfig.DEBUG && BuildConfig.ALLOW_PLAINTEXT_SECURE_PREFERENCES) {
                return context.getSharedPreferences(
                    "debug_plaintext_secure_preferences",
                    Context.MODE_PRIVATE
                )
            }
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        private val GATED_BOOLEAN_KEYS = setOf(
            KEY_USE_MISTRAL_API,
            KEY_LLM_MODEL_DOWNLOADED,
            KEY_LLM_AUTO_DOWNLOAD_ENABLED,
            KEY_MINICPM_LICENSE_ACCEPTED,
            KEY_GEMMA_VISION_LICENSE_ACCEPTED,
            KEY_QWEN_TEXT_CLEANER_ENABLED,
            KEY_GEMMA_VISION_VERIFIER_ENABLED,
            KEY_CAPTURE_VALIDATION_DATA,
            KEY_PROTECTED_FEATURES_UNLOCKED
        )
    }

    @Volatile private var securePrefs: SharedPreferences? = null
    @Volatile private var initializationResult: SecureStoreResult? = null

    /**
     * Create encrypted shared preferences
     */
    /**
     * Initialize the secure preferences manager
     * Migrates data from legacy preferences if needed
     */
    @Synchronized
    open fun initialize(): SecureStoreResult {
        initializationResult?.let { return it }
        when (val first = openSecureStore()) {
        is StoreOpen.Available -> {
            securePrefs = first.preferences
            initializationResult = SecureStoreResult.AVAILABLE
            initializeNonSecretDefaults(first.preferences)
            return requireNotNull(initializationResult)
        }
        is StoreOpen.Unavailable -> return SecureStoreResult.UNAVAILABLE(first.reason)
            .also { initializationResult = it }
        is StoreOpen.Corrupt -> {
            if (!recoveryOperations.quarantine(SECURE_PREFS_FILE, System.currentTimeMillis())) {
                return SecureStoreResult.UNAVAILABLE(SecureStoreRecoveryReason.RECOVERY_LOCKED)
                    .also { initializationResult = it }
            }
            if (!recoveryOperations.clearCanonicalPreferences(SECURE_PREFS_FILE)) {
                return SecureStoreResult.UNAVAILABLE(SecureStoreRecoveryReason.RECOVERY_LOCKED)
                    .also { initializationResult = it }
            }
            if (!recoveryOperations.deleteMasterKeyAlias(MASTER_KEY_ALIAS)) {
                return SecureStoreResult.UNAVAILABLE(SecureStoreRecoveryReason.RECOVERY_LOCKED)
                    .also { initializationResult = it }
            }
            val recovered = openSecureStore()
            if (recovered is StoreOpen.Available) {
                securePrefs = recovered.preferences
                val recoveryCommitted = recovered.preferences.edit().apply {
                    GATED_BOOLEAN_KEYS.forEach { putBoolean(it, false) }
                    putBoolean(RECOVERY_MARKER_KEY, true)
                }.commit()
                if (!recoveryCommitted) {
                    securePrefs = null
                    return SecureStoreResult.UNAVAILABLE(SecureStoreRecoveryReason.RECOVERY_LOCKED)
                        .also { initializationResult = it }
                }
                initializationResult = SecureStoreResult.RECOVERED_EMPTY(first.reason)
                initializeNonSecretDefaults(recovered.preferences)
                return requireNotNull(initializationResult)
            }
            val reason = when (recovered) {
                is StoreOpen.Corrupt -> recovered.reason
                is StoreOpen.Unavailable -> recovered.reason
                else -> first.reason
            }
            return SecureStoreResult.UNAVAILABLE(reason).also { initializationResult = it }
        }
        }
    }

    fun health(): SecureStoreResult = initializationResult ?: initialize()

    private fun openSecureStore(): StoreOpen = try {
        val prefs = encryptedStoreFactory().also { it.all }
        val nonce = UUID.randomUUID().toString()
        if (!prefs.edit().putString(HEALTH_KEY, nonce).commit() ||
            prefs.getString(HEALTH_KEY, null) != nonce ||
            !prefs.edit().remove(HEALTH_KEY).commit()
        ) StoreOpen.Unavailable(SecureStoreRecoveryReason.TRANSIENT_IO)
        else StoreOpen.Available(prefs)
    } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
        StoreOpen.Corrupt(SecureStoreRecoveryReason.INVALID_KEY)
    } catch (error: GeneralSecurityException) {
        if (error.hasCause<AEADBadTagException>()) {
            StoreOpen.Corrupt(SecureStoreRecoveryReason.CRYPTO_CORRUPTION)
        } else {
            StoreOpen.Unavailable(SecureStoreRecoveryReason.SECURITY_UNAVAILABLE)
        }
    } catch (_: org.xmlpull.v1.XmlPullParserException) {
        StoreOpen.Corrupt(SecureStoreRecoveryReason.CORRUPT_XML)
    } catch (_: ClassCastException) {
        StoreOpen.Corrupt(SecureStoreRecoveryReason.CORRUPT_XML)
    } catch (_: IOException) {
        StoreOpen.Unavailable(SecureStoreRecoveryReason.TRANSIENT_IO)
    } catch (_: SecurityException) {
        StoreOpen.Unavailable(SecureStoreRecoveryReason.SECURITY_UNAVAILABLE)
    }

    private sealed interface StoreOpen {
        data class Available(val preferences: SharedPreferences) : StoreOpen
        data class Corrupt(val reason: SecureStoreRecoveryReason) : StoreOpen
        data class Unavailable(val reason: SecureStoreRecoveryReason) : StoreOpen
    }

    private fun initializeNonSecretDefaults(prefs: SharedPreferences) {
        try {
            if (!prefs.contains(KEY_API_KEY_ROTATION_DATE)) {
                // Set initial rotation date
                if (setNextKeyRotationDate() != SecureWriteResult.SUCCESS) {
                    securePrefs = null
                    initializationResult = SecureStoreResult.UNAVAILABLE(
                        SecureStoreRecoveryReason.TRANSIENT_IO
                    )
                    return
                }
            }

            // Check if keys need rotation
            checkKeyRotation()
        } catch (_: ClassCastException) {
            // Typed corruption leaves the store unavailable to callers until a later process.
            securePrefs = null
            initializationResult = SecureStoreResult.UNAVAILABLE(SecureStoreRecoveryReason.CORRUPT_XML)
        }
    }

    /**
     * Get a string value from secure preferences
     */
    fun getString(key: String, defaultValue: String? = null): String? {
        return prefsOrNull()?.getString(key, defaultValue) ?: defaultValue
    }

    /**
     * Get a boolean value from secure preferences
     */
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean {
        val prefs = prefsOrNull()
        if (key in GATED_BOOLEAN_KEYS) {
            return if (prefs?.contains(key) == true) prefs.getBoolean(key, false) else false
        }
        return prefs?.getBoolean(key, defaultValue) ?: defaultValue
    }

    /**
     * Save a string value to secure preferences
     */
    fun saveString(key: String, value: String?): SecureWriteResult = write {
        it.putString(key, value)
    }

    /**
     * Save a boolean value to secure preferences
     */
    fun saveBoolean(key: String, value: Boolean): SecureWriteResult = write {
        it.putBoolean(key, value)
    }

    private fun write(mutation: (SharedPreferences.Editor) -> SharedPreferences.Editor): SecureWriteResult {
        val prefs = prefsOrNull() ?: return SecureWriteResult.UNAVAILABLE
        return try {
            if (mutation(prefs.edit()).commit()) SecureWriteResult.SUCCESS else SecureWriteResult.REJECTED
        } catch (_: SecurityException) {
            SecureWriteResult.UNAVAILABLE
        }
    }

    /**
     * Register a listener for preference changes
     */
    fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        prefsOrNull()?.registerOnSharedPreferenceChangeListener(listener)
    }

    /**
     * Unregister a listener for preference changes
     */
    fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        prefsOrNull()?.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun prefsOrNull(): SharedPreferences? {
        if (initializationResult == null) initialize()
        return securePrefs
    }

    /**
     * Set the next key rotation date
     */
    private fun setNextKeyRotationDate(): SecureWriteResult {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, KEY_ROTATION_PERIOD_DAYS)
        val nextRotationDate = calendar.timeInMillis

        val result = write { it.putLong(KEY_API_KEY_ROTATION_DATE, nextRotationDate) }

        Log.d(TAG, "Next API key rotation date set to: ${Date(nextRotationDate)}")
        return result
    }

    /**
     * Check if keys need rotation
     */
    private fun checkKeyRotation() {
        val rotationDate = prefsOrNull()?.getLong(KEY_API_KEY_ROTATION_DATE, 0) ?: 0
        val currentTime = System.currentTimeMillis()

        if (rotationDate > 0 && currentTime >= rotationDate) {
            Log.d(TAG, "API keys need rotation")
            // Set new rotation date
            setNextKeyRotationDate()
        }
    }

    /**
     * Get days until next key rotation
     */
    fun getDaysUntilKeyRotation(): Int {
        val rotationDate = prefsOrNull()?.getLong(KEY_API_KEY_ROTATION_DATE, 0) ?: 0
        if (rotationDate == 0L) {
            setNextKeyRotationDate()
            return KEY_ROTATION_PERIOD_DAYS
        }

        val currentTime = System.currentTimeMillis()
        val diff = rotationDate - currentTime

        return (diff / (1000 * 60 * 60 * 24)).toInt().coerceAtLeast(0)
    }

    /**
     * Check if the device is rooted
     */
    fun isDeviceRooted(): Boolean {
        return checkRootMethod1() || checkRootMethod2() || checkRootMethod3()
    }

    private fun checkRootMethod1(): Boolean {
        val buildTags = Build.TAGS
        return buildTags != null && buildTags.contains("test-keys")
    }

    private fun checkRootMethod2(): Boolean {
        val paths = arrayOf(
            "/system/app/Superuser.apk",
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su"
        )

        for (path in paths) {
            if (java.io.File(path).exists()) {
                return true
            }
        }

        return false
    }

    private fun checkRootMethod3(): Boolean {
        var process: Process? = null
        return try {
            process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val exitValue = process.waitFor()
            exitValue == 0
        } catch (e: Exception) {
            false
        } finally {
            process?.destroy()
        }
    }

    /**
     * Check app integrity
     */
    fun checkAppIntegrity(): Boolean {
        // Check if the app is debuggable
        val isDebuggable = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

        // In a production app, we would implement more sophisticated checks
        // such as certificate pinning, code signature verification, etc.

        return !isDebuggable
    }

    /**
     * Get the selected API type
     * @return The selected API type as an enum
     */
    fun getSelectedApiType(): ApiType {
        val storedValue = getString(KEY_SELECTED_API_TYPE, "MODEL_BASED") ?: "MODEL_BASED"
        return ApiType.fromString(storedValue)
    }

    /**
     * Set the selected API type
     * @param apiType The API type to select
     */
    fun setSelectedApiType(apiType: ApiType) = saveString(KEY_SELECTED_API_TYPE, apiType.toString())

    // Removed legacy string-based setSelectedApiType to avoid overload ambiguity
    // Use ApiType enum directly

    /**
     * Get the selected Tesseract language
     * @return The selected language code
     */
    fun getSelectedTesseractLanguage(): String {
        return getString(KEY_SELECTED_TESSERACT_LANGUAGE, "eng") ?: "eng"
    }

    // Removed getUseLocalLlm() and setUseLocalLlm() - now using ApiType enum
    // Use getSelectedApiType() and setSelectedApiType() instead

    /**
     * Get whether LLM model is downloaded
     */
    fun getLlmModelDownloaded(): Boolean {
        return getBoolean(KEY_LLM_MODEL_DOWNLOADED, false)
    }

    /**
     * Set LLM model download status
     */
    fun setLlmModelDownloaded(downloaded: Boolean) = saveBoolean(KEY_LLM_MODEL_DOWNLOADED, downloaded)

    /**
     * Get LLM model version
     */
    fun getLlmModelVersion(): String? {
        return getString(KEY_LLM_MODEL_VERSION)
    }

    /**
     * Set LLM model version
     */
    fun setLlmModelVersion(version: String) = saveString(KEY_LLM_MODEL_VERSION, version)

    /**
     * Get LLM model size in MB
     */
    fun getLlmModelSizeMB(): Float {
        return getString(KEY_LLM_MODEL_SIZE_MB)?.toFloatOrNull() ?: 0f
    }

    /**
     * Set LLM model size in MB
     */
    fun setLlmModelSizeMB(sizeMB: Float) = saveString(KEY_LLM_MODEL_SIZE_MB, sizeMB.toString())

    /**
     * Get LLM model checksum
     */
    fun getLlmModelChecksum(): String? {
        return getString(KEY_LLM_MODEL_CHECKSUM)
    }

    /**
     * Set LLM model checksum
     */
    fun setLlmModelChecksum(checksum: String) = saveString(KEY_LLM_MODEL_CHECKSUM, checksum)

    fun setLlmModelMetadata(
        downloaded: Boolean,
        version: String,
        sizeMB: Float,
        checksum: String
    ): SecureWriteResult = write { editor ->
        editor
            .putBoolean(KEY_LLM_MODEL_DOWNLOADED, downloaded)
            .putString(KEY_LLM_MODEL_VERSION, version)
            .putString(KEY_LLM_MODEL_SIZE_MB, sizeMB.toString())
            .putString(KEY_LLM_MODEL_CHECKSUM, checksum)
    }

    fun clearLlmModelMetadata(): SecureWriteResult =
        setLlmModelMetadata(downloaded = false, version = "", sizeMB = 0f, checksum = "")

    /**
     * Get whether auto-download is enabled for LLM models
     */
    fun getLlmAutoDownloadEnabled(): Boolean {
        return getBoolean(KEY_LLM_AUTO_DOWNLOAD_ENABLED, false)
    }

    /**
     * Set LLM auto-download preference
     */
    fun setLlmAutoDownloadEnabled(enabled: Boolean) = saveBoolean(KEY_LLM_AUTO_DOWNLOAD_ENABLED, enabled)

    /**
     * Get whether LLM downloads should be WiFi-only
     */
    fun getLlmDownloadWifiOnly(): Boolean {
        return getBoolean(KEY_LLM_DOWNLOAD_WIFI_ONLY, true)
    }

    /**
     * Set LLM WiFi-only download preference
     */
    fun setLlmDownloadWifiOnly(wifiOnly: Boolean) = saveBoolean(KEY_LLM_DOWNLOAD_WIFI_ONLY, wifiOnly)

    /**
     * Get any override that should be used instead of the default model base URL.
     */
    fun getLlmModelBaseUrlOverride(): String? {
        return getString(KEY_LLM_MODEL_BASE_URL_OVERRIDE)?.takeIf { it.isNotBlank() }
    }

    /**
     * Persist an override for the model base URL or clear it when null/blank.
     */
    fun setLlmModelBaseUrlOverride(baseUrl: String?): SecureWriteResult = write {
        it.apply {
            if (baseUrl.isNullOrBlank()) {
                remove(KEY_LLM_MODEL_BASE_URL_OVERRIDE)
            } else {
                putString(KEY_LLM_MODEL_BASE_URL_OVERRIDE, baseUrl)
            }
        }
    }

    /**
     * Get the preferred mirror for the Qwen2.5 model if one has been configured.
     */
    fun getQwen25ModelBaseUrlOverride(): String? {
        return getString(KEY_QWEN25_MODEL_BASE_URL_OVERRIDE)?.takeIf { it.isNotBlank() }
    }

    /**
     * Persist or clear the preferred Qwen2.5 model mirror.
     */
    fun setQwen25ModelBaseUrlOverride(baseUrl: String?): SecureWriteResult = write {
        it.apply {
            if (baseUrl.isNullOrBlank()) {
                remove(KEY_QWEN25_MODEL_BASE_URL_OVERRIDE)
            } else {
                putString(KEY_QWEN25_MODEL_BASE_URL_OVERRIDE, baseUrl)
            }
        }
    }

    fun getGemmaVisionModelBaseUrlOverride(): String? {
        return getString(KEY_GEMMA_VISION_MODEL_BASE_URL_OVERRIDE)?.takeIf { it.isNotBlank() }
    }

    fun setGemmaVisionModelBaseUrlOverride(baseUrl: String?): SecureWriteResult = write {
        it.apply {
            if (baseUrl.isNullOrBlank()) {
                remove(KEY_GEMMA_VISION_MODEL_BASE_URL_OVERRIDE)
            } else {
                putString(KEY_GEMMA_VISION_MODEL_BASE_URL_OVERRIDE, baseUrl)
            }
        }
    }

    /**
     * Check if user has accepted MiniCPM license terms
     */
    fun isMiniCpmLicenseAccepted(): Boolean {
        return getBoolean(KEY_MINICPM_LICENSE_ACCEPTED, false)
    }

    /**
     * Set MiniCPM license acceptance status
     */
    fun setMiniCpmLicenseAccepted(accepted: Boolean) = saveBoolean(KEY_MINICPM_LICENSE_ACCEPTED, accepted)

    fun isGemmaVisionLicenseAccepted(): Boolean {
        return getBoolean(KEY_GEMMA_VISION_LICENSE_ACCEPTED, false)
    }

    fun setGemmaVisionLicenseAccepted(accepted: Boolean) = saveBoolean(KEY_GEMMA_VISION_LICENSE_ACCEPTED, accepted)

    fun isQwenTextCleanerEnabled(): Boolean {
        return getBoolean(KEY_QWEN_TEXT_CLEANER_ENABLED, true)
    }

    fun setQwenTextCleanerEnabled(enabled: Boolean) = saveBoolean(KEY_QWEN_TEXT_CLEANER_ENABLED, enabled)

    fun isGemmaVisionVerifierEnabled(): Boolean {
        return getBoolean(KEY_GEMMA_VISION_VERIFIER_ENABLED, true)
    }

    fun setGemmaVisionVerifierEnabled(enabled: Boolean) = saveBoolean(KEY_GEMMA_VISION_VERIFIER_ENABLED, enabled)

    /**
     * Get comprehensive LLM settings
     */
    fun getLlmSettings(): LlmSettings {
        return LlmSettings(
            useLocalLlm = (getSelectedApiType() == ApiType.LOCAL_LLM), // Convert enum to boolean for compatibility
            modelDownloaded = getLlmModelDownloaded(),
            modelVersion = getLlmModelVersion(),
            modelSizeMB = getLlmModelSizeMB(),
            modelChecksum = getLlmModelChecksum(),
            autoDownloadEnabled = getLlmAutoDownloadEnabled(),
            downloadWifiOnly = getLlmDownloadWifiOnly()
        )
    }

    /**
     * Set the selected Tesseract language
     * @param language The language code to select
     */
    fun setSelectedTesseractLanguage(language: String) = saveString(KEY_SELECTED_TESSERACT_LANGUAGE, language)

    /**
     * Check if custom Tesseract model should be used
     * @return True if custom model should be used, false otherwise
     */
    fun useCustomTesseractModel(): Boolean {
        return getBoolean(KEY_USE_CUSTOM_TESSERACT_MODEL, false)
    }

    /**
     * Set whether to use custom Tesseract model
     * @param use True to use custom model, false otherwise
     */
    fun setUseCustomTesseractModel(use: Boolean) = saveBoolean(KEY_USE_CUSTOM_TESSERACT_MODEL, use)

    /**
     * Check if the provided password is correct
     * @param password The password to check
     * @return True if the password is correct, false otherwise
     */
    fun checkAdminPassword(password: String): Boolean {
        if (health() is SecureStoreResult.UNAVAILABLE) return false
        val storedPassword = getString(KEY_ADMIN_PASSWORD) ?: return false
        return password.isNotEmpty() && password == storedPassword
    }

    /**
     * Set the admin password
     * @param password The new password
     */
    fun setAdminPassword(password: String): SecureWriteResult =
        if (password.isBlank()) SecureWriteResult.REJECTED else saveString(KEY_ADMIN_PASSWORD, password)

    /**
     * Set the protected features unlock status
     * @param unlocked True if features should be unlocked, false otherwise
     */
    fun setProtectedFeaturesUnlocked(unlocked: Boolean) =
        saveBoolean(KEY_PROTECTED_FEATURES_UNLOCKED, unlocked)

    /**
     * Check if protected features are unlocked
     * @return True if features are unlocked, false otherwise
     */
    fun areProtectedFeaturesUnlocked(): Boolean {
        return getBoolean(KEY_PROTECTED_FEATURES_UNLOCKED, false)
    }
}

/**
 * LLM settings data class
 */
data class LlmSettings(
    val useLocalLlm: Boolean,
    val modelDownloaded: Boolean,
    val modelVersion: String?,
    val modelSizeMB: Float,
    val modelChecksum: String?,
    val autoDownloadEnabled: Boolean,
    val downloadWifiOnly: Boolean
)
