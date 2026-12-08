package com.ipdial.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "true_name_cache")
data class TrueNameCacheEntity(
    @PrimaryKey val normalizedKey: String,
    val displayNumber: String,
    val callerName: String,
    val imageUrl: String = "",
    val address: String = "",
    val isSpam: Boolean = false,
    val spamType: String = "",
    val spamScore: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)
