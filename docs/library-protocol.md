# Biblioteca BiblioUniMol

`com.anto426.unisdk.library.RemoteLibraryService` è un adattatore Kotlin Multiplatform per il portale SebinaYOU del Molise. Usa Ktor su Android, desktop e iOS; non ha dipendenze UI e non esegue il JavaScript ricevuto dal server.

Il client predefinito usa la **stessa factory di piattaforma** `createDefaultBackendHttpClient` del backend, senza duplicare TLS, cookie e timeout. La factory mantiene il comportamento esistente per gli altri servizi; il modulo biblioteca richiede soltanto `followRedirects = false` per validare i redirect CAS prima di seguirli. L'origine è definita nel catalogo comune `ApiConfig.libraryBase`.

**Stato: sperimentale.** Il protocollo anonimo è verificato su risposte reali del 18 ottobre 2026. Nella stessa data sono state confrontate nel browser autenticato le strutture dei movimenti, dei moduli e del calendario di Pesche. Il login nativo sul dispositivo continua a richiedere verifica: il browser accede, mentre la richiesta CAS dell'app va in timeout con le stesse credenziali. I test HTTP dell'SDK usano un server simulato. Una modifica ai form o al protocollo Sebina può richiedere un aggiornamento dell'adattatore.

## Operazioni distinte

- Ricerca di un libro, disponibilità della copia, preparazione e invio della richiesta di prestito/prenotazione.
- Consultazione dei movimenti personali e annullamento/rinnovo quando il portale offre l'azione.
- Lettura delle tipologie di risorsa, sedi/proprietari, risorse e calendari.
- Prenotazione e annullamento delle fasce per accesso alle sale studio e ritiro dei libri.

La richiesta di un libro non prenota automaticamente il ritiro. Come indicano le [FAQ Unimol](https://www3.unimol.it/biblioteche/faq), anche il ritiro richiede una prenotazione separata. I nomi e gli identificativi delle tipologie, delle risorse e delle fasce provengono dall'account corrente: non sono codificati nello SDK. Solo le risorse esposte dal portale sono supportate; non tutte le sale di Ateneo sono prenotabili con Sebina.

## Utilizzo

```kotlin
val library: LibraryService = RemoteLibraryService()
val session = library.openSession(credentials) // UniCredentials fornito dall'app
try {
    val context = library.loadBookingContext(session)
    // Mostrare context.types e lasciare scegliere all'utente sala studio o ritiro.
    val type = context.types.first { it.id == selectedTypeId }
    val selection = library.loadResourceSelection(session, context, type.id)
    val resources = if (selectedOwnerId != null) {
        library.loadResourcesForOwner(session, selectedOwnerId)
    } else selection.resources
    val resource = resources.first { it.id == selectedResourceId }
    val calendar = library.loadCalendar(session, context, resource.id, fromDate, toDate)
    // Mostrare calendar.slots; i riferimenti interni sono legati a questo calendario.
    val result = library.bookResource(session, calendar, selectedSlots, note)
    if (result.confirmed) {
        val updated = library.loadBookingContext(session)
        // Mostrare updated.bookings. Non riusare context come stato aggiornato.
    } else {
        // result.serverCode è l'esito remoto; ricaricare disponibilità e selezione.
    }
} finally {
    library.closeSession(session)
    library.close()
}
```

`openGuestSession()` consente ricerca e schede senza credenziali; le operazioni personali richiedono `openSession()`. Le credenziali di Ateneo servono per un login CAS separato: token e ticket Esse3 non sono inviati al portale biblioteca.

Per i libri:

```kotlin
val book = library.loadBook(session, documentId)
// L'utente sceglie un'azione offerta da book.actions per una specifica copia.
val draft = library.prepareBookRequest(session, selectedAction) // solo locale, nessuna scrittura
// Mostrare draft.description prima della conferma dell'utente.
val submission = library.confirmBookRequest(session, draft) // note attualmente non supportate
// submission.requiresVerification è sempre true nella prima implementazione.
// L'app deve rileggere loadBookMovements e verificare la richiesta registrata;
// una risposta HTML alla scrittura da sola non viene dichiarata una conferma.
val movements = library.loadBookMovements(session)
```

`S.d101K` può registrare immediatamente la richiesta oppure restituire un modulo che richiede `S.d101`: entrambi vengono chiamati soltanto da `confirmBookRequest`, dopo la conferma dell'utente. La preparazione è locale. Le note devono essere vuote perché il percorso immediato non le accetta. Le risposte HTML non forniscono un esito strutturato verificabile: `LibraryBookSubmission` rappresenta un invio da controllare nei movimenti, senza un flag di successo. Per le risorse il client ufficiale riconosce esplicitamente `d197d == 1` come conferma. Una risposta falsa alla cancellazione è un errore `LIBRARY_BOOKING_REJECTED`.

## Sessioni, concorrenza e ritentativi

Ogni sessione possiede un client HTTP e cookie isolati. `LibrarySession` è una capacità opaca, legata all'istanza che l'ha creata e non esportabile; `closeSession()` chiude localmente il client. Non invia logout ad altre sessioni CAS del browser. `close()` invalida tutte le sessioni dell'istanza e rilascia i client. L'SDK non persiste credenziali, cookie o cronologia e non invia log del portale.

`RemoteLibraryService` ha un ciclo di vita indipendente da `RemoteUniBackendService`: l'app deve chiudere entrambi al logout. La chiusura della sola sessione Esse3 non chiude automaticamente la sessione biblioteca. La separazione evita di inoltrare token, attestazioni e credenziali del backend universitario a un'origine diversa.

Le operazioni su una sessione sono serializzate. Un nuovo calendario sostituisce quello precedente per quella sessione. Un draft di richiesta e un calendario sono utilizzabili per un solo invio; sono consumati anche se il server risponde con un rifiuto, la rete va in timeout o il chiamante cancella l'operazione durante l'invio. Rileggere lo stato prima di un nuovo tentativo: il portale non espone un identificatore di idempotenza verificato.

`loadCalendarPage()` carica un'altra pagina e invalida il calendario precedente. Non mantiene selezioni tra pagine: l'app deve mostrare le fasce della pagina corrente. Il parametro `deviceAddresses` è richiesto solo per le fasce che espongono `requiresDeviceAddress`; non viene ricavato automaticamente dal dispositivo.

Un `clientFactory` personalizzato deve creare un **nuovo** client per ogni sessione, con cookie isolati e redirect automatici disabilitati. Il servizio lo chiuderà. Il client predefinito mantiene la verifica TLS della piattaforma, controlla ogni redirect e limita le risposte a 2 MiB.

## Errori e limiti attuali

I codici `UniSdkErrorCode.LIBRARY_*` seguono il catalogo stabile esistente. `sdkCall` mantiene le cancellazioni del chiamante e normalizza gli errori di rete. Non convertire `LIBRARY_RESPONSE_INVALID` in una lista vuota: il consumatore può conservare l'ultimo stato valido. Anche HTTP 200 può contenere la richiesta di login; viene riconosciuta e restituita come `LIBRARY_SESSION_EXPIRED`.

- Login: sono necessari contesto `jglo`, ticket CAS freschi e verifica della pagina autenticata. I messaggi HTML non vengono interpretati come prova di credenziali errate; l'errore è `LIBRARY_LOGIN_UNVERIFIED` quando il successo non è verificabile.
- Liste personali/calendario: supportati gli elenchi `li.movimento` osservati nel pannello autenticato e le tabelle precedenti. Il calendario esclude le opzioni vuote con valore `-1` e riporta la data anche nelle fasce successive dello stesso giorno; strutture sconosciute falliscono esplicitamente.
- La paginazione delle liste personali non è ancora ricostruita. I controlli di pagina riconosciuti causano errore invece di restituire un elenco parziale. La paginazione del catalogo e del calendario è supportata.
- Le azioni `S.d101K` sono supportate. Varianti per fascicoli, richieste via email, kit con campi aggiuntivi e prestito interbibliotecario non sono dichiarate supportate. Le azioni non comprese non vengono costruite dall'ISBN o indovinate.
- La conferma dei libri restituisce un invio da verificare. Un rinnovo è confermato solo con il codice esplicito `bnu.0`; esiti non riconosciuti diventano `LIBRARY_BOOKING_UNVERIFIED`.
- Il modulo non espone HTML grezzo, metodi DWR o cookie al consumatore. `description` contiene solo testo estratto e può includere il contenuto della pagina, utile per presentare un riepilogo; non è una struttura bibliografica completa.
- Nessun test iOS è eseguibile sull'host Windows. Il codice condiviso e i metadati KMP sono verificati; il client Darwin usa lo stesso contratto di configurazione e richiede collaudo su macOS/iOS.

## Protocollo verificato

Le chiamate usano `POST /SebinaOpac/dwr/call/plaincall/{service}.{method}.dwr`, corpo `text/plain`, cookie e header `jglo` derivato dalla pagina. Il decoder legge esclusivamente dichiarazioni di oggetti/array, riferimenti, letterali e callback DWR. Non accetta funzioni, costruttori, cicli o script aggiuntivi.

Contratti primari: [interfaccia A](https://opac.regione.molise.it/SebinaOpac/dwr/interface/A.js), [interfaccia S](https://opac.regione.molise.it/SebinaOpac/dwr/interface/S.js), [Dashboard](https://opac.regione.molise.it/SebinaOpac/sebinayou/js/sy/4.05.Dashboard.js), [c.js](https://opac.regione.molise.it/SebinaOpac/sebinayou/c.js), [Verbs](https://opac.regione.molise.it/SebinaOpac/sebinayou/js/sy/1.02.Verbs.js).

## Verifica

`LibraryProtocolTest` decodifica tre risposte anonime reali e verifica anche rifiuto di script, serializzazione e strutture sconosciute. `LibraryHttpTest` verifica il contratto HTTP usando MockEngine; le risposte personali simulate sono dichiarate come tali nei test.

```powershell
./gradlew.bat :desktopTest :testAndroidHostTest :compileCommonMainKotlinMetadata

# Controllo facoltativo sul sito reale: solo letture anonime, nessuna prenotazione.
$env:UNISDK_LIBRARY_LIVE_SMOKE = '1'
./gradlew.bat :desktopTest --tests '*LibraryLiveSmokeTest'
Remove-Item Env:UNISDK_LIBRARY_LIVE_SMOKE
```

Il collaudo con un account abilitato deve verificare login, pannelli personali, tipologie/risorse, calendario, creazione e annullamento su casi scelti dall'utente. Non aggiungere credenziali o risposte con dati personali alle fixture del repository.
