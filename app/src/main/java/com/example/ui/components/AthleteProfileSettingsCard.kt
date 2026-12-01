package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.model.AthleteGoal
import com.example.model.AthleteProfile
import com.example.model.EquipmentOption
import com.example.model.FitnessLevel
import com.example.model.IndonesianDayOfWeek
import com.example.model.RoutineOffDayTreatment
import com.example.ui.theme.AntiMagerTheme
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AthleteProfileSettingsCard(
    savedProfile: AthleteProfile,
    onSaveProfile: (AthleteProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AntiMagerTheme.extendedColors

    val today = remember { LocalDate.now() }
    val isSavedAgendaExpired = savedProfile.hasExpiredTemporaryAgenda(today)
    val expiredAgendaNote = if (isSavedAgendaExpired) savedProfile.temporaryAgendaNote.trim() else null

    var selectedGoal by remember(savedProfile) { mutableStateOf(savedProfile.primaryGoal) }
    var selectedLevel by remember(savedProfile) { mutableStateOf(savedProfile.fitnessLevel) }
    var frequencyDays by remember(savedProfile) { mutableIntStateOf(savedProfile.weeklyFrequencyDays.coerceIn(2, 6)) }
    var selectedEquipment by remember(savedProfile) {
        mutableStateOf(savedProfile.availableEquipment.toSet().ifEmpty { setOf(EquipmentOption.BODYWEIGHT) })
    }
    var bodyNotes by remember(savedProfile) { mutableStateOf(savedProfile.bodyConditionNotes) }
    var selectedOffDays by remember(savedProfile) { mutableStateOf(savedProfile.routineOffDays.toSet()) }
    var selectedTreatment by remember(savedProfile) { mutableStateOf(savedProfile.routineOffDayTreatment) }
    var tempAgendaNote by remember(savedProfile) {
        mutableStateOf(if (isSavedAgendaExpired) "" else savedProfile.temporaryAgendaNote)
    }
    var tempAgendaEndDate by remember(savedProfile) {
        mutableStateOf(if (isSavedAgendaExpired) null else savedProfile.parsedTemporaryAgendaEndDate())
    }

    LaunchedEffect(savedProfile) {
        selectedGoal = savedProfile.primaryGoal
        selectedLevel = savedProfile.fitnessLevel
        frequencyDays = savedProfile.weeklyFrequencyDays.coerceIn(2, 6)
        selectedEquipment = savedProfile.availableEquipment.toSet().ifEmpty { setOf(EquipmentOption.BODYWEIGHT) }
        bodyNotes = savedProfile.bodyConditionNotes
        selectedOffDays = savedProfile.routineOffDays.toSet()
        selectedTreatment = savedProfile.routineOffDayTreatment
        val expired = savedProfile.hasExpiredTemporaryAgenda(today)
        tempAgendaNote = if (expired) "" else savedProfile.temporaryAgendaNote
        tempAgendaEndDate = if (expired) null else savedProfile.parsedTemporaryAgendaEndDate()
    }

    val draftProfile = AthleteProfile(
        primaryGoal = selectedGoal,
        fitnessLevel = selectedLevel,
        weeklyFrequencyDays = frequencyDays,
        availableEquipment = EquipmentOption.entries.filter { it in selectedEquipment },
        bodyConditionNotes = bodyNotes,
        routineOffDays = IndonesianDayOfWeek.entries.filter { it in selectedOffDays },
        routineOffDayTreatment = selectedTreatment,
        temporaryAgendaNote = tempAgendaNote,
        temporaryAgendaEndDateIso = tempAgendaEndDate?.toString()
    ).normalized()
    val hasChanges = draftProfile != savedProfile.clearExpiredTemporaryAgenda(today).normalized()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extendedColors.idealBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("athlete_profile_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extendedColors.idealContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonOutline,
                        contentDescription = null,
                        tint = extendedColors.idealAccent,
                        modifier = Modifier.padding(9.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_athlete_profile_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_athlete_profile_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Target Utama
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.athlete_goal_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AthleteGoal.entries.forEach { goal ->
                        val isSelected = selectedGoal == goal
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) extendedColors.idealContainer else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) extendedColors.idealAccent else extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedGoal = goal }
                                .testTag("athlete_goal_${goal.name.lowercase()}")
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
                                        text = goal.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = goal.shortDesc,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = extendedColors.idealAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Level Kebugaran
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.athlete_level_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FitnessLevel.entries.forEach { level ->
                        val isSelected = selectedLevel == level
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) extendedColors.idealAccent else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) extendedColors.idealAccent else extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedLevel = level }
                                .testTag("athlete_level_${level.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = level.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 3. Target Frekuensi (2-6 hari/minggu)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.athlete_frequency_label, frequencyDays),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (2..6).forEach { days ->
                        val isSelected = frequencyDays == days
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) extendedColors.idealContainer else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) extendedColors.idealAccent else extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { frequencyDays = days }
                                .testTag("athlete_freq_$days")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${days}x",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSelected) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 4. Alat yang Tersedia (multi-select)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.athlete_equipment_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EquipmentOption.entries.forEach { equipment ->
                        val isSelected = equipment in selectedEquipment
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSelected) extendedColors.idealContainer else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) extendedColors.idealAccent else extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    selectedEquipment = if (isSelected) {
                                        if (selectedEquipment.size > 1) selectedEquipment - equipment else selectedEquipment
                                    } else {
                                        selectedEquipment + equipment
                                    }
                                }
                                .testTag("athlete_equip_${equipment.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = extendedColors.idealAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = equipment.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 5. Catatan Kondisi Tubuh / Keluhan
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.athlete_body_notes_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = bodyNotes,
                    onValueChange = { if (it.length <= 300) bodyNotes = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.athlete_body_notes_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("athlete_body_notes_input")
                )
            }

            // 6. Jadwal & Ketersediaan
            AthleteScheduleAvailabilitySection(
                selectedOffDays = selectedOffDays,
                onToggleOffDay = { day ->
                    selectedOffDays = if (day in selectedOffDays) {
                        selectedOffDays - day
                    } else {
                        selectedOffDays + day
                    }
                },
                selectedTreatment = selectedTreatment,
                onSelectTreatment = { selectedTreatment = it },
                tempAgendaNote = tempAgendaNote,
                onTempAgendaNoteChange = { tempAgendaNote = it },
                tempAgendaEndDate = tempAgendaEndDate,
                onTempAgendaEndDateChange = { tempAgendaEndDate = it },
                expiredPreviousAgendaNote = expiredAgendaNote,
                onClearAgenda = {
                    tempAgendaNote = ""
                    tempAgendaEndDate = null
                },
                today = today
            )

            Button(
                onClick = { onSaveProfile(draftProfile) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extendedColors.idealAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("save_athlete_profile_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FitnessCenter,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (hasChanges) {
                        stringResource(R.string.action_save_athlete_profile)
                    } else {
                        stringResource(R.string.action_athlete_profile_saved)
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
