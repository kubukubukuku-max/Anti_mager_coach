package com.example

import com.example.model.AthleteProfile
import com.example.model.IndonesianDayOfWeek
import com.example.model.RoutineOffDayTreatment
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReminderNotificationTest {

    @Test
    fun resolveDailyReminderCopyReturnsStandardPromptOnRegularTrainingDay() {
        val monday = LocalDate.of(2026, 12, 7) // Monday
        val profile = AthleteProfile(
            routineOffDays = listOf(IndonesianDayOfWeek.THURSDAY),
            routineOffDayTreatment = RoutineOffDayTreatment.TOTAL_REST
        )

        val copy = NotificationHelper.resolveDailyReminderCopy(profile, today = monday)
        assertEquals(NotificationHelper.NOTIFICATION_TITLE, copy.title)
        assertEquals(NotificationHelper.NOTIFICATION_BODY, copy.body)
    }

    @Test
    fun resolveDailyReminderCopyReturnsRestMessageOnTotalRestOffDay() {
        val monday = LocalDate.of(2026, 12, 7) // Monday
        val profile = AthleteProfile(
            routineOffDays = listOf(IndonesianDayOfWeek.MONDAY),
            routineOffDayTreatment = RoutineOffDayTreatment.TOTAL_REST
        )

        val copy = NotificationHelper.resolveDailyReminderCopy(profile, today = monday)
        assertEquals(NotificationHelper.OFF_DAY_REST_TITLE, copy.title)
        assertEquals(NotificationHelper.OFF_DAY_REST_BODY, copy.body)
    }

    @Test
    fun resolveDailyReminderCopyReturnsMobilityMessageOnLightMobilityOffDay() {
        val thursday = LocalDate.of(2026, 12, 10) // Thursday
        val profile = AthleteProfile(
            routineOffDays = listOf(IndonesianDayOfWeek.THURSDAY),
            routineOffDayTreatment = RoutineOffDayTreatment.LIGHT_MOBILITY
        )

        val copy = NotificationHelper.resolveDailyReminderCopy(profile, today = thursday)
        assertEquals(NotificationHelper.OFF_DAY_MOBILITY_TITLE, copy.title)
        assertEquals(NotificationHelper.OFF_DAY_MOBILITY_BODY, copy.body)
    }
}
