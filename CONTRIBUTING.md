# Contribuire

Il progetto è nato come strumento didattico personale, ma segnalazioni e proposte sono benvenute.

## Prima di aprire una issue

- Controlla che il problema non sia già descritto nelle [guide](docs/) (in particolare `05-docker-avvio-verifiche.html`).
- Indica sistema operativo, versione di Docker, se usi OpenAI o la modalità demo e, se serve, i log (`docker compose logs backend`). **Togli chiavi e dati personali dai log.**

## Sviluppo in locale

```bash
# backend: serve un PostgreSQL con pgvector (o Docker per Testcontainers)
bash scripts/test-local.sh

# frontend
cd frontend && npm ci && npm run dev      # http://127.0.0.1:5173, proxy verso il backend su :8080
cd frontend && npx tsc --noEmit && npm run build
```

## Pull request

1. Un cambiamento per volta, con un titolo che dica cosa fa.
2. Aggiungi o aggiorna un test quando cambi il comportamento del backend.
3. `scripts/test-local.sh` e `npx tsc --noEmit` devono passare (lo verifica anche la CI).
4. Se cambi un comportamento visibile, aggiorna il README e la guida in `docs/` che lo descrive.
5. Non aggiungere documenti, chiavi o dati personali al repository.

Licenza dei contributi: MIT, come il resto del progetto.
