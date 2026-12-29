#!/usr/bin/env bash
# Genera i file in ./secrets (ignorati da git). Non sovrascrive file esistenti.
# Le chiavi API non passano da qui: docker compose le legge dalle variabili d'ambiente OPENAI_API_KEY e,
# facoltativa per la chat con Claude, APP_ANTHROPIC_API_KEY.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p secrets
gen() { head -c 24 /dev/urandom | base64 | tr -d '/+=\n' | cut -c1-24; }
put() { [ -f "secrets/$1" ] || { printf '%s' "$2" > "secrets/$1"; echo "creato secrets/$1"; }; }
put db_password "$(gen)"
put admin_password "$(gen)"
put user_password "$(gen)"
put pgadmin_password "$(gen)"
chmod 600 secrets/* 2>/dev/null || true
echo "Fatto. Le password di 'admin' e 'user' sono in secrets/admin_password e secrets/user_password."
[ -n "${OPENAI_API_KEY:-}" ] || echo "ATTENZIONE: manca la variabile d'ambiente OPENAI_API_KEY. Impostala oppure usa APP_AI_MODE=fake (vedi README)."
