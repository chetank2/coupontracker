package com.example.coupontracker.runtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.work.WorkManager
import com.example.coupontracker.CouponTrackerApplication
import com.example.coupontracker.R
import com.example.coupontracker.analytics.StoreNameMetricsTracker
import com.example.coupontracker.extraction.model.ModelStrategyConfig
import com.example.coupontracker.feedback.FeedbackFeatureToggle
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.usecase.ReconcileStaleLegacySessionsUseCase
import com.example.coupontracker.domain.usecase.ReconcileStalePreDurabilitySessionsUseCase
import com.example.coupontracker.domain.usecase.ShadowSessionRetentionUseCase
import com.example.coupontracker.domain.usecase.ShadowRetentionSafetyException
import com.example.coupontracker.util.ExtractionConfig
import com.example.coupontracker.util.CouponUriMigrationManager
import com.example.coupontracker.runtime.DeviceTierPolicy
import com.example.coupontracker.worker.OfflineRetrainingWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class RetrainingAvailabilityException(cause: Exception) : Exception(cause)

class NotificationStartupSubsystem @Inject constructor(
    @ApplicationContext private val context: Context
) : StartupSubsystem {
    override val id = "notifications"
    override val scope = StartupSubsystemScope.OPTIONAL

    override suspend fun initialize(): StartupSubsystemResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CouponTrackerApplication.REMINDER_CHANNEL_ID,
                context.getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = context.getString(R.string.channel_description) }
            context.getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(channel)
        }
        return StartupSubsystemResult()
    }
    override fun isExpectedOptionalFailure(error: Exception) = error is SecurityException
}

class TelemetryStartupSubsystem @Inject constructor(
    @ApplicationContext private val context: Context
) : StartupSubsystem {
    override val id = "telemetry"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        StoreNameMetricsTracker.initialize(context)
        return StartupSubsystemResult()
    }
}

class RetrainingStartupSubsystem @Inject constructor(
    @ApplicationContext private val context: Context,
    private val toggle: FeedbackFeatureToggle
) : StartupSubsystem {
    override val id = "offline_retraining"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        if (toggle.isOfflineRetrainingEnabled()) {
            try {
                OfflineRetrainingWorker.schedule(WorkManager.getInstance(context))
            } catch (error: SecurityException) {
                throw RetrainingAvailabilityException(error)
            }
        }
        return StartupSubsystemResult()
    }
    override fun isExpectedOptionalFailure(error: Exception) =
        error is RetrainingAvailabilityException
}

class DeviceTierStartupSubsystem @Inject constructor(
    private val probe: DeviceCapabilityProbe,
    private val strategy: ModelStrategyConfig
) : StartupSubsystem {
    override val id = "device_tier"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        DeviceTierPolicy.apply(probe.probe(), strategy)
        return StartupSubsystemResult()
    }
    override fun isExpectedOptionalFailure(error: Exception) = error is SecurityException
}

class ModelPolicyStartupSubsystem @Inject constructor(
    @ApplicationContext private val context: Context
) : StartupSubsystem {
    override val id = "model_policy"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        ExtractionConfig.init(context)
        return StartupSubsystemResult()
    }
    override fun isExpectedOptionalFailure(error: Exception) = error is SecurityException
}

class CandidateModeStartupSubsystem @Inject constructor(
    private val modeProvider: CandidatePipelineModeProvider
) : StartupSubsystem {
    override val id = "candidate_mode"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        modeProvider.current()
        return StartupSubsystemResult()
    }
}

class LegacySessionStartupSubsystem @Inject constructor(
    private val reconcile: ReconcileStaleLegacySessionsUseCase
) : StartupSubsystem {
    override val id = "legacy_session_recovery"
    override val scope = StartupSubsystemScope.FOUNDATIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        reconcile()
        return StartupSubsystemResult()
    }
}

class CandidatePreDurabilityStartupSubsystem @Inject constructor(
    private val reconcile: ReconcileStalePreDurabilitySessionsUseCase
) : StartupSubsystem {
    override val id = "candidate_pre_durability_recovery"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        reconcile()
        return StartupSubsystemResult()
    }
}

class ShadowRetentionStartupSubsystem @Inject constructor(
    private val retention: ShadowSessionRetentionUseCase
) : StartupSubsystem {
    override val id = "shadow_session_retention"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        retention()
        return StartupSubsystemResult()
    }
    override fun isExpectedOptionalFailure(error: Exception) =
        error is ShadowRetentionSafetyException
}

class UriMigrationStartupSubsystem @Inject constructor(
    private val migration: CouponUriMigrationManager
) : StartupSubsystem {
    override val id = "coupon_uri_migration"
    override val scope = StartupSubsystemScope.OPTIONAL
    override suspend fun initialize(): StartupSubsystemResult {
        migration.performMigrationIfNeeded()
        return StartupSubsystemResult()
    }
}
