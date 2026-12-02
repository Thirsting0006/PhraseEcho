package com.example.phraseecho.data.repository

import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.dao.CategoryDao
import com.example.phraseecho.data.local.entity.Category
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class CategoryRepositoryRenameTest {

    @Test
    fun `renaming a category should not insert a replacement row`() = runBlocking {
        val categoryDao: CategoryDao = mock()
        val appDatabase: AppDatabase = mock()
        val repository = CategoryRepository(
            categoryDao = categoryDao,
            appDatabase = appDatabase
        )
        val category = Category(id = 7, name = "Renamed")

        whenever(categoryDao.getByName(category.name)).thenReturn(null)
        whenever(categoryDao.updateName(category.id, category.name)).thenReturn(1)

        repository.updateCategory(category)

        verify(categoryDao, never()).insert(any<Category>())
        Unit
    }
}
