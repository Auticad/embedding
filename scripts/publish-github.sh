#!/usr/bin/env bash
# Pubblica EMBEDDING su GitHub: crea il repository, imposta la sezione About, abilita GitHub Pages e fa il primo push.
# Richiede: git, GitHub CLI (gh) con login eseguito (gh auth login).
# Uso:  ./scripts/publish-github.sh            (owner e nome predefiniti sotto)
#       OWNER=altro-utente REPO=altro-nome ./scripts/publish-github.sh
# Lo script chiede conferma prima di creare il repository PUBBLICO.
set -euo pipefail
cd "$(dirname "$0")/.."

OWNER="${OWNER:-Auticad}"
REPO="${REPO:-embedding}"
DESCRIPTION="App didattica RAG in locale: carica documenti, chatta con citazioni delle fonti, esplora i chunk in una mappa 3D. Spring Boot, pgvector, Qdrant, React."
OWNER_LC="$(printf "%s" "$OWNER" | tr "[:upper:]" "[:lower:]")"
HOMEPAGE="https://${OWNER_LC}.github.io/${REPO}/"
TOPICS="rag,retrieval-augmented-generation,embeddings,pgvector,qdrant,spring-boot,spring-ai,react,typescript,threejs,postgresql,docker-compose,openai,semantic-search,italiano"

command -v git >/dev/null || { echo "git non trovato"; exit 1; }
command -v gh  >/dev/null || { echo "GitHub CLI (gh) non trovato: https://cli.github.com"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "Esegui prima: gh auth login"; exit 1; }

if [ -d _github_da_rinominare ] && [ ! -d .github ]; then
  echo "Rinomina prima la cartella _github_da_rinominare in .github (contiene CI, Pages e template)." >&2
  exit 1
fi
[ -d .git ] || git init -b main
git add -A

# Controllo di sicurezza: nessun segreto deve finire nel commit.
if git ls-files --cached | grep -E '^(secrets/|\.env$)|\.tgz$|^_to_delete/' ; then
  echo "ERRORE: i file elencati sopra non devono essere pubblicati. Controlla .gitignore." >&2
  exit 1
fi
if git ls-files --cached -z | xargs -0 grep -lE 'sk-[A-Za-z0-9_-]{20,}' 2>/dev/null; then
  echo "ERRORE: nei file elencati sopra sembra esserci una chiave API." >&2
  exit 1
fi

git diff --cached --quiet || git commit -m "Prima pubblicazione di EMBEDDING"

echo
echo "Sto per creare il repository PUBBLICO ${OWNER}/${REPO} con GitHub Pages su ${HOMEPAGE}"
read -r -p "Scrivi PUBBLICA per procedere: " ans
[ "$ans" = "PUBBLICA" ] || { echo "Annullato."; exit 1; }

gh repo create "${OWNER}/${REPO}" --public --source=. --remote=origin \
  --description "$DESCRIPTION" --homepage "$HOMEPAGE"

# Sezione About: descrizione, sito e argomenti (topic)
gh repo edit "${OWNER}/${REPO}" --description "$DESCRIPTION" --homepage "$HOMEPAGE" --enable-issues \
  --add-topic "$TOPICS"

# GitHub Pages con sorgente "GitHub Actions" (prima del push, così il primo workflow trova Pages già attivo)
gh api -X POST "repos/${OWNER}/${REPO}/pages" -f build_type=workflow >/dev/null 2>&1 \
  || echo "Pages: già attivo oppure da abilitare a mano (Settings > Pages > Source: GitHub Actions)."

git push -u origin main

echo
echo "Fatto. Repository: https://github.com/${OWNER}/${REPO}"
echo "Il sito sarà online in uno-due minuti: ${HOMEPAGE}"
echo "Facoltativo: carica docs/img/social-preview.png in Settings > General > Social preview."
