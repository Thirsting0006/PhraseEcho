package com.example.phraseecho.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Category Entity
 * 
 * Replaces the old SceneType enum with a database-backed category system.
 * This allows for more flexible categorization and future user-defined categories.
 * 
 * Phase 121: Database v10
 */
@Entity(tableName = "categories")
data class Category(
    @PrimaryKey(autoGenerate = true) 
    val id: Long = 0,
    
    val name: String,                   // e.g., "Daily", "Travel", "Work"
    @ColumnInfo(name = "isDefault")
    val isDefault: Int = 0,             // 0=false, 1=true - Whether this is a system default category
    val sortOrder: Int = 0,             // Display order in UI
    val createdAt: Long = System.currentTimeMillis()
)
