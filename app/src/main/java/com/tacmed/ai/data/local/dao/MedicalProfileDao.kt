package com.tacmed.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicalProfileDao {
    @Query("SELECT * FROM medical_profile WHERE id = :id LIMIT 1")
    fun observeProfile(id: Int = MedicalProfileEntity.SINGLETON_ID): Flow<MedicalProfileEntity?>

    @Query("SELECT * FROM medical_profile WHERE id = :id LIMIT 1")
    suspend fun getProfile(id: Int = MedicalProfileEntity.SINGLETON_ID): MedicalProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: MedicalProfileEntity)
}
