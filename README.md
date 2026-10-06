# UniSdk

[![License](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE)

Pure Kotlin Multiplatform (KMP) SDK for UniApp & Cineca API client communication.

## Features
- **Cineca Esse3 API Client**: Authentication, Careers, Exam rounds, Bookings, Taxes, Profile, Didactics, Surveys.
- **UniApp Backend Communication**: Updates, Dynamic routes, News, Transport.
- **Cross-Platform**: Android & iOS support via Ktor HTTP Client.
- **Zero UI Dependencies**: Fully decoupled from Compose UI and Android view hierarchy.

## Platforms
- Android (JVM 21 / Min SDK 24)
- iOS (Arm64, Simulator Arm64)

Bug reports use public GitHub issue drafts via `ProjectInfo.bugReportUrl()`; the SDK does not upload reports or logs.

## Build indipendente e consumo dei binari

Questo repository compila e pubblica lo SDK autonomamente; UniApp non include i suoi sorgenti.
La toolchain richiede JDK 21, Gradle 9.7.1, Kotlin 2.4.20 e AGP 9.4.0 (Android API 37).
La versione Maven della pubblicazione è `1.0.<github.run_number>`, oppure il valore esplicito
passato con `-PsdkVersion=<versione>`. Una Release già pubblicata non viene sovrascritta.

Verifica locale e pubblicazione nel solo repository Maven di staging:

```sh
./gradlew -PsdkVersion=1.0.0-local :testAndroidHostTest :publishAllPublicationsToStagingRepository
```

Il pacchetto contiene Android AAR, metadati Maven/KMP e KLIB per iOS arm64 e simulator arm64.
Il collegamento del framework e i test sul simulatore richiedono macOS/Xcode.
Dopo la pubblicazione di una nuova Release, il progetto consumatore deve aggiornare esplicitamente
la versione della dipendenza; le modifiche ai sorgenti locali non cambiano i binari già pubblicati.

### Badge e immagini dei biglietti

`StudentDetailsData.badgeQrValue` conserva il valore esplicito delle API; quando assente usa i campi accademici separati del profilo nel formato del badge ufficiale `matricola|cognome|nome|corso`. Non ricava nomi dal testo visualizzato e non produce codici con dati mancanti.

`TransportService.loadTransportTicketImage(session, booking.ticketUrl)` scarica i byte originali con la sessione trasporti. Supporta immagini PNG/JPEG/GIF/WebP dirette e pagine HTML con una sola immagine, anche incorporata in base64. Verifica origine HTTPS e reindirizzamenti e limita la risposta a 3 MiB. Pagine di login, formati diversi e pagine con più immagini sono segnalati come errore. Salvataggio e lettura dei codici spettano al consumatore; l'SDK non espone cookie o SID.

La lista delle prenotazioni viene pubblicata solo se ogni risposta e pagina del portale ha una struttura valida e il conteggio è coerente. Errori HTTP, JSON non valido, righe incomplete o paginazione interrotta causano un errore di caricamento: il consumatore può così mantenere l'ultima lista cifrata invece di scambiarli per una lista vuota. `parseTransportTravelDate` estrae la data effettiva anche quando il portale antepone il giorno della settimana.

## Licenza

Questo SDK è distribuito con licenza [Apache-2.0](LICENSE).
Copyright 2026 Anto426. Le attribuzioni sono riportate in [NOTICE](NOTICE).

I metadati Maven dichiarano la licenza Apache-2.0. Ogni pubblicazione comprende
un archivio con classifier `licenses`; il pacchetto della Release include `LICENSE`,
`NOTICE` e le eventuali licenze di terze parti, con i relativi SHA-256 in `sdk-info.json`.
