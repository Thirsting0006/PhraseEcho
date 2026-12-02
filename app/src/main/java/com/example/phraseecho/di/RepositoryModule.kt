package com.example.phraseecho.di

import android.content.Context
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.WeightCalculator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing Repository dependencies.
 */
@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {

    /**
     * Provides the singleton EntryRepository instance.
     */
    @Provides
    @Singleton
    fun provideEntryRepository(
        @ApplicationContext context: Context,
        appDatabase: com.example.phraseecho.data.local.AppDatabase,
        entryDao: EntryDao,
        reviewLogDao: ReviewLogDao,
        categoryRepository: com.example.phraseecho.data.repository.CategoryRepository,
        weightCalculator: WeightCalculator,
        textNormalizer: TextNormalizer,
        saveMutex: kotlinx.coroutines.sync.Mutex
    ): EntryRepository {
        return EntryRepository(context, appDatabase, entryDao, reviewLogDao, categoryRepository, weightCalculator, textNormalizer, saveMutex)
    }
}
