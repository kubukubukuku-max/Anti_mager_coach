package com.example.model

import com.squareup.moshi.JsonClass

enum class AthleteGoal(val label: String, val shortDesc: String) {
    WEIGHT_LOSS("Turun Berat Badan", "Defisit aktif & pembakaran kalori terukur"),
    MUSCLE_GAIN("Tambah Massa Otot", "Latihan beban progresif & hipertrofi aman"),
    STAMINA_RUNNING("Tingkatkan Stamina/Lari", "Aerobik Zona 2 & daya tahan jantung"),
    DAILY_CONSISTENCY("Konsisten Gerak Harian", "Bangun kebiasaan rutin anti-mager tanpa beban");

    companion object {
        fun fromStored(raw: String?): AthleteGoal {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(cleaned, ignoreCase = true) ||
                    it.label.equals(cleaned, ignoreCase = true)
            } ?: DAILY_CONSISTENCY
        }
    }
}

enum class FitnessLevel(val label: String) {
    BEGINNER("Pemula"),
    INTERMEDIATE("Menengah"),
    ADVANCED("Lanjutan");

    companion object {
        fun fromStored(raw: String?): FitnessLevel {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(cleaned, ignoreCase = true) ||
                    it.label.equals(cleaned, ignoreCase = true)
            } ?: BEGINNER
        }
    }
}

enum class EquipmentOption(val label: String) {
    BODYWEIGHT("Tanpa Alat / Bodyweight"),
    DUMBBELL("Dumbbell"),
    PULL_UP_BAR("Pull-up Bar"),
    RESISTANCE_BAND("Resistance Band"),
    RUNNING_SHOES("Sepatu Lari / Outdoor"),
    GYM("Gym");

    companion object {
        fun fromStored(raw: String?): EquipmentOption? {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(cleaned, ignoreCase = true) ||
                    it.label.equals(cleaned, ignoreCase = true)
            }
        }
    }
}

@JsonClass(generateAdapter = true)
data class AthleteProfile(
    val primaryGoal: AthleteGoal = AthleteGoal.DAILY_CONSISTENCY,
    val fitnessLevel: FitnessLevel = FitnessLevel.BEGINNER,
    val weeklyFrequencyDays: Int = 3,
    val availableEquipment: List<EquipmentOption> = listOf(EquipmentOption.BODYWEIGHT),
    val bodyConditionNotes: String = ""
) {
    fun normalized(): AthleteProfile {
        val safeEquipment = availableEquipment.distinct().ifEmpty { listOf(EquipmentOption.BODYWEIGHT) }
        return copy(
            weeklyFrequencyDays = weeklyFrequencyDays.coerceIn(2, 6),
            availableEquipment = safeEquipment,
            bodyConditionNotes = bodyConditionNotes.trim().take(300)
        )
    }

    fun hasEquipment(option: EquipmentOption): Boolean = option in availableEquipment

    fun toPromptSummary(): String {
        val norm = normalized()
        val equipList = norm.availableEquipment.joinToString(", ") { it.label }
        val notesLine = norm.bodyConditionNotes.ifBlank { "Tidak ada keluhan khusus" }
        return buildString {
            appendLine("- Target Utama: ${norm.primaryGoal.label}")
            appendLine("- Level Kebugaran: ${norm.fitnessLevel.label}")
            appendLine("- Target Frekuensi Mingguan: ${norm.weeklyFrequencyDays} hari/minggu")
            appendLine("- Alat yang Tersedia: $equipList")
            append("- Catatan Kondisi Tubuh / Keluhan: $notesLine")
        }
    }

    fun fingerprint(): String {
        val norm = normalized()
        val equipKey = norm.availableEquipment.map { it.name }.sorted().joinToString(",")
        return "${norm.primaryGoal.name}|${norm.fitnessLevel.name}|${norm.weeklyFrequencyDays}|$equipKey|${norm.bodyConditionNotes.lowercase()}"
    }
}

enum class ReadinessStatus(
    val apiValue: String,
    val badgeLabel: String,
    val shortSummary: String
) {
    WAJIB_ISTIRAHAT(
        apiValue = "WAJIB_ISTIRAHAT",
        badgeLabel = "Wajib Istirahat",
        shortSummary = "Tubuh butuh pemulihan penuh hari ini — tidak ada latihan berat di semua mode."
    ),
    PEMULIHAN_AKTIF(
        apiValue = "PEMULIHAN_AKTIF",
        badgeLabel = "Pemulihan Aktif",
        shortSummary = "Fokus mobilitas ringan, jalan santai, atau peregangan untuk memulihkan otot."
    ),
    SIAP_LATIHAN(
        apiValue = "SIAP_LATIHAN",
        badgeLabel = "Siap Latihan",
        shortSummary = "Kondisi tubuh siap menjalani program latihan terstruktur sesuai waktumu."
    );

    companion object {
        fun fromApiValue(raw: String?): ReadinessStatus {
            val cleaned = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
            return when {
                cleaned == "WAJIB_ISTIRAHAT" || cleaned.contains("WAJIB") || cleaned.contains("ISTIRAHAT") ->
                    WAJIB_ISTIRAHAT
                cleaned == "PEMULIHAN_AKTIF" || cleaned.contains("PEMULIHAN") || cleaned.contains("RECOVERY") ->
                    PEMULIHAN_AKTIF
                else -> SIAP_LATIHAN
            }
        }
    }
}

enum class RpeFeedbackRating(
    val label: String,
    val mappedRpe: Int,
    val aiDirective: String
) {
    TOO_LIGHT(
        label = "Terlalu Ringan",
        mappedRpe = 3,
        aiDirective = "Siap progressive overload ringan (+1-2 repetisi, sedikit tambahan set/beban, atau durasi)."
    ),
    JUST_RIGHT(
        label = "Pas",
        mappedRpe = 6,
        aiDirective = "Beban sudah optimal; pertahankan ritme dan progres bertahap."
    ),
    TOO_HARD(
        label = "Berat Banget",
        mappedRpe = 9,
        aiDirective = "Beban terlalu tinggi; turunkan volume/intensitas atau beri pemulihan aktif pada sesi berikutnya."
    ),
    HAS_PAIN(
        label = "Ada Nyeri",
        mappedRpe = 8,
        aiDirective = "PERINGATAN NYERI: prioritaskan istirahat/pemulihan dan hindari area tubuh yang nyeri."
    );

    companion object {
        fun fromStored(raw: String?): RpeFeedbackRating {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(cleaned, ignoreCase = true) ||
                    it.label.equals(cleaned, ignoreCase = true)
            } ?: JUST_RIGHT
        }
    }
}

@JsonClass(generateAdapter = true)
data class WorkoutEvaluation(
    val id: String,
    val evaluatedAtIso: String,
    val evaluatedAtMillis: Long,
    val sessionTitle: String,
    val focusMuscle: String,
    val sportType: SportType,
    val durationMin: Int,
    val modeUsed: TodayStatus,
    val rating: RpeFeedbackRating,
    val notes: String? = null
)

@JsonClass(generateAdapter = true)
data class PlannedExercise(
    val namaGerakan: String,
    val set: String,
    val repetisiAtauDurasi: String,
    val istirahatDetik: String,
    val tipsTeknik: String
)

@JsonClass(generateAdapter = true)
data class ModeWorkoutProgram(
    val judulSesi: String,
    val fokusOtot: String,
    val sportType: SportType,
    val estimasiMenit: Int,
    val pemanasanSingkat: String,
    val catatanSingkat: String,
    val daftarGerakan: List<PlannedExercise>
) {
    fun toSuggestionOption(
        badge: String,
        defaultRpe: Int
    ): SuggestionOption {
        val durationText = if (estimasiMenit <= 0) "Istirahat (0 menit)" else "$estimasiMenit menit"
        val items = if (sportType == SportType.DUMBBELL) {
            daftarGerakan.mapNotNull { ex ->
                val parsedSets = Regex("\\d+").find(ex.set)?.value?.toIntOrNull()?.coerceIn(1, 12) ?: 3
                val parsedReps = Regex("\\d+").find(ex.repetisiAtauDurasi)?.value?.toIntOrNull()?.coerceIn(1, 120) ?: 10
                DumbbellItem(
                    exerciseName = ex.namaGerakan,
                    weightKg = 0.0,
                    sets = parsedSets,
                    reps = parsedReps
                )
            }
        } else {
            emptyList()
        }
        return SuggestionOption(
            badge = badge,
            title = judulSesi,
            sportType = sportType,
            estimatedDurationMin = estimasiMenit.coerceAtLeast(1),
            durationLabel = durationText,
            reason = catatanSingkat,
            relaxedGuidance = pemanasanSingkat,
            defaultRpe = defaultRpe.coerceIn(1, 10),
            suggestedDumbbellItems = items
        )
    }
}

@JsonClass(generateAdapter = true)
data class WeeklySplitDay(
    val hari: String,
    val fokus: String,
    val catatan: String
)

@JsonClass(generateAdapter = true)
data class DailyCoachPlan(
    val readinessStatus: ReadinessStatus,
    val readinessReason: String,
    val senggang: ModeWorkoutProgram,
    val waktuMepet: ModeWorkoutProgram,
    val agakCapek: ModeWorkoutProgram,
    val rencanaMingguan: List<WeeklySplitDay>,
    val isAiGenerated: Boolean = false,
    val providerLabel: String = "Aturan Lokal",
    val generatedDateKey: String = ""
) {
    fun programFor(status: TodayStatus): ModeWorkoutProgram = when (status) {
        TodayStatus.FRESH -> senggang
        TodayStatus.BUSY -> waktuMepet
        TodayStatus.TIRED -> agakCapek
    }
}

@JsonClass(generateAdapter = true)
data class CachedDailyCoachPlan(
    val cacheKey: String,
    val dateKey: String,
    val plan: DailyCoachPlan
)
