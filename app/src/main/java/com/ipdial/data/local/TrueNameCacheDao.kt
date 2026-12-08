package com.ipdial.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrueNameCacheDao {
    @Query("SELECT * FROM true_name_cache ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<TrueNameCacheEntity>>

    @Query("SELECT * FROM true_name_cache WHERE normalizedKey = :key LIMIT 1")
    suspend fun getByKey(key: String): TrueNameCacheEntity?

    @Query("SELECT * FROM true_name_cache WHERE normalizedKey IN (:keys) LIMIT 1")
    suspend fun getByAnyKey(keys: List<String>): TrueNameCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TrueNameCacheEntity)

    @Query("DELETE FROM true_name_cache WHERE normalizedKey = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM true_name_cache")
    suspend fun clearAll()
}
