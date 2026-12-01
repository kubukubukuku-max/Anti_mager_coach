package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutEvaluationDao {

    @Query("SELECT * FROM workout_evaluations ORDER BY evaluated_at_millis DESC LIMIT :limit")
    fun observeRecentEvaluations(limit: Int = 5): Flow<List<WorkoutEvaluationEntity>>

    @Query("SELECT * FROM workout_evaluations ORDER BY evaluated_at_millis DESC LIMIT :limit")
    suspend fun getRecentEvaluationsOnce(limit: Int = 5): List<WorkoutEvaluationEntity>

    @Query("SELECT * FROM workout_evaluations ORDER BY evaluated_at_millis DESC")
    suspend fun getAllEvaluationsOnce(): List<WorkoutEvaluationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvaluation(entity: WorkoutEvaluationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<WorkoutEvaluationEntity>)

    @Query("DELETE FROM workout_evaluations")
    suspend fun deleteAll()
}
