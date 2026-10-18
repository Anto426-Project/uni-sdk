package com.anto426.unisdk.platform

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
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

import com.anto426.unisdk.platform.*
import io.ktor.http.Url
import kotlin.test.*

class ProjectInfoTest {
    @Test
    fun bugReportIsAReviewableGitHubDraftWithOnlyTechnicalBuildMetadata() {
        val url = Url(ProjectInfo.bugReportUrl(AppInfo(
            versionName = "2.0-beta", versionCode = 200, platform = "android",
            applicationId = "private-installation-identifier", deviceModel = "private-device-name",
            modules = listOf(AppModuleInfo("uni-sdk", "1.0.0", "abcdef1234567890", true)),
        )))
        assertEquals("github.com", url.host)
        assertEquals("/Anto426-Project/uniapp/issues/new", url.encodedPath)
        val body = url.parameters["versions"]!!
        assertTrue(body.contains("2.0-beta (200)"))
        assertTrue(body.contains("uni-sdk: 1.0.0 (abcdef123456; local changes)"))
        assertFalse(body.contains("private-installation-identifier"))
        assertFalse(body.contains("private-device-name"))
        assertEquals("bug_report.yml", url.parameters["template"])
        assertEquals("Android", url.parameters["platform"])
    }
}
