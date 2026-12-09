package com.example.coupontracker.di

import com.example.coupontracker.runtime.DeviceTierStartupSubsystem
import com.example.coupontracker.runtime.NotificationStartupSubsystem
import com.example.coupontracker.runtime.ModelPolicyStartupSubsystem
import com.example.coupontracker.runtime.CandidateModeStartupSubsystem
import com.example.coupontracker.runtime.CandidatePreDurabilityStartupSubsystem
import com.example.coupontracker.runtime.LegacySessionStartupSubsystem
import com.example.coupontracker.runtime.ShadowRetentionStartupSubsystem
import com.example.coupontracker.runtime.UriMigrationStartupSubsystem
import com.example.coupontracker.runtime.RetrainingStartupSubsystem
import com.example.coupontracker.runtime.StartupSubsystem
import com.example.coupontracker.runtime.TelemetryStartupSubsystem
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class StartupModule {
    @Binds @IntoSet abstract fun notification(value: NotificationStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun telemetry(value: TelemetryStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun retraining(value: RetrainingStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun deviceTier(value: DeviceTierStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun modelPolicy(value: ModelPolicyStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun candidateMode(value: CandidateModeStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun legacyRecovery(value: LegacySessionStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun candidatePreDurabilityRecovery(value: CandidatePreDurabilityStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun shadowRetention(value: ShadowRetentionStartupSubsystem): StartupSubsystem
    @Binds @IntoSet abstract fun uriMigration(value: UriMigrationStartupSubsystem): StartupSubsystem
}
