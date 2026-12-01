<#
.SYNOPSIS
  Test de fumee - YeYamo, apres deploiement (version PowerShell).

.DESCRIPTION
  Equivalent de scripts/smoke-test.sh, pour une verification depuis Windows ou pour
  l'appel par scripts/fresh-stack-rehearsal.ps1.

  Ce script est en LECTURE SEULE, sans exception :
    - HTTP  : GET uniquement ;
    - SQL   : SELECT uniquement ;
    - Kafka : `rpk group describe`, qui ne consomme rien et ne deplace aucun decalage.

  Il ne cree aucun compte, n'envoie aucun courriel, n'appelle aucun agregateur de
  paiement, et ne redemarre rien.

.PARAMETER ApiUrl
  URL publique de l'API. Defaut : http://localhost:8083

.PARAMETER SiteUrl
  URL publique du site. Omise, les pages web sont sautees.

.PARAMETER ComposeProject
  Nom du projet Compose a interroger. Omis, le projet par defaut du depot.
  La repetition generale passe 'yeyamo-fresh', qui a ses propres volumes.

.PARAMETER LocalStack
  N'interroge que docker-compose.yml, sans la surcharge de production. C'est ce
  qu'emploie scripts/fresh-stack-rehearsal.ps1 : la pile de repetition est locale.

.EXAMPLE
  ./scripts/smoke-test.ps1
.EXAMPLE
  ./scripts/smoke-test.ps1 -ApiUrl https://api.yeyamo.com -SiteUrl https://yeyamo.com
#>
[CmdletBinding()]
param(
  [string]$ApiUrl = 'http://localhost:8083',
  [string]$SiteUrl = '',
  [string]$ComposeProject = '',
  [switch]$LocalStack
)

$ErrorActionPreference = 'Continue'
$ProgressPreference = 'SilentlyContinue'

$root = Split-Path -Parent $PSScriptRoot
$ApiUrl = $ApiUrl.TrimEnd('/')
if ($SiteUrl) { $SiteUrl = $SiteUrl.TrimEnd('/') }

$script:Failures = 0
$script:Warnings = 0
$script:Checks = 0

function Write-Ok   ($m) { Write-Host '  OK   ' -ForegroundColor Green  -NoNewline; Write-Host $m; $script:Checks++ }
function Write-Bad  ($m) { Write-Host 'ECHEC  ' -ForegroundColor Red    -NoNewline; Write-Host $m; $script:Failures++; $script:Checks++ }
function Write-Warn ($m) { Write-Host 'ALERTE ' -ForegroundColor Yellow -NoNewline; Write-Host $m; $script:Warnings++; $script:Checks++ }
function Write-Title($m) { Write-Host ''; Write-Host "== $m ==" -ForegroundColor Cyan }

function Invoke-Compose {
  param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Args)
  $base = @('compose')
  if ($ComposeProject) { $base += @('-p', $ComposeProject) }
  $base += @('-f', (Join-Path $root 'docker-compose.yml'))
  # La surcharge de production donne un profil a chacun des 41 services : l'ajouter
  # a une pile locale ferait croire qu'aucun conteneur ne tourne.
  if (-not $LocalStack) { $base += @('-f', (Join-Path $root 'docker-compose.production.yml')) }
  & docker @base @Args 2>$null
}

# GET seul, sans suivre les redirections : un 302 vers /admin/login est une
# information, pas quelque chose a avaler.
function Get-HttpStatus {
  param([string]$Url)
  try {
    $r = Invoke-WebRequest -Uri $Url -Method Get -TimeoutSec 15 `
           -MaximumRedirection 0 -ErrorAction Stop -UseBasicParsing
    return [int]$r.StatusCode
  } catch {
    if ($null -ne $_.Exception.Response) {
      try { return [int]$_.Exception.Response.StatusCode } catch { return 0 }
    }
    return 0
  }
}

function Test-Status {
  param([string]$Url, [string]$Label, [int[]]$Expected)
  $got = Get-HttpStatus $Url
  if ($Expected -contains $got) { Write-Ok "$Label - $got"; return }
  if ($got -eq 0) { Write-Bad "$Label - aucune reponse (delai depasse, ou service injoignable)" }
  else { Write-Bad "$Label - recu $got, attendu $($Expected -join ' ou ')" }
}

Write-Host "API  : $ApiUrl" -ForegroundColor White
if ($SiteUrl) { Write-Host "Site : $SiteUrl" -ForegroundColor White }

# ---------------------------------------------------------------------------
# 1. Conteneurs
# ---------------------------------------------------------------------------
Write-Title '1. Conteneurs'

& docker info *> $null
if ($LASTEXITCODE -ne 0) {
  Write-Bad "le moteur Docker ne repond pas : rien d'autre ne peut etre verifie"
  Write-Host ''; Write-Host 'ECHEC immediat.' -ForegroundColor Red
  exit 1
}

$running = @(Invoke-Compose ps --status running --format '{{.Service}}') |
             Where-Object { $_ } | Sort-Object -Unique
if ($running.Count -eq 0) {
  Write-Bad "aucun conteneur ne tourne. COMPOSE_PROFILES est-elle posee ? En production, les 41 services ont un profil : sans elle, aucun ne demarre"
} else {
  Write-Ok "$($running.Count) conteneurs en marche"
}

foreach ($svc in 'postgres', 'redis', 'kafka', 'config-server', 'registry-service', 'api-gateway', 'auth-service') {
  if ($running -contains $svc) { Write-Ok "$svc est en marche" }
  else { Write-Bad "$svc n'est PAS en marche" }
}

# admin-service : sans lui, aucun partenaire ne peut etre approuve. C'est la raison
# pour laquelle il a rejoint le profil `experience`.
if ($running -contains 'admin-service') {
  Write-Ok 'admin-service est en marche (la validation des partenaires est possible)'
} else {
  Write-Bad "admin-service n'est pas en marche : AUCUN partenaire ne pourra etre approuve. Le profil 'experience' est-il actif ?"
}

$health = @(Invoke-Compose ps --format '{{.Service}} {{.Health}}') | Where-Object { $_ }
$unhealthy = @($health | Where-Object { $_ -match '\sunhealthy$' } | ForEach-Object { ($_ -split '\s+')[0] })
if ($unhealthy.Count -gt 0) {
  foreach ($svc in $unhealthy) {
    Write-Bad "$svc est declare unhealthy - journaux : docker compose logs --tail=80 $svc"
  }
} else {
  Write-Ok 'aucun conteneur declare unhealthy'
}

# ---------------------------------------------------------------------------
# 2. Passerelle
# ---------------------------------------------------------------------------
Write-Title '2. Passerelle'

Test-Status "$ApiUrl/actuator/health" 'sonde de vivacite publique' @(200)

# R2 lot A : la breche fermee. Un anonyme ne doit plus lire Actuator au-dela de health.
foreach ($path in '/actuator/metrics', '/actuator/prometheus', '/actuator/env') {
  $got = Get-HttpStatus "$ApiUrl$path"
  switch ($got) {
    200     { Write-Bad "$path repond 200 a un ANONYME : la correction de securite du lot A n'est pas deployee" }
    default {
      if ($got -in 401, 403, 404) { Write-Ok "$path ferme a l'anonyme - $got" }
      else { Write-Warn "$path repond $got (ni 200 ni un refus clair)" }
    }
  }
}

foreach ($path in '/v3/api-docs', '/swagger-ui.html', '/docs/auth/v3/api-docs') {
  $got = Get-HttpStatus "$ApiUrl$path"
  if ($got -eq 200) { Write-Bad "$path est PUBLIC : toute la surface de l'API est exposee" }
  else { Write-Ok "$path non public - $got" }
}

$got = Get-HttpStatus "$ApiUrl/internal/partners/by-owner/owner-inexistant"
if ($got -eq 200) { Write-Bad '/internal/** repond 200 par la passerelle : double barriere percee' }
else { Write-Ok "/internal/** n'aboutit pas - $got" }

# ---------------------------------------------------------------------------
# 3. Routage
#
# Un 401 ou un 403 est un SUCCES : il prouve que la passerelle a trouve le service en
# aval et que celui-ci a repondu. Un 503 ou un 504 signifie que le service manque au
# registre, ce qui est exactement ce qu'on cherche.
# ---------------------------------------------------------------------------
Write-Title '3. Routage'

function Test-Route {
  param([string]$Path, [string]$Label)
  $got = Get-HttpStatus "$ApiUrl$Path"
  if ($got -in 200, 204, 400, 401, 403, 404, 405, 422) {
    Write-Ok "$Label - $got (le service a repondu)"
  } elseif ($got -in 502, 503, 504) {
    Write-Bad "$Label - $got : la passerelle ne trouve pas le service en aval (registre Eureka ?)"
  } elseif ($got -eq 0) {
    Write-Bad "$Label - aucune reponse"
  } else {
    Write-Warn "$Label - $got"
  }
}

Test-Route '/api/v1/auth/me'                    'auth-service'
Test-Route '/api/v1/users/me'                   'user-service'
Test-Route '/api/v1/partners/me'                'partner-service'
Test-Route '/api/v1/admin/validations/partners' 'admin-service (validation des partenaires)'
Test-Route '/api/v1/events'                     'event-service'
Test-Route '/api/v1/places'                     'place-service'
Test-Route '/api/v1/bookings'                   'booking-service'
Test-Route '/api/v1/tickets'                    'ticket-service'
Test-Route '/api/v1/media/assets'               'media-service'
Test-Route '/api/v1/notifications'              'notification-service'
Test-Route '/api/v1/countries'                  'country-config-service'

# ---------------------------------------------------------------------------
# 4. Migrations, base par base - SELECT uniquement.
#
# La liste des bases est extraite de la configuration resolue : une liste figee se
# perimerait au premier service ajoute.
# ---------------------------------------------------------------------------
Write-Title '4. Migrations (flyway_schema_history)'

$resolved = (Invoke-Compose config) -join "`n"
$databases = [regex]::Matches($resolved, 'jdbc:postgresql://postgres:5432/([a-z0-9_]+)') |
               ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique

if (-not $databases) {
  Write-Warn 'aucune base trouvee dans la configuration resolue - controle saute'
} else {
  $pgUser = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { 'postgres' }
  foreach ($db in $databases) {
    $sql = 'SELECT count(*), count(*) FILTER (WHERE success = false) FROM flyway_schema_history;'
    $out = (Invoke-Compose exec -T postgres psql -U $pgUser -d $db -t -A -F '|' -c $sql) -join ''
    $out = $out -replace '\s', ''
    if (-not $out -or $out -notmatch '^(\d+)\|(\d+)$') {
      Write-Bad "$db - flyway_schema_history illisible (la base existe-t-elle ? les migrations ont-elles tourne ?)"
      continue
    }
    $total = [int]$Matches[1]; $failed = [int]$Matches[2]
    if ($failed -gt 0) {
      # Nommer la migration : " une migration a echoue " sans dire laquelle ne sert a rien.
      $which = (Invoke-Compose exec -T postgres psql -U $pgUser -d $db -t -A -F ' ' -c `
        'SELECT version, description FROM flyway_schema_history WHERE success = false ORDER BY installed_rank;') -join '; '
      Write-Bad "$db - $failed migration(s) en echec : $which"
    } else {
      Write-Ok "$db - $total migrations, 0 echec"
    }
  }
}

# ---------------------------------------------------------------------------
# 5. Les huit groupes de consommateurs
#
# La decision d'approbation repond 200 des qu'admin-service a emis son evenement.
# L'application effective traverse ces huit consommateurs. Si l'un n'a aucun membre
# actif, la validation s'arrete EN SILENCE : la console a deja annonce le succes.
# C'est R2-023, et c'est le risque principal de ce parcours en production.
# ---------------------------------------------------------------------------
Write-Title '5. Groupes de consommateurs Kafka'

$groups = @(
  'partner-service', 'auth-service',
  'event-service-partner-status', 'ticket-service-partner-status',
  'booking-service-partner-status', 'catalog-service-partner-status',
  'commerce-service-partner-status', 'notification-service-admin'
)

foreach ($group in $groups) {
  $described = @(Invoke-Compose exec -T kafka rpk group describe $group --brokers kafka:9092)
  if (-not $described -or $described.Count -eq 0) {
    Write-Bad "$group - groupe inconnu de Redpanda : le service consommateur n'a jamais demarre"
    continue
  }
  $text = $described -join "`n"
  $members = @([regex]::Matches($text, '(?m)^[a-z0-9_.\-]+\s+\d+\s')).Count
  $state = ([regex]::Match($text, '(?m)^STATE\s+(\S+)')).Groups[1].Value
  if ($members -eq 0) {
    Write-Bad "$group - aucun membre actif (etat : $(if ($state) { $state } else { 'inconnu' })). La validation d'un partenaire s'arreterait en silence"
  } else {
    Write-Ok "$group - $members partition(s) suivie(s), etat $state"
  }
}

# ---------------------------------------------------------------------------
# 6. Sujets Kafka
# ---------------------------------------------------------------------------
Write-Title '6. Sujets Kafka'

$topicLines = @(Invoke-Compose exec -T kafka rpk topic list --brokers kafka:9092)
$topics = @($topicLines | Select-Object -Skip 1 |
              ForEach-Object { ($_ -split '\s+')[0] } |
              Where-Object { $_ } | Sort-Object -Unique)
if ($topics.Count -lt 30) {
  Write-Bad "seulement $($topics.Count) sujets : kafka-init a-t-il abouti ? (35 attendus)"
} else {
  Write-Ok "$($topics.Count) sujets presents"
}
foreach ($t in 'partner-events', 'admin.events', 'booking.events', 'ticket.events', 'user-events') {
  if ($topics -contains $t) { Write-Ok "sujet $t present" }
  else { Write-Bad "sujet $t ABSENT : la chaine qui en depend ne fonctionnera pas" }
}

# ---------------------------------------------------------------------------
# 7. Pages publiques
# ---------------------------------------------------------------------------
Write-Title '7. Pages publiques'
if ($SiteUrl) {
  Test-Status "$SiteUrl/"                'page d''accueil' @(200)
  # Les DEUX pages exigees par Google Play. L'absence de l'une ou de l'autre est un
  # motif de rejet : la politique de confidentialite depuis toujours, la page de
  # suppression de compte depuis 2023.
  Test-Status "$SiteUrl/confidentialite" 'politique de confidentialite (exigee par Google Play)' @(200)
  Test-Status "$SiteUrl/suppression-compte" 'suppression de compte (exigee par Google Play)' @(200)
  # Version anglaise : les examinateurs de Google ne lisent pas forcement le francais.
  Test-Status "$SiteUrl/confidentialite?lang=en"   'politique de confidentialite, version anglaise' @(200)
  Test-Status "$SiteUrl/suppression-compte?lang=en" 'suppression de compte, version anglaise' @(200)
  Test-Status "$SiteUrl/admin/login"     'page de connexion de la console' @(200)
} else {
  Write-Warn "URL du site non fournie - controle saute. Relancez avec : -SiteUrl https://yeyamo.com"
}

# ---------------------------------------------------------------------------
# 8. Verdict
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '== Verdict ==' -ForegroundColor Cyan
Write-Host "$script:Checks controles."
if ($script:Failures -gt 0) {
  $line = "$script:Failures echec(s)"
  if ($script:Warnings -gt 0) { $line += ", $script:Warnings alerte(s)" }
  Write-Host "$line." -ForegroundColor Red
  Write-Host "N'annoncez pas le deploiement comme reussi."
  exit 1
}
if ($script:Warnings -gt 0) {
  Write-Host "Aucun echec, $script:Warnings alerte(s) a lire." -ForegroundColor Yellow
} else {
  Write-Host 'Tout repond.' -ForegroundColor Green
}
exit 0
