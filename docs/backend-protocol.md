# Backend protocol: UniMol 3.8.6

The protocol was checked against the Android APK extracted on 16 October 2026
(package `it.unimol.app.studenti`, version code `30806`). The source of truth for
routing and request fields is the official client's bundled service catalogue and
its actual call sites. HTTP tests use fixture responses; no personal account was
used for authenticated verification.

## Registration and authentication

Registration now uses:

1. `POST /3_0/api/attestation/challenge.php` with `{"purpose":"registration"}`.
2. `POST /3_0/api/registra.php` with `payload_json`, a JSON string containing
   `user`, `pass`, `matricola`, `cds_id`, `dip_id` and `tokenNotifiche`.
3. If verification is enabled, an `attestation` object bound to that exact payload
   and challenge is also required. If disabled, the `payload_json` envelope is
   still sent. A missing/malformed verification flag is an error, not permission
   to skip verification.

The server returned `verification_enabled: false` for the unauthenticated
registration and chat challenge probes on 16 October 2026 at 09:42 Europe/Rome.
This observation is not cached or assumed by the SDK: every registration reads
the flag from the server. The SDK does not fall back to an unwrapped login or to
`loginCheck.php` if registration is rejected. A profile must include a session
token before it can be considered authenticated; career selection remains a
separate result, including when the server has not activated the chosen career.

`RegistrationAttestationProvider` is an optional native integration supplied to
`RemoteUniBackendService` (or its engine). It receives the serialized payload,
challenge, challenge ID and the base64url SHA-256 request hash with no padding.
It returns an Android integrity token or an iOS key ID/assertion. Native key
registration and platform integration belong to the provider. The backend must
accept the consuming app's identity; installing a provider does not make UniApp
the official UniMol app. The SDK does not ship an attestation bypass or a native
Play Integrity/App Attest implementation.

Without a provider, enabled verification raises `UNI_AUTH_ATTESTATION_REQUIRED`
before credentials are sent to `registra.php`. Provider errors raise
`UNI_AUTH_ATTESTATION_FAILED`. Invalid challenge replies raise
`UNI_AUTH_CHALLENGE_INVALID`. Unknown registration refusals use
`UNI_AUTH_REGISTRATION_FAILED`, preserving known backend error codes rather than
assuming HTTP 400/401/403 always means a wrong password. Credentials and native
tokens must not be logged or persisted by a provider.

## Academic routing decision

Known academic services now use `sincronizza.php` with `token`, `uuid`,
`id_servizio`, `pass` and `params`. The proxy's `data` envelope is validated and
removed before existing academic parsers run. Empty arrays are valid results;
missing/null data and malformed responses are not silently converted to empty
lists. JSON-encoded object/array data is also supported.

| Remote ID | Service | Request params |
|---|---|---|
| 1001 | Available exam rounds | `matId`, `q` |
| 1003 | Exam reservations | `matId` |
| 1004 | Reserved exam detail | `cdsId`, `adId`, `appId` |
| 1100 | Taxes | `persId` |
| 1101 | Averages | `matId` |
| 1102 | Academic record | `matId` |
| 1103 | Syllabus/course detail | `matId`, `adsceId` |
| 1104 | Teaching staff | `aaOffId`, `cdsOffId`, `adCod` |
| 1108 | Study-plan metadata | `stuId`, optional `statoPiano`, `order` |
| 1109 | Complete study plan | `stuId`, `pianoId` |
| 1111 | Credit requirements | `cdsId` |
| 1112 | Student badge | `stuId` |
| 1113 | Survey status | no explicit params; identity from active session |

The default exam query is `APPELLI_PRENOTABILI_E_FUTURI`; study-plan metadata
defaults to `order=-pianoId`. Only the fields allowed by that service's catalogue
entry are forwarded. The offers endpoint (1110) stays a direct Cineca GET,
matching the official app. Unknown endpoints fail locally instead of selecting
an unverified direct route.

IDs 2001/2002/2003 represent client-side aggregations, not remote fallback
services. Available/booked exam aggregation now uses 1001/1003 and 1004 for
confirmed booking details. As in the official app, only reservations with state
`F` are considered confirmed. Missing states/IDs fail loading rather than
publishing a misleading empty booking list. Cancellation requires a matching,
currently confirmed server reservation and uses its IDs; it does not guess an
activity ID from another ID or fall back to stale display data after a refusal.

There is deliberately no automatic direct-Cineca fallback on proxy failure.
Such a fallback would hide session/password errors, create inconsistent snapshots
and make service availability look like a successful empty result. Direct
Cineca access could be a separate explicit integration in the future, after
independent contract and lifecycle validation. This change does not claim those
public Cineca endpoints were removed; it aligns the SDK's default path with the
observed official client.

## Error semantics

| Backend signal | Stable SDK code |
|---|---|
| `SESSION_INVALID`, -9 (legacy -2) | `UNI_SESSION_INVALID` |
| `PASSWORD_INVALID`, -8 | `UNI_PASSWORD_INVALID` |
| `CINECA_UNAVAILABLE`, -12/-13 | `UNI_CINECA_UNAVAILABLE` |
| `APP_BACKEND_UNAVAILABLE` | `UNI_APP_BACKEND_UNAVAILABLE` |
| Generic backend HTTP 5xx | the relevant backend/service unavailable code |
| Authenticated HTTP 401 | session invalid; Basic-auth Cineca/proxy uses password invalid |
| HTTP 403 without an explicit auth error | `UNI_REQUEST_FORBIDDEN` |

Known error names and numeric codes are checked even when HTTP status is 200.
The mapper inspects response envelopes, not arbitrary academic rows or free-form
remote display messages. The exception message remains the stable SDK code;
remote text containing private details is not used as user-facing exception text.

Session validation returns reauthentication-required only for explicit session or
password invalidity. Outages, forbidden requests and ambiguous session replies
remain errors instead of invalidating the session. Cancellation and service/auth
failures propagate through optional academic enrichment. A successful login may
still proceed when optional photo/device metadata is unavailable; cancellation
and explicit authentication failures remain intact there as well. Consumers
should add localized handling for the new stable codes.

## Verification and remaining limits

The Android host and desktop test suites cover the challenge/envelope flow,
native provider binding, malformed/required attestation, multi-career selection,
all thirteen proxy routes, direct offers, response unwrapping, booking states,
safe cancellation, taxes parsing, HTTP-200 errors, outages and cancellation.

An authenticated end-to-end check is still needed against a real account before
publishing a release, especially to confirm real proxy response variants for
every academic function. iOS native tests require macOS/Xcode. No native
attestation provider, installed UniApp update, release publication or changes to
the reminders/chat features are included in this change.
