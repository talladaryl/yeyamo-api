<#
.SYNOPSIS
    Repetition generale : demarre toute la pile sur une base PostgreSQL NEUVE et
    verifie que chaque service migre et consomme correctement.

.DESCRIPTION
    C'est la seule preuve qui vaille pour R2-003. Les tests
    `FlywaySchemaValidationTest` sont desactives parce qu'H2, meme en
    `MODE=PostgreSQL`, ne parse ni les index partiels, ni les index fonctionnels,
    ni `gen_random_uuid()`, ni plpgsql. Ici, c'est le vrai PostgreSQL qui repond.

    Le script fait quatre choses, dans cet ordre :

      1. REFUSE de demarrer si la pile locale habituelle tourne. Il ne l'arrete
         jamais lui-meme et ne touche JAMAIS a ses volumes.
      2. Demarre un projet SEPARE, `yeyamo-fresh`, avec ses propres volumes, et
         attend jusqu'a 10 minutes que les services deviennent sains, en affichant
         l'etat toutes les 30 secondes.
      3. Lit `flyway_schema_history` de CHAQUE base -- en SELECT uniquement -- et
         affiche le service, le nombre de migrations, les echecs et la derniere
         version.
      4. Verifie les HUIT groupes de consommateurs Kafka de la chaine de validation
         des partenaires : membres actifs et retard, en lecture seule.

    Il n'execute NI la suppression de la pile de repetition, NI le redemarrage de
    la pile habituelle : les deux commandes sont affichees a la fin.

    Aucune valeur de secret n'est lue ni affichee.

.PARAMETER ReadyTimeoutMinutes
    Combien de temps attendre que les services deviennent sains. 10 par defaut.

.PARAMETER SkipKafkaGroups
    Passe la verification des groupes de consommateurs.

.EXAMPLE
    .\scripts\fresh-stack-rehearsal.ps1
#>
[CmdletBinding()]
param(
    [int] $ReadyTimeoutMinutes = 10,
    [switch] $SkipKafkaGroups
)

$ErrorActionPreference = 'Stop'
$PROJECT = 'yeyamo-fresh'
$failures = 0

function Write-Section { param([string] $Title) Write-Host ''; Write-Host "=== $Title" -ForegroundColor Cyan }
function Write-Ok      { param([string] $Text)  Write-Host "  OK      $Text" -ForegroundColor Green }
function Write-Fail    { param([string] $Text)  Write-Host "  ECHEC   $Text" -ForegroundColor Red; $script:failures += 1 }
function Write-Warn    { param([string] $Text)  Write-Host "  AVERTIR $Text" -ForegroundColor Yellow }

# ---------------------------------------------------------------------------
# 1. La pile habituelle doit etre arretee
# ---------------------------------------------------------------------------
Write-Section 'Verification : la pile locale habituelle est-elle arretee ?'

$running = @(docker compose ps --status running -q 2>$null | Where-Object { $_ })
if ($running.Count -gt 0) {
    Write-Host ''
    Write-Host "La pile locale tourne. Arretez-la d'abord avec ``docker compose stop`` " -ForegroundColor Red -NoNewline
    Write-Host "(sans ``down -v``, pour garder vos donnees), puis relancez ce script." -ForegroundColor Red
    Write-Host ''
    Write-Host ("  conteneurs en cours : {0}" -f $running.Count)
    Write-Host '  Ce script ne l''arrete jamais lui-meme et ne touche jamais a ses volumes.'
    exit 1
}
Write-Ok 'aucun conteneur du projet habituel ne tourne'

# ---------------------------------------------------------------------------
# 2. Demarrage de la pile de repetition
# ---------------------------------------------------------------------------
Write-Section "Demarrage du projet separe '$PROJECT', volumes neufs"

# Un projet distinct implique des volumes distincts : les donnees locales
# habituelles ne sont ni lues ni ecrites.
Write-Host '  docker compose -p yeyamo-fresh up -d'
docker compose -p $PROJECT up -d
if ($LASTEXITCODE -ne 0) { Write-Fail 'le demarrage a echoue'; exit 1 }

Write-Section "Attente des services sains (jusqu'a $ReadyTimeoutMinutes minutes)"

$deadline = (Get-Date).AddMinutes($ReadyTimeoutMinutes)
$allHealthy = $false
while ((Get-Date) -lt $deadline) {
    $rows = @(docker compose -p $PROJECT ps --format '{{.Service}}|{{.State}}|{{.Health}}' 2>$null |
        Where-Object { $_ } | ForEach-Object {
            $parts = $_ -split '\|'
            [pscustomobject]@{ Service = $parts[0]; State = $parts[1]; Health = $parts[2] }
        })
    if ($rows.Count -eq 0) { Start-Sleep -Seconds 5; continue }

    # Un service sans sonde n'a pas de sante : "running" suffit alors.
    $pending = @($rows | Where-Object {
        $_.State -ne 'running' -or ($_.Health -and $_.Health -ne 'healthy')
    })
    $remaining = [int]($deadline - (Get-Date)).TotalSeconds
    Write-Host ("  {0}/{1} prets, {2} restants, {3} s avant abandon" -f `
        ($rows.Count - $pending.Count), $rows.Count, $pending.Count, $remaining)

    if ($pending.Count -eq 0) { $allHealthy = $true; break }
    Start-Sleep -Seconds 30
}

if ($allHealthy) {
    Write-Ok 'tous les services sont sains'
} else {
    $pending = @(docker compose -p $PROJECT ps --format '{{.Service}}|{{.State}}|{{.Health}}' 2>$null |
        Where-Object { $_ } | ForEach-Object {
            $parts = $_ -split '\|'
            [pscustomobject]@{ Service = $parts[0]; State = $parts[1]; Health = $parts[2] }
        } | Where-Object { $_.State -ne 'running' -or ($_.Health -and $_.Health -ne 'healthy') })
    Write-Fail ("{0} service(s) ne sont pas devenus sains :" -f $pending.Count)
    $pending | ForEach-Object { Write-Host ("            {0} : {1} / {2}" -f $_.Service, $_.State, $_.Health) -ForegroundColor Red }
    Write-Host '  Les journaux de chacun :  docker compose -p yeyamo-fresh logs <service>'
}

# ---------------------------------------------------------------------------
# 3. flyway_schema_history, base par base, en SELECT uniquement
# ---------------------------------------------------------------------------
Write-Section 'Migrations Flyway, base par base'

<#
    Les bases sont lues depuis le compose resolu plutot que codees en dur : une
    liste figee se perimerait au premier service ajoute.
#>
$databases = @(
    docker compose -p $PROJECT config 2>$null |
        Select-String -Pattern 'jdbc:postgresql://postgres:5432/([A-Za-z0-9_]+)' -AllMatches |
        ForEach-Object { $_.Matches } | ForEach-Object { $_.Groups[1].Value }
) | Sort-Object -Unique

if ($databases.Count -eq 0) {
    Write-Warn 'aucune base PostgreSQL trouvee dans le compose resolu'
} else {
    Write-Host ("  {0} base(s) a verifier" -f $databases.Count)
    Write-Host ''
    Write-Host ('  {0,-26} {1,>10} {2,>8} {3}' -f 'BASE', 'MIGRATIONS', 'ECHECS', 'DERNIERE VERSION')

    foreach ($db in $databases) {
        # SELECT uniquement. -A -t : sans en-tete ni alignement, pour un parsing simple.
        $sql = "SELECT count(*), count(*) FILTER (WHERE success = false), coalesce(max(version), '-') FROM flyway_schema_history;"
        $raw = docker compose -p $PROJECT exec -T postgres psql -U postgres -d $db -A -t -F '|' -c $sql 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $raw) {
            Write-Host ('  {0,-26} {1,>10} {2,>8} {3}' -f $db, '?', '?', 'base ou table illisible') -ForegroundColor Yellow
            Write-Warn "$db : flyway_schema_history illisible (le service a-t-il demarre ?)"
            continue
        }
        $cells = ($raw | Select-Object -First 1).Trim() -split '\|'
        $count = $cells[0]; $failed = [int] $cells[1]; $last = $cells[2]
        $colour = if ($failed -gt 0) { 'Red' } else { 'Gray' }
        Write-Host ('  {0,-26} {1,>10} {2,>8} {3}' -f $db, $count, $failed, $last) -ForegroundColor $colour
        if ($failed -gt 0) {
            Write-Fail "$db : $failed migration(s) en echec"
            # Les nommer : "une migration a echoue" sans dire laquelle ne sert a rien.
            docker compose -p $PROJECT exec -T postgres psql -U postgres -d $db -A -t -c `
                "SELECT version || ' ' || description FROM flyway_schema_history WHERE success = false ORDER BY installed_rank;" 2>$null |
                Where-Object { $_ } | ForEach-Object { Write-Host "            $_" -ForegroundColor Red }
        }
    }
}

# ---------------------------------------------------------------------------
# 4. Les huit groupes de consommateurs de la chaine de validation
# ---------------------------------------------------------------------------
if (-not $SkipKafkaGroups) {
    Write-Section 'Groupes de consommateurs Kafka de la chaine de validation'

    <#
        Noms releves un par un DANS LE CODE, pas supposes : chaque @KafkaListener
        porte `groupId = "${spring.kafka.consumer.group-id:<service>}"`, parfois
        suffixe. Tous surchargeables par KAFKA_CONSUMER_GROUP.

        Pourquoi cette verification existe : la decision d'approbation repond 200
        des qu'admin-service a emis son evenement. L'application effective traverse
        ces huit consommateurs. Si l'un n'a aucun membre actif, la validation
        s'arrete EN SILENCE -- la console a deja annonce le succes (R2-023).
    #>
    $groups = @(
        [pscustomobject]@{ Group = 'partner-service';                 Topic = 'admin.events';   Role = 'applique la decision' }
        [pscustomobject]@{ Group = 'auth-service';                    Topic = 'partner-events'; Role = 'ajoute le role PARTNER' }
        [pscustomobject]@{ Group = 'event-service-partner-status';    Topic = 'partner-events'; Role = 'projection evenements' }
        [pscustomobject]@{ Group = 'ticket-service-partner-status';   Topic = 'partner-events'; Role = 'projection billetterie' }
        [pscustomobject]@{ Group = 'booking-service-partner-status';  Topic = 'partner-events'; Role = 'projection reservations' }
        [pscustomobject]@{ Group = 'catalog-service-partner-status';  Topic = 'partner-events'; Role = 'projection catalogue' }
        [pscustomobject]@{ Group = 'commerce-service-partner-status'; Topic = 'partner-events'; Role = 'projection commerce' }
        [pscustomobject]@{ Group = 'notification-service-admin';      Topic = 'partner-events'; Role = 'notifie le partenaire' }
    )

    Write-Host ('  {0,-34} {1,-16} {2,>8} {3,>8}' -f 'GROUPE', 'TOPIC', 'MEMBRES', 'RETARD')
    foreach ($g in $groups) {
        # `rpk group describe` est en LECTURE SEULE : il ne consomme rien et ne
        # deplace aucun decalage.
        $describe = docker compose -p $PROJECT exec -T kafka rpk group describe $g.Group --brokers kafka:9092 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $describe) {
            Write-Host ('  {0,-34} {1,-16} {2,>8} {3,>8}' -f $g.Group, $g.Topic, '0', '?') -ForegroundColor Red
            Write-Fail ("{0} : groupe absent ou injoignable -- {1}" -f $g.Group, $g.Role)
            continue
        }
        $text = $describe -join "`n"
        # Un membre actif porte un identifiant de client ; un groupe vide n'en a aucun.
        $members = @($describe | Select-String -Pattern '^\s*\S+\s+\S+\s+\d+\s' ).Count
        $lagTotal = 0
        foreach ($m in ([regex]::Matches($text, '(?m)\s(\d+)\s*$'))) {
            $lagTotal += [int] $m.Groups[1].Value
        }
        if ($text -match 'STATE\s*$|Empty' -and $members -eq 0) {
            Write-Host ('  {0,-34} {1,-16} {2,>8} {3,>8}' -f $g.Group, $g.Topic, '0', $lagTotal) -ForegroundColor Red
            Write-Fail ("{0} : aucun membre actif -- {1}" -f $g.Group, $g.Role)
        } else {
            $colour = if ($lagTotal -gt 0) { 'Yellow' } else { 'Gray' }
            Write-Host ('  {0,-34} {1,-16} {2,>8} {3,>8}' -f $g.Group, $g.Topic, $members, $lagTotal) -ForegroundColor $colour
            if ($lagTotal -gt 0) { Write-Warn ("{0} : retard de {1} message(s)" -f $g.Group, $lagTotal) }
        }
    }
}

# ---------------------------------------------------------------------------
# 5. Verification rapide, si le script du palier 5 existe deja
# ---------------------------------------------------------------------------
Write-Section 'Verification rapide'

$smoke = Join-Path $PSScriptRoot 'smoke-test.ps1'
if (Test-Path -LiteralPath $smoke) {
    Write-Host '  scripts/smoke-test.ps1 trouve, lancement contre la pile de repetition'
    & $smoke -ApiUrl 'http://localhost:8083' -ComposeProject 'yeyamo-fresh' -LocalStack
    if ($LASTEXITCODE -ne 0) { Write-Fail 'la verification rapide a echoue' } else { Write-Ok 'verification rapide passee' }
} else {
    Write-Warn 'scripts/smoke-test.ps1 est introuvable. Etape passee.'
}

# ---------------------------------------------------------------------------
# Bilan et commandes a lancer ensuite
# ---------------------------------------------------------------------------
Write-Section 'Bilan'
if ($failures -eq 0) {
    Write-Host '  Aucun echec. Les migrations s''appliquent sur une base neuve et la chaine' -ForegroundColor Green
    Write-Host '  de validation a ses huit consommateurs actifs.' -ForegroundColor Green
} else {
    Write-Host ("  {0} echec(s). Voir les lignes ECHEC ci-dessus." -f $failures) -ForegroundColor Red
}

Write-Host ''
Write-Host 'A LANCER ENSUITE, dans cet ordre. Ce script n''execute ni l''une ni l''autre.' -ForegroundColor Cyan
Write-Host ''
Write-Host '  1. Supprimer la pile de repetition, elle seule, avec ses volumes :'
Write-Host '       docker compose -p yeyamo-fresh down -v' -ForegroundColor Yellow
Write-Host ''
Write-Host '  2. Redemarrer votre pile habituelle, dont les donnees sont intactes :'
Write-Host '       docker compose up -d' -ForegroundColor Yellow
Write-Host ''

exit ([int]($failures -gt 0))
