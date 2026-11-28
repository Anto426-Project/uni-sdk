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
import com.anto426.unisdk.api.UpdatesApi
import com.anto426.unisdk.internal.client.DefaultUniClient
import com.anto426.unisdk.session.RegistrationAttestationProvider
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import io.ktor.client.HttpClient

/**
 * Primary entry point for the UniMol SDK.
 *
 * Groups all university services into focused domain APIs (`auth`, `career`, `exams`,
 * `taxes`, `surveys`, `profile`, `content`, `professor`, `transport`, `library`, `updates`).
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
    val updates: UpdatesApi

    /** Releases managed HTTP clients and invalidates all active in-memory sessions. */
    suspend fun close()
}

/**
 * Configuration for creating a [UniClient] instance.
 *
 * @property httpClient Optional custom Ktor [HttpClient] for UniMol v1 requests. When provided,
 * the caller retains ownership of its lifecycle (it is not closed by [UniClient.close]).
 * @property attestationProvider Optional native attestation integration (Play Integrity / App Attest).
 * @property libraryHttpClientFactory Optional factory creating a fresh non-redirecting [HttpClient]
 * per Sebina library session. Each created client is owned and closed by the SDK.
 * @property onSessionTicketUpdated Optional callback invoked whenever Session Protocol v2 rotates
 * an active session's Bearer token, delivering the updated [UniSessionTicket] so callers can
 * persist it immediately before closing or switching sessions.
 */
class UniClientConfig(
    val httpClient: HttpClient? = null,
    val attestationProvider: RegistrationAttestationProvider? = null,
    val libraryHttpClientFactory: (() -> HttpClient)? = null,
    val onSessionTicketUpdated: (suspend (UniSession, UniSessionTicket) -> Unit)? = null,
)

/** Creates a [UniClient] using [config]. */
fun UniClient(config: UniClientConfig = UniClientConfig()): UniClient = DefaultUniClient(config)

/** Creates a [UniClient] configured with a native [attestationProvider]. */
fun UniClient(attestationProvider: RegistrationAttestationProvider): UniClient =
    DefaultUniClient(UniClientConfig(attestationProvider = attestationProvider))
