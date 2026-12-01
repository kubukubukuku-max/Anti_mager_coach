package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.DateTimeHelper
import com.example.model.IndonesianDayOfWeek
import com.example.model.RoutineOffDayTreatment
import com.example.ui.theme.AntiMagerTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AthleteScheduleAvailabilitySection(
    selectedOffDays: Set<IndonesianDayOfWeek>,
    onToggleOffDay: (IndonesianDayOfWeek) -> Unit,
    selectedTreatment: RoutineOffDayTreatment,
    onSelectTreatment: (RoutineOffDayTreatment) -> Unit,
    tempAgendaNote: String,
    onTempAgendaNoteChange: (String) -> Unit,
    tempAgendaEndDate: LocalDate?,
    onTempAgendaEndDateChange: (LocalDate?) -> Unit,
    expiredPreviousAgendaNote: String?,
    onClearAgenda: () -> Unit,
    today: LocalDate = LocalDate.now()
) {
    val extendedColors = AntiMagerTheme.extendedColors
    var showDatePicker by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider(color = extendedColors.cardBorder)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = extendedColors.lightContainer,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.EventBusy,
                    contentDescription = null,
                    tint = extendedColors.lightAccent,
                    modifier = Modifier.padding(8.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.athlete_schedule_section_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.athlete_schedule_section_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Hari Rutin Libur / Puasa (7 chips)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.athlete_off_days_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IndonesianDayOfWeek.entries.forEach { day ->
                    val isSelected = day in selectedOffDays
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isSelected) extendedColors.lightContainer else MaterialTheme.colorScheme.background,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) extendedColors.lightAccent else extendedColors.cardBorder
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onToggleOffDay(day) }
                            .testTag("athlete_off_day_${day.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = extendedColors.lightAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = day.fullName,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isSelected) extendedColors.lightAccent else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Perlakuan untuk hari rutin libur/puasa
        AnimatedVisibility(visible = selectedOffDays.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.athlete_off_day_treatment_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoutineOffDayTreatment.entries.forEach { treatment ->
                        val isSelected = selectedTreatment == treatment
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) extendedColors.lightContainer else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) extendedColors.lightAccent else extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectTreatment(treatment) }
                                .testTag("athlete_off_treatment_${treatment.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = treatment.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) extendedColors.lightAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = treatment.shortDesc,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = extendedColors.lightAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Agenda / Kondisi Sementara (Bertanggal + Auto-Expire)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.athlete_temp_agenda_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (!expiredPreviousAgendaNote.isNullOrBlank() && tempAgendaNote.isBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extendedColors.warmSandSurface,
                    border = BorderStroke(1.dp, extendedColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("athlete_temp_agenda_expired_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EventAvailable,
                            contentDescription = null,
                            tint = extendedColors.idealAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(
                                R.string.athlete_temp_agenda_expired_notice,
                                expiredPreviousAgendaNote
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            OutlinedTextField(
                value = tempAgendaNote,
                onValueChange = { updated ->
                    if (updated.length <= 240) {
                        val wasBlank = tempAgendaNote.isBlank()
                        onTempAgendaNoteChange(updated)
                        if (wasBlank && updated.isNotBlank() && tempAgendaEndDate == null) {
                            onTempAgendaEndDateChange(today.plusDays(7))
                        }
                    }
                },
                placeholder = {
                    Text(
                        text = stringResource(R.string.athlete_temp_agenda_placeholder),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                minLines = 1,
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("athlete_temp_agenda_input")
            )

            // DatePicker Trigger Row
            val dateLabel = if (tempAgendaEndDate != null) {
                val remaining = ChronoUnit.DAYS.between(today, tempAgendaEndDate).toInt().coerceAtLeast(0)
                val remText = if (remaining == 0) "berakhir hari ini" else "sisa $remaining hari"
                "Berakhir: ${DateTimeHelper.formatIndonesianShortDate(tempAgendaEndDate)} ($remText)"
            } else {
                stringResource(R.string.athlete_temp_agenda_pick_date)
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (tempAgendaEndDate != null) extendedColors.idealContainer else MaterialTheme.colorScheme.background,
                border = BorderStroke(
                    1.dp,
                    if (tempAgendaEndDate != null) extendedColors.idealAccent else extendedColors.cardBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showDatePicker = true }
                    .testTag("athlete_temp_agenda_date_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = if (tempAgendaEndDate != null) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (tempAgendaEndDate != null) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Quick date chips (+7 hari, +14 hari, Hapus Agenda)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, extendedColors.cardBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onTempAgendaEndDateChange(today.plusDays(7)) }
                        .testTag("athlete_temp_agenda_plus7")
                ) {
                    Text(
                        text = stringResource(R.string.athlete_temp_agenda_plus_7),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, extendedColors.cardBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onTempAgendaEndDateChange(today.plusDays(14)) }
                        .testTag("athlete_temp_agenda_plus14")
                ) {
                    Text(
                        text = stringResource(R.string.athlete_temp_agenda_plus_14),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }

                if (tempAgendaNote.isNotBlank() || tempAgendaEndDate != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = extendedColors.dangerContainer,
                        border = BorderStroke(1.dp, extendedColors.dangerTint.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onClearAgenda() }
                            .testTag("athlete_temp_agenda_clear")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = extendedColors.dangerTint,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.athlete_temp_agenda_clear),
                                style = MaterialTheme.typography.labelMedium,
                                color = extendedColors.dangerTint
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val todayStartUtcMillis = remember(today) {
            today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val initialMillis = remember(tempAgendaEndDate, today) {
            (tempAgendaEndDate ?: today.plusDays(7))
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis >= todayStartUtcMillis
                }
            }
        )

        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedMillis = datePickerState.selectedDateMillis
                        if (pickedMillis != null) {
                            val pickedDate = Instant.ofEpochMilli(pickedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            onTempAgendaEndDateChange(pickedDate)
                        }
                        showDatePicker = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = extendedColors.idealAccent)
                ) {
                    Text(stringResource(R.string.action_select_date))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                title = {
                    Text(
                        text = stringResource(R.string.athlete_temp_agenda_date_picker_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp)
                    )
                }
            )
        }
    }
}
