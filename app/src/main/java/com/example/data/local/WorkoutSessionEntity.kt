package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.DateTimeHelper
import com.example.model.DumbbellItem
import com.example.model.SessionSource
import com.example.model.SportType
import com.example.model.WorkoutSession
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * Room entity storing workout sessions locally (manual + Health Connect synced).
 * [healthConnectId] maps to Health Connect `record.metadata.id` and is indexed uniquely so
 * repeated foreground/background syncs never create duplicate records (SQLite allows multiple NULLs
 * for manual sessions).
 */
@Entity(
    tableName = "workout_sessions",
    indices = [
        Index(value = ["healthConnectId"], unique = true),
        Index(value = ["startedAtMillis"])
    ]
)
data class WorkoutSessionEntity(
    @PrimaryKey
    val id: String,
    val healthConnectId: String? = null,
    val sportType: String,
    val source: String,
    val startedAtIso: String,
    val startedAtMillis: Long,
    val durationMin: Int,
    val distanceKm: Double? = null,
    val avgHr: Int? = null,
    val caloriesKcal: Int? = null,
    val rpe: Int,
    val notes: String? = null,
    val dumbbellItemsJson: String = "[]"
)

internal object WorkoutEntityMapper {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val dumbbellListAdapter = moshi.adapter<List<DumbbellItem>>(
        Types.newParameterizedType(List::class.java, DumbbellItem::class.java)
    )

    fun toEntity(session: WorkoutSession): WorkoutSessionEntity {
        val hcId = session.externalId?.trim()?.takeIf { it.isNotEmpty() }
        val millis = DateTimeHelper.parseIsoToMillis(session.startedAtIso) ?: 0L
        val itemsJson = if (session.dumbbellItems.isEmpty()) {
            "[]"
        } else {
            runCatching { dumbbellListAdapter.toJson(session.dumbbellItems) }.getOrDefault("[]")
        }
        return WorkoutSessionEntity(
            id = session.id,
            healthConnectId = hcId,
            sportType = session.sportType.name,
            source = session.source.name,
            startedAtIso = session.startedAtIso,
            startedAtMillis = millis,
            durationMin = session.durationMin.coerceIn(1, 1440),
            distanceKm = session.distanceKm,
            avgHr = session.avgHr,
            caloriesKcal = session.caloriesKcal,
            rpe = session.rpe.coerceIn(1, 10),
            notes = session.notes,
            dumbbellItemsJson = itemsJson
        )
    }

    fun toDomain(entity: WorkoutSessionEntity): WorkoutSession {
        val sport = SportType.entries.firstOrNull { it.name == entity.sportType } ?: SportType.WALKING
        val src = SessionSource.entries.firstOrNull { it.name == entity.source } ?: SessionSource.MANUAL
        val items = if (entity.dumbbellItemsJson.isBlank() || entity.dumbbellItemsJson == "[]") {
            emptyList()
        } else {
            runCatching { dumbbellListAdapter.fromJson(entity.dumbbellItemsJson).orEmpty() }
                .getOrDefault(emptyList())
        }
        return WorkoutSession(
            id = entity.id,
            externalId = entity.healthConnectId,
            sportType = sport,
            source = src,
            startedAtIso = entity.startedAtIso,
            durationMin = entity.durationMin,
            distanceKm = entity.distanceKm,
            avgHr = entity.avgHr,
            caloriesKcal = entity.caloriesKcal,
            rpe = entity.rpe,
            notes = entity.notes,
            dumbbellItems = items
        )
    }
}
