package com.tacmed.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CasualtyCardDao {
    @Query("SELECT * FROM casualty_cards ORDER BY timestampEpochMs DESC, id DESC")
    fun observeAllCards(): Flow<List<CasualtyCardEntity>>

    @Query("SELECT * FROM casualty_cards WHERE id = :id LIMIT 1")
    suspend fun getCardById(id: Long): CasualtyCardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCard(card: CasualtyCardEntity): Long

    @Update
    suspend fun updateCard(card: CasualtyCardEntity)

    @Query("DELETE FROM casualty_cards WHERE id = :id")
    suspend fun deleteCardById(id: Long)
}
