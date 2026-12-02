package com.example.phraseecho.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.phraseecho.data.local.entity.Category
import kotlinx.coroutines.flow.Flow

/**
 * Category DAO Interface
 * 
 * Provides access to the categories table.
 * Phase 121: Database v10
 */
@Dao
interface CategoryDao {
    
    /**
     * Insert a new category
     * @return The ID of the newly inserted category
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(category: Category): Long

    /** Full-backup restore path. ABORT is intentional: IDs and duplicate rows must never be ignored. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllForRestore(categories: List<Category>)

    @Query("SELECT * FROM categories ORDER BY id ASC")
    suspend fun getAllForBackup(): List<Category>

    @Query("DELETE FROM categories")
    suspend fun deleteAllForRestore()

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun countForRestore(): Int

    /**
     * Update only the category name while preserving its identity and metadata.
     * @return Number of rows updated
     */
    @Query("UPDATE categories SET name = :name WHERE id = :id")
    suspend fun updateName(id: Long, name: String): Int
    
    /**
     * Get all categories ordered by sortOrder
     */
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    fun getAll(): Flow<List<Category>>
    
    /**
     * Get all categories (synchronous version for migration/export)
     */
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllSync(): List<Category>
    
    /**
     * Get category by name
     */
    @Query("SELECT * FROM categories WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): Category?
    
    /**
     * Get category by ID
     */
    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): Category?
    
    /**
     * Get default categories
     */
    @Query("SELECT * FROM categories WHERE isDefault = 1 ORDER BY sortOrder ASC")
    fun getDefaultCategories(): Flow<List<Category>>
    
    /**
     * Get the ID of the first default category (typically "General")
     * Phase 122: Used for safe category deletion
     */
    @Query("SELECT id FROM categories WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultCategoryId(): Long?
    
    /**
     * Migrate all entries from one category to another
     * Phase 122: Used when deleting a category to prevent orphaned entries
     */
    @Query("UPDATE entries SET categoryId = :newId WHERE categoryId = :oldId")
    suspend fun updateEntriesCategory(oldId: Long, newId: Long)
    
    /**
     * Delete a category by ID
     * Phase 122: Should only be called after migrating entries
     */
    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: Long)
}
