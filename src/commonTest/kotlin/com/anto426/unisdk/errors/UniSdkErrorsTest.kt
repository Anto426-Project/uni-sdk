package com.anto426.unisdk.errors

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class UniSdkErrorsTest {
    @Test
    fun codesAreUniqueAndCanBeResolvedWithoutDisplayText() {
        assertEquals(UniSdkErrorCode.entries.size, UniSdkErrorCode.entries.map { it.value }.toSet().size)
        assertEquals(UniSdkErrorCode.AUTH_INVALID_CREDENTIALS,
            UniSdkErrorCode.fromValue("UNI_AUTH_INVALID_CREDENTIALS"))
        assertNull(UniSdkErrorCode.fromValue("Credenziali non valide"))
        assertNull(UniSdkErrorCode.fromValue("UNI_FUTURE_UNKNOWN_ERROR"))
    }

    @Test
    fun untrustedRemoteMessagesCannotBecomeExceptionDisplayText() {
        val error = UniSdkException("Remote message containing private details")
        assertEquals(UniSdkErrorCode.REMOTE_REQUEST_FAILED, error.errorCode)
        assertEquals(error.errorCode.value, error.message)
    }

    @Test
    fun argumentFailuresKeepTheirCatchContractAndCode() {
        val original = IllegalArgumentException(UniSdkErrorCode.SESSION_TICKET_EMPTY.value)
        val error = assertFailsWith<UniSdkArgumentException> { sdkCall { throw original } }
        assertEquals(UniSdkErrorCode.SESSION_TICKET_EMPTY, error.errorCode)
        assertSame(original, error.cause)
    }

    @Test
    fun malformedResponsesHaveAStableCodeAndKeepTheDiagnosticCause() {
        val original = SerializationException("Malformed response")
        val error = assertFailsWith<UniSdkArgumentException> { sdkCall { throw original } }
        assertEquals(UniSdkErrorCode.RESPONSE_INVALID, error.errorCode)
        assertSame(original, error.cause)
    }

    @Test
    fun cancellationAndExistingTypedFailuresArePreserved() {
        val cancellation = CancellationException("Cancelled by caller")
        assertSame(cancellation, assertFailsWith<CancellationException> { sdkCall { throw cancellation } })
        val failure = UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_UNVERIFIED)
        assertSame(failure, assertFailsWith<UniSdkException> { sdkCall { throw failure } })
    }
}
