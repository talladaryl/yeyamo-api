# P3 — Le statut du partenaire comme seule barrière

Branche `fix/local-stack-bootstrap`. Aucun `git commit`, aucune image construite, aucun conteneur
redémarré : les commandes sont à la fin. Aucun `.env` lu ni affiché ; ce rapport ne contient que des
**noms** de variables.

---

## Étape 0 — Lecture préalable

Chaque constat porte un fichier:ligne. Je distingue ce qui est **vérifié dans le code** de ce qui est
**déduit**.

### 1. place-service — le modèle à reproduire

| Élément | Constat | Référence |
|---|---|---|
| Entité | `PartnerReadModel`, table `place_partner_read_model` | `place-service/src/main/java/.../models/PartnerReadModel.java:8` |
| Colonnes | `partner_id` (clé), `owner_user_id`, `status`, `updated_at` | `place-service/src/main/resources/db/migration/V6__add_place_partner_read_model.sql:1-6` |
| Alimentation | **par événement Kafka**, sur le sujet `partner-events`, par `PartnerEventConsumer` | `.../event/PartnerEventConsumer.java:17-24` |
| Clé utilisée | les deux : `findById(partnerId)` à la création d'un lieu, `findByOwnerUserId(actorId)` pour les routes « me » | `.../service/PlaceService.java:138, 195, 269` |
| Consultation | `partner.isApproved()`, qui compare la chaîne à `APPROVED` | `.../models/PartnerReadModel.java:21` |

**Deux défauts du modèle, vérifiés** : le consommateur accepte **tout** `partner.*` portant un
`status` (ligne 19), et il écrit `updated_at = Instant.now()` (ligne 23) — donc **aucune garde
d'ordre** : un événement arrivé en retard écrasait un statut plus récent. C'est corrigé en Partie 3.

### 2. Rattachement des offres à un partenaire

| Service | Colonne | Comment le partenaire de l'appelant est retrouvé |
|---|---|---|
| event-service | `events.partner_id` **et** `events.owner_user_id` (`V3__event_admin_fields.sql:2`, `V8__add_public_outing_fields.sql:2`) | par le JWT (`authentication.getName()` → `ownerUserId`) |
| ticket-service | `ticket_sale_configurations.partner_id VARCHAR(255)` (`V1__create_ticket_tables.sql:8`) | par l'URL : `/api/v1/partners/{partnerId}/tickets`, plus un appel à partner-service |
| booking-service | `activity_slots.owner_user_id` (`V1__booking_schema.sql:2`) | par le JWT |
| catalog-service | `artworks.artisan_partner_id` (`V9__artwork_catalog.sql:6`) | par le corps de la requête (`artisanPartnerId`), vérifié par `PartnerArtworkAuthorizationPort` |

**Constat qui change l'implémentation** : dans event-service, `Event.partnerId` n'est renseigné
**que** par la voie administrateur (`AdminEventService.apply`, `service/AdminEventService.java:12`).
Une sortie créée par un partenaire depuis le mobile ne porte **que** `owner_user_id`. L'exclusion
en lecture publique doit donc porter sur les **deux** colonnes, et elle le fait.

### 3. Routes d'écriture de partenaire et leur garde avant P3

| Service | Routes | Garde avant P3 |
|---|---|---|
| event-service | `POST /api/v1/events`, `PUT /{id}`, `PATCH /{id}/status`, `POST /{id}/invitations`, `DELETE /{id}/invitations/{userId}` | **`authenticated()` seulement** (`config/SecurityConfig.java:37-39`) — ni rôle ni statut |
| ticket-service | `PUT /partners/{id}/tickets/configuration`, `POST /configurations/{id}/types`, `POST /staff`, `PUT /events/{e}/staff/{a}/role`, `DELETE /staff/{id}` | `allow(partnerId, permission, auth)` → appel à partner-service pour la **permission d'équipe**, pas le statut (`interfaces/rest/PartnerTicketController.java:19`) |
| booking-service | `POST /booking-management/slots`, `/experience-slots`, `/slots/{id}/close` | **rôle** `ADMIN` ou `PARTNER` (`SecurityConfig:32`) |
| catalog-service | `POST /artworks`, `PUT /{id}`, `DELETE /{id}`, `PATCH /{id}/availability`, `POST /{id}/history`, `PUT /{id}/history/{e}` | `requireOwner()` → `partnerAuthorization.requireCanManage` (`application/ArtworkService.java:51`) |

**B5 confirmé** : seul place-service lisait le statut.

### 4. Lectures publiques et chemins d'achat

**Lectures publiques** — vérifiées :
`GET /api/v1/events/upcoming` (`EventService.findUpcoming`), `GET /api/v1/events?placeId=`
(`findByPlaceId`), `GET /api/v1/events/{id}` (`getById`) ; `GET /api/v1/tickets/events/{id}/types`
(`PublicTicketTypeController:18`) ; `GET /api/v1/activities` et
`GET /api/v1/activities/{id}/availability` (`BookingController:26,34`) ; `GET /api/v1/artworks`,
`/artworks/{id}`, `/artisans/{id}/artworks` (`ArtworkController:4,5,9`).

**Chemins d'achat** — vérifiés :
`POST /api/v1/tickets/hold` puis `POST /api/v1/tickets/orders` (`UserTicketController:40,74`) ;
`POST /api/v1/bookings` (`BookingController:39`) ; `POST /api/v1/events/{id}/register`
(`EventController:116`) ; et **la commande d'œuvre, qui est dans commerce-service**
(`ArtworkCommerceController:76`, `POST /artwork-orders`) — pas dans les quatre services nommés par
le prompt. Voir « Ce qui reste ouvert ».

### 5. La suspension avant P3

**Elle n'existait pas.** `PartnerStatus.SUSPENDED` n'était qu'une valeur d'énumération
(`partner-service/.../domain/model/PartnerStatus.java:2`). Trois vérifications :

- `ValidationStatus` d'admin-service ne portait ni `SUSPENDED` ni `REINSTATED`
  (`admin-service/.../enums/ValidationStatus.java:3-11`) ;
- `partnerEventType()` ne produisait aucun événement de suspension
  (`.../service/ValidationService.java:122-130`) ;
- `Partner.review()` n'acceptait que `UNDER_REVIEW, APPROVED, REJECTED, NEEDS_INFO,
  REQUIRES_CHANGES`, et seulement depuis `SUBMITTED` ou `UNDER_REVIEW`
  (`partner-service/.../domain/model/Partner.java:19`).

**C'est B4 à sa racine** : il n'y avait aucun moyen de suspendre un partenaire, et donc aucun moyen
de l'empêcher de vendre. Aucune réintégration non plus.

### 6. Chaîne de notification des décisions

Maillon par maillon, **vérifié** :

1. admin-service publie `partner.approved` / `rejected` / `needs_info` / `requires_changes` sur
   **`admin.events`** (`ValidationService.java:85-89`, `event/AdminOutboxPublisher.java:3`).
   Sa charge utile porte `partnerId`, `validationId`, `reviewComment`, `riskScore`, `validatedBy` —
   **pas** `ownerUserId`.
2. partner-service consomme `admin.events`, applique la décision, puis **republie** le même type
   d'événement par son propre outbox sur **`partner-events`**
   (`PartnerDecisionConsumer.java:3`, `PartnerService.event()`, `PartnerOutboxPublisher.java:3`).
   Cette charge utile **porte `ownerUserId`**.
3. notification-service écoute **`partner-events`**, pas `admin.events`
   (`NotificationEventConsumer.java:31`), et exige `ownerUserId`
   (`EventNotificationPolicy.java:135`).
4. `NotificationApplicationService.create` écrit la notification **dans l'application** (statut
   `SENT` immédiat), crée une livraison **PUSH par appareil enregistré**, et une livraison **EMAIL**
   si la préférence l'autorise (`application/NotificationApplicationService.java:3`).
5. Les gabarits français existaient déjà pour les quatre décisions
   (`V1__notification_schema.sql:63-67`), avec un repli `default` par canal (lignes 71-73).

**La chaîne n'était donc pas rompue** — contrairement à ce que je n'avais pas pu trancher en P2.
Deux manques réels, en revanche : **aucun gabarit** pour la suspension et la réintégration, et
**le motif n'était nulle part** — ni dans la charge utile de partner-service, ni dans les gabarits.
Les deux sont comblés en Partie 4.

### 7. Mobile

- Fin de `register-partner.tsx` : la voie sociale allait sur `/(tabs)`, la voie e-mail sur
  `verify-code` (`app/(auth)/register-partner.tsx:75-76`). Le dossier partenaire est créé **après**
  la vérification du code, par `completePartnerRegistration`
  (`features/auth/auth.service.ts:73-74`) — ce qui explique pourquoi l'enchaînement doit se faire à
  deux endroits.
- Types proposés : les **11** valeurs y étaient déjà, mais avec des libellés différents de ceux du
  prompt (`INDIVIDUAL` était « Indépendant »).
- `'VERIFIED'` comparé à un **statut de partenaire** : exactement **deux** endroits,
  `app/(partner-dashboard)/settings.tsx:34` et
  `components/partner-dashboard/PartnerProfileDashboard.tsx:81`. Les autres occurrences
  (`artisans`, `culture`, `artworks`) portent sur `verificationStatus` ou `authenticityStatus`,
  d'autres champs : je ne les ai pas touchées.

### 8. Console

- `features/partner-portal/types.ts:1` listait les 11 types, **sans libellés** : le `<select>`
  affichait les valeurs brutes (`partner-portal.tsx:36`).
- Actions administrateur dans le détail : un seul bouton, « Décider KYC »
  (`features/partners/components/partners-page.tsx`), et le détail n'en avait aucune avant P2.

---

## Partie 1 — Événements de statut

- La source de vérité est partner-service. **Son outbox existait déjà** (`partner_outbox_events`,
  `V1__create_partner_schema.sql:19`), publiée sur `partner-events` avec la clé `aggregateId`
  (`PartnerOutboxPublisher.java:3`) — donc l'ordre par partenaire était déjà garanti. Rien à créer.
- Chaque changement de statut publie désormais **`partner.status_changed`**
  (`PartnerService.statusChanged()`), avec `partnerId`, `ownerUserId`, `status`, `previousStatus`,
  `reason`, `occurredAt`. L'enveloppe est celle de l'outbox existant
  (`eventId, eventType, eventVersion, occurredAt, producer, correlationId, actorId, payload`).
- Les événements `partner.<décision>` d'admin-service restent l'**entrée** ; `partner.status_changed`
  est la **sortie** après application, et c'est elle que lisent les projections.
- **Rattrapage** : `PartnerStatusBackfill` (un `ApplicationRunner`) publie une fois l'état de chaque
  partenaire existant. L'idempotence tient à une ligne dans `partner_status_backfills`, écrite dans
  la **même transaction** que les événements : un redémarrage ne republie rien.
- Migration `V8__partner_status_reason_and_backfill.sql` : `partners.status_reason`,
  `partners.status_changed_at`, remplissage de la date pour les dossiers existants, et la table de
  marquage. Compatible H2.

## Partie 2 — Suspension et réintégration

- `ValidationStatus` gagne `SUSPENDED` et `REINSTATED`
  (`admin-service/.../enums/ValidationStatus.java`). Le `switch` de `partnerEventType` étant
  exhaustif sans `default`, l'ajout **forçait** leur traitement — il produit `partner.suspended` et
  `partner.reinstated`.
- Le motif est **obligatoire** pour ces deux décisions, refusé en 400
  `PARTNER_STATUS_REASON_REQUIRED` (`ValidationService.reviewPartner`). Les routes restent celles de
  `ValidationController`, réservées à `ADMIN` et `SUPER_ADMIN` (ligne 56).
- `Partner.suspend(reason)` n'accepte que depuis `APPROVED`, `Partner.reinstate(reason)` que depuis
  `SUSPENDED`. Toute autre transition sort en **409 `PARTNER_STATUS_TRANSITION_INVALID`**.
  **Le rôle `PARTNER` n'est jamais retiré** : rien dans ce chemin ne touche aux rôles.
- `GET /api/v1/partners/me` expose `statusReason` et `statusChangedAt` (`PartnerResponse`).

## Partie 3 — Le statut contrôlé dans chaque service

Les quatre services reçoivent les mêmes six classes dans un paquet `partner` —
`PartnerStatusProjection`, son dépôt, `PartnerStatusConsumer`, `PartnerStatusException`, son
`@RestControllerAdvice` et `PartnerStatusGuard` — plus une migration
`partner_status_projection (partner_id, owner_user_id, status, last_event_at)`.

| Service | Migration | Type de `partner_id` |
|---|---|---|
| event-service | `V12__partner_status_projection.sql` | `UUID` |
| ticket-service | `V4__partner_status_projection.sql` | `VARCHAR(60)` |
| booking-service | `V9__partner_status_projection.sql` | `UUID` |
| catalog-service | `V13__partner_status_projection.sql` | `UUID` |

`ticket-service` stocke `partner_id` en `VARCHAR(255)` dans ses propres tables : sa projection le
garde en chaîne, pour que les comparaisons JPQL restent possibles.

**Groupe de consommateurs dédié** : suffixe `-partner-status` partout.
**Idempotence et ordre par un seul mécanisme** : le curseur `last_event_at`. Un événement dont
`occurredAt` n'est pas postérieur au curseur est ignoré — ce qui couvre à la fois le rejeu (même
horodatage) et l'arrivée tardive (horodatage antérieur). La DLQ existante (`KafkaErrorConfig`) reste
en place.

### Écritures

| Service | Où la garde est posée |
|---|---|
| event-service | `EventController.create / update / updateStatus` → `PartnerStatusGuard.requireWritable(authentication)` |
| ticket-service | `PartnerTicketController.allowWrite()` = permission d'équipe **plus** statut |
| booking-service | `BookingController.slot / experienceSlot / close` → `requireWritable(ownerUserId)` |
| catalog-service | `ArtworkService.requireOwner()` = autorisation **plus** statut |

Refus : **403 `PARTNER_NOT_APPROVED`**, avec `details.status` (`SUSPENDED`, `SUBMITTED`, `UNKNOWN`…).
Un partenaire **absent de la projection est refusé** : fermé par défaut. Les administrateurs ne sont
pas soumis au contrôle.

**Un écart assumé, et important.** Dans event-service, `POST /api/v1/events` n'est **pas** une route
de partenaire : un explorateur crée sa « sortie » par la même route (étape 0, point 3 — la route est
`authenticated()`). Refuser tout appelant absent de la projection y aurait **cassé les sorties des
explorateurs**. La garde y lit donc le **rôle** pour savoir qui agit *en tant que* partenaire, puis
le **statut** pour décider : un porteur du rôle `PARTNER` absent de la projection est refusé — fermé
par défaut pour les partenaires — et un explorateur sans ce rôle n'est pas concerné. Les trois
autres services ont des routes réservées aux partenaires, où la règle stricte s'applique sans
nuance.

### Lectures publiques

L'exclusion est faite **dans la requête**, jamais après coup :

- **event-service** : `EventRepository.findVisibleUpcoming` et `findVisibleByPlace`, avec
  `not exists (… where (p.partnerId = e.partnerId or p.ownerUserId = e.ownerUserId) and p.status <> 'APPROVED')`.
  Le détail répond **404 `OFFER_UNAVAILABLE`** (`isHiddenByPartnerStatus`), sauf pour le
  propriétaire et les administrateurs.
- **booking-service** : `findVisibleByActivityId`, `findVisibleAfter`, `findVisibleByPlaceIdAfter`,
  jointure négative sur `ownerUserId`.
- **catalog-service** : sous-requête `Criteria` dans `publicSearch`, et `findPublished` lève
  **404 `OFFER_UNAVAILABLE`**.
- **ticket-service** : `PublicTicketTypeController` lève **404 `OFFER_UNAVAILABLE`** quand le
  partenaire de la billetterie n'est pas approuvé.

### Achats

- ticket-service : `POST /tickets/hold` vérifie le partenaire de la configuration de vente → **409
  `PARTNER_UNAVAILABLE`**. C'est le premier pas de l'achat : une page déjà ouverte est donc bien
  refusée au clic.
- booking-service : `BookingApplicationService.create` vérifie le propriétaire du créneau, après son
  verrouillage → **409 `PARTNER_UNAVAILABLE`**.
- event-service : `register` vérifie la sortie → **409 `PARTNER_UNAVAILABLE`**.
- Les commandes **en attente de paiement** ne sont pas touchées : la garde est à la création, pas sur
  la confirmation. Les billets et réservations **déjà payés** restent valides.

### Lectures du partenaire lui-même

Aucune garde n'a été ajoutée sur `GET /bookings/partner/me`, `GET /artworks/partner/me`,
`GET /partners/{id}/tickets/events/{e}/types` ni `GET /events/organized/me` : elles restent
permises quel que soit le statut, comme demandé.

### place-service

Aligné, sans changer sa source : son consommateur lit maintenant `occurredAt` et **ignore un
événement plus ancien ou rejoué** (`PartnerEventConsumer.java:22-29`), et `updated_at` porte
désormais l'heure de l'événement, non celle du traitement. Il continue d'accepter tout `partner.*`
portant un statut, dont `partner.status_changed` : aucune régression possible.

### Couverture des huit scénarios

| Scénario | event | ticket | booking | catalog |
|---|---|---|---|---|
| écriture refusée en `SUSPENDED` | test | test | test | test |
| écriture acceptée en `APPROVED` | test | test | test | test |
| offre masquée puis visible après réintégration | **test sur base** | code | code | code |
| achat refusé | code | test | test | — (commerce-service) |
| lecture du partenaire permise | test | test | test | test |
| événement rejoué | test | test | test | test |
| événement plus ancien ignoré | test | test | test | test |
| partenaire inconnu refusé | test | test | test | test |

« code » signifie : écrit et compilé, couvert par le plan de tests manuels ci-dessous, mais **pas**
par un test automatisé. Je ne le présente pas autrement.

## Partie 4 — Notifications des décisions

- `EventNotificationPolicy` reconnaît `partner.suspended` et `partner.reinstated`, avec
  `ownerUserId` pour destinataire. `partner.status_changed` est **volontairement** hors du mappage :
  c'est l'événement des projections, pas une notification — sinon chaque décision en produirait deux.
- `ownerUserId` ne manquait pas : il est dans la charge utile republiée par partner-service
  (étape 0, point 6). Rien à ajouter à la source.
- `reason` et `link` (`/partner/profile`) sont maintenant dans la charge utile
  (`PartnerService.event()`), donc disponibles comme variables de gabarit — `variables()` recopie
  tous les champs scalaires de la charge utile (`EventNotificationPolicy.java:166-176`), et la charge
  complète arrive dans `dataJson`, que le client lit pour ouvrir l'écran.
- Migration `V11__partner_status_notifications.sql` : les quatre gabarits existants sont réécrits aux
  phrases du prompt, motif compris, et dix gabarits sont ajoutés — `partner.suspended` et
  `partner.reinstated` en `IN_APP`, et les six décisions en `PUSH`.
- **Notification dans l'application** : écrite en base, statut `SENT`. **Poussée** : une livraison
  par appareil ayant un jeton enregistré, par le chemin existant.
  **E-mail** : notification-service sait déjà en envoyer (`NotificationChannel.EMAIL`, gabarit
  `default` + préférence). Je n'ai **pas** ajouté de gabarit e-mail propre aux décisions
  partenaires : le repli `default` enverrait le corps `IN_APP`. Je le signale plutôt que de le
  laisser croire finalisé.
- Tests : trois cas dans `EventNotificationPolicyTest` — suspension avec motif et lien,
  réintégration, et le fait que `partner.status_changed` **ne** notifie pas.

## Partie 5 — Mobile

- **Onze types, un seul fichier** : `src/features/partner-dashboard/business-types.ts`, aux libellés
  exacts du prompt. Le fichier que P2 avait créé sous `features/partner/` est **supprimé** ;
  `register-partner.tsx` et l'étape 1 du dossier lisent le nouveau.
- **Enchaînement de l'inscription** : la voie sociale va directement sur
  `/(partner-dashboard)/dossier?step=2`, et `verify-code.tsx` y envoie aussi un compte partenaire
  après la vérification du code — c'est là que le dossier vient d'être créé. L'étape 1 affiche les
  informations déjà saisies, lues de `GET /partners/me`.
- **Statut typé** : `PartnerProfile.status` est l'union des 9 statuts serveur, et
  `partnerStatusOf()` est supprimé. Les deux comparaisons à `'VERIFIED'` deviennent `'APPROVED'`.
  `statusReason` et `statusChangedAt` sont lus. Le profil de démonstration utilise `'APPROVED'`.
- **Partenaire suspendu** : bandeau en tête de l'espace partenaire, en `colors.danger` sur
  `colors.dangerSoft`, avec le motif ; les entrées « Accès rapides » et « Outils business » sont
  **inertes** (`disabled`, opacité 0,5, `accessibilityState`) ; les ventes et réservations restent
  consultables.
- **Messages** dans `errors.ts`, par le contrat de compilation : `PARTNER_NOT_APPROVED`,
  `PARTNER_UNAVAILABLE`, `OFFER_UNAVAILABLE`, `PARTNER_STATUS_TRANSITION_INVALID`, plus
  `PARTNER_STATUS_REASON_REQUIRED`.

## Partie 6 — Console

- **Partenaire** : les mêmes onze types et libellés (`businessTypeLabels` dans
  `features/partner-portal/types.ts`), affichés dans le `<select>` au lieu des valeurs brutes.
  Bandeau de suspension identique en contenu au mobile (`SuspensionBanner`), présent sur le tableau
  de bord, sur la candidature et sur le profil.
- **Administrateur**, dans le détail d'un partenaire : « Suspendre » si `APPROVED`, « Réintégrer » si
  `SUSPENDED`, icônes `Ban` et `RotateCcw`, motif obligatoire (`min(3)`, le schéma de décision
  existant) et confirmation portant la phrase demandée. Les deux décisions passent par la route
  existante `PATCH /admin/validations/partners/{id}/review`.
- Le filtre de la liste propose `SUSPENDED` et `REINSTATED`.

---

## Vérifications exécutées

| Service | `mvn -o test` |
|---|---|
| partner-service | **42 tests, 0 échec** |
| admin-service | **14 tests, 0 échec** |
| event-service | **58 tests, 0 échec** (44 avant, +14) |
| ticket-service | **42 tests, 0 échec** (30 avant, +12) |
| booking-service | **59 tests, 0 échec** (47 avant, +12) |
| catalog-service | **52 tests, 1 échec** — antérieur à P3, voir ci-dessous |
| place-service | **22 tests, 0 échec** |
| notification-service | **45 tests, 0 échec** (42 avant, +3) |

| Surface | Résultat |
|---|---|
| Mobile `tsc` | **17 erreurs, la base exacte, aucune nouvelle** |
| Mobile ESLint (fichiers touchés) | **0 erreur** (1 avertissement préexistant, `Array<T>`) |
| Console `npx tsc --noEmit` | **0 erreur** |
| Console `npx eslint .` | **0 erreur, 14 avertissements** — la base exacte |
| Console `npx vitest run` | **93 réussis, 2 échecs** connus |

**Les deux échecs `vitest`** sont ceux de `tests/hero-video-background.test.tsx`, connus depuis P2 et
étrangers à P3.

**L'échec de catalog-service** est
`LegacyPlaceEventConsumerTests.mapsVersionTwoPlaceEventsToCatalogAssets`. Je l'ai vérifié plutôt que
supposé : avec toutes mes modifications de catalog-service mises de côté
(`git stash --include-untracked -- catalog-service`), il échoue à l'identique. Il porte sur le
mappage d'un événement de lieu, pas sur le statut partenaire.

**Un test cassé réparé au passage.** `PlaceActivityIntegrationTest.listActivitiesByPlaceReturnsPaginatedResults`
de booking-service échouait **déjà** avant P3 (vérifié par la même méthode) : sa doublure visait
`findByPlaceIdAndStartsAtAfterOrderByStartsAtAsc` alors que `listActivities` appelle la requête des
créneaux réservables. J'ai corrigé la doublure.

---

## Sujets et charges utiles

| Sujet | Événements | Producteur | Consommateurs |
|---|---|---|---|
| `admin.events` | `partner.approved`, `partner.rejected`, `partner.needs_info`, `partner.requires_changes`, `partner.under_review`, **`partner.suspended`**, **`partner.reinstated`** | admin-service | partner-service (`PartnerDecisionConsumer`) |
| `partner-events` | `partner.created`, `partner.updated`, `partner.submitted`, les six décisions, **`partner.status_changed`** | partner-service | notification-service ; place-service ; event, ticket, booking, catalog (`-partner-status`) |

```json
{ "eventId": "…", "eventType": "partner.status_changed", "eventVersion": 1,
  "occurredAt": "…Z", "producer": "partner-service", "correlationId": "…", "actorId": "…",
  "payload": { "partnerId": "…", "ownerUserId": "…", "status": "SUSPENDED",
               "previousStatus": "APPROVED", "reason": "…", "occurredAt": "…Z" } }
```

La clé Kafka est `partnerId` : l'ordre est garanti **par partenaire**.

---

## Commandes PowerShell

À lancer depuis `E:\Daryl\yeyamo-api`. **Rien n'a été exécuté.**

### 1. Arrêt

```powershell
docker compose stop partner-service admin-service event-service ticket-service `
  booking-service catalog-service place-service notification-service
```

### 2. Construction, un service à la fois

```powershell
$services = @("partner-service","admin-service","event-service","ticket-service",
              "booking-service","catalog-service","place-service","notification-service")
foreach ($s in $services) {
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
# Palier 1 — infrastructure.
docker compose up -d postgres redpanda
Start-Sleep -Seconds 20
docker compose ps postgres redpanda

# Palier 2 — configuration et annuaire.
docker compose up -d config-server registry-service
Start-Sleep -Seconds 30

# Palier 3 — partner-service : il joue V8 puis publie le rattrapage.
docker compose up -d partner-service
Start-Sleep -Seconds 45
docker compose logs --tail 40 partner-service | Select-String "PARTNER_STATUS_BACKFILL_DONE"

# Palier 4 — les projections, qui doivent etre a l'ecoute avant la suite.
docker compose up -d event-service ticket-service booking-service catalog-service place-service
Start-Sleep -Seconds 60

# Palier 5 — decisions et notifications.
docker compose up -d admin-service notification-service
Start-Sleep -Seconds 30

# Palier 6 — la Gateway, inchangee.
docker compose up -d api-gateway
Start-Sleep -Seconds 20
docker compose ps
```

### 4. Vérification Flyway

```powershell
$bases = @{ "yeyamo_partner" = "V8"; "yeyamo_event" = "V12"; "yeyamo_ticket" = "V4";
            "yeyamo_booking" = "V9"; "yeyamo_catalog" = "V13"; "yeyamo_notification" = "V11" }
foreach ($b in $bases.Keys) {
  Write-Host "=== $b (attendu au moins $($bases[$b]))"
  docker compose exec -T postgres psql -U postgres -d $b -c `
    "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 2;"
}
```

### 5. Le rattrapage a bien publié un événement par partenaire

```powershell
# Le marquage, et le nombre de partenaires publies.
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT id, partners_published, completed_at FROM partner_status_backfills;"

# Autant d'evenements partner.status_changed que de partenaires, tous publies.
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT (SELECT count(*) FROM partners) AS partenaires, count(*) AS evenements, count(published_at) AS publies FROM partner_outbox_events WHERE event_type = 'partner.status_changed';"
```

---

## Tests à faire passer

### 1. Inscription partenaire sur l'iPhone

Créer un compte partenaire : les **onze** types doivent être proposés, avec les libellés du prompt
(« Particulier », « Guide ou expert culturel »…). À la fin de l'inscription — après la saisie du
code reçu par e-mail — l'application doit arriver **directement** sur « Votre pièce d'identité »,
sans redemander la raison sociale ni l'activité.

### 2. Approbation

Approuver le dossier depuis la console. Sur le mobile : une notification « Dossier validé » doit
apparaître dans la liste des notifications (et en notification poussée si l'appareil a un jeton
enregistré). Le badge de validation doit s'afficher dans l'espace partenaire — **il ne teste plus
`VERIFIED`**.

### 3. Avant approbation

Avec un partenaire encore en `SUBMITTED`, tenter une écriture. L'écran de création d'événement
n'existant pas encore côté mobile, la requête directe :

```powershell
curl.exe -X POST "http://localhost:8083/api/v1/events" `
  -H "Authorization: Bearer <jeton du partenaire en SUBMITTED>" `
  -H "Content-Type: application/json" `
  --data-raw '{"title":"Essai","startAt":"2027-01-01T18:00:00Z","endAt":"2027-01-01T21:00:00Z","capacity":10}'
```

Attendu : **403**, `code = PARTNER_NOT_APPROVED`, `details.status = "SUBMITTED"`.

### 4. Suspension

Depuis la console administrateur, détail du partenaire, onglet « Vue d'ensemble » → « Suspendre »,
avec un motif. Vérifier, dans l'ordre :

- le partenaire reçoit la notification « Compte partenaire suspendu » **avec le motif**, et voit le
  bandeau rouge en tête de son espace ;
- depuis un **compte explorateur** : ses lieux, ses événements, ses activités et ses œuvres ont
  disparu des listes (`/events/upcoming`, `/activities`, `/artworks`, `/places`), et l'ancien lien
  d'une de ses offres affiche « Cette offre n'est plus disponible. » ;
- un achat lancé depuis une **page déjà ouverte** est refusé avec « Ce partenaire n'accepte plus de
  réservations pour le moment. » ;
- le partenaire voit toujours ses ventes et réservations passées, et les entrées de création sont
  grisées.

### 5. Réintégration

« Réintégrer » avec un motif. Notification reçue ; les offres **redeviennent visibles sans
republication** ; un achat redevient possible.

### 6. SQL en lecture seule — la projection concorde partout

```powershell
$partenaire = "<identifiant du partenaire de test>"
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT id, status, status_reason, status_changed_at FROM partners WHERE id = '$partenaire';"
foreach ($b in @("yeyamo_event","yeyamo_ticket","yeyamo_booking","yeyamo_catalog")) {
  Write-Host "=== $b"
  docker compose exec -T postgres psql -U postgres -d $b -c `
    "SELECT partner_id, owner_user_id, status, last_event_at FROM partner_status_projection WHERE partner_id::text = '$partenaire';"
}
docker compose exec -T postgres psql -U postgres -d yeyamo_place -c `
  "SELECT partner_id, status, updated_at FROM place_partner_read_model WHERE partner_id::text = '$partenaire';"
```

Les cinq lignes doivent porter le **même** statut que `partners.status`.

### 7. Notifications en base

```powershell
docker compose exec -T postgres psql -U postgres -d yeyamo_notification -c `
  "SELECT event_type, subject, body, created_at FROM notifications WHERE recipient_id = '<compte du partenaire>' ORDER BY created_at DESC LIMIT 5;"
docker compose exec -T postgres psql -U postgres -d yeyamo_notification -c `
  "SELECT channel, status, destination FROM notification_deliveries ORDER BY created_at DESC LIMIT 10;"
```

---

## Ce qui reste ouvert

1. **La commande d'œuvre n'est pas gardée.** Elle est servie par **commerce-service**
   (`ArtworkCommerceController:76`), un cinquième service que le prompt ne nomme pas en Partie 3.
   Sans projection là-bas, **on peut encore commander l'œuvre d'un partenaire suspendu** — l'œuvre
   disparaît bien des listes de catalog-service, mais un acheteur qui a l'identifiant peut passer
   commande. C'est le seul chemin de vente qui reste ouvert, et il faut une P3bis d'une demi-heure
   pour le fermer : les six mêmes classes, une migration, un appel de garde.
2. **L'e-mail des décisions passe par le gabarit `default`**, qui reprend le corps `IN_APP`. Aucun
   nouvel expéditeur n'a été ajouté, comme demandé — mais les six décisions n'ont pas de gabarit
   e-mail propre.
3. **Quatre scénarios sur trente-deux ne sont couverts que par le code et le plan manuel** : le
   masquage en lecture publique pour ticket, booking et catalog, et le refus d'achat pour
   event-service. Le tableau de la Partie 3 le dit ligne par ligne.
4. **`LegacyPlaceEventConsumerTests` de catalog-service échoue**, avant comme après P3.
5. **La garde d'event-service lit le rôle**, pas seulement la projection, parce que la route de
   création y est partagée avec les explorateurs (Partie 3, « écart assumé »). Si vous voulez la
   règle stricte partout, il faut d'abord séparer la création d'une sortie d'explorateur de celle
   d'un événement de partenaire — ce qui est un chantier de produit, pas une garde.
6. **`partner.under_review` ne produit pas de notification** : il n'a pas de gabarit, et le prompt ne
   le liste pas parmi les décisions à notifier. Je le signale parce que le partenaire ne saura pas
   que son dossier est passé en examen.
