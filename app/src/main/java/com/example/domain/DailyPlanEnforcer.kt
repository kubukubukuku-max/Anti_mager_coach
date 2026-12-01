package com.example.domain

import com.example.AiCoachService
import com.example.GeminiCoachService
import com.example.model.AthleteGoal
import com.example.model.AthleteProfile
import com.example.model.DailyCoachPlan
import com.example.model.EquipmentOption
import com.example.model.IndonesianDayOfWeek
import com.example.model.ModeWorkoutProgram
import com.example.model.PlannedExercise
import com.example.model.ReadinessStatus
import com.example.model.RoutineOffDayTreatment
import com.example.model.SportType
import com.example.model.WeeklySplitDay
import com.example.model.WorkoutEvaluation
import com.example.model.WorkoutSession
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.time.LocalDate

/**
 * Validator, parser JSON (Moshi pure-JVM), dan penjamin konsistensi 3 mode anti-kontradiksi
 * untuk [DailyCoachPlan].
 */
object DailyPlanEnforcer {

    private val moshiMapAdapter = Moshi.Builder().build().adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private val DAYS_OF_WEEK = listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu")

    private val HEAVY_KEYWORDS = listOf(
        "sprint", "hiit", "burpee", "deadlift", "bench press", "barbell", "pull-up",
        "pull up", "push-up", "push up", "squat", "lunge", "dumbbell", "press",
        "row", "curl", "dip", "jump", "interval", "tempo run", "lari cepat", "badminton"
    )

    fun computeCacheKey(
        dateKey: String,
        sessions: List<WorkoutSession>,
        athleteProfile: AthleteProfile,
        recentEvaluations: List<WorkoutEvaluation>
    ): String {
        val today = DateTimeHelper.parseLocalDateIso(dateKey) ?: LocalDate.now()
        val sessionSig = sessions
            .sortedByDescending { DateTimeHelper.parseIsoToMillis(it.startedAtIso) ?: 0L }
            .take(15)
            .joinToString(";") {
                "${it.id}:${it.startedAtIso}:${it.sportType.name}:${it.durationMin}:${it.rpe}"
            }
        val evalSig = recentEvaluations
            .sortedByDescending { it.evaluatedAtMillis }
            .take(5)
            .joinToString(";") {
                "${it.id}:${it.rating.name}:${it.notes.orEmpty().trim().lowercase()}"
            }
        return "v2|$dateKey|n=${sessions.size}|$sessionSig|prof=${athleteProfile.fingerprint(today)}|eval=$evalSig"
    }

    fun buildEvaluationsPromptSection(
        recentEvaluations: List<WorkoutEvaluation>,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val latest5 = recentEvaluations
            .sortedByDescending { it.evaluatedAtMillis }
            .take(5)
        if (latest5.isEmpty()) {
            return "=== EVALUASI PASCA-LATIHAN (RPE) TERAKHIR ===\n- Belum ada feedback evaluasi pasca-latihan dari pengguna."
        }
        val sb = StringBuilder()
        sb.appendLine("=== EVALUASI PASCA-LATIHAN (5 TERAKHIR) ===")
        latest5.forEachIndexed { idx, eval ->
            val dateKey = DateTimeHelper.toLocalDateKey(eval.evaluatedAtMillis)
            val dayDiff = DateTimeHelper.calendarDaysBetween(eval.evaluatedAtMillis, nowMillis)
            val rel = when {
                dayDiff <= 0 -> "Hari ini"
                dayDiff == 1 -> "Kemarin"
                else -> "$dayDiff hari lalu"
            }
            sb.append("${idx + 1}. $dateKey ($rel) — ${eval.sessionTitle} [${eval.focusMuscle}, ${eval.durationMin} mnt]: ")
            sb.append("Rasa: ${eval.rating.label} (RPE ~${eval.rating.mappedRpe}/10)")
            if (!eval.notes.isNullOrBlank()) {
                sb.append(" | Catatan user: \"${eval.notes}\"")
            }
            sb.appendLine()
            sb.appendLine("   -> Arahan penyesuaian: ${eval.rating.aiDirective}")
        }
        return sb.toString().trimEnd()
    }

    /**
     * Mem-parsing JSON terpusat 3 mode dari AI (Groq reasoning / Gemini) lalu
     * menjalankan [enforceHierarchy] agar tidak mungkin terjadi kontradiksi antar mode.
     */
    fun parseUnifiedDailyPlanJson(
        rawJson: String,
        athleteProfile: AthleteProfile,
        providerLabel: String,
        dateKey: String
    ): DailyCoachPlan? {
        return try {
            val cleaned = AiCoachService.extractJsonFromReasoningContent(rawJson)
            val root = moshiMapAdapter.fromJson(cleaned) ?: return null

            val statusRaw = firstString(root, "readinessStatus", "readiness_status", "status")
            val readinessStatus = ReadinessStatus.fromApiValue(statusRaw)
            val readinessReason = firstString(root, "readinessReason", "readiness_reason", "alasanStatus", "reason")
                .ifBlank { readinessStatus.shortSummary }

            val senggangMap = firstMap(root, "senggang", "fresh", "modeSenggang", "senggangDanFit")
            val mepetMap = firstMap(root, "waktuMepet", "waktu_mepet", "busy", "modeWaktuMepet")
            val capekMap = firstMap(root, "agakCapek", "agak_capek", "tired", "modeAgakCapek")

            if (senggangMap == null || mepetMap == null || capekMap == null) {
                return null
            }

            val senggang = parseModeProgram(senggangMap, defaultDuration = 35, defaultSport = SportType.DUMBBELL)
            val waktuMepet = parseModeProgram(mepetMap, defaultDuration = 12, defaultSport = senggang.sportType)
            val agakCapek = parseModeProgram(capekMap, defaultDuration = 12, defaultSport = SportType.WALKING)

            val rawWeekly = firstList(root, "rencanaMingguan", "rencana_mingguan", "weeklyPlan", "weekly_plan")
            val weeklyPlan = parseWeeklySplit(rawWeekly)

            val parsed = DailyCoachPlan(
                readinessStatus = readinessStatus,
                readinessReason = readinessReason,
                senggang = senggang,
                waktuMepet = waktuMepet,
                agakCapek = agakCapek,
                rencanaMingguan = weeklyPlan,
                isAiGenerated = true,
                providerLabel = providerLabel,
                generatedDateKey = dateKey
            )
            val planDate = DateTimeHelper.parseLocalDateIso(dateKey) ?: LocalDate.now()
            enforceHierarchy(parsed, athleteProfile, planDate)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Penjaga hierarki ketat di sisi Kotlin agar keputusan [ReadinessStatus] berlaku seragam
     * pada ketiga mode (`senggang`, `waktuMepet`, `agakCapek`) tanpa kontradiksi, serta mematuhi
     * jadwal rutin libur/puasa dan penyesuaian agenda sementara.
     */
    fun enforceHierarchy(
        plan: DailyCoachPlan,
        athleteProfile: AthleteProfile,
        today: LocalDate = DateTimeHelper.parseLocalDateIso(plan.generatedDateKey) ?: LocalDate.now()
    ): DailyCoachPlan {
        val cleanProfile = athleteProfile.normalized()
        val offDayCap = cleanProfile.effectiveTodayReadinessCap(today)
        val effectiveReadiness = when {
            offDayCap == ReadinessStatus.WAJIB_ISTIRAHAT -> ReadinessStatus.WAJIB_ISTIRAHAT
            offDayCap == ReadinessStatus.PEMULIHAN_AKTIF &&
                plan.readinessStatus == ReadinessStatus.SIAP_LATIHAN -> ReadinessStatus.PEMULIHAN_AKTIF
            else -> plan.readinessStatus
        }
        val todayIndoName = IndonesianDayOfWeek.fromLocalDate(today).fullName
        val effectiveReason = when {
            offDayCap == ReadinessStatus.WAJIB_ISTIRAHAT &&
                !plan.readinessReason.contains("rutin", ignoreCase = true) &&
                !plan.readinessReason.contains("libur", ignoreCase = true) &&
                !plan.readinessReason.contains("puasa", ignoreCase = true) -> {
                "Hari ini ($todayIndoName) adalah jadwal rutin libur/puasa (Istirahat Total) — fokus pemulihan penuh tanpa latihan berat."
            }
            offDayCap == ReadinessStatus.PEMULIHAN_AKTIF &&
                plan.readinessStatus == ReadinessStatus.SIAP_LATIHAN -> {
                "Hari ini ($todayIndoName) adalah jadwal rutin libur/puasa dengan perlakuan Latihan Ringan / Mobilitas Saja."
            }
            else -> plan.readinessReason.trim().ifEmpty { effectiveReadiness.shortSummary }
        }
        val activeAgenda = cleanProfile.activeTemporaryAgenda(today)

        val bodyNoteHint = if (cleanProfile.bodyConditionNotes.isNotBlank()) {
            " Tetap jaga area sensitif (${cleanProfile.bodyConditionNotes})."
        } else {
            ""
        }

        val (safeSenggang, safeMepet, safeCapek) = when (effectiveReadiness) {
            ReadinessStatus.WAJIB_ISTIRAHAT -> {
                val senggangRest = sanitizeRestMode(
                    program = plan.senggang,
                    minMin = 10,
                    maxMin = 15,
                    fallbackTitle = "Istirahat Total & Peregangan Lembut",
                    fallbackFocus = "Pemulihan Penuh & Mobilitas Ringan",
                    fallbackWarmup = "Mulai dengan 5 tarikan napas dalam perlahan sambil melemaskan bahu.",
                    fallbackNote = "Tubuh wajib pulih hari ini — peregangan lembut 10–15 menit membantu melancarkan aliran darah tanpa stres otot.$bodyNoteHint",
                    fallbackExercises = defaultFullRestStretchExercises(bodyNoteHint)
                )
                val mepetRest = sanitizeRestMode(
                    program = plan.waktuMepet,
                    minMin = 3,
                    maxMin = 5,
                    fallbackTitle = "Peregangan Leher, Bahu & Punggung",
                    fallbackFocus = "Rilis Kaku Tubuh Atas (3–5 Menit)",
                    fallbackWarmup = "Duduk atau berdiri tegak santai, lemaskan rahang dan bahu.",
                    fallbackNote = "Cukup 3–5 menit peregangan ringan di sela aktivitas agar tubuh tetap lega tanpa menambah beban.$bodyNoteHint",
                    fallbackExercises = defaultQuickNeckShoulderStretches()
                )
                val capekRest = ModeWorkoutProgram(
                    judulSesi = plan.agakCapek.judulSesi
                        .takeIf { it.isNotBlank() && !containsHeavyKeyword(it) }
                        ?: "Istirahat Total: Tidur, Hidrasi & Relaksasi Napas",
                    fokusOtot = "Istirahat Total (0 Menit Olahraga)",
                    sportType = SportType.REST,
                    estimasiMenit = 0,
                    pemanasanSingkat = "Tidak perlu pemanasan olahraga — cari posisi paling nyaman untuk rebah atau duduk santai.",
                    catatanSingkat = plan.agakCapek.catatanSingkat
                        .takeIf { it.isNotBlank() && !containsHeavyKeyword(it) }
                        ?: "Fokus 100% pada tidur cukup, minum air putih, dan napas relaksasi agar besok kembali bugar.$bodyNoteHint",
                    daftarGerakan = defaultZeroMinRecoveryProtocol()
                )
                Triple(senggangRest, mepetRest, capekRest)
            }

            ReadinessStatus.PEMULIHAN_AKTIF -> {
                val senggangRec = sanitizeActiveRecoveryMode(
                    program = plan.senggang,
                    minMin = 20,
                    maxMin = 30,
                    preferWalking = true,
                    fallbackTitle = "Pemulihan Aktif: Jalan Santai & Mobilitas",
                    fallbackFocus = "Pemulihan Aktif & Sirkulasi",
                    fallbackWarmup = "Putar pergelangan kaki, pinggul, dan bahu santai selama 2 menit.",
                    fallbackNote = "Intensitas super ringan (RPE 2–3) agar aliran darah lancar dan otot cepat pulih.$bodyNoteHint",
                    fallbackExercises = defaultActiveRecoveryFullExercises(bodyNoteHint)
                )
                val mepetRec = sanitizeActiveRecoveryMode(
                    program = plan.waktuMepet,
                    minMin = 10,
                    maxMin = 15,
                    preferWalking = false,
                    fallbackTitle = "Mobilitas Ringan & Jalan Cepat Singkat",
                    fallbackFocus = "Mobilitas Sendi & Peregangan Dinamis",
                    fallbackWarmup = "Tarik napas dalam dan gerakkan bahu melingkar 1 menit.",
                    fallbackNote = "Versi ringkas 10–15 menit untuk menjaga kelenturan sendi di sela jadwal sibuk.$bodyNoteHint",
                    fallbackExercises = defaultActiveRecoveryCompactExercises()
                )
                val capekRec = sanitizeActiveRecoveryMode(
                    program = plan.agakCapek,
                    minMin = 8,
                    maxMin = 12,
                    preferWalking = false,
                    fallbackTitle = "Peregangan Lembut di Matras",
                    fallbackFocus = "Relaksasi Otot & Napas",
                    fallbackWarmup = "Berbaring atau duduk rileks di matras, napas pelan 1 menit.",
                    fallbackNote = "Gerak sangat pelan tanpa memaksa napas, berhenti kapan pun tubuh ingin istirahat.$bodyNoteHint",
                    fallbackExercises = defaultFullRestStretchExercises(bodyNoteHint)
                )
                val adjustedMepet = if (mepetRec.estimasiMenit > senggangRec.estimasiMenit) {
                    mepetRec.copy(estimasiMenit = (senggangRec.estimasiMenit - 5).coerceIn(10, 15))
                } else {
                    mepetRec
                }
                val adjustedCapek = if (capekRec.estimasiMenit > senggangRec.estimasiMenit) {
                    capekRec.copy(estimasiMenit = (senggangRec.estimasiMenit - 8).coerceIn(8, 12))
                } else {
                    capekRec
                }
                Triple(senggangRec, adjustedMepet, adjustedCapek)
            }

            ReadinessStatus.SIAP_LATIHAN -> {
                val safeSenggangSport = if (plan.senggang.sportType == SportType.REST) {
                    defaultActiveSportForProfile(cleanProfile)
                } else {
                    plan.senggang.sportType
                }
                val minSenggang = if (activeAgenda != null) 20 else 30
                val maxSenggang = if (activeAgenda != null) 32 else 45
                val senggangDur = plan.senggang.estimasiMenit.coerceIn(minSenggang, maxSenggang)
                val senggangClean = plan.senggang.copy(
                    judulSesi = plan.senggang.judulSesi.trim().ifEmpty { "Sesi Utama Terstruktur" },
                    fokusOtot = plan.senggang.fokusOtot.trim().ifEmpty { "Full Body Terstruktur" },
                    sportType = safeSenggangSport,
                    estimasiMenit = senggangDur,
                    pemanasanSingkat = plan.senggang.pemanasanSingkat.trim().ifEmpty {
                        "Pemanasan dinamis 5 menit: arm circle, hip opener, dan jalan/joging di tempat."
                    },
                    catatanSingkat = plan.senggang.catatanSingkat.trim().ifEmpty {
                        "Sesi penuh sesuai profil atletmu — jaga teknik rapi dan kontrol napas.$bodyNoteHint"
                    },
                    daftarGerakan = plan.senggang.daftarGerakan
                        .filter { it.namaGerakan.isNotBlank() }
                        .take(6)
                        .ifEmpty { defaultStrengthExercises(cleanProfile, compact = false) }
                )

                val mepetSport = if (plan.waktuMepet.sportType == SportType.REST) {
                    senggangClean.sportType
                } else {
                    plan.waktuMepet.sportType
                }
                val mepetDur = plan.waktuMepet.estimasiMenit.coerceIn(10, 15)
                val mepetClean = plan.waktuMepet.copy(
                    judulSesi = plan.waktuMepet.judulSesi.trim().ifEmpty { "Versi Padat: ${senggangClean.fokusOtot}" },
                    fokusOtot = plan.waktuMepet.fokusOtot.trim().ifEmpty { senggangClean.fokusOtot },
                    sportType = mepetSport,
                    estimasiMenit = mepetDur,
                    pemanasanSingkat = plan.waktuMepet.pemanasanSingkat.trim().ifEmpty {
                        "Pemanasan kilat 2 menit: rotasi bahu, pinggul, dan 1 set pemanasan ringan."
                    },
                    catatanSingkat = plan.waktuMepet.catatanSingkat.trim().ifEmpty {
                        "Versi padat 10–15 menit dengan fokus otot sama (${senggangClean.fokusOtot}) agar progres tetap jalan."
                    },
                    daftarGerakan = plan.waktuMepet.daftarGerakan
                        .filter { it.namaGerakan.isNotBlank() }
                        .take(4)
                        .ifEmpty {
                            senggangClean.daftarGerakan.take(3).map {
                                it.copy(set = "2 set", istirahatDetik = "30-45 detik")
                            }
                        }
                )

                // Agak Capek in SIAP_LATIHAN: low-impact / light volume 10–15 min (never high-impact running/badminton)
                val capekSport = when (plan.agakCapek.sportType) {
                    SportType.RUNNING, SportType.BADMINTON -> SportType.WALKING
                    SportType.REST -> SportType.WALKING
                    else -> plan.agakCapek.sportType
                }
                val capekDur = plan.agakCapek.estimasiMenit.coerceIn(10, 15)
                val capekClean = plan.agakCapek.copy(
                    judulSesi = plan.agakCapek.judulSesi.trim().ifEmpty { "Versi Low-Impact Ringan (${senggangClean.fokusOtot})" },
                    fokusOtot = plan.agakCapek.fokusOtot.trim().ifEmpty { "Volume Ringan / Low-Impact" },
                    sportType = capekSport,
                    estimasiMenit = capekDur,
                    pemanasanSingkat = plan.agakCapek.pemanasanSingkat.trim().ifEmpty {
                        "Peregangan lembut 2 menit sambil mengatur napas pelan."
                    },
                    catatanSingkat = plan.agakCapek.catatanSingkat.trim().ifEmpty {
                        "Volume ringan & low-impact agar tetap menang melawan mager tanpa menguras energi.$bodyNoteHint"
                    },
                    daftarGerakan = plan.agakCapek.daftarGerakan
                        .filter { it.namaGerakan.isNotBlank() }
                        .take(4)
                        .ifEmpty { defaultLowImpactLightExercises(bodyNoteHint) }
                )

                Triple(senggangClean, mepetClean, capekClean)
            }
        }

        val safeWeekly = ensureSevenDaySplit(plan.rencanaMingguan, cleanProfile, today)

        return plan.copy(
            readinessStatus = effectiveReadiness,
            readinessReason = effectiveReason,
            senggang = safeSenggang,
            waktuMepet = safeMepet,
            agakCapek = safeCapek,
            rencanaMingguan = safeWeekly
        )
    }

    private fun sanitizeRestMode(
        program: ModeWorkoutProgram,
        minMin: Int,
        maxMin: Int,
        fallbackTitle: String,
        fallbackFocus: String,
        fallbackWarmup: String,
        fallbackNote: String,
        fallbackExercises: List<PlannedExercise>
    ): ModeWorkoutProgram {
        val safeTitle = program.judulSesi.trim()
            .takeIf { it.isNotEmpty() && !containsHeavyKeyword(it) }
            ?: fallbackTitle
        val safeFocus = program.fokusOtot.trim()
            .takeIf { it.isNotEmpty() && !containsHeavyKeyword(it) }
            ?: fallbackFocus
        val safeExercises = program.daftarGerakan
            .filter { it.namaGerakan.isNotBlank() && !containsHeavyKeyword(it.namaGerakan) }
            .take(5)
            .ifEmpty { fallbackExercises }

        return ModeWorkoutProgram(
            judulSesi = safeTitle,
            fokusOtot = safeFocus,
            sportType = SportType.REST,
            estimasiMenit = program.estimasiMenit.coerceIn(minMin, maxMin),
            pemanasanSingkat = program.pemanasanSingkat.trim().ifEmpty { fallbackWarmup },
            catatanSingkat = program.catatanSingkat.trim()
                .takeIf { it.isNotEmpty() && !containsHeavyKeyword(it) }
                ?: fallbackNote,
            daftarGerakan = safeExercises
        )
    }

    private fun sanitizeActiveRecoveryMode(
        program: ModeWorkoutProgram,
        minMin: Int,
        maxMin: Int,
        preferWalking: Boolean,
        fallbackTitle: String,
        fallbackFocus: String,
        fallbackWarmup: String,
        fallbackNote: String,
        fallbackExercises: List<PlannedExercise>
    ): ModeWorkoutProgram {
        val allowedSport = when (program.sportType) {
            SportType.WALKING, SportType.REST -> program.sportType
            else -> if (preferWalking) SportType.WALKING else SportType.REST
        }
        val safeTitle = program.judulSesi.trim()
            .takeIf { it.isNotEmpty() && !containsHeavyKeyword(it) }
            ?: fallbackTitle
        val safeFocus = program.fokusOtot.trim()
            .takeIf { it.isNotEmpty() && !containsHeavyKeyword(it) }
            ?: fallbackFocus
        val safeExercises = program.daftarGerakan
            .filter { it.namaGerakan.isNotBlank() && !containsHeavyKeyword(it.namaGerakan) }
            .take(5)
            .ifEmpty { fallbackExercises }

        return ModeWorkoutProgram(
            judulSesi = safeTitle,
            fokusOtot = safeFocus,
            sportType = allowedSport,
            estimasiMenit = program.estimasiMenit.coerceIn(minMin, maxMin),
            pemanasanSingkat = program.pemanasanSingkat.trim().ifEmpty { fallbackWarmup },
            catatanSingkat = program.catatanSingkat.trim()
                .takeIf { it.isNotEmpty() && !containsHeavyKeyword(it) }
                ?: fallbackNote,
            daftarGerakan = safeExercises
        )
    }

    private fun containsHeavyKeyword(text: String): Boolean {
        val lower = text.lowercase()
        return HEAVY_KEYWORDS.any { lower.contains(it) }
    }

    private fun defaultActiveSportForProfile(profile: AthleteProfile): SportType {
        return when (profile.primaryGoal) {
            AthleteGoal.STAMINA_RUNNING ->
                if (profile.hasEquipment(EquipmentOption.RUNNING_SHOES)) SportType.RUNNING else SportType.WALKING
            AthleteGoal.MUSCLE_GAIN -> SportType.DUMBBELL
            AthleteGoal.WEIGHT_LOSS -> SportType.DUMBBELL
            AthleteGoal.DAILY_CONSISTENCY -> SportType.DUMBBELL
        }
    }

    fun ensureSevenDaySplit(
        incoming: List<WeeklySplitDay>,
        profile: AthleteProfile,
        today: LocalDate = LocalDate.now()
    ): List<WeeklySplitDay> {
        val cleanProfile = profile.normalized()
        val offDaysByName = cleanProfile.routineOffDays.map { it.fullName }.toSet()
        val byDay = linkedMapOf<String, WeeklySplitDay>()
        for (item in incoming) {
            val matchedDay = DAYS_OF_WEEK.firstOrNull { day ->
                item.hari.trim().startsWith(day.take(3), ignoreCase = true)
            } ?: continue
            if (item.fokus.isNotBlank()) {
                byDay[matchedDay] = WeeklySplitDay(
                    hari = matchedDay,
                    fokus = item.fokus.trim().take(60),
                    catatan = item.catatan.trim().take(120).ifEmpty { "Sesuaikan intensitas dengan rasa tubuh hari ini." }
                )
            }
        }
        val defaults = buildDefaultWeeklySplit(cleanProfile, today)
        return DAYS_OF_WEEK.mapIndexed { idx, day ->
            if (day in offDaysByName) {
                routineOffDaySplitEntry(day, cleanProfile.routineOffDayTreatment)
            } else {
                byDay[day] ?: defaults[idx]
            }
        }
    }

    private fun routineOffDaySplitEntry(
        day: String,
        treatment: RoutineOffDayTreatment
    ): WeeklySplitDay = when (treatment) {
        RoutineOffDayTreatment.TOTAL_REST -> WeeklySplitDay(
            hari = day,
            fokus = "Istirahat Total (Hari Rutin)",
            catatan = "Sesuai jadwal rutin libur/puasa: istirahat penuh tanpa latihan fisik."
        )
        RoutineOffDayTreatment.LIGHT_MOBILITY -> WeeklySplitDay(
            hari = day,
            fokus = "Latihan Ringan / Mobilitas",
            catatan = "Sesuai jadwal rutin libur/puasa: jalan santai atau peregangan lembut saja."
        )
    }

    fun buildDefaultWeeklySplit(
        profile: AthleteProfile,
        today: LocalDate = LocalDate.now()
    ): List<WeeklySplitDay> {
        val cleanProfile = profile.normalized()
        val freq = cleanProfile.weeklyFrequencyDays.coerceIn(2, 6)
        val hasDumbbellOrGym = cleanProfile.hasEquipment(EquipmentOption.DUMBBELL) || cleanProfile.hasEquipment(EquipmentOption.GYM)
        val strengthLabel = if (hasDumbbellOrGym) "Beban / Dumbbell" else "Bodyweight"
        val cardioLabel = if (cleanProfile.hasEquipment(EquipmentOption.RUNNING_SHOES)) "Lari Zona 2 / Jalan Cepat" else "Jalan Cepat / Kardio Ringan"
        val activeAgenda = cleanProfile.activeTemporaryAgenda(today)
        val offDaysByName = cleanProfile.routineOffDays.map { it.fullName }.toSet()

        val templates: List<Pair<String, String>> = when (profile.primaryGoal) {
            AthleteGoal.MUSCLE_GAIN -> when (freq) {
                2 -> listOf(
                    "Full Body A ($strengthLabel)" to "Fokus gerakan dasar dorong, tarik & kaki.",
                    "Istirahat / Mobilitas" to "Pulihkan otot & cukup tidur.",
                    "Pemulihan Aktif" to "Jalan santai 15–20 menit.",
                    "Full Body B ($strengthLabel)" to "Progressive overload ringan dari sesi A.",
                    "Istirahat" to "Peregangan ringan 5–10 menit.",
                    "Jalan Santai" to "Jaga aliran darah tanpa membebani otot.",
                    "Istirahat Total" to "Persiapan tenaga minggu depan."
                )
                3 -> listOf(
                    "Upper Body Push & Core" to "Dada, bahu, trisep & stabilitas perut.",
                    "Pemulihan Aktif" to "Jalan santai & peregangan bahu.",
                    "Lower Body & Core" to "Kaki & glutes dengan kontrol tempo.",
                    "Istirahat" to "Hidrasi & peregangan pinggul.",
                    "Upper Body Pull & Full Body" to "Punggung, bisep & penguatan menyeluruh.",
                    "Kardio Ringan" to "Jalan santai 20 menit untuk kesehatan jantung.",
                    "Istirahat Total" to "Pemulihan penuh otot."
                )
                else -> listOf(
                    "Upper Body Push" to "Fokus dorong dada, bahu & trisep ($strengthLabel).",
                    "Lower Body" to "Fokus paha, glutes & betis aman di sendi.",
                    "Pemulihan Aktif" to "Jalan santai & mobilitas sendi.",
                    "Upper Body Pull" to "Fokus tarik punggung, bahu belakang & bisep.",
                    "Full Body & Core" to "Penguatan menyeluruh dengan tempo terkontrol.",
                    if (freq >= 5) cardioLabel to "Aerobik santai menjaga stamina & pemulihan." else "Istirahat / Mobilitas" to "Peregangan lembut seluruh tubuh.",
                    if (freq >= 6) "Mobilitas & Core Ringan" to "Fokus postur dan fleksibilitas." else "Istirahat Total" to "Tidur cukup agar otot berkembang."
                )
            }

            AthleteGoal.STAMINA_RUNNING -> listOf(
                "$cardioLabel (Zona 2)" to "Ritme santai talk-test untuk fondasi aerobik.",
                if (freq >= 4) "Penguatan Kaki & Core ($strengthLabel)" to "Lindungi lutut & tingkatkan ekonomi lari." else "Pemulihan Aktif" to "Jalan santai & peregangan betis.",
                "$cardioLabel (Durasi Nyaman)" to "Bangun daya tahan napas secara bertahap.",
                "Istirahat / Mobilitas" to "Peregangan pinggul, hamstring & betis.",
                if (freq >= 3) "Full Body & Core ($strengthLabel)" to "Jaga kekuatan postur tubuh atas dan core." else "Jalan Santai" to "Gerak rileks 15–20 menit.",
                if (freq >= 5) "Long Easy Run / Brisk Walk" to "Durasi sedikit lebih panjang dengan tempo santai." else "Pemulihan Aktif" to "Jalan santai di luar ruangan.",
                "Istirahat Total" to "Pemulihan sendi & kaki penuh."
            )

            AthleteGoal.WEIGHT_LOSS -> listOf(
                "Full Body Sirkuit ($strengthLabel)" to "Jaga massa otot sambil membakar kalori.",
                cardioLabel to "Kardio Zona 2 ramah sendi untuk pembakaran lemak.",
                if (freq >= 5) "Upper Body & Core ($strengthLabel)" to "Bentuk tubuh atas & perut." else "Pemulihan Aktif" to "Jalan santai & peregangan 15–20 mnt.",
                "Lower Body & Core ($strengthLabel)" to "Libatkan otot besar untuk metabolisme optimal.",
                if (freq >= 4) cardioLabel to "Jalan cepat atau lari santai ritme konsisten." else "Istirahat / Mobilitas" to "Fokus hidrasi & tidur berkualitas.",
                if (freq >= 6) "Full Body Ringan / Jalan Cepat" to "Sesi ekstra berintensitas moderat." else "Pemulihan Aktif" to "Jalan santai menikmati akhir pekan.",
                "Istirahat Total" to "Pulihkan energi agar konsisten jangka panjang."
            )

            AthleteGoal.DAILY_CONSISTENCY -> listOf(
                "Full Body Dasar ($strengthLabel)" to "Buka minggu dengan gerak seimbang anti-mager.",
                "Jalan Santai / Kardio Ringan" to "Jaga momentum dengan napas rileks.",
                if (freq >= 4) "Upper & Core ($strengthLabel)" to "Variasi tubuh atas agar kaki tetap segar." else "Pemulihan Aktif" to "Peregangan & jalan santai 10–15 mnt.",
                "Mobilitas & Jalan Santai" to "Lepas kekakuan tubuh di tengah minggu.",
                if (freq >= 3) "Full Body / Lower Ringan" to "Tutup hari kerja dengan rasa bugar." else "Istirahat" to "Istirahat nyaman tanpa rasa bersalah.",
                if (freq >= 5) cardioLabel to "Aktivitas luar ruangan yang menyenangkan." else "Pemulihan Aktif" to "Gerak santai sesuai mood.",
                "Istirahat Total" to "Recharge penuh untuk minggu baru."
            )
        }

        return DAYS_OF_WEEK.mapIndexed { idx, day ->
            if (day in offDaysByName) {
                routineOffDaySplitEntry(day, cleanProfile.routineOffDayTreatment)
            } else {
                val (focus, note) = templates[idx]
                val adjustedNote = if (activeAgenda != null && !focus.contains("Istirahat", ignoreCase = true)) {
                    "Mode realistis (${activeAgenda.note.take(28)}): jaga konsistensi durasi singkat."
                } else {
                    note
                }
                WeeklySplitDay(hari = day, fokus = focus, catatan = adjustedNote)
            }
        }
    }

    private fun parseModeProgram(
        map: Map<*, *>,
        defaultDuration: Int,
        defaultSport: SportType
    ): ModeWorkoutProgram {
        val title = firstString(map, "judulSesi", "judul_sesi", "title")
        val focus = firstString(map, "fokusOtot", "fokus_otot", "focusMuscle", "focus")
        val sportRaw = firstString(map, "sportType", "sport_type", "sport")
        val sport = if (sportRaw.isNotBlank()) {
            GeminiCoachService.parseSportType(sportRaw)
        } else {
            defaultSport
        }
        val duration = firstInt(map, defaultDuration, "estimasiMenit", "estimasi_menit", "durationMin", "duration")
        val warmup = firstString(map, "pemanasanSingkat", "pemanasan_singkat", "warmup", "pemanasan")
        val notes = firstString(map, "catatanSingkat", "catatan_singkat", "alasan", "reason", "catatanCoach", "guidance")

        val rawExercises = firstList(map, "daftarGerakan", "daftar_gerakan", "exercises", "gerakan")
        val exercises = rawExercises.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val name = firstString(obj, "namaGerakan", "nama_gerakan", "name", "exercise")
            if (name.isBlank()) return@mapNotNull null
            PlannedExercise(
                namaGerakan = name.take(80),
                set = firstString(obj, "set", "sets").ifBlank { "3 set" }.take(30),
                repetisiAtauDurasi = firstString(
                    obj,
                    "repetisiAtauDurasi",
                    "repetisi_atau_durasi",
                    "reps",
                    "repetisi",
                    "durasi"
                ).ifBlank { "10-12 rep" }.take(35),
                istirahatDetik = firstString(
                    obj,
                    "istirahatDetik",
                    "istirahat_detik",
                    "rest",
                    "istirahat"
                ).ifBlank { "60 detik" }.take(30),
                tipsTeknik = firstString(
                    obj,
                    "tipsTeknik",
                    "tips_teknik",
                    "tips",
                    "catatanTeknik"
                ).ifBlank { "Jaga postur tegak, tempo terkontrol, dan atur napas stabil." }.take(180)
            )
        }

        return ModeWorkoutProgram(
            judulSesi = title,
            fokusOtot = focus,
            sportType = sport,
            estimasiMenit = duration.coerceIn(0, 120),
            pemanasanSingkat = warmup,
            catatanSingkat = notes,
            daftarGerakan = exercises
        )
    }

    private fun parseWeeklySplit(rawList: List<*>): List<WeeklySplitDay> {
        return rawList.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val day = firstString(obj, "hari", "day")
            val focus = firstString(obj, "fokus", "focus", "sesi")
            val note = firstString(obj, "catatan", "note", "keterangan")
            if (day.isBlank() || focus.isBlank()) return@mapNotNull null
            WeeklySplitDay(hari = day, fokus = focus, catatan = note)
        }
    }

    private fun firstString(map: Map<*, *>, vararg keys: String): String {
        for (key in keys) {
            val value = map[key]
            when (value) {
                is String -> if (value.trim().isNotEmpty()) return value.trim()
                is Number -> return value.toString()
            }
        }
        return ""
    }

    private fun firstInt(map: Map<*, *>, defaultVal: Int, vararg keys: String): Int {
        for (key in keys) {
            val value = map[key]
            when (value) {
                is Number -> return value.toInt()
                is String -> value.trim().toIntOrNull()?.let { return it }
            }
        }
        return defaultVal
    }

    private fun firstMap(map: Map<*, *>, vararg keys: String): Map<*, *>? {
        for (key in keys) {
            val value = map[key] as? Map<*, *>
            if (value != null) return value
        }
        return null
    }

    private fun firstList(map: Map<*, *>, vararg keys: String): List<*> {
        for (key in keys) {
            val value = map[key] as? List<*>
            if (value != null) return value
        }
        return emptyList<Any>()
    }

    fun defaultFullRestStretchExercises(bodyNoteHint: String = ""): List<PlannedExercise> = listOf(
        PlannedExercise(
            namaGerakan = "Cat-Cow Stretch",
            set = "2 set",
            repetisiAtauDurasi = "8 repetisi pelan",
            istirahatDetik = "30 detik",
            tipsTeknik = "Lengkungkan dan turunkan punggung seirama tarikan napas tanpa memaksa.$bodyNoteHint"
        ),
        PlannedExercise(
            namaGerakan = "Child's Pose",
            set = "2 set",
            repetisiAtauDurasi = "45 detik",
            istirahatDetik = "30 detik",
            tipsTeknik = "Buka lutut selebar nyaman, panjangkan lengan ke depan dan rilekskan punggung bawah."
        ),
        PlannedExercise(
            namaGerakan = "Peregangan Paha Belakang Duduk",
            set = "2 set",
            repetisiAtauDurasi = "30 detik/sisi",
            istirahatDetik = "20 detik",
            tipsTeknik = "Tekuk lutut sedikit jika terasa tertarik kuat, cukup sampai tarikan hangat nyaman."
        ),
        PlannedExercise(
            namaGerakan = "Napas Relaksasi 4-6",
            set = "1 set",
            repetisiAtauDurasi = "3 menit",
            istirahatDetik = "-",
            tipsTeknik = "Tarik napas 4 detik lewat hidung, hembuskan pelan 6 detik untuk menurunkan ketegangan otot."
        )
    )

    fun defaultQuickNeckShoulderStretches(): List<PlannedExercise> = listOf(
        PlannedExercise(
            namaGerakan = "Peregangan Leher Samping",
            set = "2 set",
            repetisiAtauDurasi = "20 detik/sisi",
            istirahatDetik = "15 detik",
            tipsTeknik = "Miringkan telinga menuju bahu perlahan, turunkan bahu yang berlawanan agar leher lega."
        ),
        PlannedExercise(
            namaGerakan = "Putar Bahu (Shoulder Rolls)",
            set = "2 set",
            repetisiAtauDurasi = "10 putaran pelan",
            istirahatDetik = "15 detik",
            tipsTeknik = "Putar bahu ke belakang dengan lingkaran lebar sambil membuka dada."
        ),
        PlannedExercise(
            namaGerakan = "Peregangan Dada & Punggung Atas",
            set = "2 set",
            repetisiAtauDurasi = "25 detik",
            istirahatDetik = "15 detik",
            tipsTeknik = "Kaitkan jari di belakang punggung atau buka tangan ke samping sambil tarik napas dalam."
        )
    )

    fun defaultZeroMinRecoveryProtocol(): List<PlannedExercise> = listOf(
        PlannedExercise(
            namaGerakan = "Hidrasi & Nutrisi Pemulihan",
            set = "Prioritas 1",
            repetisiAtauDurasi = "Minum 1-2 gelas air",
            istirahatDetik = "-",
            tipsTeknik = "Cukupi cairan dan protein ringan agar perbaikan jaringan otot berjalan optimal."
        ),
        PlannedExercise(
            namaGerakan = "Napas Relaksasi Diafragma",
            set = "1 set",
            repetisiAtauDurasi = "3-5 menit santai",
            istirahatDetik = "-",
            tipsTeknik = "Berbaring nyaman, letakkan tangan di perut, tarik napas pelan 4 detik dan buang 6 detik."
        ),
        PlannedExercise(
            namaGerakan = "Tidur Lebih Awal Tanpa Rasa Bersalah",
            set = "Prioritas Utama",
            repetisiAtauDurasi = "7-8 jam malam ini",
            istirahatDetik = "-",
            tipsTeknik = "Otot tumbuh dan menguat justru saat kamu beristirahat penuh."
        )
    )

    fun defaultActiveRecoveryFullExercises(bodyNoteHint: String = ""): List<PlannedExercise> = listOf(
        PlannedExercise(
            namaGerakan = "Jalan Santai Ritme Ngobrol",
            set = "1 set",
            repetisiAtauDurasi = "15-20 menit",
            istirahatDetik = "-",
            tipsTeknik = "Ayunkan lengan rileks, jaga napas sangat nyaman hingga bisa mengobrol lancar.$bodyNoteHint"
        ),
        PlannedExercise(
            namaGerakan = "Mobilitas Pinggul & Pergelangan Kaki",
            set = "2 set",
            repetisiAtauDurasi = "10 putaran/sisi",
            istirahatDetik = "20 detik",
            tipsTeknik = "Gerakkan sendi perlahan di rentang nyaman tanpa hentakan."
        ),
        PlannedExercise(
            namaGerakan = "Cat-Cow & Peregangan Betis",
            set = "2 set",
            repetisiAtauDurasi = "30 detik/sisi",
            istirahatDetik = "20 detik",
            tipsTeknik = "Tutup jalan santai dengan peregangan lembut agar kaki terasa enteng."
        )
    )

    fun defaultActiveRecoveryCompactExercises(): List<PlannedExercise> = listOf(
        PlannedExercise(
            namaGerakan = "Jalan Rileks Keliling Sekitar",
            set = "1 set",
            repetisiAtauDurasi = "8-10 menit",
            istirahatDetik = "-",
            tipsTeknik = "Jauhkan layar ponsel sejenak, langkahkan kaki santai dengan bahu rileks."
        ),
        PlannedExercise(
            namaGerakan = "Peregangan Bahu, Dada & Punggung",
            set = "2 set",
            repetisiAtauDurasi = "30 detik",
            istirahatDetik = "15 detik",
            tipsTeknik = "Buka dada perlahan dan hembuskan napas panjang saat menahan peregangan."
        )
    )

    fun defaultLowImpactLightExercises(bodyNoteHint: String = ""): List<PlannedExercise> = listOf(
        PlannedExercise(
            namaGerakan = "Jalan Santai / Marching di Tempat",
            set = "1 set",
            repetisiAtauDurasi = "6-8 menit",
            istirahatDetik = "30 detik",
            tipsTeknik = "Gerak lembut low-impact untuk melancarkan sirkulasi tanpa membebani sendi.$bodyNoteHint"
        ),
        PlannedExercise(
            namaGerakan = "Glute Bridge Pelan",
            set = "2 set",
            repetisiAtauDurasi = "10 repetisi",
            istirahatDetik = "45 detik",
            tipsTeknik = "Dorong tumit perlahan sampai pinggul sejajar lutut, jaga punggung bawah netral."
        ),
        PlannedExercise(
            namaGerakan = "Bird-Dog Stabilitas Core",
            set = "2 set",
            repetisiAtauDurasi = "8 rep/sisi",
            istirahatDetik = "45 detik",
            tipsTeknik = "Panjangkan tangan dan kaki berlawanan pelan sambil menjaga pinggul tidak miring."
        )
    )

    private fun defaultStrengthExercises(profile: AthleteProfile, compact: Boolean): List<PlannedExercise> {
        val hasDumbbell = profile.hasEquipment(EquipmentOption.DUMBBELL) || profile.hasEquipment(EquipmentOption.GYM)
        val sets = if (compact) "2 set" else "3 set"
        val rest = if (compact) "45 detik" else "60 detik"
        return if (hasDumbbell) {
            listOf(
                PlannedExercise("Goblet Squat (Dumbbell)", sets, "10-12 rep", rest, "Dada tegak, dorong pinggul ke belakang dan pastikan lutut searah ujung kaki."),
                PlannedExercise("Dumbbell Floor Press", sets, "10-12 rep", rest, "Turunkan siku 45 derajat dengan kontrol pelan, dorong naik sambil buang napas."),
                PlannedExercise("Bent-Over Dumbbell Row", sets, "10-12 rep", rest, "Punggung rata, tarik dumbbell ke arah pinggul sambil meremas tulang belikat."),
                PlannedExercise("Plank", sets, "30-40 detik", "45 detik", "Kencangkan perut dan bokong agar punggung bawah tetap sejajar.")
            )
        } else {
            listOf(
                PlannedExercise("Push-up / Incline Push-up", sets, "8-12 rep", rest, "Tubuh lurus dari bahu ke tumit; gunakan meja/dinding jika perlu lebih ringan."),
                PlannedExercise("Bodyweight Squat", sets, "12-15 rep", rest, "Turun terkontrol seperti duduk di kursi, jaga tumit menempel penuh di lantai."),
                PlannedExercise("Glute Bridge", sets, "12-15 rep", rest, "Angkat pinggul perlahan sambil kencangkan glutes, tahan 1 detik di puncak."),
                PlannedExercise("Plank", sets, "30-40 detik", "45 detik", "Jaga bahu tepat di atas siku dan atur napas teratur.")
            )
        }
    }
}
