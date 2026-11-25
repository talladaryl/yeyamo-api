<#
.SYNOPSIS
    Mesure la stabilite de la publication, apres les correctifs R1.

.DESCRIPTION
    Six mesures, dans cet ordre :

      1. 20 envois de la MEME image par la Gateway, chacun suivi d'une creation de
         publication avec une cle d'idempotence neuve ;
      2. 5 envois de la MEME video par la Gateway ;
      3. un envoi d'image DIRECTEMENT a media-service (8101) et un par la Gateway,
         pour isoler le cout de la Gateway de celui du service ;
      4. un envoi d'image a debit limite (100 kio/s), qui imite un reseau mobile
         lent : il verifie que le TRANSFERT lui-meme ne declenche pas le delai de
         lecture ;
      5. un rejeu d'une creation avec une cle DEJA utilisee, qui doit rendre la
         meme publication ;
      6. un second `publish` du meme brouillon, qui doit rendre 200 sans republier.

    Pour chaque type d'appel : nombre de succes, echecs par code HTTP, duree
    medianne, 95e centile et maximum. L'en-tete X-Gateway-Fallback-Reason est releve
    a chaque echec : c'est lui qui distingue un depassement de delai
    (UPSTREAM_READ_TIMEOUT), un disjoncteur ouvert (CIRCUIT_OPEN) et un pool sature
    (CONNECTION_POOL_EXHAUSTED).

    AUCUNE valeur de secret n'est affichee. Le jeton passe en parametre n'est jamais
    journalise, ni en clair ni tronque.

    Resultat attendu : 0 echec sur les 25 envois et les 20 creations, et aucune
    publication en double.

.PARAMETER Token
    Le jeton d'acces (sans le prefixe « Bearer »). Obtenez-le par un login.

.PARAMETER ImagePath
    Une image d'environ 3 Mo. JPEG ou PNG.

.PARAMETER VideoPath
    Une video MP4 de 60 secondes au plus et de 50 Mo au plus.

.PARAMETER GatewayUrl
    La Gateway. Par defaut http://localhost:8083.

.PARAMETER MediaServiceUrl
    media-service en direct, pour la mesure 3. Par defaut http://localhost:8101.

.EXAMPLE
    .\scripts\measure-publication.ps1 -Token $t -ImagePath .\photo.jpg -VideoPath .\clip.mp4
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string] $Token,
    [Parameter(Mandatory = $true)][string] $ImagePath,
    [Parameter(Mandatory = $true)][string] $VideoPath,
    [string] $GatewayUrl = 'http://localhost:8083',
    [string] $MediaServiceUrl = 'http://localhost:8101',
    [int] $ImageUploads = 20,
    [int] $VideoUploads = 5
)

$ErrorActionPreference = 'Stop'

# --------------------------------------------------------------------------
# Prerequis
# --------------------------------------------------------------------------
$curl = (Get-Command curl.exe -ErrorAction SilentlyContinue)
if ($null -eq $curl) { throw 'curl.exe est introuvable. Il est livre avec Windows 10 1803 et au-dela.' }
foreach ($path in @($ImagePath, $VideoPath)) {
    if (-not (Test-Path -LiteralPath $path)) { throw "Fichier introuvable : $path" }
}
$imageSize = [math]::Round((Get-Item -LiteralPath $ImagePath).Length / 1MB, 2)
$videoSize = [math]::Round((Get-Item -LiteralPath $VideoPath).Length / 1MB, 2)
Write-Host "Image : $ImagePath ($imageSize Mo)"
Write-Host "Video : $VideoPath ($videoSize Mo)"
if ($videoSize -gt 50) {
    Write-Warning "La video depasse 50 Mo : le serveur doit repondre 413 MEDIA_TOO_LARGE. C'est un resultat valide."
}

# Un fichier temporaire porte les en-tetes de reponse de chaque appel. Le jeton
# n'y figure jamais : seules les reponses y sont ecrites.
$headerFile = [System.IO.Path]::GetTempFileName()
$bodyFile = [System.IO.Path]::GetTempFileName()

# --------------------------------------------------------------------------
# Outils
# --------------------------------------------------------------------------

<#
    Un appel, chronometre. Rend un objet : code HTTP, duree en millisecondes,
    raison de repli, et corps de la reponse.

    Le chronometre est pose ici et non dans curl : `%{time_total}` ne compte pas
    la mise en place du processus, qui compte pour la personne qui attend.
#>
function Invoke-Measured {
    param(
        [Parameter(Mandatory = $true)][string[]] $CurlArguments,
        [Parameter(Mandatory = $true)][string] $Label
    )
    if (Test-Path -LiteralPath $headerFile) { Clear-Content -LiteralPath $headerFile }
    if (Test-Path -LiteralPath $bodyFile) { Clear-Content -LiteralPath $bodyFile }

    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    $status = & curl.exe @CurlArguments --silent --show-error --dump-header $headerFile --output $bodyFile --write-out '%{http_code}'
    $watch.Stop()

    $reason = $null
    if (Test-Path -LiteralPath $headerFile) {
        $line = Select-String -LiteralPath $headerFile -Pattern '^X-Gateway-Fallback-Reason:' -ErrorAction SilentlyContinue
        if ($null -ne $line) { $reason = ($line.Line -split ':', 2)[1].Trim() }
    }
    $body = ''
    if (Test-Path -LiteralPath $bodyFile) { $body = (Get-Content -LiteralPath $bodyFile -Raw -ErrorAction SilentlyContinue) }

    [pscustomobject]@{
        Label      = $Label
        Status     = [int] $status
        Ms         = [int] $watch.Elapsed.TotalMilliseconds
        Reason     = $reason
        Body       = $body
    }
}

<# Les arguments communs. Le jeton est passe a curl, jamais affiche. #>
function Get-AuthArguments {
    return @('--header', "Authorization: Bearer $Token")
}

function Invoke-Upload {
    param(
        [Parameter(Mandatory = $true)][string] $FilePath,
        [string] $BaseUrl = $GatewayUrl,
        [string] $Label = 'upload',
        [int] $LimitRateKb = 0
    )
    $arguments = @('--request', 'POST', "$BaseUrl/api/v1/media") + (Get-AuthArguments) +
        @('--form', "file=@$FilePath")
    if ($LimitRateKb -gt 0) { $arguments += @('--limit-rate', "${LimitRateKb}k") }
    return Invoke-Measured -CurlArguments $arguments -Label $Label
}

function Invoke-CreatePost {
    param(
        [Parameter(Mandatory = $true)][string] $MediaId,
        [Parameter(Mandatory = $true)][string] $IdempotencyKey,
        [string] $Label = 'create'
    )
    # --form-string n'a pas de sens ici : le corps est du JSON, ecrit dans un
    # fichier pour qu'aucune valeur ne passe par la ligne de commande.
    $payload = [ordered]@{
        caption        = 'Mesure R1'
        visibility     = 'PUBLIC'
        catalogAssetId = $null
        mediaIds       = @($MediaId)
        hashtags       = @()
    } | ConvertTo-Json -Compress
    $payloadFile = [System.IO.Path]::GetTempFileName()
    Set-Content -LiteralPath $payloadFile -Value $payload -Encoding utf8
    try {
        $arguments = @('--request', 'POST', "$GatewayUrl/api/v1/posts") + (Get-AuthArguments) +
            @('--header', 'Content-Type: application/json',
              '--header', "Idempotency-Key: $IdempotencyKey",
              '--data', "@$payloadFile")
        return Invoke-Measured -CurlArguments $arguments -Label $Label
    }
    finally { Remove-Item -LiteralPath $payloadFile -Force -ErrorAction SilentlyContinue }
}

function Invoke-Publish {
    param(
        [Parameter(Mandatory = $true)][string] $PostId,
        [string] $Label = 'publish'
    )
    $arguments = @('--request', 'POST', "$GatewayUrl/api/v1/posts/$PostId/publish") + (Get-AuthArguments) +
        @('--header', 'Content-Length: 0')
    return Invoke-Measured -CurlArguments $arguments -Label $Label
}

function Get-JsonField {
    param([string] $Body, [string] $Field)
    if ([string]::IsNullOrWhiteSpace($Body)) { return $null }
    try { return ($Body | ConvertFrom-Json).$Field }
    catch { return $null }
}

<# Les statistiques d'un lot : succes, echecs par code, mediane, p95, maximum. #>
function Write-Summary {
    param([string] $Title, [object[]] $Results)
    if ($Results.Count -eq 0) { Write-Host "$Title : aucun appel"; return }

    $ok = @($Results | Where-Object { $_.Status -ge 200 -and $_.Status -lt 300 })
    $failed = @($Results | Where-Object { $_.Status -lt 200 -or $_.Status -ge 300 })
    $durations = @($Results | ForEach-Object { $_.Ms } | Sort-Object)
    $median = $durations[[math]::Floor(($durations.Count - 1) / 2)]
    $p95Index = [math]::Min($durations.Count - 1, [math]::Ceiling(0.95 * $durations.Count) - 1)
    if ($p95Index -lt 0) { $p95Index = 0 }

    Write-Host ''
    Write-Host "=== $Title" -ForegroundColor Cyan
    Write-Host ("  appels        : {0}" -f $Results.Count)
    Write-Host ("  succes        : {0}" -f $ok.Count)
    Write-Host ("  echecs        : {0}" -f $failed.Count)
    if ($failed.Count -gt 0) {
        $failed | Group-Object Status | ForEach-Object {
            $reasons = @($_.Group | Where-Object { $_.Reason } | ForEach-Object { $_.Reason } | Sort-Object -Unique)
            $suffix = if ($reasons.Count -gt 0) { " (" + ($reasons -join ', ') + ")" } else { '' }
            Write-Host ("    HTTP {0} : {1}{2}" -f $_.Name, $_.Count, $suffix) -ForegroundColor Yellow
        }
    }
    Write-Host ("  duree mediane : {0} ms" -f $median)
    Write-Host ("  duree p95     : {0} ms" -f $durations[$p95Index])
    Write-Host ("  duree max     : {0} ms" -f $durations[-1])
}

# --------------------------------------------------------------------------
# 1. Images par la Gateway, avec une creation apres chaque envoi
# --------------------------------------------------------------------------
Write-Host ''
Write-Host "1/6 - $ImageUploads envois d'image et autant de creations, par la Gateway..."
$imageResults = @()
$createResults = @()
$firstPostId = $null
$firstKey = $null
$firstMediaId = $null

for ($i = 1; $i -le $ImageUploads; $i++) {
    $upload = Invoke-Upload -FilePath $ImagePath -Label "image-$i"
    $imageResults += $upload
    if ($upload.Status -lt 200 -or $upload.Status -ge 300) {
        Write-Host ("  envoi {0} : HTTP {1} {2}" -f $i, $upload.Status, $upload.Reason) -ForegroundColor Yellow
        continue
    }
    $mediaId = Get-JsonField -Body $upload.Body -Field 'id'
    if (-not $mediaId) { Write-Host "  envoi $i : reponse sans id" -ForegroundColor Yellow; continue }

    # Une cle NEUVE par creation : on mesure le chemin normal, pas le rejeu.
    $key = [guid]::NewGuid().ToString()
    $create = Invoke-CreatePost -MediaId $mediaId -IdempotencyKey $key -Label "create-$i"
    $createResults += $create
    if ($null -eq $firstPostId -and $create.Status -ge 200 -and $create.Status -lt 300) {
        $firstPostId = Get-JsonField -Body $create.Body -Field 'id'
        $firstKey = $key
        $firstMediaId = $mediaId
    }
}

# --------------------------------------------------------------------------
# 2. Videos par la Gateway
# --------------------------------------------------------------------------
Write-Host ''
Write-Host "2/6 - $VideoUploads envois de video par la Gateway..."
$videoResults = @()
for ($i = 1; $i -le $VideoUploads; $i++) {
    $upload = Invoke-Upload -FilePath $VideoPath -Label "video-$i"
    $videoResults += $upload
    $thumbnailStatus = Get-JsonField -Body $upload.Body -Field 'thumbnailStatus'
    $status = Get-JsonField -Body $upload.Body -Field 'status'
    Write-Host ("  envoi {0} : HTTP {1} en {2} ms, status={3} thumbnailStatus={4}" -f `
        $i, $upload.Status, $upload.Ms, $status, $thumbnailStatus)
}
Write-Host '  Attendu depuis R1 : status=READY et thumbnailStatus=PENDING des la reponse.'
Write-Host '  La vignette est fabriquee ensuite ; relisez GET /api/v1/media/{id} quelques'
Write-Host '  secondes plus tard pour voir thumbnailStatus passer a READY.'

# --------------------------------------------------------------------------
# 3. Gateway contre direct
# --------------------------------------------------------------------------
Write-Host ''
Write-Host '3/6 - le meme envoi, par la Gateway puis en direct...'
$throughGateway = Invoke-Upload -FilePath $ImagePath -Label 'image-gateway'
$direct = Invoke-Upload -FilePath $ImagePath -BaseUrl $MediaServiceUrl -Label 'image-direct'
Write-Host ("  par la Gateway : HTTP {0} en {1} ms {2}" -f $throughGateway.Status, $throughGateway.Ms, $throughGateway.Reason)
Write-Host ("  en direct      : HTTP {0} en {1} ms" -f $direct.Status, $direct.Ms)
$overhead = $throughGateway.Ms - $direct.Ms
Write-Host ("  cout de la Gateway : {0} ms" -f $overhead)
Write-Host '  Les deux envois portent les memes octets : le second retombe sur'
Write-Host "  l'idempotence par empreinte et repond 200, non 201. C'est voulu : la"
Write-Host '  comparaison porte alors sur le seul trajet, sans le stockage.'

# --------------------------------------------------------------------------
# 4. Debit limite
# --------------------------------------------------------------------------
Write-Host ''
Write-Host '4/6 - un envoi a 100 kio/s, pour imiter un reseau mobile lent...'
$slow = Invoke-Upload -FilePath $ImagePath -Label 'image-limitee' -LimitRateKb 100
$expectedSeconds = [math]::Round((Get-Item -LiteralPath $ImagePath).Length / 102400, 1)
Write-Host ("  HTTP {0} en {1} ms (transfert attendu : ~{2} s) {3}" -f $slow.Status, $slow.Ms, $expectedSeconds, $slow.Reason)
if ($slow.Status -ge 200 -and $slow.Status -lt 300) {
    Write-Host '  OK : le transfert lui-meme ne declenche pas le delai de lecture.' -ForegroundColor Green
    Write-Host "  C'est le resultat attendu : yeyamo.gateway.httpclient.read-timeout borne"
    Write-Host "  l'ATTENTE DE LA REPONSE, pas la duree du televersement."
} else {
    Write-Host ("  ECHEC : {0} {1}" -f $slow.Status, $slow.Reason) -ForegroundColor Red
}

# --------------------------------------------------------------------------
# 5. Rejeu d'une cle deja utilisee
# --------------------------------------------------------------------------
Write-Host ''
Write-Host '5/6 - rejeu d une creation avec une cle deja utilisee...'
if ($null -eq $firstPostId) {
    Write-Host '  Ignore : aucune creation n a abouti.' -ForegroundColor Yellow
} else {
    $replay = Invoke-CreatePost -MediaId $firstMediaId -IdempotencyKey $firstKey -Label 'create-rejeu'
    $replayId = Get-JsonField -Body $replay.Body -Field 'id'
    Write-Host ("  HTTP {0} en {1} ms" -f $replay.Status, $replay.Ms)
    if ($replayId -eq $firstPostId) {
        Write-Host ("  OK : la meme publication est rendue ({0}). Aucun doublon." -f $replayId) -ForegroundColor Green
    } else {
        Write-Host ("  ECHEC : une seconde publication a ete creee ({0} puis {1})." -f $firstPostId, $replayId) -ForegroundColor Red
    }
}

# --------------------------------------------------------------------------
# 6. Second publish du meme brouillon
# --------------------------------------------------------------------------
Write-Host ''
Write-Host '6/6 - double publication du meme brouillon...'
if ($null -eq $firstPostId) {
    Write-Host '  Ignore : aucun brouillon disponible.' -ForegroundColor Yellow
} else {
    $published = Invoke-Publish -PostId $firstPostId -Label 'publish-1'
    $again = Invoke-Publish -PostId $firstPostId -Label 'publish-2'
    Write-Host ("  premier  : HTTP {0} en {1} ms" -f $published.Status, $published.Ms)
    Write-Host ("  second   : HTTP {0} en {1} ms" -f $again.Status, $again.Ms)
    $firstAt = Get-JsonField -Body $published.Body -Field 'publishedAt'
    $againAt = Get-JsonField -Body $again.Body -Field 'publishedAt'
    if ($again.Status -ge 200 -and $again.Status -lt 300 -and $firstAt -eq $againAt) {
        Write-Host '  OK : 200 et la meme date de publication. Rien n a ete republie.' -ForegroundColor Green
    } else {
        Write-Host ("  A VERIFIER : HTTP {0}, publishedAt {1} puis {2}." -f $again.Status, $firstAt, $againAt) -ForegroundColor Red
    }
}

# --------------------------------------------------------------------------
# Bilan
# --------------------------------------------------------------------------
Write-Summary -Title "Envois d'image par la Gateway" -Results $imageResults
Write-Summary -Title 'Creations de publication' -Results $createResults
Write-Summary -Title 'Envois de video par la Gateway' -Results $videoResults

$allFailures = @(($imageResults + $createResults + $videoResults) |
    Where-Object { $_.Status -lt 200 -or $_.Status -ge 300 })
Write-Host ''
if ($allFailures.Count -eq 0) {
    Write-Host 'RESULTAT ATTENDU ATTEINT : 0 echec.' -ForegroundColor Green
} else {
    Write-Host ("{0} echec(s). Les raisons de repli ci-dessus disent lesquels." -f $allFailures.Count) -ForegroundColor Red
    Write-Host '  UPSTREAM_READ_TIMEOUT     : media-service a depasse read-timeout (18 s).'
    Write-Host '  TIME_LIMITER_TIMEOUT      : le TimeLimiter a gagne la course -- l ordre'
    Write-Host '                              read-timeout < TimeLimiter est rompu.'
    Write-Host '  CIRCUIT_OPEN              : le disjoncteur mediaUpload ou mediaService est ouvert.'
    Write-Host '  CONNECTION_POOL_EXHAUSTED : la Gateway n a plus de connexion libre.'
}

Remove-Item -LiteralPath $headerFile, $bodyFile -Force -ErrorAction SilentlyContinue
