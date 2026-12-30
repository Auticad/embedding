# Politica di sicurezza

EMBEDDING è uno strumento didattico pensato per girare **in locale** (porte pubblicate solo su `127.0.0.1`).
Non è stato progettato né verificato per l'esposizione su internet.

## Segnalare una vulnerabilità

Se trovi un problema di sicurezza, **non aprire una issue pubblica**. Usa la funzione
[Report a vulnerability](../../security/advisories/new) della scheda *Security* del repository (segnalazione privata).
Indica la versione o il commit, i passaggi per riprodurre il problema e l'impatto che ti aspetti.

Rispondo appena possibile; trattandosi di un progetto personale non offro tempi garantiti.

## Cosa non committare mai

- le chiavi API (OpenAI e Anthropic): si leggono dalle variabili d'ambiente `OPENAI_API_KEY` e `APP_ANTHROPIC_API_KEY` del computer e non vanno scritte in nessun file del progetto;
- le password di servizio: stanno in `secrets/` (esclusa da Git) e arrivano ai container come Docker secrets;
- il file `.env`, se contiene valori sensibili;
- documenti personali o riservati caricati per prova.

Se hai committato per errore un segreto, **revocalo subito** (per le chiavi API dal pannello dell'account del fornitore) prima di riscrivere la storia di Git:
una chiave pubblicata va considerata compromessa anche dopo la cancellazione.
