#!/usr/bin/env bash
# Genera i file in ./secrets (ignorati da git). Non sovrascrive file esistenti.
# Per usare la chiave OpenAI gia' configurata:  OPENAI_API_KEY=sk-... ./scripts/init-secrets.sh
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p secrets
gen() { head -c 24 /dev/urandom | base64 | tr -d '/+=\n' | cut -c1-24; }
put() { [ -f "secrets/$1" ] || { printf '%s' "$2" > "secrets/$1"; echo "creato secrets/$1"; }; }
put db_password "$(gen)"
put admin_password "$(gen)"
put user_password "$(gen)"
put pgadmin_password "$(gen)"
put openai_api_key "${OPENAI_API_KEY:-}"
put anthropic_api_key "${ANTHROPIC_API_KEY:-}"   # facoltativo: serve solo con APP_CHAT_PROVIDER=anthropic
chmod 600 secrets/* 2>/dev/null || true
echo "Fatto. Le password di 'admin' e 'user' sono in secrets/admin_password e secrets/user_password."
[ -s secrets/openai_api_key ] || echo "ATTENZIONE: secrets/openai_api_key e' vuoto. Incolla la chiave OpenAI oppure usa APP_AI_MODE=fake (vedi README)."
