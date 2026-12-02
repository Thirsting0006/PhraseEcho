package com.example.phraseecho.di

import android.content.Context
import androidx.room.Room
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.dao.CategoryDao
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.local.dao.RadioExposureDao
import com.example.phraseecho.data.local.dao.StatisticsDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing the Room database and DAO dependencies.
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /**
     * Provides the singleton AppDatabase instance with all forward migrations.
     */
    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "vocab_database"
        )
        .addMigrations(
            AppDatabase.MIGRATION_8_9,
            AppDatabase.MIGRATION_9_10,
            AppDatabase.MIGRATION_10_11,
            AppDatabase.MIGRATION_11_12,
            AppDatabase.MIGRATION_12_13,
            AppDatabase.MIGRATION_13_14,
            AppDatabase.MIGRATION_14_15,
            AppDatabase.MIGRATION_15_16,
            AppDatabase.MIGRATION_16_17,
            AppDatabase.MIGRATION_17_18
        )
        .addCallback(AppDatabase.DEFAULT_CATEGORY_CALLBACK)
        .build()
    }

    /** Provides EntryDao. */
    @Provides
    fun provideEntryDao(database: AppDatabase): EntryDao {
        return database.entryDao()
    }

    /** Provides ReviewLogDao. */
    @Provides
    fun provideReviewLogDao(database: AppDatabase): ReviewLogDao {
        return database.reviewLogDao()
    }

    /** Provides CategoryDao. */
    @Provides
    fun provideCategoryDao(database: AppDatabase): CategoryDao {
        return database.categoryDao()
    }

    @Provides
    fun provideRadioExposureDao(database: AppDatabase): RadioExposureDao = database.radioExposureDao()

    @Provides
    fun provideStatisticsDao(database: AppDatabase): StatisticsDao = database.statisticsDao()
}
