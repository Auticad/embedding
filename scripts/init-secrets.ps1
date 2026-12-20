# Genera i file in .\secrets (ignorati da git). Non sovrascrive file esistenti.
# Per usare la chiave OpenAI gia' configurata:  $env:OPENAI_API_KEY = "sk-..." ; .\scripts\init-secrets.ps1
# Facoltativa, per la chat con Claude:           $env:ANTHROPIC_API_KEY = "..." ; .\scripts\init-secrets.ps1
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
Set-SecretFile "openai_api_key" ($env:OPENAI_API_KEY)
Set-SecretFile "anthropic_api_key" ($env:ANTHROPIC_API_KEY)   # facoltativo: serve solo con APP_CHAT_PROVIDER=anthropic
Write-Host "Fatto. Le password di 'admin' e 'user' sono in secrets\admin_password e secrets\user_password."
if ((Get-Item "secrets\openai_api_key").Length -eq 0) {
    Write-Host "ATTENZIONE: secrets\openai_api_key e' vuoto. Incolla la chiave OpenAI oppure usa APP_AI_MODE=fake (vedi README)."
}
