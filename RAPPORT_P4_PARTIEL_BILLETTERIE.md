# P4 — Livraison partielle : commande d'œuvre fermée, barème des frais, billets gratuits

Branche `fix/local-stack-bootstrap`. Aucun `git commit`, aucune image construite, aucun conteneur
redémarré : les commandes sont à la fin. Aucun `.env` lu ni affiché.

> **À lire d'abord.** P4 couvre six services et un parcours mobile en cinq étapes. **Je n'ai pas
> tout fait.** Ce qui est livré est complet, compilé et testé ; ce qui ne l'est pas est listé
> nommément dans « Ce qui n'est pas fait », avec l'ordre dans lequel le reprendre. Je préfère vous
> dire cela que vous rendre six services à moitié câblés.

**Livré et testé** : Partie 0 (la commande d'œuvre), et la partie monétaire de la Partie 4 (barème,
fin du supplément acheteur, billets gratuits, plancher de prix), plus les huit messages d'erreur du
mobile.

---

## Étape 0 — Ce que j'ai vérifié

Chaque constat porte un fichier:ligne. Je distingue **vérifié dans le code** et **déduit**.
Les points 4 (place-service), 5 (media-service) et 8 (commission de plateforme) **n'ont pas été
lus** : ils servaient les Parties 3 et 6, que je n'ai pas faites.

### 1. event-service

| Élément | Constat | Référence |
|---|---|---|
| Lieu | `placeId`, plus `locationName`, `locationAddress`, `locationLatitude`, `locationLongitude` — l'événement sait donc déjà porter une adresse et un point sans lieu rattaché | `models/Event.java:49-67` |
| Couverture | **une seule** image : `coverMediaId` | `models/Event.java:77` |
| Capacité | `@Column(nullable = false) private Integer capacity` — **obligatoire aujourd'hui** | `models/Event.java:116-117` |
| Partenaire | `partnerId` **et** `ownerUserId` | `models/Event.java:50-52` |
| Statuts | `DRAFT, PENDING, PENDING_REVIEW, PUBLISHED, SUSPENDED, REJECTED, ARCHIVED, CANCELLED, COMPLETED` | `enums/EventStatus.java:3-13` |
| Transitions | `DRAFT → PENDING_REVIEW` ou `ARCHIVED` ; `PENDING/PENDING_REVIEW → PUBLISHED, CANCELLED, REJECTED, ARCHIVED` ; `PUBLISHED → CANCELLED, COMPLETED` | `service/EventService.java:514-532` |

**Différence actuelle entre une sortie d'explorateur et un événement de partenaire** : il n'y en a
**aucune dans le modèle de création**. `POST /api/v1/events` publie **immédiatement** tout événement
dont la visibilité est `PUBLIC`, en `PUBLISHED` (`EventService.java` : `immediatePublicOuting`), et
ne renseigne **jamais** `partnerId` — seule la voie administrateur le fait
(`service/AdminEventService.java:12`). C'est ce que P3 avait déjà relevé, et c'est ce que la
Partie 1 doit changer.

**Trois conséquences pour la Partie 1**, à retenir avant de la reprendre :
- il faut une migration pour **rendre `capacity` facultative** et pour la galerie de 1 à 5 images
  (une table `event_media`, le `coverMediaId` actuel ne suffit pas) ;
- `DRAFT` ne peut pas aller directement à `PUBLISHED` dans les transitions existantes : la table de
  correspondance demandée par le prompt impose de revoir `validateStatusTransition` ;
- `COMPLETED` n'a **aucun** mécanisme automatique : rien ne le pose aujourd'hui.

### 2. ticket-service

| Élément | Constat | Référence |
|---|---|---|
| Configuration de vente | `ticket_sale_configurations` : `event_id` (unique), `partner_id`, `sales_start_at`, `sales_end_at`, `status`, `max_tickets_per_buyer` (défaut 10), `currency` (défaut `XOF`) | `V1__create_ticket_tables.sql:5-18` |
| Types de billets | `ticket_types` : `code`, `name`, `description`, `price DECIMAL(15,2)`, `quantity_total`, `quantity_reserved`, `quantity_sold`, `sales_start_at`, `sales_end_at`, `access_zone`, `gate_instructions`, `status` | `V1__create_ticket_tables.sql:24-41` |
| Lien à l'événement | **indirect** : le type appartient à une configuration, et la configuration porte `event_id` | `V1__create_ticket_tables.sql:26` |
| Routes partenaire | `PUT /configuration`, `POST /configurations/{id}/types`, `GET /events/{e}/types`, `POST /staff`, `GET /events/{e}/staff`, `PUT /events/{e}/staff/{a}/role`, `DELETE /staff/{id}` | `interfaces/rest/PartnerTicketController.java:8-17` |
| Achat | `POST /tickets/hold` puis `POST /tickets/orders` | `interfaces/rest/UserTicketController.java:40,74` |

**Deux constats qui contredisaient les décisions de l'utilisateur** — tous deux corrigés ci-dessous :

1. **L'acheteur payait un supplément de 5 %.** `serviceFeePercent` valait `5.0` par défaut et était
   **ajouté** au total : `total = subtotal − discount + serviceFee`
   (`application/OrderService.java:35, 99-105`). La décision 3 dit l'inverse : l'acheteur paie le
   prix du partenaire, et les frais sont **déduits** de ce que le partenaire reçoit.
2. **Un prix à 0 partait en paiement.** Rien ne distinguait un billet gratuit : la commande
   demandait un opérateur, un numéro et un pays (`OrderService.java:51-53`, validations en tête de
   méthode), puis publiait une demande de paiement de 0 (`publishPaymentRequested`). Un billet
   gratuit était donc impossible.

**Équipe** : `event_staff_assignments`, rôles `EVENT_MANAGER, ACCESS_CONTROLLER, CASHIER, SUPERVISOR`
(`domain/model/StaffRole.java:6-25`) — **il n'existe pas de rôle `SCANNER`** : c'est
`ACCESS_CONTROLLER` qui contrôle les accès. Un membre est ajouté **par identifiant de compte**
(`userId`), pas par adresse e-mail (`TicketManagementService.assign`, ligne 10). La route de scan est
`POST /api/v1/tickets/scan` (`interfaces/rest/ScanController.java:29`).

**Bonne nouvelle pour la Partie 5** : l'autorisation du scan **existe déjà et est correcte**.
`ScanService` vérifie l'habilitation du scanneur (`application/ScanService.java:71`) et refuse un
compte non affecté (`ligne 151`, via `existsActiveAssignment`, `ligne 172`). Il reste à l'ajout par
e-mail et au raccordement mobile.

### 3. partner-service — permissions d'équipe

`GET /api/v1/partners/{p}/staff/permissions/{x}` est appelée par ticket-service avant chaque écriture
(`PartnerTicketController.allow`, ligne 19), et depuis P3 elle est doublée du contrôle de statut
(`allowWrite`). L'ajout d'un membre côté partner-service se fait par `PartnerStaffService`.

### 6. commerce-service — la commande d'œuvre

`POST /api/v1/commerce/artwork-orders` (`interfaces/ArtworkCommerceController.java:76`) →
`ArtworkCommerceService.createOrder` (ligne 90), qui charge l'offre verrouillée et lit
`offer.artisanPartnerId`, **une chaîne** (ligne 115). Les dépôts sont scannés sur tout le paquet
`com.yeyamo_mobile.api.commerce_service` (`persistence/ArtworkCommerceJpaConfig.java:1`) : un nouveau
sous-paquet est donc découvert sans configuration.

### 7. Mobile

Les écrans `src/app/(partner)/add-event-step1..4.tsx` et `add-place-step1..4.tsx` existent. Je ne les
ai **pas** ouverts en détail : la Partie 6 n'est pas faite, et je ne veux pas rapporter comme vérifié
ce que je n'ai pas lu.

---

## Partie 0 — La commande d'œuvre est fermée

C'était le reliquat de P3 : le seul chemin de vente encore ouvert chez un partenaire suspendu.

- **commerce-service** reçoit les six mêmes classes que les quatre services de P3, dans
  `com.yeyamo_mobile.api.commerce_service.partner` : `PartnerStatusProjection` (clé `partner_id` en
  `VARCHAR(60)`, comme `artisanPartnerId`), son dépôt, `PartnerStatusConsumer`,
  `PartnerStatusException`, son `@RestControllerAdvice` et `PartnerStatusGuard`.
- Migration `V8__partner_status_projection.sql`, compatible H2.
- Groupe de consommateurs `…-partner-status`, curseur `last_event_at` : un événement rejoué ou plus
  ancien est ignoré.
- `ArtworkCommerceService.createOrder` appelle `requireSellable(offer.artisanPartnerId)`
  **immédiatement après le verrouillage de l'offre**, avant toute réservation de stock → **409
  `PARTNER_UNAVAILABLE`**. Les commandes déjà payées ne sont pas touchées : la garde est à la
  création.
- La garde est injectée par un constructeur facultatif, comme les autres collaborateurs optionnels
  du service : absente (tests unitaires qui construisent le service à la main), elle n'est pas
  appelée ; présente (le service en marche), elle l'est toujours.

**Tests** : `PartnerStatusProjectionTests`, 12 cas — achat refusé si suspendu, accepté si approuvé,
écriture refusée en `SUSPENDED` et en `SUBMITTED`, partenaire inconnu refusé, événement rejoué
ignoré, événement plus ancien ignoré, lecture du partenaire permise.

## Partie 4 — Ce qui est livré : le barème et les billets gratuits

### L'acheteur ne paie plus de supplément

`yeyamo.tickets.service-fee-percent` passe de **5,0 à 0**
(`ticket-service/src/main/resources/application.properties`). Le total d'une commande vaut donc
exactement `prix × quantité − remise`. La colonne `service_fee` est conservée, à zéro : aucune
migration, et les commandes anciennes gardent leur valeur.

**C'est un changement de comportement monétaire que je signale explicitement** : avant ce prompt,
un billet affiché à 1 000 FCFA était facturé 1 050 FCFA.

### Le barème des déductions

`FeeSchedule` (`application/FeeSchedule.java`) porte `yeyamo.fees.platform-rate` (0,03) et
`yeyamo.fees.provider-rate` (0,015), leur somme, le minimum d'un billet payant (100 FCFA), et
`partnerShare(prix)` = `prix × (1 − 0,045)` arrondi à l'entier **inférieur** — 100 FCFA donne bien
**95**, 5 000 donne 4 775.

`GET /api/v1/tickets/fees` (authentifiée) expose le barème, et y ajoute `buyerSurchargeRate` à zéro,
pour que l'intention soit lisible dans la réponse elle-même. **Aucun montant de reversement n'est
calculé ni stocké** : c'est P6, comme demandé.

### Les billets gratuits

Dans `OrderService.createOrder` :

- les validations de paiement (opérateur, numéro, pays) **descendent après le calcul du total** et ne
  s'appliquent qu'à une commande payante ;
- une commande dont le total est nul est **confirmée sur place** : `paymentStatus = CONFIRMED`,
  `status = PAID`, place consommée (`inventory.confirmSale`), billets émis avec leur QR
  (`issuance.issueTickets`), et **aucune** demande de paiement publiée ;
- la réservation de place de 15 minutes reste la première étape : le parcours est le même, sans
  paiement ;
- **plafond de 10 billets gratuits** par compte et par événement, compté sur les billets non annulés
  issus de commandes à total nul (`SpringTicketRepository.countFreeTicketsHeld`) → **409
  `FREE_TICKET_LIMIT_REACHED`** avec `details.limit`.

Aucun cycle de dépendances : `InventoryService` et `TicketIssuanceService` ne dépendent que de
dépôts, du service de QR et de l'outbox (`TicketIssuanceService.java:19-40`).

### Le plancher de prix

`TicketManagementService.validatePrice` : `0` est accepté (gratuit), `≥ 100` est accepté, **1 à 99
est refusé** → **422 `TICKET_PRICE_TOO_LOW`** avec `details.minimum`. La quantité minimale passe de
0 à **1**.

`TicketBusinessExceptionHandler` traduit les deux nouvelles exceptions en réponses `code` /
`detail` / `details`.

### Les messages du mobile

Les huit codes demandés sont dans `src/services/api/server-error-codes.ts` et traduits dans
`src/services/api/errors.ts`, donc garantis par le contrat de compilation
(`Record<TranslatedErrorCode, string>`) : `EVENT_PUBLISH_REQUIREMENTS_MISSING`,
`EVENT_LOCKED_AFTER_SALES`, `EVENT_CANCEL_ADMIN_ONLY`, `TICKET_PRICE_TOO_LOW`,
`TICKET_CAPACITY_EXCEEDED`, `FREE_TICKET_LIMIT_REACHED`, `STAFF_ACCOUNT_NOT_FOUND`,
`TICKET_SCAN_FORBIDDEN`. Les phrases sont celles du prompt.

---

## Vérifications exécutées

| Service | `mvn -o test` |
|---|---|
| commerce-service | **37 tests, 0 échec** (25 avant, +12) |
| ticket-service | **49 tests, 0 échec** (42 avant, +7) |

| Surface | Résultat |
|---|---|
| Mobile `tsc` | **17 erreurs, la base exacte, aucune nouvelle** |

**Un test existant adapté** : `OrderServiceMobileMoneyTest` construisait `OrderService` avec six
arguments et un taux de 5,0. Je l'ai passé à la nouvelle signature et à un taux nul. Ses assertions
portent sur l'opérateur, le numéro, le pays et le fait que la demande de paiement reprend le total
de la commande — **aucune assertion de montant n'a été affaiblie** ; je l'ai vérifié ligne par ligne
avant de changer le taux.

---

## Ce qui n'est pas fait

Dans l'ordre où je reprendrais :

1. **Partie 1 — l'événement de partenaire.** Rien n'est commencé. Il faut : `organizerType`
   (`EXPLORER` par défaut, `PARTNER`), le `partner_id` renseigné **par le serveur** depuis la
   projection de P3, une migration pour rendre `capacity` facultative et pour la galerie de 1 à 5
   images, la révision de `validateStatusTransition` (`DRAFT → PUBLISHED` est aujourd'hui interdit),
   l'exigence d'un type de billet actif à la publication (422
   `EVENT_PUBLISH_REQUIREMENTS_MISSING`), et les filtres `upcoming` / `draft` / `past` sur
   `GET /events/organized/me`.
2. **Partie 2 — les limites après la première vente.** Rien n'est commencé. event-service ne sait
   pas aujourd'hui combien de billets ont été émis : il faut une projection ou un appel vers
   ticket-service avant de pouvoir refuser un changement de date ou une baisse de capacité.
   `EVENT_LOCKED_AFTER_SALES` et `EVENT_CANCEL_ADMIN_ONLY` n'existent que comme messages côté
   mobile.
3. **Partie 3 — lieu existant ou lieu proposé.** Rien n'est commencé, et l'étape 0 de place-service
   n'a pas été lue. C'est la partie la plus lourde : un échange entre event-service et place-service,
   un statut de lieu proposé avec `proposed_by_partner_id` / `claimed` / `source`, le rattachement
   après validation, et la règle des doublons à moins de 100 m.
4. **Partie 4, le reste.** Le **maximum par commande** reste au niveau de la configuration de vente
   (`max_tickets_per_buyer`), pas par type de billet : le prompt le veut par type, ce qui demande une
   colonne. La **somme des quantités face à la capacité** (`TICKET_CAPACITY_EXCEEDED`) n'est pas
   vérifiée : ticket-service ne connaît pas la capacité de l'événement, qui vit dans event-service.
   Les **périodes de vente par défaut** (de maintenant au début de l'événement) ne sont pas posées.
5. **Partie 5 — l'équipe.** L'autorisation du scan est déjà correcte et vérifiée (étape 0, point 2).
   Restent : l'ajout **par adresse e-mail** avec 404 `STAFF_ACCOUNT_NOT_FOUND` et une réponse qui ne
   révèle que le nom affiché, le fait de ne proposer que `ACCESS_CONTROLLER` au partenaire — **il n'y
   a pas de rôle `SCANNER`**, c'est une correspondance à décider — et le retrait d'un membre côté
   mobile.
6. **Partie 6 — tout le mobile.** « Mes événements » à trois onglets, la création en cinq étapes, le
   détail partenaire avec les champs verrouillés, l'écran d'équipe, l'entrée « Contrôle des billets »
   du membre, et le parcours explorateur sans formulaire de paiement pour un billet gratuit. Seuls
   les **messages d'erreur** sont en place.

**Deux décisions qui vous appartiennent, et qui bloquent la reprise :**

- **Le rôle du scanneur.** Le prompt demande `SCANNER`. Le serveur a `ACCESS_CONTROLLER`, qui fait
  exactement cela. Faut-il ajouter une valeur `SCANNER` à l'énumération (et migrer les affectations
  existantes), ou garder `ACCESS_CONTROLLER` et l'appeler « Contrôle des billets » dans
  l'application ? Je ferais le second, mais c'est un choix de vocabulaire durable.
- **Le « maximum par commande » par type de billet.** Il existe aujourd'hui par configuration de
  vente, donc par événement. Le passer par type est une colonne de plus et deux endroits à changer ;
  garder l'actuel ne coûte rien et reste défendable pour la V1.

**Aucune dépendance mobile ne manque** pour la Partie 6, vérifié plutôt que supposé :
`@react-native-community/datetimepicker@9.2.1` est déclaré (`package.json:9`) et présent dans
`node_modules`. Avec `expo-image-picker`, `expo-image-manipulator` et la carte déjà en place, l'étape
2 et l'étape 4 de la création n'exigent **rien de nouveau**.

---

## Commandes PowerShell

À lancer depuis `E:\Daryl\yeyamo-api`. **Rien n'a été exécuté.**

### 1. Arrêt

```powershell
docker compose stop commerce-service ticket-service
```

### 2. Construction

```powershell
foreach ($s in @("commerce-service","ticket-service")) {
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
# commerce-service joue V8 puis se met a l'ecoute de partner.status_changed.
docker compose up -d commerce-service
Start-Sleep -Seconds 40
docker compose logs --tail 40 commerce-service
docker compose up -d ticket-service
Start-Sleep -Seconds 30
docker compose up -d api-gateway
docker compose ps
```

### 4. Vérification Flyway

```powershell
docker compose exec -T postgres psql -U postgres -d yeyamo_commerce -c `
  "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 2;"
docker compose exec -T postgres psql -U postgres -d yeyamo_commerce -c `
  "SELECT partner_id, owner_user_id, status, last_event_at FROM partner_status_projection;"
```

### 5. Le barème est bien servi

```powershell
curl.exe "http://localhost:8083/api/v1/tickets/fees" -H "Authorization: Bearer <jeton>"
# Attendu : platformRate 0.03, providerRate 0.015, totalDeductedRate 0.045,
#           minimumPaidPrice 100, buyerSurchargeRate 0.
```

---

## Tests à faire passer, sur ce qui est livré

### 1. La commande d'œuvre d'un partenaire suspendu est refusée

Suspendre un partenaire artisan depuis la console (P3), puis, avec un compte explorateur, tenter de
commander une de ses œuvres : **409**, `code = PARTNER_UNAVAILABLE`. Une commande déjà payée avant
la suspension reste intacte.

### 2. L'acheteur ne paie plus de supplément

Acheter un billet affiché à 1 000 FCFA : le montant demandé par Mobile Money doit être **1 000**, pas
1 050.

```powershell
docker compose exec -T postgres psql -U postgres -d ticket_service_db -c `
  "SELECT reference, subtotal, service_fee, total_amount FROM ticket_orders ORDER BY created_at DESC LIMIT 3;"
# service_fee doit valoir 0, et total_amount egaler subtotal moins la remise.
```

### 3. Un billet gratuit est émis sans paiement

Créer un type de billet à 0, réserver 2 places puis passer commande **sans** opérateur ni numéro :
la commande doit revenir `PAID` / `CONFIRMED`, et deux billets avec QR doivent apparaître dans
« Mes billets ». Aucun message de paiement ne doit partir :

```powershell
docker compose exec -T postgres psql -U postgres -d ticket_service_db -c `
  "SELECT event_type, count(*) FROM ticket_outbox GROUP BY event_type ORDER BY 1;"
# Aucun payment.* pour la commande gratuite.
```

### 4. Le plafond de dix billets gratuits

Enchaîner les réservations gratuites pour un même événement jusqu'à 10 billets, puis en demander un
onzième : **409 `FREE_TICKET_LIMIT_REACHED`**, avec « Vous avez atteint le maximum de 10 billets
gratuits pour cet événement. » sur le mobile.

### 5. Le plancher de prix

Créer un type de billet à **50 FCFA** : **422 `TICKET_PRICE_TOO_LOW`**, « Un billet payant coûte au
moins 100 FCFA. ». À **0** et à **100**, la création passe.
