package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ExerciseGuides
import com.example.model.DailyCoachPlan
import com.example.model.ModeWorkoutProgram
import com.example.model.PlannedExercise
import com.example.model.ReadinessStatus
import com.example.model.RpeFeedbackRating
import com.example.model.SportType
import com.example.model.TodayStatus
import com.example.model.WeeklySplitDay
import com.example.ui.theme.AntiMagerTheme
import kotlinx.coroutines.delay

object WorkoutSetTimerParser {
    private val INT_REGEX = Regex("\\d+")
    private val DECIMAL_REGEX = Regex("(\\d+(?:[.,]\\d+)?)")

    fun parseSetCount(rawSet: String?): Int {
        val text = rawSet?.trim()?.lowercase().orEmpty()
        if (text.isEmpty() || text == "-") return 0
        val numbers = INT_REGEX.findAll(text)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
        if (numbers.isEmpty()) return 0
        val count = if (text.contains("-") || text.contains("–")) {
            numbers.last()
        } else {
            numbers.first()
        }
        return count.coerceIn(0, 12)
    }

    fun parseRestSeconds(rawRest: String?): Int {
        val text = rawRest?.trim()?.lowercase().orEmpty()
        if (text.isEmpty() || text == "-") return 0
        val numbers = DECIMAL_REGEX.findAll(text)
            .mapNotNull { it.value.replace(',', '.').toDoubleOrNull() }
            .toList()
        if (numbers.isEmpty()) return 0
        val baseValue = if (text.contains("-") || text.contains("–")) {
            numbers.last()
        } else {
            numbers.first()
        }
        val seconds = if (text.contains("menit") || text.contains("mnt") || text.contains("min")) {
            (baseValue * 60.0).toInt()
        } else {
            baseValue.toInt()
        }
        return seconds.coerceIn(0, 600)
    }

    fun formatRestSeconds(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%02d:%02d".format(mins, secs)
    }

    fun computeRemainingSeconds(endEpochMs: Long, nowEpochMs: Long): Int {
        if (endEpochMs <= nowEpochMs) return 0
        return ((endEpochMs - nowEpochMs + 999L) / 1000L).toInt()
    }
}

/**
 * Banner Status Kesiapan Hari Ini di bagian atas layar Coach:
 * Menampilkan 1 keputusan tunggal (`Siap Latihan` / `Pemulihan Aktif` / `Wajib Istirahat`),
 * alasan singkat, status sumber (AI / Lokal), dan tombol Refresh AI.
 */
@Composable
fun ReadinessStatusBanner(
    plan: DailyCoachPlan,
    hasAiApiKey: Boolean,
    isLoadingAi: Boolean,
    onRefreshAi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AntiMagerTheme.extendedColors

    val (containerBg, borderCol, accentCol, icon) = when (plan.readinessStatus) {
        ReadinessStatus.SIAP_LATIHAN -> QuadVisual(
            bg = extendedColors.idealContainer,
            border = extendedColors.idealBorder,
            accent = extendedColors.idealAccent,
            icon = Icons.Rounded.CheckCircle
        )
        ReadinessStatus.PEMULIHAN_AKTIF -> QuadVisual(
            bg = extendedColors.lightContainer,
            border = extendedColors.lightBorder,
            accent = extendedColors.lightAccent,
            icon = Icons.Rounded.SelfImprovement
        )
        ReadinessStatus.WAJIB_ISTIRAHAT -> QuadVisual(
            bg = extendedColors.dangerTint.copy(alpha = 0.10f),
            border = extendedColors.dangerTint.copy(alpha = 0.38f),
            accent = extendedColors.dangerTint,
            icon = Icons.Rounded.Bedtime
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerBg,
        border = BorderStroke(1.dp, borderCol),
        modifier = modifier
            .fillMaxWidth()
            .testTag("readiness_status_banner")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = accentCol
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = plan.readinessStatus.badgeLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.testTag("readiness_status_badge_text")
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, extendedColors.cardBorder)
                    ) {
                        Text(
                            text = if (plan.isAiGenerated) "✨ ${plan.providerLabel}" else "Aturan Lokal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (hasAiApiKey) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, borderCol),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isLoadingAi) { onRefreshAi() }
                            .testTag("refresh_ai_suggestions_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isLoadingAi) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = accentCol
                                )
                            }
                            Text(
                                text = stringResource(R.string.action_refresh_ai),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = accentCol
                            )
                        }
                    }
                }
            }

            Text(
                text = plan.readinessReason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (isLoadingAi) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("ai_suggestions_loading_indicator")
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = accentCol
                    )
                    Text(
                        text = stringResource(R.string.ai_loading_suggestions),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private data class QuadVisual(
    val bg: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val accent: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

/**
 * Kartu Program Latihan Terstruktur Siap Eksekusi untuk mode aktif
 * (Senggang & Fit / Waktu Mepet / Agak Capek).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StructuredWorkoutProgramCard(
    program: ModeWorkoutProgram,
    readinessStatus: ReadinessStatus,
    todayStatus: TodayStatus,
    onStartWorkoutClick: () -> Unit,
    onFinishAndEvaluateClick: () -> Unit,
    onExerciseGuideClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AntiMagerTheme.extendedColors
    val haptic = LocalHapticFeedback.current
    val isRestMode = program.sportType == SportType.REST || program.estimasiMenit <= 0
    val checkedSetsByExercise = remember(program.judulSesi, todayStatus) {
        mutableStateMapOf<Int, Set<Int>>()
    }
    var activeRestExerciseName by remember(program.judulSesi, todayStatus) {
        mutableStateOf<String?>(null)
    }
    var restEndEpochMs by remember(program.judulSesi, todayStatus) {
        mutableLongStateOf(0L)
    }
    var restRemainingSeconds by remember(program.judulSesi, todayStatus) {
        mutableIntStateOf(0)
    }
    var restTotalSeconds by remember(program.judulSesi, todayStatus) {
        mutableIntStateOf(0)
    }
    var timerSessionId by remember(program.judulSesi, todayStatus) {
        mutableIntStateOf(0)
    }

    LaunchedEffect(timerSessionId) {
        if (timerSessionId == 0 || restEndEpochMs <= 0L) return@LaunchedEffect
        while (true) {
            val remaining = WorkoutSetTimerParser.computeRemainingSeconds(
                endEpochMs = restEndEpochMs,
                nowEpochMs = System.currentTimeMillis()
            )
            restRemainingSeconds = remaining
            if (remaining <= 0) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                break
            }
            delay(250L)
        }
    }
    val accentColor = when {
        readinessStatus == ReadinessStatus.WAJIB_ISTIRAHAT -> extendedColors.dangerTint
        todayStatus == TodayStatus.TIRED || readinessStatus == ReadinessStatus.PEMULIHAN_AKTIF -> extendedColors.lightAccent
        else -> extendedColors.idealAccent
    }
    val softContainer = when {
        readinessStatus == ReadinessStatus.WAJIB_ISTIRAHAT -> extendedColors.dangerTint.copy(alpha = 0.08f)
        todayStatus == TodayStatus.TIRED || readinessStatus == ReadinessStatus.PEMULIHAN_AKTIF -> extendedColors.lightContainer
        else -> extendedColors.idealContainer
    }
    val borderColor = when {
        readinessStatus == ReadinessStatus.WAJIB_ISTIRAHAT -> extendedColors.dangerTint.copy(alpha = 0.35f)
        todayStatus == TodayStatus.TIRED || readinessStatus == ReadinessStatus.PEMULIHAN_AKTIF -> extendedColors.lightBorder
        else -> extendedColors.idealBorder
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("structured_workout_program_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top badges: Mode + Fokus Otot + Estimasi Menit
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = softContainer
                ) {
                    Text(
                        text = "Mode: ${todayStatus.label}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = extendedColors.warmSandSurface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (program.estimasiMenit <= 0) "0 menit (Istirahat)" else "${program.estimasiMenit} menit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (program.fokusOtot.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, extendedColors.cardBorder)
                    ) {
                        Text(
                            text = program.fokusOtot,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Title & Coach Note
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = program.judulSesi,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("program_session_title")
                )
                if (program.catatanSingkat.isNotBlank()) {
                    Text(
                        text = program.catatanSingkat,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Warm-up callout
            if (program.pemanasanSingkat.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extendedColors.warmSandSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Whatshot,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.program_warmup_label),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = program.pemanasanSingkat,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Structured Exercise List
            if (program.daftarGerakan.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.program_exercises_header, program.daftarGerakan.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    AnimatedVisibility(visible = activeRestExerciseName != null && restTotalSeconds > 0) {
                        InlineRestTimerBar(
                            exerciseName = activeRestExerciseName.orEmpty(),
                            remainingSeconds = restRemainingSeconds,
                            totalSeconds = restTotalSeconds,
                            accentColor = accentColor,
                            softContainer = softContainer,
                            onAdd15Seconds = {
                                val now = System.currentTimeMillis()
                                val currentEnd = if (restEndEpochMs > now) restEndEpochMs else now
                                restEndEpochMs = currentEnd + 15_000L
                                restRemainingSeconds = WorkoutSetTimerParser.computeRemainingSeconds(
                                    endEpochMs = restEndEpochMs,
                                    nowEpochMs = now
                                )
                                restTotalSeconds += 15
                                timerSessionId++
                            },
                            onDismiss = {
                                restEndEpochMs = 0L
                                restRemainingSeconds = 0
                                restTotalSeconds = 0
                                activeRestExerciseName = null
                            }
                        )
                    }

                    program.daftarGerakan.forEachIndexed { index, exercise ->
                        val setCount = if (isRestMode) 0 else WorkoutSetTimerParser.parseSetCount(exercise.set)
                        val restSec = if (isRestMode) 0 else WorkoutSetTimerParser.parseRestSeconds(exercise.istirahatDetik)
                        val checkedSets = checkedSetsByExercise[index] ?: emptySet()
                        StructuredExerciseRow(
                            index = index + 1,
                            exercise = exercise,
                            accentColor = accentColor,
                            softContainer = softContainer,
                            setCount = setCount,
                            checkedSets = checkedSets,
                            onToggleSet = { setNumber ->
                                val currentSet = checkedSetsByExercise[index] ?: emptySet()
                                val wasChecked = setNumber in currentSet
                                checkedSetsByExercise[index] = if (wasChecked) {
                                    currentSet - setNumber
                                } else {
                                    currentSet + setNumber
                                }
                                if (!wasChecked && restSec > 0) {
                                    val now = System.currentTimeMillis()
                                    activeRestExerciseName = exercise.namaGerakan
                                    restEndEpochMs = now + restSec * 1_000L
                                    restRemainingSeconds = restSec
                                    restTotalSeconds = restSec
                                    timerSessionId++
                                }
                            },
                            onGuideClick = { onExerciseGuideClick(exercise.namaGerakan) }
                        )
                    }
                }
            }

            HorizontalDivider(color = extendedColors.cardBorder)

            // Action Buttons
            if (!isRestMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onStartWorkoutClick,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("start_structured_workout_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_start_workout),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onFinishAndEvaluateClick,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, accentColor),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("finish_and_evaluate_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TaskAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_finish_workout_evaluate),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                Button(
                    onClick = onFinishAndEvaluateClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("finish_and_evaluate_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TaskAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_finish_rest_evaluate),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineRestTimerBar(
    exerciseName: String,
    remainingSeconds: Int,
    totalSeconds: Int,
    accentColor: androidx.compose.ui.graphics.Color,
    softContainer: androidx.compose.ui.graphics.Color,
    onAdd15Seconds: () -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors
    val progress = if (totalSeconds > 0) {
        (remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = softContainer,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("inline_rest_timer_bar")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (remainingSeconds > 0) {
                            "Istirahat ${WorkoutSetTimerParser.formatRestSeconds(remainingSeconds)} • $exerciseName"
                        } else {
                            "Selesai istirahat! Siap set berikutnya 💪"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (remainingSeconds > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, extendedColors.cardBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onAdd15Seconds)
                        ) {
                            Text(
                                text = "+15d",
                                style = MaterialTheme.typography.labelSmall,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extendedColors.cardBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismiss)
                    ) {
                        Text(
                            text = if (remainingSeconds > 0) "Lewati" else "Tutup",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (remainingSeconds > 0) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = accentColor,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StructuredExerciseRow(
    index: Int,
    exercise: PlannedExercise,
    accentColor: androidx.compose.ui.graphics.Color,
    softContainer: androidx.compose.ui.graphics.Color,
    setCount: Int = 0,
    checkedSets: Set<Int> = emptySet(),
    onToggleSet: (Int) -> Unit = {},
    onGuideClick: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors
    val hasGuide = remember(exercise.namaGerakan) {
        ExerciseGuides.findByName(exercise.namaGerakan) != null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, extendedColors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(softContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = index.toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = accentColor
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = exercise.namaGerakan,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasGuide) {
                        IconButton(
                            onClick = onGuideClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                contentDescription = "Panduan ${exercise.namaGerakan}",
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ExerciseMetricChip(label = exercise.set)
                    ExerciseMetricChip(label = exercise.repetisiAtauDurasi)
                    if (exercise.istirahatDetik.isNotBlank() && exercise.istirahatDetik != "-") {
                        ExerciseMetricChip(label = "Istirahat ${exercise.istirahatDetik}")
                    }
                }

                if (exercise.tipsTeknik.isNotBlank()) {
                    Text(
                        text = exercise.tipsTeknik,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (setCount > 0) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        for (setNum in 1..setCount) {
                            val isChecked = setNum in checkedSets
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isChecked) accentColor else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isChecked) accentColor else extendedColors.cardBorder
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onToggleSet(setNum) }
                                    .testTag("exercise_${index}_set_$setNum")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isChecked) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                    Text(
                                        text = "Set $setNum",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        color = if (isChecked) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseMetricChip(label: String) {
    val extendedColors = AntiMagerTheme.extendedColors
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = extendedColors.warmSandSurface
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Kartu expandable ringkas untuk Rencana Mingguan 7 Hari (`Senin`–`Minggu`).
 */
@Composable
fun ExpandableWeeklyPlanCard(
    weeklyPlan: List<WeeklySplitDay>,
    todayDayName: String,
    modifier: Modifier = Modifier
) {
    val extendedColors = AntiMagerTheme.extendedColors
    var expanded by remember { mutableStateOf(false) }

    if (weeklyPlan.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extendedColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("weekly_split_plan_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("toggle_weekly_split_button"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = extendedColors.idealContainer,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = extendedColors.idealAccent,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.weekly_plan_card_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val todaySlot = weeklyPlan.firstOrNull {
                            it.hari.equals(todayDayName, ignoreCase = true)
                        }
                        Text(
                            text = todaySlot?.let { "Hari ini (${it.hari}): ${it.fokus}" }
                                ?: stringResource(R.string.weekly_plan_card_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup rencana mingguan" else "Buka rencana mingguan",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = extendedColors.cardBorder)
                    weeklyPlan.forEach { day ->
                        val isToday = day.hari.equals(todayDayName, ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isToday) extendedColors.idealContainer else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (isToday) extendedColors.idealBorder else extendedColors.cardBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = day.hari.take(3),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (isToday) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(34.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = day.fokus,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (isToday) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = extendedColors.idealAccent
                                            ) {
                                                Text(
                                                    text = "Hari Ini",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (day.catatan.isNotBlank()) {
                                        Text(
                                            text = day.catatan,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog Evaluasi Pasca-Latihan 1-Klik ("Bagaimana rasa latihan tadi?")
 * dengan 4 opsi cepat (Terlalu Ringan, Pas, Berat Banget, Ada Nyeri) + catatan opsional.
 */
@Composable
fun PostWorkoutRpeDialog(
    program: ModeWorkoutProgram,
    onDismiss: () -> Unit,
    onSubmit: (RpeFeedbackRating, String?) -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors
    var selectedRating by remember { mutableStateOf(RpeFeedbackRating.JUST_RIGHT) }
    var notesText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.rpe_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${program.judulSesi} • ${program.fokusOtot}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.rpe_dialog_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RpeFeedbackRating.entries.forEach { rating ->
                        val isSelected = selectedRating == rating
                        val emoji = when (rating) {
                            RpeFeedbackRating.TOO_LIGHT -> "🪶"
                            RpeFeedbackRating.JUST_RIGHT -> "💪"
                            RpeFeedbackRating.TOO_HARD -> "🥵"
                            RpeFeedbackRating.HAS_PAIN -> "🩹"
                        }
                        val accent = when (rating) {
                            RpeFeedbackRating.HAS_PAIN -> extendedColors.dangerTint
                            RpeFeedbackRating.TOO_HARD -> extendedColors.lightAccent
                            else -> extendedColors.idealAccent
                        }
                        val bg = when {
                            isSelected && rating == RpeFeedbackRating.HAS_PAIN -> extendedColors.dangerTint.copy(alpha = 0.14f)
                            isSelected && rating == RpeFeedbackRating.TOO_HARD -> extendedColors.lightContainer
                            isSelected -> extendedColors.idealContainer
                            else -> MaterialTheme.colorScheme.background
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = bg,
                            border = BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) accent else extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedRating = rating }
                                .testTag("rpe_option_${rating.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(text = emoji, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = rating.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { if (it.length <= 200) notesText = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.rpe_dialog_note_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rpe_dialog_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSubmit(selectedRating, notesText.trim().takeIf { it.isNotEmpty() })
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extendedColors.idealAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_rpe_evaluation_button")
            ) {
                Text(stringResource(R.string.action_save_evaluation))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
