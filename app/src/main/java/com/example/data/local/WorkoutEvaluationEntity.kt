package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.RpeFeedbackRating
import com.example.model.SportType
import com.example.model.TodayStatus
import com.example.model.WorkoutEvaluation

@Entity(tableName = "workout_evaluations")
data class WorkoutEvaluationEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "evaluated_at_iso")
    val evaluatedAtIso: String,
    @ColumnInfo(name = "evaluated_at_millis")
    val evaluatedAtMillis: Long,
    @ColumnInfo(name = "session_title")
    val sessionTitle: String,
    @ColumnInfo(name = "focus_muscle")
    val focusMuscle: String,
    @ColumnInfo(name = "sport_type")
    val sportType: String,
    @ColumnInfo(name = "duration_min")
    val durationMin: Int,
    @ColumnInfo(name = "mode_used")
    val modeUsed: String,
    @ColumnInfo(name = "rating")
    val rating: String,
    @ColumnInfo(name = "notes")
    val notes: String?
)

object WorkoutEvaluationMapper {
    fun toEntity(eval: WorkoutEvaluation): WorkoutEvaluationEntity {
        return WorkoutEvaluationEntity(
            id = eval.id,
            evaluatedAtIso = eval.evaluatedAtIso,
            evaluatedAtMillis = eval.evaluatedAtMillis,
            sessionTitle = eval.sessionTitle.trim().take(120),
            focusMuscle = eval.focusMuscle.trim().take(80),
            sportType = eval.sportType.name,
            durationMin = eval.durationMin.coerceIn(0, 1440),
            modeUsed = eval.modeUsed.name,
            rating = eval.rating.name,
            notes = eval.notes?.trim()?.take(300)?.takeIf { it.isNotEmpty() }
        )
    }

    fun toDomain(entity: WorkoutEvaluationEntity): WorkoutEvaluation {
        val sport = SportType.entries.firstOrNull {
            it.name.equals(entity.sportType, ignoreCase = true)
        } ?: SportType.WALKING
        val mode = TodayStatus.entries.firstOrNull {
            it.name.equals(entity.modeUsed, ignoreCase = true)
        } ?: TodayStatus.FRESH
        val rating = RpeFeedbackRating.fromStored(entity.rating)
        return WorkoutEvaluation(
            id = entity.id,
            evaluatedAtIso = entity.evaluatedAtIso,
            evaluatedAtMillis = entity.evaluatedAtMillis,
            sessionTitle = entity.sessionTitle,
            focusMuscle = entity.focusMuscle,
            sportType = sport,
            durationMin = entity.durationMin,
            modeUsed = mode,
            rating = rating,
            notes = entity.notes
        )
    }
}
