package com.example.phraseecho.di

import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.TranslationHelper
import com.example.phraseecho.domain.WeightCalculator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing domain utility singletons and shared synchronization primitives.
 */
@Module
@InstallIn(SingletonComponent::class)
object LogicModule {

    /** Provides the WeightCalculator singleton. */
    @Provides
    @Singleton
    fun provideWeightCalculator(): WeightCalculator = WeightCalculator

    /** Provides the TextNormalizer singleton. */
    @Provides
    @Singleton
    fun provideTextNormalizer(): TextNormalizer = TextNormalizer

    /** Provides the TranslationHelper singleton. */
    @Provides
    @Singleton
    fun provideTranslationHelper(): TranslationHelper = TranslationHelper()

    /** Provides the global mutex serializing Entry write operations. */
    @Provides
    @Singleton
    fun provideSaveMutex(): kotlinx.coroutines.sync.Mutex = kotlinx.coroutines.sync.Mutex()
}

