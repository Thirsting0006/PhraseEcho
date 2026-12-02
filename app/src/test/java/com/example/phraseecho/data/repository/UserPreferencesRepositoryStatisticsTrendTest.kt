package com.example.phraseecho.data.repository

import android.content.Context
import com.example.phraseecho.domain.model.PeriodFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class UserPreferencesRepositoryStatisticsTrendTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `statistics trend period defaults to 7 days and can be persisted across restarts`() = runBlocking {
        val folder = temporaryFolder.newFolder("trend-period-persist")
        val context = mock<Context>()
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.filesDir).thenReturn(folder)

        val repository = UserPreferencesRepository(context, mock())

        // Default should be 7 days
        assertEquals(PeriodFilter.SEVEN_DAYS, repository.statisticsTrendPeriod.first())

        // Change to 30 days
        repository.setStatisticsTrendPeriod(PeriodFilter.THIRTY_DAYS)
        assertEquals(PeriodFilter.THIRTY_DAYS, repository.statisticsTrendPeriod.first())

        // Simulate app restart with a new repository instance pointing to the same storage
        val contextRestart = mock<Context>()
        whenever(contextRestart.applicationContext).thenReturn(contextRestart)
        whenever(contextRestart.filesDir).thenReturn(folder)

        val repositoryAfterRestart = UserPreferencesRepository(contextRestart, mock())
        assertEquals(PeriodFilter.THIRTY_DAYS, repositoryAfterRestart.statisticsTrendPeriod.first())

        // Change back to 7 days
        repositoryAfterRestart.setStatisticsTrendPeriod(PeriodFilter.SEVEN_DAYS)
        assertEquals(PeriodFilter.SEVEN_DAYS, repositoryAfterRestart.statisticsTrendPeriod.first())
    }

    @Test
    fun `resetDataFiltersAfterRestore resets trend period to default`() = runBlocking {
        val folder = temporaryFolder.newFolder("trend-period-restore")
        val context = mock<Context>()
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.filesDir).thenReturn(folder)

        val repository = UserPreferencesRepository(context, mock())
        repository.setStatisticsTrendPeriod(PeriodFilter.THIRTY_DAYS)
        assertEquals(PeriodFilter.THIRTY_DAYS, repository.statisticsTrendPeriod.first())

        repository.resetDataFiltersAfterRestore()
        assertEquals(PeriodFilter.SEVEN_DAYS, repository.statisticsTrendPeriod.first())
    }
}
