# Avvio con un clic: accende Docker se serve, avvia i contenitori, apre l'app in una finestra propria.
# Quando chiudi la finestra i contenitori si fermano e liberano memoria. Docker Desktop resta acceso.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$data = Join-Path $env:LOCALAPPDATA 'Embedding'
$profileDir = Join-Path $data 'finestra'
$log = Join-Path $data 'avvio.log'
$marker = Join-Path $data 'versione-costruita'
New-Item -ItemType Directory -Force -Path $data | Out-Null
Set-Location $root

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()

# --- funzioni

function Get-Port {
    $envFile = Join-Path $root '.env'
    if (Test-Path $envFile) {
        $m = Select-String -Path $envFile -Pattern '^\s*FRONTEND_PORT\s*=\s*(\d+)' | Select-Object -First 1
        if ($m) { return $m.Matches[0].Groups[1].Value }
    }
    return '3000'
}

# Edge o Chrome: servono per aprire una finestra senza barre, con dettatura e stampa.
function Get-Browser {
    $places = @(
        "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe",
        "$env:ProgramFiles\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe",
        "$env:LOCALAPPDATA\Google\Chrome\Application\chrome.exe")
    foreach ($p in $places) { if (Test-Path $p) { return $p } }
    throw 'Non trovo Edge o Chrome.'
}

function Open-Window {
    Start-Process -FilePath $browser -ArgumentList @("--app=$url", "--user-data-dir=`"$profileDir`"", '--no-first-run',
        '--no-default-browser-check', '--disable-background-mode', '--window-size=1320,900')
}

# Vero finche' il profilo dell'app ha almeno una finestra aperta, anche ridotta a icona.
function Test-Window {
    $name = Split-Path $browser -Leaf
    $ids = @(Get-CimInstance Win32_Process -Filter "Name='$name'" | Where-Object { $_.CommandLine -and $_.CommandLine.Contains($profileDir) } |
        ForEach-Object { $_.ProcessId })
    foreach ($id in $ids) {
        $p = Get-Process -Id $id -ErrorAction SilentlyContinue
        if ($p -and $p.MainWindowHandle -ne [IntPtr]::Zero) { return $true }
    }
    return $false
}

function Show-Step($text) {
    $label.Text = $text
    [System.Windows.Forms.Application]::DoEvents()
}

# Esegue docker senza finestre e tiene viva quella di avvio. Restituisce il codice di uscita, -1 se scade il tempo.
function Invoke-Docker([string[]]$arguments, [int]$seconds) {
    $p = Start-Process -FilePath 'docker' -ArgumentList $arguments -WorkingDirectory $root -NoNewWindow -PassThru `
        -RedirectStandardOutput "$log.out" -RedirectStandardError "$log.err"
    $null = $p.Handle       # senza questa riga PowerShell 5.1 perde il codice di uscita
    $limit = (Get-Date).AddSeconds($seconds)
    while (-not $p.HasExited) {
        [System.Windows.Forms.Application]::DoEvents()
        Start-Sleep -Milliseconds 100
        if ((Get-Date) -gt $limit) {
            try { $p.Kill() } catch { }
            return -1
        }
    }
    $p.WaitForExit()
    return $p.ExitCode
}

function Test-Docker { return (Invoke-Docker @('info') 15) -eq 0 }

function Start-DockerDesktop {
    $places = @("$env:ProgramFiles\Docker\Docker\Docker Desktop.exe", "$env:LOCALAPPDATA\Programs\DockerDesktop\Docker Desktop.exe",
        "$env:LOCALAPPDATA\Docker\Docker Desktop.exe")
    $exe = $places | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $exe) { throw 'Non trovo Docker Desktop. Avvialo a mano e riprova.' }
    Start-Process -FilePath $exe -WindowStyle Minimized
    $limit = (Get-Date).AddMinutes(4)
    while (-not (Test-Docker)) {
        if ((Get-Date) -gt $limit) { throw 'Docker Desktop non risponde dopo quattro minuti. Aprilo e leggi il messaggio che mostra.' }
        Start-Sleep -Seconds 2
        [System.Windows.Forms.Application]::DoEvents()
    }
}

# Le immagini si ricostruiscono solo se un file del programma e' cambiato dopo l'ultima costruzione.
function Test-BuildNeeded {
    if (-not (Test-Path $marker)) { return $true }
    $built = (Get-Item $marker).LastWriteTimeUtc
    $files = @('docker-compose.yml', 'backend/Dockerfile', 'backend/pom.xml', 'backend/src', 'frontend/Dockerfile', 'frontend/nginx.conf',
        'frontend/index.html', 'frontend/package.json', 'frontend/package-lock.json', 'frontend/vite.config.ts', 'frontend/public', 'frontend/src') |
        ForEach-Object { Join-Path $root $_ } | Where-Object { Test-Path $_ }
    $new = Get-ChildItem -Path $files -Recurse -File | Where-Object { $_.LastWriteTimeUtc -gt $built -or $_.CreationTimeUtc -gt $built } | Select-Object -First 1
    return $null -ne $new
}

# Il backend impiega qualche secondo piu' del suo contenitore: si aspetta che risponda, anche con un errore di accesso.
function Test-Ready {
    try {
        $request = [System.Net.WebRequest]::Create($probe)
        $request.Timeout = 4000
        $request.Proxy = $null
        $request.AllowAutoRedirect = $false
        $request.GetResponse().Close()
        return $true
    } catch {
        $e = $_.Exception
        while ($e -and $e -isnot [System.Net.WebException]) { $e = $e.InnerException }
        if (-not $e -or -not $e.Response) { return $false }
        return @(502, 503, 504) -notcontains [int]$e.Response.StatusCode
    }
}

# Se l'avvio fallisce per una porta occupata restituisce il numero della porta, altrimenti una stringa vuota.
function Get-BusyPort([string]$text) {
    $m = [regex]::Match($text, ':(\d+) failed: port is already allocated')
    if (-not $m.Success) { $m = [regex]::Match($text, 'exposing port TCP \S*?:(\d+) ') }
    if ($m.Success) { return $m.Groups[1].Value }
    return ''
}

# --- avvio

$url = "http://localhost:$(Get-Port)"
$probe = "http://127.0.0.1:$(Get-Port)/api/"
$form = $null
$mutex = $null
$owner = $false
try {
    $browser = Get-Browser
    $mutex = New-Object System.Threading.Mutex($false, 'EmbeddingAvvio')
    try { $owner = $mutex.WaitOne(0) } catch [System.Threading.AbandonedMutexException] { $owner = $true }
    if (-not $owner) {
        # l'app e' gia' aperta, o si sta aprendo: se c'e' una finestra se ne apre un'altra, altrimenti si aspetta la prima
        if (Test-Window) { Open-Window }
        exit 0
    }

    $form = New-Object System.Windows.Forms.Form
    $form.Text = 'Embedding'
    $form.ClientSize = New-Object System.Drawing.Size(420, 110)
    $form.StartPosition = 'CenterScreen'
    $form.FormBorderStyle = 'FixedDialog'
    $form.ControlBox = $false
    $form.BackColor = [System.Drawing.Color]::White
    $icon = Join-Path $PSScriptRoot 'embedding.ico'
    if (Test-Path $icon) { $form.Icon = New-Object System.Drawing.Icon($icon) }
    $label = New-Object System.Windows.Forms.Label
    $label.SetBounds(20, 18, 380, 44)
    $label.Font = New-Object System.Drawing.Font('Segoe UI', 10)
    $bar = New-Object System.Windows.Forms.ProgressBar
    $bar.Style = 'Marquee'
    $bar.SetBounds(20, 72, 380, 14)
    $form.Controls.AddRange(@($label, $bar))
    $form.Show()
    # l'icona parte ridotta: senza questo passaggio anche la finestra di avvio potrebbe nascere ridotta
    $form.WindowState = 'Minimized'
    $form.WindowState = 'Normal'
    $form.Activate()

    Show-Step 'Controllo Docker'
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker non risulta installato.' }
    if (-not (Test-Docker)) {
        Show-Step 'Accendo Docker Desktop. Può servire un minuto o due.'
        Start-DockerDesktop
    }

    if (-not (Test-Path (Join-Path $root 'secrets\db_password'))) { throw "Manca secrets\db_password. Vedi README.md, sezione sull'avvio." }
    # Chiavi API: valgono quelle salvate per l'utente Windows; senza, l'app parte con le funzioni AI spente.
    foreach ($name in 'OPENAI_API_KEY', 'APP_ANTHROPIC_API_KEY') {
        $value = [Environment]::GetEnvironmentVariable($name, 'User')
        if ($value) { [Environment]::SetEnvironmentVariable($name, $value.Trim(), 'Process') }
    }
    $value = $null
    $arguments = @('compose', 'up', '-d', '--wait', '--wait-timeout', '240')
    $build = Test-BuildNeeded
    if ($build) {
        Show-Step "Preparo la nuova versione dell'app. Servono alcuni minuti, solo questa volta."
        $arguments += '--build'
        $started = (Get-Date).ToUniversalTime()
    } else {
        Show-Step "Avvio l'app"
    }
    if ((Invoke-Docker $arguments 1800) -ne 0) {
        $detail = (Get-Content "$log.err" -Tail 6 -ErrorAction SilentlyContinue) -join "`n"
        $busy = Get-BusyPort $detail
        if ($busy) {
            $owner_name = ''
            if ((Invoke-Docker @('ps', '--filter', "publish=$busy", '--format', '{{.Names}}') 15) -eq 0) {
                $owner_name = (Get-Content "$log.out" -ErrorAction SilentlyContinue) -join ', '
            }
            if (-not $owner_name) { $owner_name = 'un altro programma' }
            $null = Invoke-Docker @('compose', 'stop') 90
            throw "La porta $busy è già usata da: $owner_name.`n`nChiudi quell'app e riprova."
        }
        throw "L'app non si è avviata.`n`n$detail"
    }
    if ($build) {
        Set-Content -Path $marker -Value $started.ToString('u')
        (Get-Item $marker).LastWriteTimeUtc = $started
    }

    Show-Step "Attendo che l'app risponda"
    $limit = (Get-Date).AddMinutes(4)
    while (-not (Test-Ready)) {
        if ((Get-Date) -gt $limit) { throw "L'app non risponde dopo quattro minuti. Per capire perché: docker compose logs --tail 50" }
        [System.Windows.Forms.Application]::DoEvents()
        Start-Sleep -Milliseconds 700
    }

    Open-Window
    $limit = (Get-Date).AddSeconds(40)
    while (-not (Test-Window) -and (Get-Date) -lt $limit) {
        [System.Windows.Forms.Application]::DoEvents()
        Start-Sleep -Milliseconds 300
    }
    $form.Hide()
    if (-not (Test-Window)) { throw "La finestra non si è aperta. L'app è comunque attiva su $url" }

    # Due controlli a vuoto di fila: un aggiornamento di pagina non deve sembrare una chiusura.
    $missing = 0
    while ($missing -lt 2) {
        Start-Sleep -Seconds 2
        if (Test-Window) { $missing = 0 } else { $missing++ }
    }
    $null = Invoke-Docker @('compose', 'stop') 90
} catch {
    if ($form) { $form.Hide() }
    "$(Get-Date -Format u) $($_ | Out-String)" | Add-Content -Path $log
    [System.Windows.Forms.MessageBox]::Show("$($_.Exception.Message)`n`nDettagli in $log", 'Embedding', 'OK', 'Warning') | Out-Null
    exit 1
} finally {
    if ($form) { $form.Dispose() }
    if ($owner) { $mutex.ReleaseMutex() }
}
