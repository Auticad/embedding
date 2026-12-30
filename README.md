<div align="center">

# EMBEDDING

**Capire e misurare una pipeline RAG completa, in locale: carichi i documenti, li trasformi in vettori, li interroghi con un chatbot che cita le fonti e li esplori in una mappa 3D.**

[![CI](https://github.com/Auticad/embedding/actions/workflows/ci.yml/badge.svg)](https://github.com/Auticad/embedding/actions/workflows/ci.yml)
[![Licenza: MIT](https://img.shields.io/badge/licenza-MIT-e6a817.svg)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-5382a1)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6db33f)
![React 19](https://img.shields.io/badge/React-19-149eca)
![PostgreSQL + pgvector](https://img.shields.io/badge/PostgreSQL-pgvector-336791)

[Sito e guide](https://auticad.github.io/embedding/) · [Avvio rapido](#avvio-rapido) · [Architettura](#architettura) · [Stato delle verifiche](#stato-delle-verifiche)

<img src="docs/img/05-mappa-3d.gif" alt="Mappa 3D dei chunk: selezione di un punto, collegamenti con i passaggi simili e testo del passaggio sotto la mappa" width="760">

</div>

---

## In breve

EMBEDDING è un'applicazione **didattica** per chi vuole vedere cosa succede dentro un sistema RAG (*Retrieval-Augmented Generation*) invece di usarlo come una scatola nera. Ogni passaggio è visibile e misurabile: l'anteprima del costo prima di elaborare un file, la pipeline in diretta, i passaggi che il chatbot ha usato per rispondere, la posizione di ogni frammento di testo nello spazio dei significati.

È pensata per **uso personale in locale**: tutto gira in Docker, le porte sono pubblicate solo su `127.0.0.1`, gli utenti sono due (`admin` e `user`) e non c'è nessuna fonte esterna al web. Non è un prodotto pronto per la produzione (vedi [limiti](#limiti-noti)).

## Cosa fa

| | |
|---|---|
| **Caricamento con anteprima** | PDF, HTML e DOCX in italiano. Prima di elaborare mostra chunk, token stimati e **costo stimato** dell'embedding; solo dopo la conferma parte la pipeline. |
| **Pipeline in diretta** | Lettura, divisione in chunk (500 token, 80 di sovrapposizione), embedding e indicizzazione, con avanzamento in streaming (SSE). |
| **Chat con citazioni** | Risposte in **Markdown** (elenchi, tabelle, codice) che citano i passaggi con pulsanti numerati [1], [2]: un clic apre la fonte. Il modello può usare strumenti di **sola lettura** (cerca, elenca documenti, mostra la struttura, confronta due documenti). |
| **Mappa 3D dei chunk** | Ogni punto è un chunk, colorato per documento; i collegamenti uniscono i più simili. Passaggio del mouse per evidenziare i vicini, clic per aprire la fonte, che compare **sotto la mappa** a tutta larghezza. Indicatore di orientamento X/Y/Z che ruota con la scena. |
| **Mappa per significato** *(sperimentale)* | Scegli tu gli assi con due frasi come poli («cucina» ⟷ «astronomia»): la posizione di un chunk dice a quale polo è più vicino. Diciotto esempi spiegati e avvisi su assi correlati e poli troppo simili. |
| **Due indici vettoriali** | PostgreSQL con **pgvector** (fonte di verità, indice HNSW coseno) e **Qdrant** come indice secondario selezionabile, per confrontarli. |
| **Misura** | Benchmark di richiamo e latenza al variare di `ef_search`; valutazione del recupero con domande e documento atteso (Hit@1, Hit@3, Hit@k, MRR). |
| **Sicurezza di base** | Sessione a cookie con CSRF, controllo di accesso *dentro* la query vettoriale, limiti di frequenza, password come Docker secrets, chiavi API dalle variabili d'ambiente. |

## Screenshot

<table>
  <tr>
    <td width="50%"><a href="docs/img/01-documenti.png"><img src="docs/img/01-documenti.png" alt="Elenco dei documenti caricati"></a><br><sub><b>Documenti</b> — elenco, stato e numero di chunk</sub></td>
    <td width="50%"><a href="docs/img/02-anteprima.png"><img src="docs/img/02-anteprima.png" alt="Anteprima prima dell'elaborazione"></a><br><sub><b>Anteprima</b> — chunk, token e costo stimato prima di elaborare</sub></td>
  </tr>
  <tr>
    <td><a href="docs/img/03-pipeline.png"><img src="docs/img/03-pipeline.png" alt="Pipeline di elaborazione in diretta"></a><br><sub><b>Pipeline in diretta</b> — avanzamento in streaming</sub></td>
    <td><a href="docs/img/04-chat.png"><img src="docs/img/04-chat.png" alt="Chat con risposta in Markdown e fonti"></a><br><sub><b>Chat</b> — risposta in Markdown con citazioni cliccabili</sub></td>
  </tr>
  <tr>
    <td><a href="docs/img/06-mappa-significato.png"><img src="docs/img/06-mappa-significato.png" alt="Mappa per significato con tre assi"></a><br><sub><b>Mappa per significato</b> — assi definiti da poli in testo libero</sub></td>
    <td><a href="docs/img/07-admin.png"><img src="docs/img/07-admin.png" alt="Pannello di amministrazione"></a><br><sub><b>Admin</b> — indice vettoriale, benchmark e valutazione</sub></td>
  </tr>
</table>

> Gli screenshot usano sei documenti d'esempio scritti per il progetto (cucina, astronomia, storia di Roma, orto, musica, fotografia) e la **modalità demo** senza chiave OpenAI: le risposte del chatbot sono estratti dei passaggi e la qualità del recupero non è rappresentativa.

## Architettura

```mermaid
flowchart LR
    U([Browser]) -->|HTTP, SSE| N[nginx]
    N --> F[Front-end<br/>React + Tabler + three.js]
    N -->|/api| B[Backend<br/>Spring Boot + Spring AI]
    B --> P[(PostgreSQL 17<br/>pgvector)]
    B -.indice secondario.-> Q[(Qdrant)]
    B -->|embedding, chat| O{{OpenAI<br/>oppure modalità demo}}
    A[pgAdmin] --> P
```

**Pipeline di caricamento**

```mermaid
flowchart LR
    A[File] --> B[Anteprima<br/>chunk, token, costo]
    B -->|conferma| C[Lettura e<br/>divisione in chunk]
    C --> D[Embedding<br/>1536 dimensioni]
    D --> E[(pgvector)]
    D -.-> F[(Qdrant)]
```

**Domanda in chat**

```mermaid
sequenceDiagram
    participant U as Utente
    participant B as Backend
    participant V as pgvector
    participant M as Modello
    U->>B: domanda
    B->>M: embedding della domanda
    B->>V: ricerca per similarità, solo i documenti dell'utente
    V-->>B: passaggi più vicini
    B->>M: istruzioni + passaggi numerati + domanda
    M-->>B: risposta in Markdown con citazioni [n] (e strumenti di sola lettura)
    B-->>U: risposta in streaming, poi card con le fonti
```

Dettagli, schema del database e motivazioni delle scelte sono nelle [guide](https://auticad.github.io/embedding/) (cartella [`docs/`](docs/)).

### Stack

| Livello | Tecnologie |
|---|---|
| Backend | Java 21, Spring Boot 4.2, Spring AI 2.1, Flyway, Jackson 3 |
| Dati | PostgreSQL 17 + pgvector (`vector(1536)`, HNSW coseno), Qdrant 1.15 |
| Front-end | React 19, TypeScript, Vite, Tabler (tema chiaro), three.js con `@react-three/fiber` e `d3-force-3d`, `react-markdown` |
| Modelli | OpenAI (embedding `text-embedding-3-small`, chat configurabile) oppure modalità demo locale |
| Infrastruttura | Docker Compose, nginx, pgAdmin, Docker secrets |
| Test | JUnit 5 end-to-end su HTTP reale con PostgreSQL + pgvector (Testcontainers o database locale) |

## Avvio rapido

**Requisiti:** Docker con Compose. Facoltativo: una chiave API OpenAI.

**Windows (PowerShell, Docker Desktop):**

```powershell
git clone https://github.com/Auticad/embedding.git
cd embedding
# facoltativo: imposta la variabile d'ambiente OPENAI_API_KEY; senza, usa la modalità demo (vedi sotto)
.\scripts\init-secrets.ps1            # crea la cartella secrets\ (esclusa da Git)
docker compose up -d --build
```

**Linux / macOS:**

```bash
git clone https://github.com/Auticad/embedding.git
cd embedding
./scripts/init-secrets.sh
# facoltativo: imposta la variabile d'ambiente OPENAI_API_KEY prima del prossimo comando
docker compose up -d --build
```

Poi apri **http://localhost:3000**. Le password di `admin` e `user` sono nei file `secrets/admin_password` e `secrets/user_password`.

| Servizio | Indirizzo |
|---|---|
| Applicazione | http://localhost:3000 |
| pgAdmin | http://localhost:5050 (utente `admin@example.com`, password in `secrets/pgadmin_password`) |
| Qdrant | http://localhost:6333/dashboard |

### Modalità demo (senza chiave OpenAI)

Copia `.env.example` in `.env` e attiva:

```env
APP_AI_MODE=fake
SPRING_PROFILES_ACTIVE=fake
```

Embedding e risposte diventano locali e lessicali: interfaccia, pipeline e mappe funzionano, ma **la qualità del recupero non è rappresentativa**. Serve per provare l'app senza costi.

### Configurazione

| Variabile (`.env`) | Default | Significato |
|---|---|---|
| `APP_AI_MODE` | `openai` | `openai` oppure `fake` (demo) |
| `SPRING_PROFILES_ACTIVE` | vuoto | con `fake` attiva il profilo demo |
| `APP_CHAT_PROVIDER` | `openai` | `openai` oppure `anthropic`: chi risponde in chat. Gli embedding restano OpenAI (o locali in modalità demo), perché Anthropic non offre un modello di embedding |
| `ANTHROPIC_CHAT_MODEL` | `claude-haiku-5-5` | modello Claude usato per la chat con `APP_CHAT_PROVIDER=anthropic` |
| `OPENAI_CHAT_MODEL` | `gpt-6.1-terra` | modello usato per la chat |
| `OPENAI_REASONING_EFFORT` | `none` | livello di ragionamento inviato al modello; con `gpt-6.1-terra` serve `none` perché la chat usa gli strumenti su `/chat/completions` |
| `FRONTEND_PORT` | `3000` | porta dell'applicazione |
| `PGADMIN_PORT` | `5050` | porta di pgAdmin |
| `QDRANT_PORT` | `6333` | porta di Qdrant |

Le password (`db_password`, `admin_password`, `user_password`, `pgadmin_password`) stanno in `secrets/`, mai in `.env` né nel database. Le chiavi API si leggono dalle variabili d'ambiente `OPENAI_API_KEY` e `APP_ANTHROPIC_API_KEY`.

## Come si usa

1. **Documenti** → carica un file: vedi l'anteprima con chunk, token e costo stimato, poi *Conferma ed elabora*.
2. **Chat** → fai una domanda: la risposta cita i passaggi; clic su un numero per aprire la fonte.
3. **Mappa 3D** → esplora i chunk; passa il mouse su un punto per vedere i vicini, clicca per leggere il passaggio sotto la mappa.
4. **Mappa per significato** → scegli un esempio dal menu o scrivi i tuoi poli, poi *Calcola la mappa*.
5. **Admin** → confronta pgvector e Qdrant, lancia il benchmark e la valutazione del recupero.

## Test

```bash
# con PostgreSQL + pgvector locale (variabili PGHOST, PGPORT, PGUSER, PGPASSWORD)
bash scripts/test-local.sh

# oppure, con Docker, Testcontainers avvia da solo pgvector
cd backend && mvn test

# front-end
cd frontend && npm ci && npx tsc --noEmit && npm run build
```

La suite ha **16 test**: 3 unitari sul chunking, 1 sul formato delle risposte, 2 sul parsing dei DOCX e 10 end-to-end su HTTP reale (sicurezza, anteprima e ingestione, chat con citazioni, isolamento tra utenti, mappa 3D, valutazione del recupero, mappa per significato, Qdrant non raggiungibile, cancellazione, benchmark). I test presuppongono Qdrant spento e fissano da soli un indirizzo senza servizio: il risultato non cambia se lo stack Docker è acceso sul computer. La CI li esegue a ogni push.

## Struttura del repository

| Percorso | Contenuto |
|---|---|
| `backend/` | API Spring Boot, migrazioni Flyway, test |
| `frontend/` | applicazione React, `nginx.conf`, Dockerfile |
| `infra/` | configurazione di pgAdmin e nginx |
| `scripts/` | generazione dei segreti, test locali, pubblicazione su GitHub |
| `docs/` | sito GitHub Pages: landing page, guide tecniche HTML e immagini |
| `.github/` | CI, pubblicazione di Pages, template per issue e pull request |

## Documentazione

Le guide, in italiano, sono su **[auticad.github.io/embedding](https://auticad.github.io/embedding/)** e in [`docs/`](docs/):

0. Piano e decisioni · 1. Architettura e database · 2. Backend, ingestione e chat · 3. Front-end Tabler · 4. Qdrant, benchmark e valutazione · 5. Docker, avvio e verifiche · 6. Mappa per significato · 7. Pubblicazione su GitHub

## Stato delle verifiche

**Verificato:** compilazione, test automatici, ingestione, chat in modalità demo, mappa 3D, mappa per significato (nel funzionamento), benchmark e valutazione su pgvector con embedding della demo; avvio con Docker Compose su Windows con Docker Desktop; embedding (`text-embedding-3-small`) e chat (`gpt-6.1-terra`) provati con una chiave OpenAI reale; chat con Claude (`claude-haiku-5-5`, scelta con `APP_CHAT_PROVIDER=anthropic`), confermata anche da una prova negativa: un nome di modello inesistente produce l'errore 404 dell'API di Anthropic; valutazione del recupero con l'embedding della demo e con quello OpenAI su un corpus sintetico (tabella sotto); Qdrant in esecuzione con Docker Compose, raggiungibile e allineato a pgvector (60 chunk per indice, doppia scrittura attiva); workflow CI eseguiti da GitHub con esito positivo.

**Non verificato:** la ricerca con Qdrant come indice attivo, il benchmark di Qdrant e Qdrant sotto carico, pgvector precedente alla 0.8, dettatura vocale. Le cifre di valutazione sul corso riservato, citate nella guida 4, sono state misurate con l'embedding lessicale della demo e non sono state ripetute con OpenAI.

### Valutazione del recupero (corpus sintetico)

Misura se il documento atteso compare tra i primi risultati (Hit@k) e con quale posizione media (MRR). Non valuta la qualità della risposta generata. Corpus: i 12 documenti di `materiale-esempio/`, 36 domande valutate (dirette, con parole diverse dal testo e con documenti confondibili), stesse condizioni nelle due modalità; i documenti sono stati ricaricati dopo il cambio di modalità, perché i vettori di modelli diversi non sono confrontabili. Misura del 20 dicembre 2026.

| Modalità | Modello di embedding | Hit@1 | Hit@3 | Hit@6 | MRR |
|---|---|---|---|---|---|
| Demo (lessicale) | `fake-hash-1536` | 92% | 97% | 100% | 0,95 |
| OpenAI | `text-embedding-3-small` | 97% | 100% | 100% | 0,99 |

**Come leggerla:** è un controllo di regressione, non una prova di qualità. Con 36 domande la differenza tra le due modalità è di due risposte al primo posto, e gli intervalli di confidenza al 95% (Wilson) si sovrappongono (circa 78-97% contro 86-99,5% per Hit@1). Documenti e domande sono stati scritti insieme, quindi le domande dirette favoriscono il recupero lessicale. Dettagli nella [guida 4](docs/04-qdrant-benchmark-valutazione.html).

### Limiti noti

- Pensato per uso locale con due utenti: nessuna registrazione, nessun recupero password, nessuna esposizione su internet.
- La **mappa per significato** è un esperimento: il risultato dipende dalle frasi scelte, una sola direzione in 1536 dimensioni cattura poca varianza e con l'embedding della demo i poli risultano quasi ortogonali. Le guide spiegano come leggerla.
- La mappa 3D è una proiezione: l'affidabilità sta nei collegamenti (similarità reale a 1536 dimensioni), non nelle distanze.
- La **dettatura vocale** usa la Web Speech API: in Chrome l'audio è elaborato da un servizio esterno. È spenta di default.
- File fino a 25 MB; documenti e domande in italiano.

## Sicurezza

- Password degli utenti in hash BCrypt; password di servizio come Docker secrets, mai nel database né nel repository.
- Chiavi API (OpenAI e Anthropic) lette dalle variabili d'ambiente del computer, mai salvate nel progetto. Dentro il contenitore restano visibili a chi può usare Docker sullo stesso computer (`docker inspect`): è un compromesso accettato per l'uso locale.
- Il filtro per proprietario è dentro la query vettoriale e ripetuto quando i chunk sono riletti dal database.
- Sessione con cookie `HttpOnly`, protezione CSRF, limiti di frequenza su accesso, chat e caricamenti.
- Le risposte della chat sono rese in Markdown **senza interpretare HTML grezzo** e senza caricare immagini da siti esterni.
- Per segnalare una vulnerabilità vedi [SECURITY.md](SECURITY.md).

## Materiale di esempio

Il repository **non contiene documenti di un corso o di terzi**. Contiene 12 documenti DOCX di esempio scritti apposta (`materiale-esempio/`: cucina, astronomia, storia di Roma, orto, musica, fotografia) e 72 domande di valutazione in `backend/src/main/resources/eval/questions.json`: 36 riferite a un corso di sviluppo web con Java, React e Spring Boot usato dall'autore, che la valutazione salta se quei documenti non sono caricati, e 36 riferite ai documenti di esempio, riproducibili da chiunque. Gli esempi della mappa per significato (`frontend/src/semanticExamples.json`) fanno riferimento allo stesso corso e servono come modello da adattare. Gli screenshot usano documenti scritti apposta.

## Contribuire

Segnalazioni e proposte sono benvenute: vedi [CONTRIBUTING.md](CONTRIBUTING.md) e i [template per le issue](.github/ISSUE_TEMPLATE).

## Licenza

[MIT](LICENSE) © 2026 Pietro Cammise
