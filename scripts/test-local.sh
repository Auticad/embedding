#!/usr/bin/env bash
# Esegue i test del backend contro un PostgreSQL locale con pgvector (alternativa a Testcontainers/Docker).
# Variabili: PGHOST, PGPORT, PGUSER, PGPASSWORD (default: localhost, 5432, postgres, postgres).
set -euo pipefail
export PGHOST="${PGHOST:-localhost}" PGPORT="${PGPORT:-5432}" PGUSER="${PGUSER:-postgres}" PGPASSWORD="${PGPASSWORD:-postgres}"
psql -d postgres -qc 'DROP DATABASE IF EXISTS embedding_test' -c 'CREATE DATABASE embedding_test'
psql -d embedding_test -qc 'CREATE EXTENSION IF NOT EXISTS vector'
cd "$(dirname "$0")/../backend"
EMBEDDING_TEST_JDBC_URL="jdbc:postgresql://${PGHOST}:${PGPORT}/embedding_test" \
EMBEDDING_TEST_DB_USER="$PGUSER" EMBEDDING_TEST_DB_PASSWORD="$PGPASSWORD" mvn -B test "$@"
