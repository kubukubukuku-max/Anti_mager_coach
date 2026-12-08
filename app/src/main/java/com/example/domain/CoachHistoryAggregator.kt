package com.example.domain

import com.example.health.HealthRecoverySummary
import com.example.model.SportType
import com.example.model.WorkoutSession
import java.util.Calendar
import java.util.Locale

data class MonthlyWorkoutTrend(
    val monthKey: String,
    val monthLabel: String,
    val sessionCount: Int,
    val totalMinutes: Int,
    val strengthCount: Int,
    val cardioCount: Int
)

data class AllTimeCoachProfile(
    val firstWorkoutDateLabel: String?,
    val totalSessions: Int,
    val totalActiveSessions: Int,
    val totalMinutes: Int,
    val mostFrequentSport: SportType?,
    val mostFrequentSportCount: Int,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val monthlyTrends: List<MonthlyWorkoutTrend>,
    val currentMonthSessions: Int,
    val currentMonthMinutes: Int,
    val previousMonthSessions: Int,
    val previousMonthMinutes: Int,
    val longestSession: WorkoutSession?,
    val furthestDistanceSession: WorkoutSession?,
    val highestCaloriesSession: WorkoutSession?,
    val mostActiveDayLabel: String?,
    val mostActiveDayCount: Int,
    val mostInactiveDayLabel: String?,
    val mostInactiveDayCount: Int,
    val dayOfWeekCounts: Map<String, Int>,
    val recent15Sessions: List<WorkoutSession>
)

/**
 * Mengagregasi SELURUH riwayat olahraga dari database lokal (hasil sinkronisasi Health Connect
 * maupun input manual) menjadi profil padat untuk Personal Fitness Coach AI:
 * (a) Profil & statistik sepanjang masa (tanggal pertama, total sesi/menit/jam, olahraga favorit, streak & rekor streak)
 * (b) Tren bulanan (12 bulan terakhir & perbandingan bulan ini vs bulan lalu)
 * (c) Rekor pribadi & pola kebiasaan hari aktif vs hari rawan mager
 * (d) Detail 15 sesi terbaru untuk analisis kebugaran dan recovery terkini.
 */
object CoachHistoryAggregator {

    private val DAY_ORDER = listOf(
        Calendar.MONDAY to "Senin",
        Calendar.TUESDAY to "Selasa",
        Calendar.WEDNESDAY to "Rabu",
        Calendar.THURSDAY to "Kamis",
        Calendar.FRIDAY to "Jumat",
        Calendar.SATURDAY to "Sabtu",
        Calendar.SUNDAY to "Minggu"
    )

    private data class TimedSession(
        val session: WorkoutSession,
        val millis: Long
    )

    fun aggregate(
        sessions: List<WorkoutSession>,
        nowMillis: Long = System.currentTimeMillis()
    ): AllTimeCoachProfile {
        val timed = sessions.mapNotNull { session ->
            val millis = DateTimeHelper.parseIsoToMillis(session.startedAtIso) ?: return@mapNotNull null
            TimedSession(session, millis)
        }.sortedByDescending { it.millis }

        if (timed.isEmpty()) {
            return AllTimeCoachProfile(
                firstWorkoutDateLabel = null,
                totalSessions = 0,
                totalActiveSessions = 0,
                totalMinutes = 0,
                mostFrequentSport = null,
                mostFrequentSportCount = 0,
                currentStreakDays = 0,
                longestStreakDays = 0,
                monthlyTrends = emptyList(),
                currentMonthSessions = 0,
                currentMonthMinutes = 0,
                previousMonthSessions = 0,
                previousMonthMinutes = 0,
                longestSession = null,
                furthestDistanceSession = null,
                highestCaloriesSession = null,
                mostActiveDayLabel = null,
                mostActiveDayCount = 0,
                mostInactiveDayLabel = null,
                mostInactiveDayCount = 0,
                dayOfWeekCounts = DAY_ORDER.associate { it.second to 0 },
                recent15Sessions = emptyList()
            )
        }

        val earliestMillis = timed.last().millis
        val firstWorkoutDateLabel = DateTimeHelper.formatDateWithYear(earliestMillis)
        val activeTimed = timed.filter { it.session.sportType.isActiveMovement }
        val totalMinutes = timed.sumOf { it.session.durationMin.coerceAtLeast(0) }

        // Favorite sport (prefer active sports if present, otherwise include REST)
        val sportSource = activeTimed.ifEmpty { timed }
        val sportFrequency = sportSource.groupingBy { it.session.sportType }.eachCount()
        val topSportEntry = sportFrequency.maxByOrNull { it.value }

        // Streaks computed on distinct active local calendar days
        val activeDayStarts = activeTimed
            .map { DateTimeHelper.startOfLocalDayMillis(it.millis) }
            .distinct()
            .sorted()
        val (currentStreak, longestStreak) = computeStreaks(activeDayStarts, nowMillis)

        // Monthly trends (last 12 calendar months including current month)
        val monthlyTrends = computeMonthlyTrends(timed, nowMillis)
        val currentMonthKey = monthKeyOf(nowMillis)
        val prevMonthCal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.MONTH, -1)
        }
        val previousMonthKey = monthKeyOf(prevMonthCal.timeInMillis)

        val currentMonthBucket = monthlyTrends.firstOrNull { it.monthKey == currentMonthKey }
        val previousMonthBucket = monthlyTrends.firstOrNull { it.monthKey == previousMonthKey }

        // Personal records
        val longestSession = timed.maxByOrNull { it.session.durationMin }?.session
        val furthestDistanceSession = timed
            .filter { (it.session.distanceKm ?: 0.0) > 0.0 }
            .maxByOrNull { it.session.distanceKm ?: 0.0 }
            ?.session
        val highestCaloriesSession = timed
            .filter { (it.session.caloriesKcal ?: 0) > 0 }
            .maxByOrNull { it.session.caloriesKcal ?: 0 }
            ?.session

        // Day-of-week habit pattern (based on active sessions)
        val dayCountsMutable = linkedMapOf<Int, Int>().apply {
            DAY_ORDER.forEach { (calDay, _) -> put(calDay, 0) }
        }
        val patternSource = activeTimed.ifEmpty { timed }
        for (item in patternSource) {
            val cal = Calendar.getInstance().apply { timeInMillis = item.millis }
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            dayCountsMutable[dow] = (dayCountsMutable[dow] ?: 0) + 1
        }
        val dayOfWeekCounts = DAY_ORDER.associate { (calDay, label) ->
            label to (dayCountsMutable[calDay] ?: 0)
        }
        val mostActiveEntry = dayOfWeekCounts.maxByOrNull { it.value }
        val mostInactiveEntry = dayOfWeekCounts.minByOrNull { it.value }

        return AllTimeCoachProfile(
            firstWorkoutDateLabel = firstWorkoutDateLabel,
            totalSessions = timed.size,
            totalActiveSessions = activeTimed.size,
            totalMinutes = totalMinutes,
            mostFrequentSport = topSportEntry?.key,
            mostFrequentSportCount = topSportEntry?.value ?: 0,
            currentStreakDays = currentStreak,
            longestStreakDays = longestStreak,
            monthlyTrends = monthlyTrends,
            currentMonthSessions = currentMonthBucket?.sessionCount ?: 0,
            currentMonthMinutes = currentMonthBucket?.totalMinutes ?: 0,
            previousMonthSessions = previousMonthBucket?.sessionCount ?: 0,
            previousMonthMinutes = previousMonthBucket?.totalMinutes ?: 0,
            longestSession = longestSession,
            furthestDistanceSession = furthestDistanceSession,
            highestCaloriesSession = highestCaloriesSession,
            mostActiveDayLabel = mostActiveEntry?.key,
            mostActiveDayCount = mostActiveEntry?.value ?: 0,
            mostInactiveDayLabel = mostInactiveEntry?.key,
            mostInactiveDayCount = mostInactiveEntry?.value ?: 0,
            dayOfWeekCounts = dayOfWeekCounts,
            recent15Sessions = timed.take(15).map { it.session }
        )
    }

    /**
     * Menyusun teks ringkasan riwayat penuh yang padat & terstruktur untuk disisipkan ke prompt AI.
     */
    fun buildPromptContext(
        sessions: List<WorkoutSession>,
        nowMillis: Long = System.currentTimeMillis(),
        recoverySummary: HealthRecoverySummary? = null
    ): String {
        val profile = aggregate(sessions, nowMillis)
        val recoveryBlock = buildRecoverySection(recoverySummary)
        if (profile.totalSessions == 0) {
            return buildString {
                appendLine("=== PROFIL RIWAYAT OLAHRAGA SEPANJANG MASA ===")
                appendLine("- Status: Pengguna baru, belum ada sesi olahraga tercatat di database lokal maupun Health Connect.")
                append("- Arah Coaching: Sambut dengan hangat, bantu mulai perlahan tanpa tekanan, dan bangun kebiasaan awal yang menyenangkan.")
                if (recoveryBlock.isNotEmpty()) {
                    appendLine()
                    appendLine()
                    append(recoveryBlock)
                }
            }
        }

        val sb = StringBuilder()

        // (a) Profil & Statistik Sepanjang Masa
        sb.appendLine("=== A. PROFIL & STATISTIK SEPANJANG MASA ===")
        sb.appendLine("- Tanggal olahraga pertama tercatat: ${profile.firstWorkoutDateLabel ?: "-"}")
        sb.appendLine("- Total seluruh sesi: ${profile.totalSessions} sesi (${profile.totalActiveSessions} sesi gerak aktif)")
        sb.appendLine("- Total durasi akumulasi: ${formatDurationMinutesAndHours(profile.totalMinutes)}")
        profile.mostFrequentSport?.let { fav ->
            sb.appendLine("- Olahraga paling sering: ${fav.displayName} (${profile.mostFrequentSportCount} sesi)")
        }
        sb.appendLine("- Streak aktif saat ini: ${profile.currentStreakDays} hari beruntun | Rekor streak terpanjang: ${profile.longestStreakDays} hari")
        sb.appendLine()

        // (b) Tren Bulanan (12 Bulan Terakhir)
        sb.appendLine("=== B. TREN BULANAN (12 BULAN TERAKHIR) ===")
        val diffSessions = profile.currentMonthSessions - profile.previousMonthSessions
        val diffMinutes = profile.currentMonthMinutes - profile.previousMonthMinutes
        val trendNote = when {
            profile.previousMonthSessions == 0 && profile.currentMonthSessions > 0 -> "mulai aktif bulan ini"
            diffSessions > 0 -> "naik +$diffSessions sesi (${if (diffMinutes >= 0) "+$diffMinutes" else "$diffMinutes"} menit)"
            diffSessions < 0 -> "turun $diffSessions sesi (${if (diffMinutes >= 0) "+$diffMinutes" else "$diffMinutes"} menit)"
            else -> "stabil sama jumlah sesi (${if (diffMinutes >= 0) "+$diffMinutes" else "$diffMinutes"} menit)"
        }
        sb.appendLine(
            "- Perbandingan Bulan Ini vs Bulan Lalu: Bulan ini ${profile.currentMonthSessions} sesi (${profile.currentMonthMinutes} mnt) vs Bulan lalu ${profile.previousMonthSessions} sesi (${profile.previousMonthMinutes} mnt) -> $trendNote"
        )
        val activeMonths = profile.monthlyTrends.filter { it.sessionCount > 0 }
        if (activeMonths.isNotEmpty()) {
            val monthlyLine = activeMonths.joinToString(" | ") { bucket ->
                "${bucket.monthLabel}: ${bucket.sessionCount} sesi (${bucket.totalMinutes} mnt)"
            }
            sb.appendLine("- Rincian bulanan: $monthlyLine")
        }
        sb.appendLine()

        // (c) Rekor Pribadi & Pola Kebiasaan
        sb.appendLine("=== C. REKOR PRIBADI & POLA KEBIASAAN ===")
        profile.longestSession?.let { longest ->
            val dateStr = DateTimeHelper.parseIsoToMillis(longest.startedAtIso)
                ?.let { DateTimeHelper.formatDateWithYear(it) } ?: longest.startedAtIso.take(10)
            sb.appendLine("- Rekor sesi terlama: ${longest.durationMin} menit (${longest.sportType.displayName}, $dateStr)")
        }
        profile.furthestDistanceSession?.let { furthest ->
            val dist = String.format(Locale.US, "%.2f", furthest.distanceKm ?: 0.0)
            val dateStr = DateTimeHelper.parseIsoToMillis(furthest.startedAtIso)
                ?.let { DateTimeHelper.formatDateWithYear(it) } ?: furthest.startedAtIso.take(10)
            sb.appendLine("- Rekor jarak terjauh: $dist km (${furthest.sportType.displayName}, $dateStr)")
        }
        profile.highestCaloriesSession?.let { maxCal ->
            val dateStr = DateTimeHelper.parseIsoToMillis(maxCal.startedAtIso)
                ?.let { DateTimeHelper.formatDateWithYear(it) } ?: maxCal.startedAtIso.take(10)
            sb.appendLine("- Rekor kalori tertinggi: ${maxCal.caloriesKcal} kkal (${maxCal.sportType.displayName}, $dateStr)")
        }
        if (profile.mostActiveDayLabel != null && profile.mostInactiveDayLabel != null) {
            sb.appendLine(
                "- Hari paling sering olahraga: ${profile.mostActiveDayLabel} (${profile.mostActiveDayCount}x) | Hari paling sering absen/rawan mager: ${profile.mostInactiveDayLabel} (${profile.mostInactiveDayCount}x)"
            )
            val distLine = profile.dayOfWeekCounts.entries.joinToString(", ") { "${it.key.take(3)}:${it.value}" }
            sb.appendLine("- Distribusi hari: $distLine")
        }
        sb.appendLine()

        // (d) Detail 15 Sesi Terbaru
        sb.appendLine("=== D. DETAIL ${profile.recent15Sessions.size} SESI TERBARU ===")
        profile.recent15Sessions.forEach { session ->
            val millis = DateTimeHelper.parseIsoToMillis(session.startedAtIso)
            val dateKey = millis?.let { DateTimeHelper.toLocalDateKey(it) } ?: session.startedAtIso.take(10)
            val relative = if (millis != null) {
                when (val diff = DateTimeHelper.calendarDaysBetween(millis, nowMillis)) {
                    0 -> "Hari ini"
                    1 -> "Kemarin"
                    else -> if (diff > 1) "$diff hari lalu" else "Mendatang"
                }
            } else {
                ""
            }
            sb.append("- $dateKey")
            if (relative.isNotEmpty()) sb.append(" ($relative)")
            sb.append(": ${session.sportType.displayName} [${session.sportType.name}], ${session.durationMin} mnt, RPE ${session.rpe}/10")
            if (session.distanceKm != null && session.distanceKm > 0.0) {
                sb.append(", ${String.format(Locale.US, "%.2f", session.distanceKm)} km")
            }
            if (session.avgHr != null && session.avgHr > 0) {
                sb.append(", HR ${session.avgHr} bpm")
            }
            if (session.caloriesKcal != null && session.caloriesKcal > 0) {
                sb.append(", ${session.caloriesKcal} kkal")
            }
            if (session.dumbbellItems.isNotEmpty()) {
                val names = session.dumbbellItems.take(3).joinToString(", ") { it.exerciseName }
                sb.append(", gerakan: $names")
            }
            val cleanNote = session.notes?.trim()?.take(60)
            if (!cleanNote.isNullOrEmpty()) {
                sb.append(", catatan: \"$cleanNote\"")
            }
            sb.appendLine()
        }

        if (recoveryBlock.isNotEmpty()) {
            sb.appendLine()
            sb.append(recoveryBlock)
        }

        return sb.toString().trimEnd()
    }

    private fun buildRecoverySection(recoverySummary: HealthRecoverySummary?): String {
        if (recoverySummary == null || !recoverySummary.hasAnyMetric) return ""
        return buildString {
            appendLine("=== DATA PEMULIHAN & AKTIVITAS HARIAN (HEALTH CONNECT) ===")
            recoverySummary.todaySteps?.let { steps ->
                appendLine("- Langkah hari ini: $steps langkah")
            }
            recoverySummary.avgStepsLast7Days?.let { avg ->
                appendLine("- Rata-rata langkah 7 hari terakhir: $avg langkah/hari")
            }
            recoverySummary.lastNightSleepMinutes?.let { mins ->
                val hours = mins / 60
                val rem = mins % 60
                val sleepText = if (hours > 0) "${hours} jam ${rem} menit" else "$mins menit"
                appendLine("- Durasi tidur terakhir: $sleepText ($mins menit)")
            }
        }.trimEnd()
    }

    internal fun formatDurationMinutesAndHours(totalMinutes: Int): String {
        val safeMin = totalMinutes.coerceAtLeast(0)
        val hours = safeMin / 60
        val remMin = safeMin % 60
        return when {
            hours == 0 -> "$safeMin menit"
            remMin == 0 -> "$safeMin menit ($hours jam)"
            else -> "$safeMin menit ($hours jam $remMin menit)"
        }
    }

    private fun computeStreaks(
        sortedDistinctActiveDays: List<Long>,
        nowMillis: Long
    ): Pair<Int, Int> {
        if (sortedDistinctActiveDays.isEmpty()) return 0 to 0

        var longest = 1
        var run = 1
        for (i in 1 until sortedDistinctActiveDays.size) {
            val gapDays = DateTimeHelper.calendarDaysBetween(
                sortedDistinctActiveDays[i - 1],
                sortedDistinctActiveDays[i]
            )
            if (gapDays == 1) {
                run++
                if (run > longest) longest = run
            } else if (gapDays > 1) {
                run = 1
            }
        }

        // Current streak counts backwards if the latest active day is today or yesterday
        val lastActiveDay = sortedDistinctActiveDays.last()
        val gapToToday = DateTimeHelper.calendarDaysBetween(lastActiveDay, nowMillis)
        val current = if (gapToToday in 0..1) {
            var streak = 1
            for (i in sortedDistinctActiveDays.lastIndex downTo 1) {
                val gap = DateTimeHelper.calendarDaysBetween(
                    sortedDistinctActiveDays[i - 1],
                    sortedDistinctActiveDays[i]
                )
                if (gap == 1) {
                    streak++
                } else {
                    break
                }
            }
            streak
        } else {
            0
        }

        return current to longest
    }

    private fun computeMonthlyTrends(
        timed: List<TimedSession>,
        nowMillis: Long
    ): List<MonthlyWorkoutTrend> {
        val grouped = timed.groupBy { monthKeyOf(it.millis) }
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MONTH, -11)
        }

        return (0 until 12).map {
            val year = cal.get(Calendar.YEAR)
            val monthZeroBased = cal.get(Calendar.MONTH)
            val key = String.format(Locale.US, "%04d-%02d", year, monthZeroBased + 1)
            val label = DateTimeHelper.formatMonthYear(year, monthZeroBased)
            val items = grouped[key].orEmpty()
            val bucket = MonthlyWorkoutTrend(
                monthKey = key,
                monthLabel = label,
                sessionCount = items.size,
                totalMinutes = items.sumOf { it.session.durationMin.coerceAtLeast(0) },
                strengthCount = items.count { it.session.sportType.isStrength },
                cardioCount = items.count { it.session.sportType.isCardio }
            )
            cal.add(Calendar.MONTH, 1)
            bucket
        }
    }

    private fun monthKeyOf(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        return String.format(Locale.US, "%04d-%02d", year, month)
    }
}
