<#
.SYNOPSIS
    Staged, one-at-a-time startup of the YeYamo local stack, with a memory
    guard rail.

.DESCRIPTION
    Starting the whole stack at once launches ~20 JVMs in parallel. On a
    Docker Desktop / WSL2 host limited to 16 GB this crashed the Docker engine
    (every container ending up in "Exited (255)"). This script starts exactly
    ONE service at a time and waits for it to become healthy before moving on.

    It uses docker-compose.yml + docker-compose.override.yml (no -f flag), so
    the local-only healthchecks and tuning apply. It never reads
    docker-compose.production.yml.

    Three safeguards were added after the engine kept dying around the 20th
    service (see RAPPORT_11):
      * MEMORY GUARD : before each start, the sum of the containers' memory is
        compared to the engine's MemTotal. Above -MaxMemoryPercent the script
        stops cleanly instead of letting the engine die.
      * DUPLICATE CLEANUP : Docker Desktop sometimes leaves renamed copies
        (<12 hex>_yeyamo-api-<service>-1) behind. They were being picked up by
        the wait loop, which then watched a dead container. They are removed,
        and the wait loop explicitly ignores that name pattern.
      * ENGINE-DEATH DETECTION : a failing `docker info`, or two or more
        infrastructure containers exiting at once, is reported as such instead
        of looking like a single service failure.

.PARAMETER Set
    Which ordered sequence to start.
      local  (default) : core + discovery + social + experience, 28 services,
                         OpenSearch started late so the JVMs get the memory
                         first.
      mobile           : the shortest sequence that serves the mobile app.

.PARAMETER MaxMemoryPercent
    Refuse to start another service once the containers use more than this
    percentage of the engine's MemTotal. Default 80.

.PARAMETER WithAdvanced
    After the chosen sequence, also start the services of the "advanced"
    profile, still one at a time. Not usable on a 16 GB host.

.PARAMETER From
    Resume the sequence at the given service, skipping everything before it.
    Usually unnecessary: services that are already healthy are skipped.

.PARAMETER Services
    Start only this explicit list, in the given order.

.PARAMETER TimeoutSec
    Per-service timeout in seconds. Default 600 (user-service has been
    observed taking 470 s).

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set mobile
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set local -MaxMemoryPercent 85
#>
[CmdletBinding()]
param(
    [ValidateSet("local", "mobile")]
    [string] $Set = "local",
    [switch] $WithAdvanced,
    [string] $From = "",
    # Start only this explicit list, still one at a time and in the given
    # order. Use it when the host cannot sustain the whole sequence: the
    # critical path (login / countries / feed) needs far fewer services.
    #   -Services postgres,redis,kafka,postgres-init,kafka-init,config-server,
    #             registry-service,auth-service,user-service,
    #             country-config-service,feed-service,api-gateway
    [string[]] $Services = @(),
    [int]    $TimeoutSec = 600,
    [ValidateRange(10, 100)]
    [int]    $MaxMemoryPercent = 80,
    # When stdout is redirected to a file, PowerShell block-buffers it, so
    # progress is invisible until ~4 KB has accumulated. Each milestone is
    # therefore also appended here, which flushes on every write.
    [string] $ProgressFile = (Join-Path $env:TEMP "yeyamo-start-local.progress")
)

$ErrorActionPreference = "Continue"
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)

function Write-Progress-Line([string] $Text) {
    $stamp = (Get-Date).ToString("HH:mm:ss")
    try { Add-Content -LiteralPath $ProgressFile -Value ("{0}  {1}" -f $stamp, $Text) -Encoding utf8 } catch { }
}

# Services that are one-shot jobs: wait for a clean exit instead of health.
$OneShot = @("postgres-init", "kafka-init")

# Infrastructure containers. Two or more of them exiting at the same time is
# the signature of the engine dying, not of a service failing.
$Infra = @("postgres", "redis", "kafka", "opensearch")

# Renamed copies left behind by Docker Desktop, e.g.
# "6f1a2b3c4d5e_yeyamo-api-user-service-1". They are never the container the
# compose project is driving.
$DuplicatePattern = '^[0-9a-f]{12}_yeyamo-api-'

# ---------------------------------------------------------------------------
# Ordered sequences. Dependencies always precede their dependents, because
# every service is started with --no-deps.
#
# OpenSearch is deliberately second-to-last: it allocates ~400 MB to 1 GB and
# only discovery-service needs it, so every JVM gets its memory first.
# ---------------------------------------------------------------------------
$LocalOrder = @(
    "postgres", "redis", "kafka",
    "postgres-init", "kafka-init",
    "config-server", "registry-service",
    "auth-service", "user-service", "country-config-service", "api-gateway",
    "media-service", "place-service", "catalog-service",
    "content-service", "interaction-service", "feed-service",
    "notification-service", "messaging-service", "partner-service",
    "event-service", "culture-service",
    "booking-service", "payment-service", "ticket-service", "commerce-service",
    "opensearch", "discovery-service"
)

# Shortest sequence that serves the mobile app: the local sequence up to and
# including messaging-service, plus event-service and culture-service.
$MobileOrder = @(
    "postgres", "redis", "kafka",
    "postgres-init", "kafka-init",
    "config-server", "registry-service",
    "auth-service", "user-service", "country-config-service", "api-gateway",
    "media-service", "place-service", "catalog-service",
    "content-service", "interaction-service", "feed-service",
    "notification-service", "messaging-service",
    "event-service", "culture-service"
)

# "advanced" profile, started only with -WithAdvanced.
$AdvancedOrder = @(
    "neo4j", "graph-service",
    "campaign-service", "ads-delivery-service", "admin-service",
    "recommendation-service", "gamification-service", "mission-reward-service",
    "referral-service", "moderation-trust-service", "support-service",
    "analytics-service", "ingestion-service"
)

$script:Results  = @()
$script:MemTotal = 0

function Write-Head([string] $Text) {
    Write-Host ""
    Write-Host ("=" * 72) -ForegroundColor DarkGray
    Write-Host $Text -ForegroundColor Cyan
    Write-Host ("=" * 72) -ForegroundColor DarkGray
}

# ------------------------------------------------------------------ memory ---

# "123.4MiB", "1.05GiB", "512B", "0B" -> bytes. Docker uses binary units.
function Convert-MemToBytes([string] $Text) {
    if ([string]::IsNullOrWhiteSpace($Text)) { return 0 }
    $t = $Text.Trim()
    if ($t -notmatch '^([0-9]+(?:\.[0-9]+)?)\s*([KMGT]?i?B)$') { return 0 }
    $value = [double] $Matches[1]
    switch ($Matches[2]) {
        "B"   { return [long] $value }
        "KiB" { return [long] ($value * 1KB) }
        "KB"  { return [long] ($value * 1KB) }
        "MiB" { return [long] ($value * 1MB) }
        "MB"  { return [long] ($value * 1MB) }
        "GiB" { return [long] ($value * 1GB) }
        "GB"  { return [long] ($value * 1GB) }
        "TiB" { return [long] ($value * 1TB) }
        "TB"  { return [long] ($value * 1TB) }
    }
    return 0
}

# Engine memory, in bytes. 0 means `docker info` did not answer, which is how
# this script detects that the engine has died.
#
# The verdict is taken from the OUTPUT, never from $LASTEXITCODE. Piping a
# native command straight into `Select-Object -First 1` stops the pipeline
# early, which leaves a non-zero exit code behind even when docker answered
# perfectly: testing $LASTEXITCODE here reported "engine dead" on a healthy
# engine and aborted the run. The filtering below happens on an in-memory
# array instead, so docker always runs to completion.
function Get-DockerMemTotal {
    $raw = $null
    try { $raw = (& docker info --format "{{.MemTotal}}" 2>$null) } catch { return 0 }
    $digits = @(@($raw) | ForEach-Object { "$_".Trim() } | Where-Object { $_ -match '^[0-9]+$' })
    if ($digits.Count -eq 0) { return 0 }
    $parsed = 0L
    if ([long]::TryParse($digits[0], [ref] $parsed) -and $parsed -gt 0) { return $parsed }
    return 0
}

# Per-container memory usage, descending. One `docker stats` call only: it is
# the slow part (~2 s per call), so callers reuse the result.
function Get-ContainerMemory {
    $rows = @()
    $raw = $null
    # No $LASTEXITCODE test here either: an empty result is indistinguishable
    # from "no containers running", and whether the engine is alive is already
    # decided by Get-DockerMemTotal.
    try { $raw = (& docker stats --no-stream --format "{{.Name}};{{.MemUsage}}" 2>$null) } catch { return $rows }
    if ($null -eq $raw) { return $rows }
    foreach ($line in @($raw)) {
        $text = "$line".Trim()
        if ([string]::IsNullOrWhiteSpace($text)) { continue }
        $parts = $text.Split(';')
        if ($parts.Count -lt 2) { continue }
        # MemUsage looks like "245.3MiB / 512MiB"
        $used = $parts[1].Split('/')[0]
        $rows += [pscustomobject]@{
            name  = $parts[0].Trim()
            bytes = (Convert-MemToBytes $used)
        }
    }
    return ($rows | Sort-Object -Property bytes -Descending)
}

function Format-Mb([long] $Bytes) {
    return ("{0:N0} MiB" -f ($Bytes / 1MB))
}

# Returns an object with used / total / percent / rows. percent is -1 when the
# engine total is unknown.
function Get-MemorySnapshot {
    $rows  = Get-ContainerMemory
    $used  = 0L
    foreach ($r in $rows) { $used += $r.bytes }
    $total = $script:MemTotal
    if ($total -le 0) { $pct = -1.0 } else { $pct = [math]::Round(100.0 * $used / $total, 1) }
    return [pscustomobject]@{ used = $used; total = $total; percent = $pct; rows = $rows }
}

function Show-MemoryLine([object] $Snapshot, [string] $Prefix = "  memoire") {
    if ($Snapshot.percent -lt 0) {
        Write-Host ("{0}: {1} utilises (total moteur inconnu)" -f $Prefix, (Format-Mb $Snapshot.used)) -ForegroundColor DarkCyan
        return
    }
    if ($Snapshot.percent -ge $MaxMemoryPercent)            { $color = "Red" }
    elseif ($Snapshot.percent -ge ($MaxMemoryPercent - 10)) { $color = "Yellow" }
    else                                                    { $color = "DarkCyan" }
    Write-Host ("{0}: {1} / {2} ({3}%)" -f $Prefix, (Format-Mb $Snapshot.used), (Format-Mb $Snapshot.total), $Snapshot.percent) -ForegroundColor $color
}

function Show-TopConsumers([object] $Snapshot, [int] $Count = 10) {
    Write-Host ("  top {0} des conteneurs par memoire :" -f $Count) -ForegroundColor Yellow
    $i = 0
    foreach ($r in $Snapshot.rows) {
        if ($i -ge $Count) { break }
        $i++
        Write-Host ("    {0,2}. {1,-44} {2,12}" -f $i, $r.name, (Format-Mb $r.bytes))
    }
}

# --------------------------------------------------------- duplicate copies ---

function Remove-DuplicateContainers([string] $Context = "") {
    # Same reasoning as Get-DockerMemTotal: judge on the output, not on
    # $LASTEXITCODE, so a stale exit code cannot silently skip the cleanup.
    $raw = $null
    try { $raw = (& docker ps -a --format "{{.ID}};{{.Names}};{{.State}}" 2>$null) } catch { return }
    if ($null -eq $raw) { return }
    $removed = @()
    foreach ($line in @($raw)) {
        $text = "$line".Trim()
        if ([string]::IsNullOrWhiteSpace($text)) { continue }
        $parts = $text.Split(';')
        if ($parts.Count -lt 3) { continue }
        $id    = $parts[0].Trim()
        $name  = $parts[1].Trim()
        $state = $parts[2].Trim().ToLowerInvariant()
        if ($name -notmatch $DuplicatePattern) { continue }
        # Only ever touch a copy that is not doing anything.
        if ($state -ne "created" -and $state -ne "exited") {
            Write-Host ("  [SKIP] duplicate {0} is '{1}', left alone" -f $name, $state) -ForegroundColor Yellow
            continue
        }
        & docker rm -f $id *> $null
        if ($LASTEXITCODE -eq 0) { $removed += ("{0} ({1})" -f $name, $state) }
    }
    if ($removed.Count -gt 0) {
        if ([string]::IsNullOrEmpty($Context)) { $where = "" } else { $where = (" avant {0}" -f $Context) }
        Write-Host ("  [CLEAN] {0} copie(s) en double supprimee(s){1} :" -f $removed.Count, $where) -ForegroundColor Magenta
        foreach ($r in $removed) { Write-Host ("    - {0}" -f $r) -ForegroundColor Magenta }
        Write-Progress-Line ("CLEAN removed duplicates: {0}" -f ($removed -join ", "))
    }
}

# ------------------------------------------------------------- container id ---

# --profile advanced is always passed: COMPOSE_PROFILES excludes "advanced" by
# default, and without the flag `docker compose ps` / `logs` cannot see the
# containers of that profile. It is a no-op for every other service.
#
# -a (--all) is essential: without it, `docker compose ps -q` lists only
# RUNNING containers. A one-shot job that has completed (postgres-init,
# kafka-init) and a service that has crashed would both look "absent", and the
# wait loop would spin until its timeout instead of reading the exit code.
#
# A renamed duplicate copy is skipped explicitly: waiting on one is how earlier
# runs ended up watching a container nothing was going to start.
function Get-ContainerId([string] $Service) {
    $ids = (& docker compose --profile advanced ps -aq $Service 2>$null)
    if ($null -eq $ids) { return "" }
    foreach ($candidate in @($ids)) {
        $id = "$candidate".Trim()
        if ([string]::IsNullOrEmpty($id)) { continue }
        $name = (& docker inspect -f "{{.Name}}" $id 2>$null)
        if ($null -ne $name) { $name = $name.ToString().Trim().TrimStart('/') } else { $name = "" }
        if ($name -match $DuplicatePattern) {
            Write-Host ("  [IGNORE] copie en double {0} : ce n'est pas le conteneur compose" -f $name) -ForegroundColor Yellow
            continue
        }
        return $id
    }
    return ""
}

function Get-ContainerFacts([string] $Service) {
    $cid = Get-ContainerId $Service
    if ([string]::IsNullOrEmpty($cid)) {
        return [pscustomobject]@{ cid = ""; status = "absent"; health = "-"; code = "?" }
    }
    $status = (& docker inspect -f "{{.State.Status}}" $cid 2>$null)
    $health = (& docker inspect -f "{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}" $cid 2>$null)
    $code   = (& docker inspect -f "{{.State.ExitCode}}" $cid 2>$null)
    if ($null -ne $status) { $status = $status.ToString().Trim() } else { $status = "unknown" }
    if ($null -ne $health) { $health = $health.ToString().Trim() } else { $health = "none" }
    if ($null -ne $code)   { $code   = $code.ToString().Trim() }   else { $code   = "?" }
    return [pscustomobject]@{ cid = $cid; status = $status; health = $health; code = $code }
}

# Which infrastructure containers have exited. Two or more at once means the
# engine went down, not that one service failed.
function Get-DeadInfra {
    $dead = @()
    foreach ($s in $Infra) {
        $facts = Get-ContainerFacts $s
        if ($facts.status -eq "exited" -or $facts.status -eq "dead") { $dead += $s }
    }
    return [string[]] $dead
}

function Show-EngineDead([string] $LastService, [object] $Snapshot, [string[]] $DeadInfra) {
    Write-Host ""
    Write-Host ("!" * 72) -ForegroundColor Red
    Write-Host "MOTEUR DOCKER ARRETE" -ForegroundColor Red
    Write-Host ("!" * 72) -ForegroundColor Red
    Write-Host ("  dernier service lance       : {0}" -f $LastService) -ForegroundColor Red
    if ($null -ne $Snapshot) {
        if ($Snapshot.percent -lt 0) {
            Write-Host ("  memoire mesuree juste avant : {0}" -f (Format-Mb $Snapshot.used)) -ForegroundColor Red
        }
        else {
            Write-Host ("  memoire mesuree juste avant : {0} / {1} ({2}%)" -f (Format-Mb $Snapshot.used), (Format-Mb $Snapshot.total), $Snapshot.percent) -ForegroundColor Red
        }
    }
    else {
        Write-Host "  memoire mesuree juste avant : indisponible (docker info muet)" -ForegroundColor Red
    }
    if ($null -ne $DeadInfra -and $DeadInfra.Count -gt 0) {
        Write-Host ("  infrastructure sortie       : {0}" -f ($DeadInfra -join ", ")) -ForegroundColor Red
    }
    Write-Host "  Redemarre Docker Desktop, puis reprends avec :" -ForegroundColor Yellow
    Write-Host ("    powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set {0}" -f $Set) -ForegroundColor Yellow
    Write-Progress-Line ("MOTEUR DOCKER ARRETE after {0}" -f $LastService)
}

function Show-Tail([string] $Service) {
    Write-Host "--- last 40 log lines for $Service ---" -ForegroundColor Yellow
    & docker compose --profile advanced logs --tail 40 --no-color $Service | ForEach-Object { Write-Host "  $_" }
    Write-Host "--- end of logs for $Service ---" -ForegroundColor Yellow
}

<#
    Polls docker inspect every 10 s.
    Returns "healthy" when healthy (or, for one-shot jobs, exited with code 0),
    "engine-dead" when the engine or the infrastructure went down, and "failed"
    on an unexpected exit (printing the last 40 log lines) or on timeout.
#>
function Wait-Healthy {
    param(
        [Parameter(Mandatory = $true)][string] $Service,
        [int] $TimeoutSec = 600
    )

    $isOneShot = $OneShot -contains $Service
    $started   = Get-Date
    $pollSec   = 10

    while ($true) {
        $elapsed = [int]((Get-Date) - $started).TotalSeconds

        # The engine itself can disappear mid-wait: that is what every earlier
        # "Exited (255) everywhere" run looked like from the inside.
        if ((Get-DockerMemTotal) -le 0) { return "engine-dead" }

        $facts  = Get-ContainerFacts $Service
        $status = $facts.status
        $health = $facts.health
        $code   = $facts.code

        if ($status -eq "absent") {
            if ($elapsed -ge $TimeoutSec) {
                Write-Host ("  [FAIL] {0}: no container after {1}s" -f $Service, $elapsed) -ForegroundColor Red
                return "failed"
            }
            Start-Sleep -Seconds $pollSec
            continue
        }

        if ($isOneShot) {
            if ($status -eq "exited") {
                if ($code -eq "0") {
                    Write-Host ("  [OK]   {0}: completed (exit 0) in {1}s" -f $Service, $elapsed) -ForegroundColor Green
                    return "healthy"
                }
                Write-Host ("  [FAIL] {0}: exited with code {1} after {2}s" -f $Service, $code, $elapsed) -ForegroundColor Red
                Show-Tail $Service
                return "failed"
            }
        }
        else {
            # For a long-running service, any exit is a failure.
            if ($status -eq "exited" -or $status -eq "dead") {
                $deadInfra = Get-DeadInfra
                if ($deadInfra.Count -ge 2) { return "engine-dead" }
                Write-Host ("  [FAIL] {0}: {1} (exit {2}) after {3}s" -f $Service, $status, $code, $elapsed) -ForegroundColor Red
                Show-Tail $Service
                return "failed"
            }
            if ($health -eq "healthy") {
                Write-Host ("  [OK]   {0}: healthy in {1}s" -f $Service, $elapsed) -ForegroundColor Green
                return "healthy"
            }
            # No healthcheck defined: "running" is the best signal available.
            if ($health -eq "none" -and $status -eq "running" -and $elapsed -ge 30) {
                Write-Host ("  [OK]   {0}: running (no healthcheck) in {1}s" -f $Service, $elapsed) -ForegroundColor Green
                return "healthy"
            }
        }

        if ($elapsed -ge $TimeoutSec) {
            Write-Host ("  [FAIL] {0}: timeout after {1}s (status={2}, health={3})" -f $Service, $elapsed, $status, $health) -ForegroundColor Red
            Show-Tail $Service
            return "failed"
        }

        Write-Host ("  ... {0}: status={1} health={2} ({3}s/{4}s)" -f $Service, $status, $health, $elapsed, $TimeoutSec) -ForegroundColor DarkGray
        Start-Sleep -Seconds $pollSec
    }
}

# Memory of one service's container, for the final table.
function Get-ServiceMemory([string] $Service, [object] $Rows) {
    $cid = Get-ContainerId $Service
    if ([string]::IsNullOrEmpty($cid)) { return -1 }
    $name = (& docker inspect -f "{{.Name}}" $cid 2>$null)
    if ($null -eq $name) { return -1 }
    $name = $name.ToString().Trim().TrimStart('/')
    foreach ($r in $Rows) { if ($r.name -eq $name) { return $r.bytes } }
    return -1
}

# Already healthy (or already completed, for a one-shot job)?
function Test-AlreadyUp([string] $Service) {
    $facts = Get-ContainerFacts $Service
    if ($OneShot -contains $Service) {
        return ($facts.status -eq "exited" -and $facts.code -eq "0")
    }
    return ($facts.status -eq "running" -and ($facts.health -eq "healthy" -or $facts.health -eq "none"))
}

function Start-One {
    param(
        [Parameter(Mandatory = $true)][string] $Service,
        [switch] $Advanced
    )

    Write-Head ("Starting {0}" -f $Service)
    $t0 = Get-Date

    if ($Advanced) {
        & docker compose --profile advanced up -d --no-deps $Service | ForEach-Object { Write-Host "  $_" }
    }
    else {
        & docker compose up -d --no-deps $Service | ForEach-Object { Write-Host "  $_" }
    }

    $verdict  = Wait-Healthy -Service $Service -TimeoutSec $TimeoutSec
    $duration = [int]((Get-Date) - $t0).TotalSeconds

    $facts = Get-ContainerFacts $Service
    if     ($verdict -eq "healthy")     { $label = "OK" }
    elseif ($verdict -eq "engine-dead") { $label = "MOTEUR" }
    else                                { $label = "ECHEC" }

    $mem      = -1
    $snapshot = $null
    if ($verdict -eq "healthy") {
        $snapshot = Get-MemorySnapshot
        $mem      = Get-ServiceMemory $Service $snapshot.rows
        Show-MemoryLine $snapshot
    }

    Write-Progress-Line ("{0,-26} {1,-7} state={2} health={3} {4}s" -f $Service, $label, $facts.status, $facts.health, $duration)

    $script:Results += [pscustomobject]@{
        service  = $Service
        etat     = $facts.status
        sante    = $facts.health
        duree_s  = $duration
        memoire  = $mem
        resultat = $label
    }

    return [pscustomobject]@{ verdict = $verdict; snapshot = $snapshot }
}

# ---------------------------------------------------------------- main --------

Write-Head "YeYamo - staged local startup"
if (Test-Path -LiteralPath $ProgressFile) { Remove-Item -LiteralPath $ProgressFile -Force }
Write-Progress-Line "=== run started ==="

$script:MemTotal = Get-DockerMemTotal
if ($script:MemTotal -le 0) {
    Show-EngineDead "(aucun)" $null @()
    Write-Host "docker info n'a pas repondu : demarre Docker Desktop d'abord." -ForegroundColor Red
    exit 3
}

if ($WithAdvanced) { $advLabel = "yes" } else { $advLabel = "no" }
Write-Host ("Progress file      : {0}" -f $ProgressFile)
Write-Host "Compose files      : docker-compose.yml + docker-compose.override.yml"
Write-Host ("Set                : {0}" -f $Set)
Write-Host ("Per-service timeout: {0}s" -f $TimeoutSec)
Write-Host ("Memory guard       : {0}% of {1}" -f $MaxMemoryPercent, (Format-Mb $script:MemTotal))
Write-Host ("Advanced profile   : {0}" -f $advLabel)

Write-Head "Nettoyage des copies en double"
Remove-DuplicateContainers
Write-Host "  termine." -ForegroundColor DarkGray

if ($Set -eq "mobile") { $baseOrder = $MobileOrder } else { $baseOrder = $LocalOrder }

$sequence = @()
if ($Services.Count -gt 0) {
    foreach ($s in $Services) {
        $isAdv = $AdvancedOrder -contains $s
        $sequence += [pscustomobject]@{ name = $s; advanced = $isAdv }
    }
    Write-Host ("Explicit list      : {0} service(s)" -f $sequence.Count) -ForegroundColor Yellow
}
else {
    foreach ($s in $baseOrder) { $sequence += [pscustomobject]@{ name = $s; advanced = $false } }
    if ($WithAdvanced) {
        foreach ($s in $AdvancedOrder) { $sequence += [pscustomobject]@{ name = $s; advanced = $true } }
    }
}

if (-not [string]::IsNullOrEmpty($From)) {
    $names = [string[]] ($sequence | ForEach-Object { $_.name })
    if ($names -notcontains $From) {
        Write-Host ("Unknown service for -From : {0}" -f $From) -ForegroundColor Red
        Write-Host ("Valid values : {0}" -f ($names -join ", "))
        exit 2
    }
    $idx = [array]::IndexOf($names, $From)
    $sequence = $sequence[$idx..($sequence.Count - 1)]
    Write-Host ("Resuming at : {0} ({1} services remaining)" -f $From, $sequence.Count) -ForegroundColor Yellow
}

$failed       = @()
$skipped      = @()
$guardTripped = $false
$engineDead   = $false
$lastStarted  = "(aucun)"

foreach ($item in $sequence) {
    $svc = $item.name

    # ---- already healthy? Re-running -Set local after an interruption must
    # ---- only start what is missing.
    if (Test-AlreadyUp $svc) {
        Write-Host ("[SKIP] {0} : deja en place et healthy" -f $svc) -ForegroundColor DarkGreen
        $skipped += $svc
        $facts = Get-ContainerFacts $svc
        $script:Results += [pscustomobject]@{
            service = $svc; etat = $facts.status; sante = $facts.health
            duree_s = 0; memoire = -1; resultat = "DEJA"
        }
        continue
    }

    Remove-DuplicateContainers $svc

    # ---- engine still alive?
    $script:MemTotal = Get-DockerMemTotal
    if ($script:MemTotal -le 0) {
        Show-EngineDead $lastStarted $null (Get-DeadInfra)
        $engineDead = $true
        break
    }

    # ---- memory guard
    $snapshot = Get-MemorySnapshot
    Show-MemoryLine $snapshot ("  memoire avant {0}" -f $svc)
    if ($snapshot.percent -ge $MaxMemoryPercent) {
        Write-Host ""
        Write-Host ("GARDE-FOU MEMOIRE : {0}% de la memoire du moteur est utilisee (limite {1}%)." -f $snapshot.percent, $MaxMemoryPercent) -ForegroundColor Red
        Write-Host ("{0} n'a PAS ete demarre : c'est ce demarrage qui tue le moteur." -f $svc) -ForegroundColor Red
        Show-TopConsumers $snapshot 10
        Write-Host ""
        Write-Host "Libere de la memoire (arrete un service inutile), puis reprends avec :" -ForegroundColor Yellow
        Write-Host ("  powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set {0}" -f $Set) -ForegroundColor Yellow
        Write-Host "Ou accepte un plafond plus haut, a tes risques :" -ForegroundColor Yellow
        Write-Host ("  powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set {0} -MaxMemoryPercent {1}" -f $Set, ($MaxMemoryPercent + 5)) -ForegroundColor Yellow
        Write-Progress-Line ("GUARD RAIL at {0}% before {1}" -f $snapshot.percent, $svc)
        $guardTripped = $true
        break
    }

    $lastStarted = $svc
    if ($item.advanced) { $outcome = Start-One -Service $svc -Advanced }
    else                { $outcome = Start-One -Service $svc }

    if ($outcome.verdict -eq "engine-dead") {
        Show-EngineDead $svc $snapshot (Get-DeadInfra)
        $engineDead = $true
        break
    }
    if ($outcome.verdict -ne "healthy") {
        $failed += $svc
        Write-Host ""
        Write-Host ("STOP: {0} n'est pas devenu healthy." -f $svc) -ForegroundColor Red
        Write-Host "Corrige, puis reprends (les services healthy sont sautes) :" -ForegroundColor Yellow
        Write-Host ("  powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set {0}" -f $Set) -ForegroundColor Yellow
        break
    }
}

# ------------------------------------------------------------------ summary ---

Write-Head "Recapitulatif : service | etat | sante | duree | memoire"

$finalSnapshot = $null
if (-not $engineDead) { $finalSnapshot = Get-MemorySnapshot }

$table = @()
foreach ($r in $script:Results) {
    $bytes = $r.memoire
    if ($bytes -lt 0 -and $null -ne $finalSnapshot) {
        $bytes = Get-ServiceMemory $r.service $finalSnapshot.rows
    }
    if ($bytes -lt 0) { $memText = "-" } else { $memText = (Format-Mb $bytes) }
    $table += [pscustomobject]@{
        service  = $r.service
        etat     = $r.etat
        sante    = $r.sante
        duree_s  = $r.duree_s
        memoire  = $memText
        resultat = $r.resultat
    }
}
$table | Format-Table -AutoSize service, etat, sante, duree_s, memoire, resultat

if ($skipped.Count -gt 0) {
    Write-Host ("Deja en place (sautes) : {0}" -f ($skipped -join ", ")) -ForegroundColor DarkGreen
}
if ($failed.Count -gt 0) {
    Write-Host ("Echecs : {0}" -f ($failed -join ", ")) -ForegroundColor Red
}
elseif (-not $guardTripped -and -not $engineDead) {
    Write-Host "Tous les services demandes sont healthy." -ForegroundColor Green
}

Write-Head "Memoire totale des conteneurs"
if ($null -eq $finalSnapshot) {
    Write-Host "  indisponible (moteur Docker arrete)." -ForegroundColor Red
}
else {
    Show-MemoryLine $finalSnapshot "  TOTAL"
    Show-TopConsumers $finalSnapshot 10
}

if ($engineDead)         { exit 4 }
if ($guardTripped)       { exit 5 }
if ($failed.Count -gt 0) { exit 1 }
exit 0
