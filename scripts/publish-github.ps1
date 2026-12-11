# Pubblica EMBEDDING su GitHub: crea il repository, imposta la sezione About, abilita GitHub Pages e fa il primo push.
# Richiede: git, GitHub CLI (gh) con login eseguito (gh auth login).
# Uso:  .\scripts\publish-github.ps1
#       .\scripts\publish-github.ps1 -Owner altro-utente -Repo altro-nome
# Lo script chiede conferma prima di creare il repository PUBBLICO.
param(
  [string]$Owner = "Auticad",
  [string]$Repo  = "embedding"
)
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$Description = "App didattica RAG in locale: carica documenti, chatta con citazioni delle fonti, esplora i chunk in una mappa 3D. Spring Boot, pgvector, Qdrant, React."
$Homepage = "https://$($Owner.ToLower()).github.io/$Repo/"
$Topics = "rag,retrieval-augmented-generation,embeddings,pgvector,qdrant,spring-boot,spring-ai,react,typescript,threejs,postgresql,docker-compose,openai,semantic-search,italiano"

if (-not (Get-Command git -ErrorAction SilentlyContinue)) { throw "git non trovato" }
if (-not (Get-Command gh  -ErrorAction SilentlyContinue)) { throw "GitHub CLI (gh) non trovato: https://cli.github.com" }
gh auth status *> $null
if ($LASTEXITCODE -ne 0) { throw "Esegui prima: gh auth login" }

if ((Test-Path _github_da_rinominare) -and -not (Test-Path .github)) { throw "Rinomina prima la cartella _github_da_rinominare in .github (contiene CI, Pages e template)." }
if (-not (Test-Path .git)) { git init -b main }
git add -A

# Controllo di sicurezza: nessun segreto deve finire nel commit.
$tracked = git ls-files --cached
$bad = $tracked | Where-Object { $_ -match '^(secrets/|\.env$|_to_delete/)' -or $_ -match '\.tgz$' }
if ($bad) { $bad; throw "I file elencati sopra non devono essere pubblicati. Controlla .gitignore." }
$keys = $tracked | Where-Object { Test-Path $_ -PathType Leaf } | Select-String -Pattern 'sk-[A-Za-z0-9_-]{20,}' -List
if ($keys) { $keys | ForEach-Object { $_.Path }; throw "Nei file elencati sopra sembra esserci una chiave API." }

git diff --cached --quiet
if ($LASTEXITCODE -ne 0) { git commit -m "Prima pubblicazione di EMBEDDING" }

""
"Sto per creare il repository PUBBLICO $Owner/$Repo con GitHub Pages su $Homepage"
$ans = Read-Host "Scrivi PUBBLICA per procedere"
if ($ans -ne "PUBBLICA") { "Annullato."; exit 1 }

gh repo create "$Owner/$Repo" --public --source=. --remote=origin --description $Description --homepage $Homepage
gh repo edit "$Owner/$Repo" --description $Description --homepage $Homepage --enable-issues --add-topic $Topics

# GitHub Pages con sorgente "GitHub Actions" (prima del push)
gh api -X POST "repos/$Owner/$Repo/pages" -f build_type=workflow *> $null
if ($LASTEXITCODE -ne 0) { "Pages: già attivo oppure da abilitare a mano (Settings > Pages > Source: GitHub Actions)." }

git push -u origin main

""
"Fatto. Repository: https://github.com/$Owner/$Repo"
"Il sito sarà online in uno-due minuti: $Homepage"
"Facoltativo: carica docs/img/social-preview.png in Settings > General > Social preview."
