package com.anto426.unisdk

import com.anto426.unisdk.api.AuthApi
import com.anto426.unisdk.api.CareerApi
import com.anto426.unisdk.api.ContentApi
import com.anto426.unisdk.api.DocumentsApi
import com.anto426.unisdk.api.ExamsApi
import com.anto426.unisdk.api.LibraryApi
import com.anto426.unisdk.api.ProfessorApi
import com.anto426.unisdk.api.ProfileApi
import com.anto426.unisdk.api.SurveysApi
import com.anto426.unisdk.api.TaxesApi
import com.anto426.unisdk.api.TransportApi
import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.client.DefaultUniClient
import com.anto426.unisdk.session.RegistrationAttestationProvider
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import io.ktor.client.HttpClient
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/**
 * Primary entry point for the university backend SDK.
 *
 * Groups all university services into focused domain APIs (`auth`, `career`, `exams`,
 * `taxes`, `surveys`, `profile`, `content`, `documents`, `professor`, `transport`, `library`).
 * Call [close] when disposing the client to release managed HTTP resources and in-memory sessions.
 */
interface UniClient {
    val auth: AuthApi
    val career: CareerApi
    val exams: ExamsApi
    val taxes: TaxesApi
    val surveys: SurveysApi
    val profile: ProfileApi
    val content: ContentApi
    val documents: DocumentsApi
    val professor: ProfessorApi
    val transport: TransportApi
    val library: LibraryApi

    /** Releases managed HTTP clients and invalidates all active in-memory sessions. */
    suspend fun close()
}

/**
 * Metadata describing the consuming client application.
 *
 * Used when registering connected-device metadata with the backend and for deterministic
 * per-installation device UUID scoping so separate apps or build variants do not collide.
 *
 * @property name Human-readable client name prefix (defaults to `"UniSdk"`).
 * @property version Installed client version reported in device metadata (falls back to the
 * wire protocol version when blank or omitted).
 * @property applicationId Stable application/bundle identifier used to scope the derived device UUID.
 * @property deviceNamespace Namespace prefix included in the deterministic device UUID derivation.
 */
data class UniClientInfo(
    val name: String = "UniSdk",
    val version: String? = null,
    val applicationId: String? = null,
    val deviceNamespace: String = "unisdk",
)

/**
 * Configurable service origins, wire protocol version, and host trust rules for [UniClient].
 *
 * Defaults target the production UniMol API v1 and Sebina OPAC infrastructure; callers can
 * override any origin (e.g. for staging environments, proxies, or other compatible deployments).
 */
data class UniEndpoints(
    val appOrigin: String = DEFAULT_APP_ORIGIN,
    val libraryBase: String = DEFAULT_LIBRARY_BASE,
    val courseCatalogueBase: String = DEFAULT_COURSE_CATALOGUE_BASE,
    val moodleBase: String = DEFAULT_MOODLE_BASE,
    val newsUploadsBase: String = DEFAULT_NEWS_UPLOADS_BASE,
    val newsSiteBase: String = DEFAULT_NEWS_SITE_BASE,
    val teacherBadgeBase: String = DEFAULT_TEACHER_BADGE_BASE,
    val protocolAppVersion: String = DEFAULT_PROTOCOL_APP_VERSION,
    val libraryLoginTimeoutMillis: Long = DEFAULT_LIBRARY_LOGIN_TIMEOUT_MILLIS,
    val trustedDomainSuffixes: Set<String> = DEFAULT_TRUSTED_DOMAIN_SUFFIXES,
    val trustedProfileImageHosts: Set<String> = DEFAULT_TRUSTED_PROFILE_IMAGE_HOSTS,
) {
    init {
        requireHttpUrl(appOrigin)
        requireHttpUrl(libraryBase)
        requireHttpUrl(courseCatalogueBase)
        requireHttpUrl(moodleBase)
        requireHttpUrl(newsUploadsBase)
        requireHttpUrl(newsSiteBase)
        requireHttpUrl(teacherBadgeBase)
        if (protocolAppVersion.isBlank()) {
            throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
        }
        if (libraryLoginTimeoutMillis <= 0L) {
            throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
        }
    }

    companion object {
        private fun requireHttpUrl(raw: String) {
            val trimmed = raw.trim()
            val parsed = runCatching { Url(trimmed) }.getOrNull()
            val validProtocol = parsed?.protocol == URLProtocol.HTTPS || parsed?.protocol == URLProtocol.HTTP
            if (trimmed.isEmpty() || parsed == null || !validProtocol || parsed.host.isBlank()) {
                throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
            }
        }
        const val DEFAULT_APP_ORIGIN = "https://app.unimol.it"
        const val DEFAULT_LIBRARY_BASE = "https://opac.regione.molise.it"
        const val DEFAULT_COURSE_CATALOGUE_BASE = "https://unimol.coursecatalogue.cineca.it"
        const val DEFAULT_MOODLE_BASE = "https://learn.unimol.it"
        const val DEFAULT_NEWS_UPLOADS_BASE = "https://apistrapi.unimol.it/uploads/"
        const val DEFAULT_NEWS_SITE_BASE = "https://www3.unimol.it/"
        const val DEFAULT_TEACHER_BADGE_BASE = "http://docenti.unimol.it"
        const val DEFAULT_PROTOCOL_APP_VERSION = "4.1.1"
        const val DEFAULT_LIBRARY_LOGIN_TIMEOUT_MILLIS = 90_000L
        val DEFAULT_TRUSTED_DOMAIN_SUFFIXES: Set<String> = setOf("unimol.it")
        val DEFAULT_TRUSTED_PROFILE_IMAGE_HOSTS: Set<String> = setOf(
            "app.unimol.it",
            "unimol.esse3.cineca.it",
        )
    }
}

/**
 * Configuration for creating a [UniClient] instance.
 *
 * All configuration is scoped to the created client instance; the SDK keeps no global mutable state.
 *
 * @property httpClient Optional custom Ktor [HttpClient] for API v1 requests. When provided,
 * the caller retains ownership of its lifecycle (it is not closed by [UniClient.close]).
 * @property attestationProvider Optional native attestation integration (Play Integrity / App Attest).
 * @property libraryHttpClientFactory Optional factory creating a fresh non-redirecting [HttpClient]
 * per Sebina library session. Each created client is owned and closed by the SDK.
 * @property onSessionTicketUpdated Optional callback invoked whenever Session Protocol v2 rotates
 * an active session's Bearer token, delivering the updated [UniSessionTicket] so callers can
 * persist it immediately before closing or switching sessions.
 * @property clientInfo Metadata describing the consuming application for device registration.
 * @property pushTokenProvider Optional callback supplying the current push notification token
 * (e.g. FCM/APNs) without making the SDK persist notification tokens.
 * @property endpoints Service origins and trust rules (defaults to production UniMol endpoints).
 * @property debugLogging Enables verbose debug logging for this client instance.
 */
class UniClientConfig(
    val httpClient: HttpClient? = null,
    val attestationProvider: RegistrationAttestationProvider? = null,
    val libraryHttpClientFactory: (() -> HttpClient)? = null,
    val onSessionTicketUpdated: (suspend (UniSession, UniSessionTicket) -> Unit)? = null,
    val clientInfo: UniClientInfo = UniClientInfo(),
    val pushTokenProvider: (() -> String?)? = null,
    val endpoints: UniEndpoints = UniEndpoints(),
    val debugLogging: Boolean = false,
)

/** Creates a [UniClient] using [config]. */
fun UniClient(config: UniClientConfig = UniClientConfig()): UniClient = DefaultUniClient(config)

/** Creates a [UniClient] configured with a native [attestationProvider]. */
fun UniClient(attestationProvider: RegistrationAttestationProvider): UniClient =
    DefaultUniClient(UniClientConfig(attestationProvider = attestationProvider))
