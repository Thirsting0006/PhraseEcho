package com.example.phraseecho.data.repository

import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.dao.CategoryDao
import com.example.phraseecho.data.local.entity.Category
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Category Repository
 * 
 * Handles all category-related business logic.
 * Phase 121: Replaces the old SceneType enum system.
 */
@Singleton
class CategoryRepository @Inject constructor(
    private val categoryDao: CategoryDao,
    private val appDatabase: AppDatabase  // Phase 122: For transaction support
) {
    
    /**
     * Get all categories as a Flow
     */
    fun getAllCategories(): Flow<List<Category>> {
        return categoryDao.getAll()
    }
    
    /**
     * Get all categories (synchronous)
     */
    suspend fun getAllCategoriesSync(): List<Category> {
        return categoryDao.getAllSync()
    }
    
    /**
     * Get category by name
     */
    suspend fun getCategoryByName(name: String): Category? {
        return categoryDao.getByName(name)
    }
    
    /**
     * Get category by ID
     */
    suspend fun getCategoryById(id: Long): Category? {
        return categoryDao.getById(id)
    }
    
    /**
     * Ensure a category exists by name.
     * If it exists, return its ID.
     * If it doesn't exist, create it and return the new ID.
     * 
     * @param name Category name
     * @return Category ID
     */
    suspend fun ensureCategoryExists(name: String): Long {
        // Try to find existing category
        val existing = categoryDao.getByName(name)
        if (existing != null) {
            return existing.id
        }
        
        // Create new category
        val newCategory = Category(
            name = name,
            isDefault = 0,  // User-created categories are not default
            sortOrder = 999,    // Put at the end
            createdAt = System.currentTimeMillis()
        )
        
        return categoryDao.insert(newCategory)
    }
    
    /**
     * Get default categories
     */
    fun getDefaultCategories(): Flow<List<Category>> {
        return categoryDao.getDefaultCategories()
    }
    
    /**
     * Get the default category (typically "General")
     * Phase 122: Used as fallback when deleting current category
     */
    suspend fun getDefaultCategory(): Category? {
        val defaultId = categoryDao.getDefaultCategoryId()
        return if (defaultId != null) {
            categoryDao.getById(defaultId)
        } else {
            null
        }
    }
    
    /**
     * Create a new category
     * Phase 122: Returns the created category for auto-selection
     * 
     * @param name Category name
     * @return The created Category object
     * @throws IllegalArgumentException if name is blank or already exists
     */
    suspend fun createCategory(name: String): Category {
        val trimmedName = name.trim()
        
        if (trimmedName.isBlank()) {
            throw IllegalArgumentException("Category name cannot be blank")
        }
        
        // Check for duplicates (case-insensitive)
        val existing = categoryDao.getByName(trimmedName)
        if (existing != null) {
            throw IllegalArgumentException("Category '$trimmedName' already exists")
        }
        
        val newCategory = Category(
            name = trimmedName,
            isDefault = 0,
            sortOrder = 999,
            createdAt = System.currentTimeMillis()
        )
        
        val id = categoryDao.insert(newCategory)
        return newCategory.copy(id = id)
    }
    
    /**
     * Delete a category safely
     * Phase 122: Migrates all entries to default category before deletion
     * 
     * @param categoryId ID of the category to delete
     * @throws IllegalStateException if no default category exists
     * @throws IllegalArgumentException if trying to delete a default category
     */
    suspend fun deleteCategory(categoryId: Long) {
        appDatabase.withTransaction {
            // Step 1: Get default category ID
            val defaultId = categoryDao.getDefaultCategoryId()
                ?: throw IllegalStateException("No default category found")
            
            // Step 2: Protect default category
            if (categoryId == defaultId) {
                throw IllegalArgumentException("Cannot delete default category")
            }
            
            // Step 3: Migrate orphaned entries (Silent if 0 affected)
            categoryDao.updateEntriesCategory(categoryId, defaultId)
            
            // Step 4: Delete category
            categoryDao.deleteById(categoryId)
        }
    }
    
    /**
     * Update an existing category
     * Phase 124: Inline Editing support
     */
    suspend fun updateCategory(category: Category) {
        val trimmedName = category.name.trim()
        if (trimmedName.isBlank()) {
            throw IllegalArgumentException("Category name cannot be blank")
        }
        
        // Check for duplicates (excluding itself)
        val existing = categoryDao.getByName(trimmedName)
        if (existing != null && existing.id != category.id) {
            throw IllegalArgumentException("Category '$trimmedName' already exists")
        }
        
        val updatedRows = categoryDao.updateName(category.id, trimmedName)
        check(updatedRows == 1) {
            "Category ${category.id} was not found while renaming"
        }
    }
}
