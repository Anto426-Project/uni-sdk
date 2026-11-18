# UniSdk

Pure Kotlin Multiplatform (KMP) SDK for UniApp & Cineca API client communication.

## Features
- **Cineca Esse3 API Client**: Authentication, Careers, Exam rounds, Bookings, Taxes, Profile, Didactics, Surveys.
- **UniApp Backend Communication**: Updates, Dynamic routes, News, Transport.
- **Cross-Platform**: Android & iOS support via Ktor HTTP Client.
- **Zero UI Dependencies**: Fully decoupled from Compose UI and Android view hierarchy.

Login/registration, backend errors and academic routing follow the official UniMol
3.8.6 protocol. See [Backend protocol and migration decisions](docs/backend-protocol.md)
for service IDs, attestation integration and validation limits.

## Platforms
- Android (JVM 21 / Min SDK 29)
- iOS (Arm64, Simulator Arm64)

Bug reports use public GitHub issue drafts via `ProjectInfo.bugReportUrl()`; the SDK does not upload reports or logs.

## Build indipendente e consumo dei binari

Questo repository compila e pubblica lo SDK autonomamente; UniApp non include i suoi sorgenti.
La toolchain usa il Gradle Wrapper del repository e richiede JDK 21, Kotlin 2.4.21 e AGP 9.5.1 (Android API 37).
Ktor 3.6.1, Serialization 1.13.0, Coroutines 1.11.0 e Datetime 0.8.0
sono allineati al catalogo di UniApp.
La versione Maven della pubblicazione è `2.0.<github.run_number>`, oppure il valore esplicito
passato con `-PsdkVersion=<versione>`. Una Release già pubblicata non viene sovrascritta.

Verifica locale e pubblicazione nel solo repository Maven di staging:

```sh
./gradlew -PsdkVersion=2.0.0-local :testAndroidHostTest :publishAllPublicationsToStagingRepository
```

Il pacchetto contiene Android AAR, metadati Maven/KMP e KLIB per iOS arm64 e simulator arm64.
Il collegamento del framework e i test sul simulatore richiedono macOS/Xcode.
Dopo la pubblicazione di una nuova Release, il progetto consumatore deve aggiornare esplicitamente
la versione della dipendenza; le modifiche ai sorgenti locali non cambiano i binari già pubblicati.

### Badge e immagini dei biglietti

`StudentDetails.badgeQrValue` conserva il valore esplicito delle API; quando assente usa i campi accademici separati del profilo nel formato del badge ufficiale `matricola|cognome|nome|corso`. Non ricava nomi dal testo visualizzato e non produce codici con dati mancanti.

`TransportService.loadTransportTicketImage(session, booking.ticketUrl)` scarica i byte originali con la sessione trasporti. Supporta immagini PNG/JPEG/GIF/WebP dirette e pagine HTML con una sola immagine, anche incorporata in base64. Verifica origine HTTPS e reindirizzamenti e limita la risposta a 3 MiB. Pagine di login, formati diversi e pagine con più immagini sono segnalati come errore. Salvataggio e lettura dei codici spettano al consumatore; l'SDK non espone cookie o SID.

La lista delle prenotazioni viene pubblicata solo se ogni risposta e pagina del portale ha una struttura valida e il conteggio è coerente. Errori HTTP, JSON non valido, righe incomplete o paginazione interrotta causano un errore di caricamento: il consumatore può così mantenere l'ultima lista cifrata invece di scambiarli per una lista vuota. `parseTransportTravelDate` estrae la data effettiva anche quando il portale antepone il giorno della settimana.

## Codici di errore

Tutti i codici pubblici sono dichiarati in
[`UniSdkErrors.kt`](src/commonMain/kotlin/com/anto426/unisdk/errors/UniSdkErrors.kt).
`UniSdkErrorCode.value` è un identificatore stabile, per esempio
`UNI_AUTH_INVALID_CREDENTIALS`. I messaggi localizzati appartengono all'app.

Le eccezioni implementano `UniSdkFailure` e mantengono i contratti di catch
`IllegalStateException` / `IllegalArgumentException`. Il campo `errorCode` consente
al chiamante di gestire gli errori senza interpretare frasi. `httpStatus` conserva
lo stato HTTP quando disponibile; `cause` conserva la causa diagnostica.
`uniSdkErrorCode()` riconosce anche i codici delle validazioni.

Le operazioni pubbliche normalizzano errori di rete e risposta. Le cancellazioni
del chiamante vengono propagate senza conversione e le eccezioni di sessione
conservano il loro tipo. I testi delle risposte di errore del portale non diventano
messaggi da mostrare all'utente. Le risorse `backend_*` esistenti restano compatibili,
ma le risorse di errore restituiscono il codice invece del testo.
