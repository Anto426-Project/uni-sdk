package com.anto426.unisdk.model

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExamRoundChronologyTest {
    @Test
    fun parsesAndOrdersItalianExamDates() {
        val first = round("05/09/2026 09:30")
        val second = round("12/09/2026 08:00")

        assertTrue(first.examDateTimeOrNull()!! < second.examDateTimeOrNull()!!)
        assertEquals(9, first.examDateTimeOrNull()?.hour)
        assertEquals(30, first.examDateTimeOrNull()?.minute)
    }

    @Test
    fun onlyDatesBeforeTodayAreHistorical() {
        val today = LocalDate(2026, 9, 5)

        assertTrue(round("04/09/2026 23:00").isPastExamRound(today))
        assertFalse(round("05/09/2026 08:00").isPastExamRound(today))
        assertFalse(round("06/09/2026 08:00").isPastExamRound(today))
    }

    private fun round(dateTime: String) =
        ExamRound(
            courseName = "Analisi",
            dateTime = dateTime,
            room = "Aula 1",
            availableSlots = 20,
            open = true,
        )
}
