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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CareerSessionKeyTest {
    @Test
    fun studentKeyUsesEnrollmentIdentifiersInsteadOfProfessorFallback() {
        val first =
            buildCareerSessionKey(
                matricola = "12345",
                matId = "77",
                stuId = "20",
                cdsId = "10",
                degreeName = "Informatica",
            )
        val second =
            buildCareerSessionKey(
                matricola = "54321",
                matId = "88",
                stuId = "20",
                cdsId = "11",
                degreeName = "Informatica",
            )

        assertEquals("12345|77|20|10", first)
        assertNotEquals(first, second)
    }

    @Test
    fun professorKeyRemainsSeparatedFromStudentCareers() {
        val key =
            buildCareerSessionKey(
                teacherId = "42",
                dipId = "7",
                careerType = CareerType.PROFESSOR,
                degreeName = "Docenza",
            )

        assertEquals("professor|42|7", key)
        assertEquals(
            key,
            buildCareerSessionKey(
                teacherId = "42", dipId = "7", careerType = CareerType.PROFESSOR,
                degreeName = "Insegnamento", departmentName = "Dipartimento rinominato",
            ),
        )
        assertNotEquals(
            key,
            buildCareerSessionKey(
                teacherId = "42", dipId = "8", careerType = CareerType.PROFESSOR,
                degreeName = "Docenza",
            ),
        )
    }
}
