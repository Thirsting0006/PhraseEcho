package com.example.phraseecho.domain.manager

import android.util.Log
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.LanguageCount
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import javax.inject.Inject

/**
 * Category delegate encapsulating category CRUD, validation, and count streams.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CategoryManager @Inject constructor(
    private val categoryRepository: CategoryRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val entryRepository: EntryRepository
) {
    private val TAG = "CategoryManager"

    /** Stream of all categories. */
    val categories: Flow<List<Category>> = categoryRepository.getAllCategories()

    /** Stream of the currently selected category, falling back to the default category. */
    val currentCategory: Flow<Category?> = userPreferencesRepository.selectedCategoryId
        .flatMapLatest { categoryId ->
            if (categoryId != null) {
                flow {
                    val category = categoryRepository.getCategoryById(categoryId)
                    emit(category)
                }
            } else {
                flow {
                    val defaultCategory = categoryRepository.getDefaultCategory()
                    emit(defaultCategory)
                }
            }
        }

    /**
     * Builds per-category entry counts driven by [languageCodeFlow].
     */
    fun getCategoryCounts(languageCodeFlow: Flow<String>): Flow<Map<Long, Int>> {
        return languageCodeFlow
            .flatMapLatest { langCode ->
                entryRepository.getCategoryCounts(langCode)
            }
            .combine(categories) { countsMap, cats ->
                cats.associate { category ->
                    category.id to (countsMap[category.id] ?: 0)
                }
            }
    }

    /**
     * Returns cross-language total entry counts per category for deletion warnings.
     */
    fun getGlobalCategoryCounts(): Flow<Map<Long, Int>> {
        return entryRepository.getGlobalCategoryCounts()
            .combine(categories) { countsMap, cats ->
                cats.associate { category ->
                    category.id to (countsMap[category.id] ?: 0)
                }
            }
    }

    suspend fun getDeletionLanguageCounts(categoryId: Long): List<LanguageCount> {
        return entryRepository.getLanguageCountsByCategory(categoryId)
    }

    /** Persists the selected category ID. */
    suspend fun selectCategory(categoryId: Long) {
        userPreferencesRepository.setSelectedCategoryId(categoryId)
    }

    /** Creates a new category and selects it. */
    suspend fun createCategory(name: String): Category {
        if (name.isBlank()) throw IllegalArgumentException("分类名称不能为空")
        
        val newCategory = categoryRepository.createCategory(name)
        userPreferencesRepository.setSelectedCategoryId(newCategory.id)
        Log.d(TAG, "分类创建并选中: ${newCategory.name}")
        return newCategory
    }

    /** Deletes a category and resets selection to the default category if needed. */
    suspend fun deleteCategory(category: Category) {
        categoryRepository.deleteCategory(category.id)
        Log.d(TAG, "分类逻辑删除完成: ${category.name}")

        // Fallback to default category if the deleted category was selected
        val currentId = userPreferencesRepository.selectedCategoryId.first()
        if (currentId == category.id) {
            val defaultCategory = categoryRepository.getDefaultCategory()
            if (defaultCategory != null) {
                userPreferencesRepository.setSelectedCategoryId(defaultCategory.id)
                Log.d(TAG, "当前分类被删，由于兜底逻辑已切回: ${defaultCategory.name}")
            }
        }
    }

    /** Renames an existing category. */
    suspend fun updateCategory(category: Category, newName: String) {
        val trimmedName = newName.trim()
        if (trimmedName.isBlank()) throw IllegalArgumentException("分类名称不能为空")
        if (trimmedName == category.name) return

        categoryRepository.updateCategory(category.copy(name = trimmedName))
        Log.d(TAG, "分类名称已更新: ${category.name} -> $trimmedName")
    }
}
