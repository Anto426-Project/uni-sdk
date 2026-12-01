# UniSdk

Pure Kotlin Multiplatform (KMP) SDK for university API v1 (Session Protocol v2) & Sebina OPAC library communication.

## Architettura e punti di accesso

L'SDK espone un unico entry point modulare `UniClient` nel pacchetto radice `com.anto426.unisdk`, privo di stato globale mutabile:

```kotlin
val client: UniClient = UniClient(
    UniClientConfig(
        clientInfo = UniClientInfo(
            name = "MyApp",
            version = "1.0.0",
            applicationId = "com.example.myapp",
        ),
        pushTokenProvider = { currentPushToken() },       // opzionale
        attestationProvider = myAttestationProvider,      // opzionale
        endpoints = UniEndpoints(),                       // opzionale, default produzione UniMol
        debugLogging = false,                             // opzionale
    )
)
```

I domini sono separati in interfacce dedicate (`com.anto426.unisdk.api`):

| Proprietà `UniClient` | Interfaccia | Responsabilità |
|---|---|---|
| `client.auth` | `AuthApi` | Login, selezione carriera, resume/validazione/revoca/export ticket sessione |
| `client.career` | `CareerApi` | Libretto, medie, piano di studi, syllabus, statistiche esami, corsi Moodle |
| `client.exams` | `ExamsApi` | Appelli disponibili, prenotazioni, iscrizione e cancellazione |
| `client.taxes` | `TaxesApi` | Situazione tasse, dettaglio fattura/PagoPA, quietanza PDF |
| `client.surveys` | `SurveysApi` | Questionari nativi v1 (elenco, pagine, invio) |
| `client.profile` | `ProfileApi` | Dettagli studente, badge QR, foto profilo, dispositivi connessi |
| `client.content` | `ContentApi` | News, rubrica di ateneo, presenze e registrazione QR |
| `client.documents` | `DocumentsApi` | Ricerca full-text nei documenti di ateneo (`/api/v1/documenti/elenco`) |
| `client.professor` | `ProfessorApi` | Dashboard docente, appelli, insegnamenti, tesisti, verbali |
| `client.transport` | `TransportApi` | Trasporti nativi v1: navette, calendario posti, abbonamenti/PDF, domanda, avvisi e notifiche |
| `client.library` | `LibraryApi` | Catalogo Sebina OPAC, prestiti e prenotazione risorse |

### Struttura dei pacchetti pubblici

- `com.anto426.unisdk` — `UniClient`, `UniClientConfig`, `UniClientInfo`, `UniEndpoints`, factory `UniClient(...)`
- `com.anto426.unisdk.api` — Interfacce per dominio (`AuthApi`, `CareerApi`, `ExamsApi`, `TaxesApi`, `SurveysApi`, `ProfileApi`, `ContentApi`, `DocumentsApi`, `ProfessorApi`, `TransportApi`, `LibraryApi`)
- `com.anto426.unisdk.session` — `UniCredentials`, `UniSession`, `UniSessionTicket`, `UniUserProfile`, `UniCareerProfile`, `AuthenticationResult`, `SessionResumeResult`, `RegistrationAttestationProvider`, `LibrarySession`
- `com.anto426.unisdk.model` — Modelli di dominio e utility pure (inclusi trasporti e biblioteca)
- `com.anto426.unisdk.errors` — `UniSdkErrorCode`, `UniSdkFailure`, eccezioni tipizzate

Login, gestione errori, routing accademico, questionari e trasporti seguono il protocollo `/api/v1` (Session Protocol v2, autenticazione Bearer con rinnovo automatico del token). Vedi [Backend protocol and migration decisions](docs/backend-protocol.md) e [Library protocol](docs/library-protocol.md).

## Platforms
- Android (JVM 21 / Min SDK 29)
- iOS (Arm64, Simulator Arm64)

## Build indipendente e consumo dei binari

Questo repository compila e pubblica l'SDK autonomamente come libreria standalone.
La toolchain usa il Gradle Wrapper del repository e richiede JDK 21, Kotlin 2.4.21 e AGP 9.5.1 (Android API 37).
La versione Maven della pubblicazione è `2.0.<github.run_number>`, oppure il valore esplicito passato con `-PsdkVersion=<versione>`. Una Release già pubblicata non viene sovrascritta.

Verifica locale e pubblicazione nel solo repository Maven di staging:

```sh
./gradlew -PsdkVersion=3.0.0-local :testAndroidHostTest :publishAllPublicationsToStagingRepository
```

Il pacchetto contiene Android AAR, metadati Maven/KMP e KLIB per iOS arm64 e simulator arm64.
Il collegamento del framework e i test sul simulatore richiedono macOS/Xcode.
Dopo la pubblicazione di una nuova Release, il progetto consumatore deve aggiornare esplicitamente la versione della dipendenza; le modifiche ai sorgenti locali non cambiano i binari già pubblicati.

### Badge e trasporti (API v1)

`StudentDetails.badgeQrValue` conserva il valore esplicito delle API; quando assente usa i campi accademici separati del profilo nel formato del badge ufficiale `matricola|cognome|nome|corso`. Non ricava nomi dal testo visualizzato e non produce codici con dati mancanti.

I trasporti usano l'endpoint nativo `POST /api/v1/trasporti/trasporti` attraverso `client.transport` usando direttamente la `UniSession` Bearer dello studente (nessuna sessione separata e nessuno scraping HTML del portale). Il biglietto espone il codice (`TransportBooking.number`) per il rendering locale del barcode Code 128. `parseTransportTravelDate` estrae la data effettiva anche quando il testo antepone il giorno della settimana.

## Codici di errore

Tutti i codici pubblici sono dichiarati in [`UniSdkErrors.kt`](src/commonMain/kotlin/com/anto426/unisdk/errors/UniSdkErrors.kt).
`UniSdkErrorCode.value` è un identificatore stabile, per esempio `UNI_AUTH_INVALID_CREDENTIALS`. I messaggi localizzati appartengono all'applicazione consumatrice.

Le eccezioni implementano `UniSdkFailure` e mantengono i contratti di catch `IllegalStateException` / `IllegalArgumentException`. Il campo `errorCode` consente al chiamante di gestire gli errori senza interpretare frasi. `httpStatus` conserva lo stato HTTP quando disponibile; `cause` conserva la causa diagnostica. `uniSdkErrorCode()` riconosce anche i codici delle validazioni.

Le operazioni pubbliche normalizzano errori di rete e risposta. Le cancellazioni del chiamante vengono propagate senza conversione e le eccezioni di sessione conservano il loro tipo. I testi delle risposte di errore del portale non diventano messaggi da mostrare all'utente.
