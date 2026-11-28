package com.anto426.unisdk.api

import com.anto426.unisdk.model.CloudPreferencesSaveResult
import com.anto426.unisdk.model.CloudPreferencesSnapshot
import com.anto426.unisdk.model.CloudPreferencesUpdate
import com.anto426.unisdk.model.ConnectedDevice
import com.anto426.unisdk.model.StudentDetails
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession

interface ProfileApi {
    suspend fun loadStudentDetails(
        session: UniSession,
        credentials: UniCredentials,
    ): StudentDetails

    suspend fun loadProfileImage(
        session: UniSession,
        credentials: UniCredentials,
        source: String,
    ): ByteArray

    suspend fun loadConnectedDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ConnectedDevice>

    suspend fun disconnectDevice(
        session: UniSession,
        credentials: UniCredentials,
        deviceId: String,
    ): String

    suspend fun disconnectAllOtherDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): String

    suspend fun loadCloudPreferences(
        session: UniSession,
        credentials: UniCredentials,
    ): CloudPreferencesSnapshot

    suspend fun saveCloudPreferences(
        session: UniSession,
        credentials: UniCredentials,
        update: CloudPreferencesUpdate,
    ): CloudPreferencesSaveResult
}
