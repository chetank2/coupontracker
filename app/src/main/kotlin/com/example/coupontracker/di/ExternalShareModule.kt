package com.example.coupontracker.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ExternalShareDispatcher

@Module
@InstallIn(SingletonComponent::class)
object ExternalShareModule {
    @Provides
    @Singleton
    @ExternalShareDispatcher
    fun provideExternalShareDispatcher(): CoroutineDispatcher = Dispatchers.IO
}
