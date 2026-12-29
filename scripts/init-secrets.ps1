# Genera i file in .\secrets (ignorati da git). Non sovrascrive file esistenti.
# Le chiavi API non passano da qui: docker compose le legge dalle variabili d'ambiente OPENAI_API_KEY e,
# facoltativa per la chat con Claude, APP_ANTHROPIC_API_KEY.
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")
New-Item -ItemType Directory -Force -Path secrets | Out-Null

function New-Secret {
    $bytes = New-Object byte[] 24
    [System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
    ([Convert]::ToBase64String($bytes) -replace '[/+=]', '').Substring(0, 24)
}
function Set-SecretFile($name, $value) {
    $path = Join-Path "secrets" $name
    if (-not (Test-Path $path)) {
        [System.IO.File]::WriteAllText((Resolve-Path secrets).Path + "\" + $name, $value)   # senza BOM e senza newline finale
        Write-Host "creato secrets\$name"
    }
}
Set-SecretFile "db_password" (New-Secret)
Set-SecretFile "admin_password" (New-Secret)
Set-SecretFile "user_password" (New-Secret)
Set-SecretFile "pgadmin_password" (New-Secret)
foreach ($k in "OPENAI_API_KEY", "APP_ANTHROPIC_API_KEY") {
    # il valore salvato per l'utente vale piu' di quello del terminale, che puo' essere vecchio
    $v = [Environment]::GetEnvironmentVariable($k, "User")
    if ($v) { [Environment]::SetEnvironmentVariable($k, $v.Trim(), "Process") }
}
$v = $null
Write-Host "Fatto. Le password di 'admin' e 'user' sono in secrets\admin_password e secrets\user_password."
if (-not $env:OPENAI_API_KEY) {
    Write-Host "ATTENZIONE: manca la variabile d'ambiente OPENAI_API_KEY. Impostala oppure usa APP_AI_MODE=fake (vedi README)."
}
