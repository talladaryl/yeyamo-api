# P4b — Serveur : événement de partenaire, limites après la première vente, fin de la billetterie, équipe par e-mail

Branche `fix/local-stack-bootstrap`. Aucun `git commit`, aucune image construite, aucun conteneur
redémarré : les commandes sont à la fin. Aucun `.env` lu ni affiché.

**Les quatre parties sont faites**, avec leurs tests. Trois écarts assumés et deux défauts trouvés
au passage sont signalés nommément plus bas.

---

## Partie A — Événement de partenaire (event-service)

### Migration `V13__partner_events.sql`

Compatible H2 (vérifiée par `FlywaySchemaValidationTest` côté ticket-service pour V5/V6 ; côté
event-service les tests utilisent `ddl-auto`, voir « Ce qui reste à vérifier ») :

- `events.organizer_type VARCHAR(20) NOT NULL DEFAULT 'EXPLORER'` + `CHECK` sur les deux valeurs ;
- **les événements déjà rattachés à un partenaire passent à `PARTNER`** (`UPDATE … WHERE partner_id IS NOT NULL`) ;
- index `(organizer_type, status, start_at)` ;
- **`events.capacity` devient nullable** ;
- table `event_media (id, event_id, media_id, position, created_at)`, unique sur `(event_id, position)`,
  `CHECK (position BETWEEN 0 AND 4)`, suppression en cascade avec l'événement.

### Création

`POST /api/v1/events` accepte `organizerType` : `EXPLORER` par **défaut**, donc une requête qui ne dit
rien garde **exactement** le comportement actuel des sorties.

Avec `PARTNER` :

- la garde de P3 s'applique, et `PartnerStatusGuard.approvedPartnerId(ownerUserId)` **résout
  l'identifiant du partenaire depuis la projection** ; un statut autre qu'`APPROVED`, ou un partenaire
  absent de la projection, donne **403 `PARTNER_NOT_APPROVED`** avec `details.status` ;
- l'événement naît en **`DRAFT`**, même avec une visibilité `PUBLIC` : `immediatePublicOuting` ne
  s'applique plus qu'aux explorateurs ;
- validation : titre de **3 à 120** caractères (`EVENT_TITLE_INVALID`), description jusqu'à **5 000**
  (`EVENT_DESCRIPTION_TOO_LONG`), au plus **5 images** (`EVENT_MEDIA_TOO_MANY`), `startAt < endAt` et
  `startAt` dans le futur par les règles existantes ;
- **la capacité est facultative** pour un partenaire, et reste obligatoire pour un explorateur :
  `@NotNull` est retiré de `EventRequest`, et le service lève **400 `CAPACITY_REQUIRED`** pour une
  sortie sans capacité.

**« Un `partnerId` envoyé par le client est ignoré »** : plus fort que cela — `EventRequest` **ne
porte aucun champ `partnerId`**. Le client ne peut pas l'envoyer du tout, et le serveur l'écrit
lui-même. Le test `partnerEventIsCreatedAsDraft` le constate.

### Publication et statuts

| Route | Règle |
|---|---|
| `POST /api/v1/events/{id}/publish` | `DRAFT → PUBLISHED`, partenaire propriétaire seulement |
| `POST /api/v1/events/{id}/unpublish` | `PUBLISHED → DRAFT`, **seulement sans vente** |
| `GET /api/v1/events/partner/me?scope=` | `upcoming` (défaut), `draft`, `past` |

- `validateStatusTransition` reçoit un drapeau `partnerEvent` qui ouvre **ces deux transitions et
  rien d'autre** : les transitions des sorties d'explorateurs, des événements administrateur et des
  autres statuts sont inchangées.
- Publier exige **au moins un type de billet actif et au moins une image**, sinon **422
  `EVENT_PUBLISH_REQUIREMENTS_MISSING`** avec `details.missing` valant `["TICKET_TYPE"]`,
  `["MEDIA"]` ou les deux.
- `requirePartnerOwner` compare le `partner_id` de l'événement à celui résolu depuis le JWT : un
  autre partenaire reçoit **404**, pas 403 — l'existence de l'événement ne lui est pas confirmée.
- **`COMPLETED` est déduit à la lecture.** `PartnerEventSummaryResponse` porte `status` (ce qui est en
  base) **et** `presentedStatus` (`COMPLETED` quand `endAt` est passé). Aucun ordonnanceur, rien n'est
  écrit.
- Chaque ligne de la liste porte `soldCount`, `capacity`, `coverMediaId`, le lieu et les deux statuts.

**La galerie** : `replaceGallery` réécrit `event_media` et pose l'image de **position 0** dans
`coverMediaId`, pour que toutes les lectures existantes continuent de trouver une couverture sans
être modifiées.

**Les identifiants de médias ne sont pas vérifiés auprès de media-service.** Je l'ai cherché : il
n'existe aucune route interne de media-service permettant de vérifier qu'un média existe et
appartient à l'appelant. Le prompt demandait de le signaler plutôt que d'inventer — c'est fait. En
l'état, un partenaire peut donc référencer un identifiant de média qui n'est pas le sien ; l'image ne
s'affichera pas si media-service en refuse la lecture, mais rien ne l'empêche à l'écriture.

## Partie B — Résumé de billetterie et limites après la première vente

### Le résumé

`GET /internal/tickets/events/{eventId}/summary` (ticket-service) :

```json
{ "eventId": "…", "activeTypeCount": 2, "issuedCount": 37,
  "typeQuantities": [ { "typeId": "…", "quantityTotal": 50, "issued": 30, "active": true } ],
  "totalQuantity": 80 }
```

`issuedCount` compte les billets **émis et non annulés**, par
`SpringTicketRepository.countIssuedForEvent`, qui exclut `CANCELLED` et `REFUNDED`. **Une réservation
de place en cours ne compte pas** : elle ne produit aucun billet. Le test
`summaryCountsIssuedTicketsOnly` le vérifie avec neuf places réservées et douze billets émis.

### Deux comportements, délibérément différents

`TicketSummaryClient` expose `find()` et `require()` :

- **une écriture** passe par `require()` et est **refusée en 503 `DEPENDENCY_UNAVAILABLE`** si le
  résumé manque. Accepter à l'aveugle laisserait changer la date d'un événement déjà vendu ;
- **une lecture** passe par `find()` et rend simplement `soldCount = null`.

Le test `unavailableSummaryRefusesWritesAndSoftensReads` vérifie les deux dans le même scénario.

### Les verrous

Pour un partenaire, après la première vente (`issuedCount > 0`) : **409 `EVENT_LOCKED_AFTER_SALES`**
avec `details.fields`, si la modification touche `startAt`, `endAt`, ou abaisse la capacité sous
`issuedCount` ; et pour le retour en brouillon, `details.fields = ["status"]`.

**Toujours**, avec ou sans vente : une capacité inférieure à `totalQuantity` donne **409
`EVENT_CAPACITY_BELOW_TICKET_QUANTITIES`** avec `details.totalQuantity`.

**L'annulation** par un partenaire d'un événement `PARTNER` donne **403 `EVENT_CANCEL_ADMIN_ONLY`**.
La voie administrateur (`privileged = true`) n'est soumise à aucun de ces verrous, et les sorties
`EXPLORER` gardent leur comportement d'annulation.

**Un écart à signaler** : le verrou ne porte **pas** sur `placeId` ni sur les champs `location*`,
parce que `EventUpdateRequest` **ne les contient pas** — la mise à jour d'un événement ne permet
aujourd'hui de changer ni le lieu ni l'adresse, par aucune route. Le lieu est donc immuable après la
création, ce qui est plus strict que ce que demandait le prompt. Quand P4c ouvrira le changement de
lieu, c'est là qu'il faudra ajouter le verrou ; `enforcePartnerLocks` est l'endroit.

## Partie C — Fin de la billetterie (ticket-service)

### La devise

`CurrencyByCountry` : zone CEMAC (`CM, GA, CF, TD, CG, GQ`) → **`XAF`** ; zone UEMOA
(`CI, SN, BJ, BF, ML, NE, TG, GW`) → **`XOF`** ; tout autre pays → `null`, à l'appelant de décider
plutôt que de deviner une monnaie.

**Je n'ai pas trouvé de carte des devises réutilisable** : country-config-service a bien un
`CountryCurrency`, mais il n'est pas exposé par une route que ticket-service puisse appeler, et
`CountryConfigClient` de shared-lib ne la rend pas. D'où cette table de correspondance dans le
service, comme le prompt l'autorisait.

`configure()` **ignore désormais la devise proposée par le client** quand le pays de l'événement en
donne une : `resolveCurrency` interroge event-service. Le test
`countryCurrencyWinsOverTheClient` passe `XOF` pour un événement `CM` et obtient `XAF`.

**Le rattrapage des lignes existantes.** Une migration SQL **ne peut pas** corriger seule : le pays
de l'événement vit dans event-service. `CurrencyCatchup` (un `ApplicationRunner`) parcourt donc les
configurations au démarrage, demande le pays de chaque événement et corrige la devise, une seule
fois, avec une trace dans `ticket_catchups` (`V6__currency_catchup.sql`). La trace
`event=CURRENCY_CATCHUP_DONE examined=… changed=…` donne **le nombre exact de lignes corrigées** —
je ne peux pas vous le donner ici sans base de données en marche, et la commande pour le lire est
en §5 des commandes.

Le rattrapage **n'échoue jamais le démarrage** : si event-service ne répond pas, il est reporté au
prochain redémarrage (`CURRENCY_CATCHUP_POSTPONED`).

### La configuration créée au premier type

`POST /api/v1/partners/{partnerId}/tickets/events/{eventId}/types` crée la configuration si elle
n'existe pas. **Le partenaire et la devise viennent d'event-service**, par
`GET /internal/events/{id}/capacity` ; si le partenaire de l'événement ne correspond pas à celui de
l'URL, c'est un refus. Le test `configurationIsScopedToTheOwningPartner` le vérifie.

### Capacité, périodes, après-vente

| Règle | Code | Statut |
|---|---|---|
| somme des quantités > capacité de l'événement | `TICKET_CAPACITY_EXCEEDED` | 409 |
| période de vente incohérente ou finissant après le début | `TICKET_SALES_PERIOD_INVALID` | 422 |
| supprimer un type qui a vendu | `TICKET_TYPE_HAS_SALES` | 409 |
| quantité sous les billets émis | `TICKET_QUANTITY_BELOW_SOLD` | 409 |
| event-service muet | `DEPENDENCY_UNAVAILABLE` | 503 |

Périodes par défaut : `salesStartAt` = maintenant, `salesEndAt` = **début de l'événement**. Sans
capacité définie, aucune limite de quantité (`noCapacityMeansNoLimit`).

**Routes ajoutées**, toutes sous `allowWrite()` (permission d'équipe **et** statut du partenaire) :

- `POST /api/v1/partners/{partnerId}/tickets/events/{eventId}/types` — ajoute un type, crée la
  configuration au premier appel ;
- `PUT /api/v1/partners/{partnerId}/tickets/types/{typeId}` — modifie ;
- `PATCH /api/v1/partners/{partnerId}/tickets/types/{typeId}/active` — **désactive sans supprimer** ;
- `DELETE /api/v1/partners/{partnerId}/tickets/types/{typeId}` — supprime, refusé dès qu'il a vendu.

La quantité minimale d'un type passe de `@Min(0)` à **`@Min(1)`**.

### Le maximum par commande

Conformément à la décision 4, il reste celui de la configuration de vente
(`max_tickets_per_buyer`, 10 par défaut), **donc par événement**. Aucune colonne ajoutée.

## Partie D — Équipe (ticket-service, auth-service)

### La recherche par adresse

`POST /internal/users/lookup-by-email` (auth-service). Quatre précautions, chacune pour une raison :

1. **l'adresse arrive dans le corps**, jamais dans l'URL — une URL finit dans les journaux d'accès du
   serveur et de la Gateway ;
2. **rien n'est journalisé de l'adresse**, pas même tronquée : la trace dit seulement
   `event=INTERNAL_USER_LOOKUP found=true|false` ;
3. **la réponse ne porte que `authUserId`** — le record n'a qu'un seul composant, et un test le
   vérifie par réflexion pour qu'un ajout futur casse le test ;
4. **un compte inconnu et un compte inactif rendent le même 404**, pour que la réponse ne révèle pas
   lequel des deux.

L'adresse est normalisée (coupée, en minuscules) avant la recherche.

### L'ajout d'un membre

`POST /api/v1/partners/{partnerId}/tickets/staff/by-email`, corps `{ "email": "…", "eventId": "…" }`.

- Réponse : `assignmentId`, `displayName`, `eventId`, `role`. **Ni l'adresse, ni l'identifiant du
  compte, ni rien d'autre.** Le nom affiché vient de user-service ; s'il ne répond pas, l'ajout
  aboutit quand même avec l'identifiant en guise de nom — un confort ne doit pas bloquer une
  opération.
- Compte inconnu ou inactif : **404 `STAFF_ACCOUNT_NOT_FOUND`**.
- **Limitation : 20 recherches par heure et par partenaire**, au-delà **429
  `STAFF_LOOKUP_RATE_LIMITED`**. Comptée en base (`staff_lookup_attempts`,
  `V5__staff_invitations.sql`) et non en mémoire, pour qu'elle tienne entre plusieurs instances.
  **L'adresse recherchée n'est pas stockée** : seuls le partenaire et la date le sont. On compte des
  tentatives, on ne garde pas un carnet d'adresses.
- La limite est vérifiée **avant** tout appel à auth-service : le test `lookupsAreRateLimited`
  constate qu'aucune tentative n'est enregistrée et qu'aucune affectation n'est faite.
- Sans jeton interne configuré, la recherche est **refusée** (`DEPENDENCY_UNAVAILABLE`), jamais
  tentée.

### Le rôle

**Décision 3 appliquée : le scanneur est `ACCESS_CONTROLLER`.** Aucune valeur d'énumération n'a été
ajoutée, aucune affectation existante n'a été migrée. `requirePartnerRole` refuse en **403
`STAFF_ROLE_FORBIDDEN`** tout autre rôle envoyé par un partenaire, sur les trois routes concernées
(`/staff`, `/staff/by-email`, `/events/{e}/staff/{a}/role`). L'administrateur garde tous les rôles.

### La liste du membre

`GET /api/v1/tickets/staff/me/events` : les événements que le compte appelant contrôle, avec titre,
dates, lieu, `eventId` et rôle. Les affectations révoquées, expirées, et les événements terminés
depuis plus d'un jour sont écartés. **Aucune donnée de vente, aucun montant, aucun acheteur** : un
scanneur n'a besoin que de savoir où se présenter.

### Deux limites de l'existant, signalées plutôt que contournées

- **La portée « tous les événements du partenaire » n'existe pas.** `event_staff_assignments.event_id`
  est **non nul** et la clé fonctionnelle est `(eventId, userId)`
  (`TicketManagementService.assign`). Une affectation `eventId = null` est donc impossible en base.
  L'ajout se fait **événement par événement**, comme le prompt l'autorisait en repli. Le code de
  `StaffEventsController.describe` traite déjà le cas `null` pour le jour où une migration le
  permettra.
- **Le scan exige l'autorisation `SCOPE_ticket:scan`** dans la configuration de sécurité existante
  (`SecurityConfig`, `POST /api/v1/tickets/scan`). `ScanService` vérifie bien l'affectation, mais un
  membre d'équipe dont le JWT ne porte pas ce scope sera arrêté **avant** d'y arriver. Je n'ai pas
  touché à l'attribution des scopes : à vérifier au test 9, et c'est le point le plus probable
  d'échec de bout en bout.

---

## Deux défauts trouvés au passage

1. **Les routes `/internal/**` de ticket-service et d'auth-service étaient fermées par le JWT.**
   Leurs `SecurityConfig` finissent par `anyRequest().authenticated()` et ne listaient pas
   `/internal/**` — contrairement à event-service (`SecurityConfig:27`). Mes nouvelles routes
   internes auraient exigé **à la fois** un JWT et le jeton interne, ce qu'aucun appelant
   service-à-service n'a. J'ai ajouté `.requestMatchers("/internal/**").permitAll()` dans les deux :
   la protection reste entière, assurée par `InternalServiceTokenFilter`, qui refuse tout quand aucun
   jeton n'est configuré.

2. **`routes[24].order` est défini deux fois dans la Gateway** :
   `api-gateway.properties:207` vaut `-10` et `:209` vaut `-200`. La dernière valeur gagne, donc
   `-200`, donc ticket-service passe **avant** partner-service (`-100`) et
   `/api/v1/partners/*/tickets/**` arrive bien au bon service. **Cela fonctionne par accident de
   l'ordre des lignes** : si quelqu'un réordonne ce fichier, toutes les routes de billetterie du
   partenaire basculeront silencieusement vers partner-service. Je n'y ai pas touché — ce n'était pas
   dans le périmètre — mais c'est une ligne à supprimer.

---

## Routes internes ajoutées

| Chemin | Service | Appelant | Protection |
|---|---|---|---|
| `GET /internal/tickets/events/{eventId}/summary` | ticket-service | event-service (`TicketSummaryClient`) | `X-Internal-Token`, `InternalServiceTokenFilter` |
| `GET /internal/events/{id}/capacity` | event-service | ticket-service (`EventDetailsClient`) | idem |
| `POST /internal/users/lookup-by-email` | auth-service | ticket-service (`StaffInvitationService`) | idem, **e-mail dans le corps** |

Les deux clients ont un délai de lecture de **3 secondes** et traduisent toute panne en refus, jamais
en acceptation.

## Migrations

| Service | Migration | Contenu |
|---|---|---|
| event-service | `V13__partner_events.sql` | `organizer_type`, `capacity` nullable, `event_media` |
| ticket-service | `V5__staff_invitations.sql` | `staff_lookup_attempts` |
| ticket-service | `V6__currency_catchup.sql` | `ticket_catchups` |

---

## Vérifications exécutées

| Service | `mvn -o test` |
|---|---|
| event-service | **72 tests, 0 échec** (58 avant, +14) |
| ticket-service | **69 tests, 0 échec** (49 avant, +20) |
| auth-service | **127 tests, 0 échec** (122 avant, +5) |

user-service n'a pas été touché : le nom affiché est lu par sa route publique existante.

**Deux tests existants adaptés, et pourquoi :**

- `EventPlaceCreationContractTest.requiresTheMandatoryMobileFields` attendait **4** violations de
  schéma, il en attend **3**. C'est la conséquence directe de rendre `capacity` facultative : le
  schéma ne la refuse plus, `EventService` l'exige pour une sortie d'explorateur. Le test
  `capacityIsOptionalOnlyForPartners` couvre la règle déplacée, dans les deux sens.
- `EventSocialDistributionTest` construisait `EventService` avec 7 arguments. J'ai ajouté un
  **constructeur de compatibilité** à 7 arguments plutôt que de modifier six appels : sans les trois
  collaborateurs de P4b, la branche partenaire est simplement inactive, ce qui est exactement ce que
  ces tests veulent.

Aucune assertion existante n'a été affaiblie.

---

## Commandes PowerShell

À lancer depuis `E:\Daryl\yeyamo-api`. **Rien n'a été exécuté.**

### 1. Arrêt

```powershell
docker compose stop event-service ticket-service auth-service
```

### 2. Construction, un service à la fois

```powershell
foreach ($s in @("event-service","ticket-service","auth-service")) {
  Write-Host "=== $s"
  Push-Location "E:\Daryl\yeyamo-api\$s"
  mvn -o -DskipTests package
  if (-not $?) { Write-Host "ECHEC $s"; Pop-Location; break }
  Pop-Location
  docker compose build $s
}
```

### 3. Redémarrage par paliers

```powershell
docker compose up -d postgres redpanda
Start-Sleep -Seconds 20
docker compose up -d config-server registry-service
Start-Sleep -Seconds 30

# auth-service d'abord : ticket-service lui demandera les comptes.
docker compose up -d auth-service
Start-Sleep -Seconds 30

# event-service joue V13.
docker compose up -d event-service
Start-Sleep -Seconds 40
docker compose logs --tail 30 event-service

# ticket-service joue V5 et V6, puis lance le rattrapage de devise.
docker compose up -d ticket-service
Start-Sleep -Seconds 40
docker compose logs --tail 60 ticket-service | Select-String "CURRENCY_CATCHUP"

docker compose up -d api-gateway
Start-Sleep -Seconds 20
docker compose ps
```

### 4. Vérification Flyway

```powershell
docker compose exec -T postgres psql -U postgres -d yeyamo_event -c `
  "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 2;"
docker compose exec -T postgres psql -U postgres -d ticket_service_db -c `
  "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;"

# La capacite est bien devenue facultative, et organizer_type existe.
docker compose exec -T postgres psql -U postgres -d yeyamo_event -c `
  "SELECT column_name, is_nullable FROM information_schema.columns WHERE table_name='events' AND column_name IN ('capacity','organizer_type');"
docker compose exec -T postgres psql -U postgres -d yeyamo_event -c `
  "SELECT organizer_type, count(*) FROM events GROUP BY organizer_type;"
```

### 5. Combien de devises ont été corrigées

```powershell
docker compose exec -T postgres psql -U postgres -d ticket_service_db -c `
  "SELECT id, rows_examined, rows_changed, completed_at FROM ticket_catchups;"
# Les billetteries restees en XOF, a examiner a la main si leur evenement est camerounais :
docker compose exec -T postgres psql -U postgres -d ticket_service_db -c `
  "SELECT currency, count(*) FROM ticket_sale_configurations GROUP BY currency;"
```

---

## Tests manuels par requêtes

Collez votre jeton de partenaire approuvé dans `$T`, celui d'un explorateur dans `$E`, celui du
membre d'équipe dans `$M`. La Gateway est sur `http://localhost:8083`.

```powershell
$T = "<jeton du partenaire approuve>"
$E = "<jeton d'un compte explorateur>"
$M = "<jeton du membre d'equipe>"
$G = "http://localhost:8083"
```

### 1. Créer un événement de partenaire (brouillon)

```powershell
curl.exe -X POST "$G/api/v1/events" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{
    "organizerType":"PARTNER",
    "title":"Concert au bord du fleuve",
    "description":"Une soiree de musique live a Douala.",
    "startAt":"2027-01-15T18:00:00Z","endAt":"2027-01-15T21:00:00Z",
    "capacity":100,
    "locationName":"Place du Gouvernement","locationAddress":"Bonanjo, Douala",
    "locationLatitude":4.0469,"locationLongitude":9.6966,
    "countryCode":"CM",
    "mediaIds":["<identifiant de media deja envoye a media-service>"]
  }'
# Attendu : 201, "status":"DRAFT". Notez l'identifiant dans $EV.
$EV = "<identifiant de l'evenement>"
```

### 2. Un type payant à 100 FCFA et un type gratuit

```powershell
$P = "<identifiant du partenaire, celui de GET /api/v1/partners/me>"

curl.exe -X POST "$G/api/v1/partners/$P/tickets/events/$EV/types" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{
    "code":"STD","name":"Entree standard","price":100,"quantity":50 }'

curl.exe -X POST "$G/api/v1/partners/$P/tickets/events/$EV/types" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{
    "code":"FREE","name":"Invitation","price":0,"quantity":20 }'

# Le bareme, pour verifier les 95 FCFA annonces au partenaire :
curl.exe "$G/api/v1/tickets/fees" -H "Authorization: Bearer $T"
```

### 3. Publier

```powershell
# Sans image, la publication doit etre refusee en 422 avec details.missing = ["MEDIA"].
curl.exe -X POST "$G/api/v1/events/$EV/publish" -H "Authorization: Bearer $T"
# Apres avoir ajoute une image par PUT /api/v1/events/$EV (mediaIds), elle doit passer.
```

### 4. L'explorateur le voit

```powershell
curl.exe "$G/api/v1/events/upcoming" -H "Authorization: Bearer $E"
curl.exe "$G/api/v1/tickets/events/$EV/types" -H "Authorization: Bearer $E"
# Et la liste du partenaire, avec le nombre vendu :
curl.exe "$G/api/v1/events/partner/me?scope=upcoming" -H "Authorization: Bearer $T"
```

### 5. Acheter un billet gratuit

```powershell
$FREE = "<identifiant du type gratuit>"
curl.exe -X POST "$G/api/v1/tickets/hold" -H "Authorization: Bearer $E" `
  -H "Idempotency-Key: $([guid]::NewGuid())" -H "Content-Type: application/json" `
  --data-raw "{`"eventId`":`"$EV`",`"ticketTypeId`":`"$FREE`",`"quantity`":2}"

$HOLD = "<identifiant de la reservation>"
# Sans operateur ni numero : la commande doit revenir PAID / CONFIRMED.
curl.exe -X POST "$G/api/v1/tickets/orders" -H "Authorization: Bearer $E" `
  -H "Content-Type: application/json" --data-raw "{`"holdId`":`"$HOLD`"}"

curl.exe "$G/api/v1/tickets/my-tickets" -H "Authorization: Bearer $E"
```

### 6. Changer la date après vente

```powershell
curl.exe -X PUT "$G/api/v1/events/$EV" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{
    "title":"Concert au bord du fleuve",
    "description":"Une soiree de musique live a Douala.",
    "startAt":"2027-02-20T18:00:00Z","endAt":"2027-02-20T21:00:00Z" }'
# Attendu : 409 EVENT_LOCKED_AFTER_SALES, details.fields contenant startAt et endAt.

# Le retour en brouillon aussi :
curl.exe -X POST "$G/api/v1/events/$EV/unpublish" -H "Authorization: Bearer $T"
# Attendu : 409, details.fields = ["status"].

# Et l'annulation :
curl.exe -X PATCH "$G/api/v1/events/$EV/status" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{"status":"CANCELLED"}'
# Attendu : 403 EVENT_CANCEL_ADMIN_ONLY.

# Ce qui reste permis : ajouter un type, en desactiver un.
curl.exe -X PATCH "$G/api/v1/partners/$P/tickets/types/$FREE/active" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{"active":false}'
```

### 7. Ajouter un membre par son adresse

```powershell
curl.exe -X POST "$G/api/v1/partners/$P/tickets/staff/by-email" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" `
  --data-raw "{`"email`":`"<adresse du membre>`",`"eventId`":`"$EV`"}"
# Attendu : assignmentId, displayName, eventId, role = ACCESS_CONTROLLER. Pas d'adresse en retour.

# Une adresse inconnue :
curl.exe -X POST "$G/api/v1/partners/$P/tickets/staff/by-email" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" --data-raw '{"email":"personne@nulle-part.test"}'
# Attendu : 404 STAFF_ACCOUNT_NOT_FOUND.

# Un role plus large :
curl.exe -X POST "$G/api/v1/partners/$P/tickets/staff" -H "Authorization: Bearer $T" `
  -H "Content-Type: application/json" `
  --data-raw "{`"eventId`":`"$EV`",`"userId`":`"<id>`",`"role`":`"EVENT_MANAGER`",`"validFrom`":`"2026-11-24T00:00:00Z`",`"validUntil`":`"2027-12-31T00:00:00Z`"}"
# Attendu : 403 STAFF_ROLE_FORBIDDEN.

# Et la limitation, en repetant la recherche 21 fois :
1..21 | ForEach-Object {
  curl.exe -s -o NUL -w "%{http_code}`n" -X POST "$G/api/v1/partners/$P/tickets/staff/by-email" `
    -H "Authorization: Bearer $T" -H "Content-Type: application/json" `
    --data-raw '{"email":"inconnu@exemple.test"}'
}
# Attendu : vingt 404, puis 429 STAFF_LOOKUP_RATE_LIMITED.
```

### 8. Le membre voit ses événements

```powershell
curl.exe "$G/api/v1/tickets/staff/me/events" -H "Authorization: Bearer $M"
# Attendu : l'evenement, avec titre, dates, lieu et role. Aucun montant, aucun acheteur.
```

### 9. Le membre scanne un billet

```powershell
curl.exe -X POST "$G/api/v1/tickets/scan" -H "Authorization: Bearer $M" `
  -H "Content-Type: application/json" --data-raw '{"qrToken":"<jeton du QR>","eventId":"'$EV'"}'
# Attendu : succes.
# Avec le jeton d'un compte non membre : 403.
```

**Si ce test 9 renvoie 403 pour un membre pourtant affecté**, la cause la plus probable est
l'autorisation `SCOPE_ticket:scan` exigée par la configuration de sécurité, et non l'affectation
elle-même (voir Partie D, « deux limites de l'existant »). Vérifiez les scopes du JWT du membre avant
de chercher ailleurs.

---

## Ce qui reste à vérifier

1. **Les migrations d'event-service ne sont pas jouées par ses tests** : `spring.flyway.enabled=false`
   et `ddl-auto=create-drop` (`src/test/resources/application.properties`). `V13` est écrite en SQL
   compatible H2, mais contrairement à ticket-service — qui a un `FlywaySchemaValidationTest` — rien
   ne le prouve automatiquement. C'est la vérification Flyway de §4 qui le tranchera.
2. **Les identifiants de médias ne sont pas vérifiés** (Partie A) : aucune route interne de
   media-service ne le permet.
3. **La portée « tous les événements »** et **le scope de scan** (Partie D).
4. **`routes[24].order` en double** dans la Gateway.
