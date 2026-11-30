# Backend protocol: UniMol 4.1.1

The protocol was checked against the Android APK extracted on 30 November 2026
(package `it.unimol.app.studenti`, version `4.1.1`, version code `40101`). The
source of truth for routing, wire headers, authentication and request/response
schemas is the official client's bundled API catalogue and call sites. HTTP
tests use `MockEngine` fixture responses; no personal account was used for
authenticated verification.

## Wire protocol v2 & transport headers

All calls target `https://app.unimol.it/api/v1/...` and send the v2 wire headers:

- `X-Session-Protocol: 2`
- `X-App-Version: 4.1.1`
- `X-App-Platform: android` (or `ios`)
- `Authorization: Bearer <token>` on every authenticated endpoint (`token` is
  never duplicated in the JSON body).

Every v1 response is wrapped in a `{"data": ...}` envelope that is validated
and unwrapped before domain parsing. Empty arrays are valid results; missing or
null envelopes and malformed responses raise explicit errors rather than
returning empty lists.

Legacy `/3_0/api/*.php`, `sincronizza.php`, `getSession.php`, `loginCheck.php`,
`sync.faufas.it`, direct Cineca `e3rest/api` routes and `trasporti.unimol.it`
HTML scraping have been removed.

## Registration, attestation & automatic token renewal

1. `POST /api/v1/sessione/attestazione/challenge` with `{"purpose":"registration"}`
   returns `{"data": {"verification_enabled": ..., "challenge": ..., "challenge_id": ...}}`.
2. `POST /api/v1/sessione/registra` receives `{"payload_json": "<json>"}` containing
   `user`, `pass`, `matricola`, `cds_id`, `dip_id`, and `tokenNotifiche` (plus
   `attestation` when verification is enabled). The server returns
   `{"data": {"profilo": {..., "token": "...", "ttl": ...}}}` or
   `{"data": {"carriere": [...]}}` for multi-career selection.
3. No fallback to unwrapped login or `loginCheck.php` exists. A profile must
   carry a session token before it is considered authenticated.

`RegistrationAttestationProvider` (in `com.anto426.unisdk.session`) remains an
optional native integration supplied via `UniClientConfig` when constructing
`UniClient`. Without a provider,
enabled verification raises `UNI_AUTH_ATTESTATION_REQUIRED` before credentials
are sent. Provider errors raise `UNI_AUTH_ATTESTATION_FAILED`, invalid challenge
replies raise `UNI_AUTH_CHALLENGE_INVALID`, and unknown registration refusals
raise `UNI_AUTH_REGISTRATION_FAILED`. Credentials and native tokens must not be
logged or persisted by a provider.

### Session renewal (`rinnovaSessione`)

- Proactive renewal: when the remaining lifetime of the current token is
  `<= min(3600s, ttl / 4)`, the engine renews it before sending the request.
- Reactive renewal: when any authenticated v1 endpoint responds with HTTP `401`
  and `error == "TOKEN_EXPIRED"` (or `codice == -14`), the engine acquires a
  single-flight lock, calls `POST /api/v1/sessione/rinnovaSessione` with
  `{"token": "<old>", "pass": "<password>"}` (no `Authorization` header),
  verifies the returned `data.username` matches the active user, updates the
  active token and `ttl` in memory and in `SessionVault`, and retries the
  original request once with the new Bearer token.

## Endpoint catalogue (`/api/v1`)

### Session & profile

| Endpoint | Request body | Purpose |
|---|---|---|
| `POST /sessione/attestazione/challenge` | `{"purpose":"registration"}` | Registration attestation challenge |
| `POST /sessione/registra` | `{"payload_json": "...", "attestation"?: ...}` | Login & career registration |
| `POST /sessione/rinnovaSessione` | `{"token", "pass"}` | Single-flight token renewal |
| `POST /sessione/dispositivi` | `{}` | Session validation & connected devices (`id`, `local`) |
| `POST /sessione/disconnetti` | `{}` or `{"device_id"}` | Logout current or remote device |
| `POST /sessione/aggiornaDeviceInfo` | device metadata | Update connected device metadata |
| `POST /sessione/aggiornaTokenNotifiche` | `{"tokenNotifiche"}` | Register push notification token |
| `POST /profilo/fototessera` | `{}` | Official ID photo |

### Career, exams, taxes & surveys

| Endpoint | Request body | Purpose |
|---|---|---|
| `POST /carriera/medie` | `{}` | Averages (`arithmeticAverage`, `weightedAverage`, `degreeBase`) |
| `POST /carriera/libretto` | `{}` | Academic record (normalized camelCase, boolean `lode`, `examDate`) |
| `POST /carriera/ordinamenti` | `{}` | Credit requirements (`maxCfu`) |
| `POST /carriera/piani` | `{}` | Study-plan metadata |
| `POST /carriera/pianoCompleto` | `{"piano_id"}` | Complete study plan |
| `POST /carriera/syllabus` | `{"adsce_id"}` | Course syllabus (`contents`, `educationalObjectives`, `bookSuggested`) |
| `POST /carriera/docentiInsegnamento` | `{"aaOffId", "cdsOffId", "adCod"}` | Teaching staff |
| `POST /carriera/tasse` | `{}` | Taxes & payment status (with `invoiceId`, `academicYear`, `debitDate`, `paymentDate`) |
| `POST /tasse/dettaglio` | `{"invoiceId"}` | Tax invoice detail, PagoPA notice/QR data & line items |
| `POST /tasse/quietanza` | `{"invoiceId", "lang"}` | Trusted PDF receipt download URL |
| `POST /carriera/questionari` | `{}` | Survey completion status |
| `POST /esami/appelliDisponibili` | `{"q"}` | Available exam rounds (default `APPELLI_PRENOTABILI_E_FUTURI`) |
| `POST /esami/prenotazioni` | `{}` | Enriched booked exam rounds (no N+1 detail calls) |
| `POST /esami/prenotaAppello` | `{"ad_id", "app_id", "adsce_id", "cds_id"}` | Book exam round |
| `POST /esami/cancellaPrenotazione` | `{"ad_id", "app_id", "adsce_id", "cds_id"?}` | Cancel confirmed reservation |
| `POST /esami/dettaglioAppello` | `{"cds_id", "ad_id", "app_id"}` | Exam round students & committee |
| `POST /esami/corsoMoodle` | `{"code", "academicYear"?, "unitCode"?}` | Resolve Moodle course URLs and search fallback |
| `POST /questionari/elenco` | `{}` | Native survey list |
| `POST /questionari/compilazione` | `{"azione": "inizia"\|"pagine"\|"conferma", ...}` | Native survey compilation |

### Content, attendance, professor & transport

| Endpoint | Request body | Purpose |
|---|---|---|
| `POST /contenuti/news` | `{}` | Unified news feed |
| `POST /contenuti/rubrica` | `{}` | University directory |
| `POST /documenti/elenco` | `{"limit", "offset", "sort", "q"?}` | Full-text search of university documents |
| `POST /presenze/presenzeUtente` | `{}` | Attendance history |
| `POST /presenze/getLocation` | `{}` | Campus geofence locations |
| `POST /presenze/registraPresenza` | `{"code", "hash", "locationVerified", "posizione"?: ...}` | Register attendance |
| `POST /docente/appelli` | `{}` | Professor active exam rounds |
| `POST /docente/archivioAppelli` | `{}` | Professor archived exam rounds |
| `POST /docente/insegnamenti` | `{}` | Professor teachings |
| `POST /docente/tesi` | `{}` | Thesis students |
| `POST /docente/verbali` | `{}` | Exam reports |
| `POST /trasporti/trasporti` | `{"azione": "riepilogo"\|"calendario"\|"prenota"\|"cancella"\|"abbonamento"\|"requisiti"\|"invia"\|"annulla"\|"notifiche"\|"notifica_posto", ...}` | Full native UniMol transport API |
| `POST /trasporti/moduloAbbonamento` | `{"abbonamento_id"}` | Trusted transport subscription PDF URL |

For transport bookings, `client.transport` (`TransportApi`) reuses the active
`UniSession` Bearer token directly without a separate transport session.
Tickets no longer expose portal image URLs: `TransportBooking.number` holds the
`codice` string used to render a local Code 128 barcode.

## Error semantics

| Backend signal | Stable SDK code |
|---|---|
| HTTP `401` + `TOKEN_EXPIRED` / `-14` | Automatic renewal via `/sessione/rinnovaSessione` + 1 retry |
| `SESSION_INVALID`, `-9` (legacy `-2`) | `UNI_SESSION_INVALID` |
| `PASSWORD_INVALID`, `-8` | `UNI_PASSWORD_INVALID` |
| HTTP `426` / `APP_UPDATE_REQUIRED` | `UNI_APP_AVAILABILITY_UPDATE_REQUIRED` |
| HTTP `429` / `TOO_MANY_ATTEMPTS`, `-3` | `UNI_TOO_MANY_ATTEMPTS` |
| `CINECA_UNAVAILABLE`, `-12`/`-13` | `UNI_CINECA_UNAVAILABLE` |
| `APP_BACKEND_UNAVAILABLE` | `UNI_APP_BACKEND_UNAVAILABLE` |
| Generic backend HTTP `5xx` | Relevant backend/service unavailable code |
| HTTP `403` without explicit auth error | `UNI_REQUEST_FORBIDDEN` |

Known error names and numeric codes are inspected on response envelopes even
when HTTP status is `200`. Exception messages remain stable SDK error codes so
remote text never leaks directly to user-facing strings.

## Verification and remaining limits

The Android host test suite covers:
- Registration challenge/envelope flow, attestation binding and multi-career selection
- Session Protocol v2 headers, Bearer token stripping, reactive `401 TOKEN_EXPIRED`
  and proactive TTL renewal via `/sessione/rinnovaSessione`
- HTTP `426 APP_UPDATE_REQUIRED`, `429 TOO_MANY_ATTEMPTS`, HTTP-200 errors and outages
- Career, study plan, syllabus, exam booking/cancellation, taxes and native surveys
- Content (news/contacts), attendance, professor routes, connected devices and badge QR
- Native transport v1 (`riepilogo`, `prenota`, `cancella`) and ticket-image error contract

An authenticated end-to-end check against a real account is still recommended
before publishing a production release. iOS native tests require macOS/Xcode.
