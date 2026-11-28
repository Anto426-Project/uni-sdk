package com.anto426.unisdk.errors

import com.anto426.unisdk.internal.logging.AppLog
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/** Stable failure catalogue. Display text belongs to the consuming application. */
enum class UniSdkErrorCode {
    ACCOUNT_INVALID,
    ACCOUNT_NOT_AVAILABLE,
    ANA_ID_MISSING,
    APP_BACKEND_UNAVAILABLE,
    APP_AVAILABILITY_BLOCKED_POLICY,
    APP_AVAILABILITY_DISABLED_REMOTE_FLAG,
    APP_AVAILABILITY_POLICY_UNREACHABLE,
    APP_AVAILABILITY_UPDATE_REQUIRED,
    ATTENDANCE_LOCATION_TOO_FAR,
    ATTENDANCE_QR_REQUIRED,
    ATTENDANCE_REGISTER_FAILED,
    ATTENDANCE_REGISTER_NETWORK_ERROR,
    AUTH_INVALID_CREDENTIALS,
    AUTH_ATTESTATION_REQUIRED,
    AUTH_ATTESTATION_FAILED,
    AUTH_CHALLENGE_INVALID,
    AUTH_REGISTRATION_FAILED,
    BUG_REPORT_DESCRIPTION_TOO_LONG,
    BUG_REPORT_DESCRIPTION_TOO_SHORT,
    BUG_REPORT_FAILED,
    BUG_REPORT_SUBMIT_FAILED,
    BUG_REPORT_TITLE_REQUIRED,
    BUG_REPORT_TITLE_TOO_LONG,
    CINECA_REQUEST_FAILED,
    CINECA_UNAVAILABLE,
    CONTENT_NOT_AVAILABLE,
    COURSE_SYLLABUS_NOT_AVAILABLE,
    DEVICE_OPERATION_FAILED,
    DEVICE_TOKEN_INVALID,
    ERROR_NOT_AVAILABLE,
    EXAM_BOOKING_CDS_ID_MISSING,
    EXAM_BOOKING_COURSE_ID_MISSING,
    EXAM_BOOKING_ERROR,
    EXAM_BOOKING_ROUND_ID_MISSING,
    EXAM_BOOKING_UNAVAILABLE,
    EXAM_CANCEL_UNAVAILABLE,
    FEATURE_LOAD_TIMEOUT,
    INVALID_ARGUMENT,
    LIBRARY_ACTION_INVALID,
    LIBRARY_BOOKING_REJECTED,
    LIBRARY_BOOKING_UNVERIFIED,
    LIBRARY_LOGIN_UNVERIFIED,
    LIBRARY_REQUEST_FAILED,
    LIBRARY_RESPONSE_INVALID,
    LIBRARY_SERVICE_UNAVAILABLE,
    LIBRARY_SESSION_EXPIRED,
    LIBRARY_SESSION_INVALID,
    LOCATION_INVALID,
    LOGIN_FAILED_HTTP,
    MAT_ID_MISSING,
    NETWORK_HTTP_ERROR,
    NETWORK_REQUEST_FAILED,
    NETWORK_TIMEOUT,
    PASSWORD_MISSING,
    PASSWORD_INVALID,
    PROFESSOR_PROFILE_REQUIRED,
    PROFILE_IMAGE_CONTENT_TYPE_INVALID,
    PROFILE_IMAGE_DATA_URI_UNSUPPORTED,
    PROFILE_IMAGE_EMPTY,
    PROFILE_IMAGE_HOST_UNTRUSTED,
    PROFILE_IMAGE_HTTPS_REQUIRED,
    PROFILE_IMAGE_REQUEST_FAILED,
    PROFILE_IMAGE_SOURCE_MISSING,
    PROFILE_IMAGE_TOO_LARGE,
    REMOTE_REQUEST_FAILED,
    RESPONSE_INVALID,
    REQUEST_FORBIDDEN,
    SERVICE_UNAVAILABLE,
    SESSION_CONTAINS_CREDENTIALS,
    SESSION_CONTAINS_PASSWORD,
    SESSION_EXPIRED_LOGIN_AGAIN,
    SESSION_INVALID,
    SESSION_NOT_AVAILABLE,
    SESSION_TICKET_CONTAINS_PASSWORD,
    SESSION_TICKET_CONTAINS_USERNAME,
    SESSION_TICKET_EMPTY,
    SESSION_TICKET_INVALID,
    SESSION_TICKET_TOO_LARGE,
    SURVEY_ADCOD_INVALID,
    SURVEY_COURSE_ID_INVALID,
    SURVEY_EMPTY_PAYLOAD,
    SURVEY_PAGE_NOT_FOUND,
    SURVEY_REQUEST_FAILED,
    SURVEY_STUDENT_ID_MISSING,
    SYNC_ERROR,
    TICKET_DATA_URI_UNSUPPORTED,
    TICKET_DOWNLOAD_FAILED,
    TICKET_IMAGE_AMBIGUOUS,
    TICKET_IMAGE_DOWNLOAD_UNSUPPORTED,
    TICKET_IMAGE_FORMAT_INVALID,
    TICKET_IMAGE_INVALID,
    TICKET_IMAGE_SIZE_INVALID,
    TICKET_IMAGE_SOURCE_MISSING,
    TICKET_IMAGE_TOO_LARGE,
    TICKET_IMAGE_URL_UNTRUSTED,
    TICKET_REDIRECT_LIMIT_EXCEEDED,
    TICKET_REDIRECT_LOCATION_MISSING,
    TOKEN_MISSING,
    TOKEN_SESSION_NOT_AVAILABLE,
    TOO_MANY_ATTEMPTS,
    TRANSPORT_BOOKING_ALREADY_EXISTS,
    TRANSPORT_BOOKING_ALREADY_EXISTS_ROUNDTRIP,
    TRANSPORT_BOOKING_COUNT_INCONSISTENT,
    TRANSPORT_BOOKING_COUNT_INVALID,
    TRANSPORT_BOOKING_DATE_INVALID,
    TRANSPORT_BOOKING_DELETE_FAILED,
    TRANSPORT_BOOKING_DELETE_NETWORK_ERROR,
    TRANSPORT_BOOKING_DELETE_UNSUCCESSFUL,
    TRANSPORT_BOOKING_DIRECTION_INVALID,
    TRANSPORT_BOOKING_EMPTY_NAME,
    TRANSPORT_BOOKING_ERROR_HTTP,
    TRANSPORT_BOOKING_ID_INVALID,
    TRANSPORT_BOOKING_INVALID_DATE,
    TRANSPORT_BOOKING_LIST_MISSING,
    TRANSPORT_BOOKING_NOT_FOUND,
    TRANSPORT_BOOKING_PAGES_OVERLAP,
    TRANSPORT_BOOKING_PAGE_LIMIT_EXCEEDED,
    TRANSPORT_BOOKING_PAGINATION_INCOMPLETE,
    TRANSPORT_BOOKING_REQUEST_REJECTED,
    TRANSPORT_BOOKING_RESPONSE_INVALID,
    TRANSPORT_BOOKING_ROUTE_CODE_INVALID,
    TRANSPORT_BOOKING_ROUTE_IID_UNRESOLVED,
    TRANSPORT_BOOKING_ROUTE_MISSING,
    TRANSPORT_BOOKING_ROWS_MISSING,
    TRANSPORT_BOOKING_ROW_INCOMPLETE,
    TRANSPORT_BOOKING_ROW_INVALID,
    TRANSPORT_BOOKING_UNSUCCESSFUL,
    TRANSPORT_BOOKING_UNSUCCESSFUL_GENERIC,
    TRANSPORT_BOOKING_UNVERIFIED,
    TRANSPORT_DATE_FORMAT_INVALID,
    TRANSPORT_DISCOVERY_INCOMPLETE,
    TRANSPORT_DRAFT_LOAD_FAILED,
    TRANSPORT_LOGIN_FAILED,
    TRANSPORT_LOGIN_SESSION_UNVERIFIED,
    TRANSPORT_PROTOCOL_STATE_INVALID,
    TRANSPORT_REQUEST_PARAMETERS_MISSING,
    TRANSPORT_ROUTE_SELECTION_FAILED,
    TRANSPORT_SESSION_EMPTY,
    TRANSPORT_SESSION_EXPIRED_LOGIN_AGAIN,
    TRANSPORT_SESSION_EXPIRED_RETRY,
    TRANSPORT_SESSION_INVALID,
    TRANSPORT_SESSION_NOT_AVAILABLE,
    TRANSPORT_SID_NOT_AVAILABLE,
    TRANSPORT_STOPS_NOT_FOUND,
    TRANSPORT_STUDENT_ID_NOT_AVAILABLE,
    TRANSPORT_TICKET_EXPIRED,
    TRANSPORT_USERNAME_NOT_AVAILABLE,
    UPDATE_CINECA_ERROR,
    UPDATE_SURVEY_PROXY_ERROR,
    USERNAME_MISSING,
    ;

    val value: String get() = "UNI_" + name

    companion object {
        fun fromValue(value: String?): UniSdkErrorCode? =
            entries.firstOrNull { it.value == value }
    }
}

interface UniSdkFailure {
    val errorCode: UniSdkErrorCode
}

open class UniSdkException(
    override val errorCode: UniSdkErrorCode,
    cause: Throwable? = null,
    val httpStatus: Int? = null,
) : IllegalStateException(errorCode.value, cause), UniSdkFailure {
    constructor(value: String?, cause: Throwable? = null) :
        this(UniSdkErrorCode.fromValue(value) ?: UniSdkErrorCode.REMOTE_REQUEST_FAILED, cause)
}

open class UniSdkArgumentException(
    override val errorCode: UniSdkErrorCode,
    cause: Throwable? = null,
) : IllegalArgumentException(errorCode.value, cause), UniSdkFailure {
    constructor(value: String?, cause: Throwable? = null) :
        this(UniSdkErrorCode.fromValue(value) ?: UniSdkErrorCode.INVALID_ARGUMENT, cause)
}

class UniSdkUnsupportedException(
    override val errorCode: UniSdkErrorCode,
) : UnsupportedOperationException(errorCode.value), UniSdkFailure {
    constructor(value: String?) :
        this(UniSdkErrorCode.fromValue(value) ?: UniSdkErrorCode.REMOTE_REQUEST_FAILED)
}

fun Throwable.uniSdkErrorCode(): UniSdkErrorCode? =
    (this as? UniSdkFailure)?.errorCode ?: UniSdkErrorCode.fromValue(message)

/** Keep cancellation intact and normalize errors escaping a public SDK operation. */
internal inline fun <T> sdkCall(block: () -> T): T = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    if (error is UniSdkFailure) {
        AppLog.w(
            "SdkCall",
            "sdk failure",
            mapOf(
                "code" to error.errorCode.name,
                "httpStatus" to (error as? UniSdkException)?.httpStatus,
                "cause" to error.cause?.let { it::class.simpleName },
            ),
        )
        throw error
    }
    val code = error.uniSdkErrorCode() ?: when (error) {
        is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException -> UniSdkErrorCode.NETWORK_TIMEOUT
        is ResponseException -> UniSdkErrorCode.NETWORK_HTTP_ERROR
        is SerializationException -> UniSdkErrorCode.RESPONSE_INVALID
        is kotlinx.io.IOException -> UniSdkErrorCode.NETWORK_REQUEST_FAILED
        is IllegalArgumentException -> UniSdkErrorCode.INVALID_ARGUMENT
        else -> UniSdkErrorCode.REMOTE_REQUEST_FAILED
    }
    val status = (error as? ResponseException)?.response?.status?.value
    AppLog.w(
        "SdkCall",
        "mapped failure",
        mapOf(
            "code" to code.name,
            "httpStatus" to status,
            "exception" to error::class.simpleName,
        ),
    )
    if (error is IllegalArgumentException) throw UniSdkArgumentException(code, error)
    throw UniSdkException(code, error, status)
}
