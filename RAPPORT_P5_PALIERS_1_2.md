# P5 — Paliers 1 et 2 : offres, lieu, créneaux, réservation, annulation, retard, présence

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché, aucune valeur de secret écrite
nulle part — seuls des **noms** de variables. Aucun `git commit`. Aucune image construite, aucun
conteneur redémarré : les commandes sont à la fin.

| Palier | Objet | État |
|---|---|---|
| **0** | Lecture, décision de modèle, nettoyage | **LIVRÉ** (rapport précédent) |
| **1** | Serveur : offres, lieu, créneaux | **LIVRÉ** |
| **2** | Serveur : réservation, annulation, retard, présence | **LIVRÉ** |
| 3 | Mobile : partenaire | NON COMMENCÉ |
| 4 | Mobile : explorateur | NON COMMENCÉ |

## Tests

| Service | Avant P5 | Maintenant |
|---|---|---|
| booking-service | 59 | **138** |
| place-service | 48 | **53** |
| event-service | 100 | **100** (non-régression, aucune modification) |
| media-service | 129 | **129** (aucune modification) |
| notification-service | 45 | **45** |

Tous verts, service par service.

---

# Palier 1 — Offres, lieu, créneaux

## Le modèle

`bookable_offers` ([V10__bookable_offers.sql](booking-service/src/main/resources/db/migration/V10__bookable_offers.sql)),
sa galerie ordonnée `bookable_offer_media`, et `activity_slots.offer_id` **nullable** : les créneaux
d'expérience et les créneaux libres d'avant P5 gardent exactement leur comportement, prix compris.
Un test le vérifie nommément (`legacySlotIsUnchanged`).

| Champ | Règle appliquée | Refus |
|---|---|---|
| `kind` | `ACTIVITY` ou `TABLE` | contrainte en base |
| `title` | 3 à 120 | 400 `OFFER_TITLE_INVALID` |
| `description` | ≤ 5 000 | 400 `OFFER_DESCRIPTION_TOO_LONG` |
| `mediaIds` | 1 à 5, vérifiées chez media-service | 422 `OFFER_MEDIA_INVALID`, 422 `OFFER_MEDIA_TOO_MANY` |
| `placeId` **ou** `proposedPlace` | exactement l'un des deux | 400 `OFFER_PLACE_CONFLICT`, 400 `OFFER_PLACE_REQUIRED`, 422 `OFFER_PLACE_INVALID` |
| `unitPrice` | 0, ou ≥ 100 | 422 `OFFER_PRICE_TOO_LOW` |
| `depositRate` | table payante seulement, 10 à 50, défaut **20** | 422 `OFFER_DEPOSIT_RATE_INVALID` |
| `cancellationWindow` | défaut **48 h** (activité), **2 h** (table) | — |
| `lateToleranceMinutes` | table seulement, 15 ou 30, défaut **30** | 400 `OFFER_LATE_TOLERANCE_INVALID` |
| `maxPartySize` | 1 à 20, défaut 10 | 400 `OFFER_PARTY_SIZE_INVALID` |
| `status` | `DRAFT`, `PUBLISHED`, `ARCHIVED` | — |

**Correspondance des statuts** : `OfferStatus` est **nouveau** et distinct de `SlotStatus`
(`OPEN`/`CLOSED`), qui reste celui du créneau, et de `BookingStatus`. Aucune valeur existante n'a
changé de sens.

Une table **gratuite** n'a pas d'acompte : le taux est effacé, parce qu'un pourcentage sur un prix
nul ne veut rien dire et laisserait croire à une retenue possible. Une activité n'a jamais ni taux
ni tolérance de retard.

`partnerId` et `ownerUserId` viennent de la projection de P3
(`PartnerStatusGuard.byOwner`), **jamais du corps de la requête**. Toute écriture passe par
`requireWritable` : un partenaire suspendu est refusé en 409 `PARTNER_UNAVAILABLE`.

**Publication** : au moins une image **et** au moins un créneau futur et ouvert, sinon 422
`OFFER_PUBLISH_REQUIREMENTS_MISSING` avec `details.missing` (`MEDIA`, `SLOT`). Le retour en
brouillon est refusé dès qu'une réservation active existe.

**Verrous après la première réservation** : `unitPrice`, `depositRate`, `cancellationWindow`,
`lateToleranceMinutes`, `placeId` et `proposedPlace` → 409 `OFFER_LOCKED_AFTER_BOOKINGS` avec
`details.fields`. Titre, description et images restent modifiables. `PENDING` compte comme
réservation active : une réservation en attente de paiement tient une place et a déjà vu les
conditions annoncées.

## Le lieu, généralisé sans rien casser

- L'offre publie `offer.place_proposed` sur **`booking.events`** (outbox existante, clé = `offerId`),
  avec la même charge utile qu'`event.place_proposed` plus `subjectType: "OFFER"`.
- `place_event_proposals` gagne `subject_type` et sa clé devient **`(subject_type, subject_id)`**
  ([V11__place_proposal_subjects.sql](place-service/src/main/resources/db/migration/V11__place_proposal_subjects.sql)).
  Les lignes existantes restent `EVENT` par défaut. `places.source` accepte désormais
  `PARTNER_OFFER` — sans cette extension de contrainte, l'insertion d'un lieu proposé par une offre
  aurait échoué.
- Les décisions portent `subjects: [{type, id}]` **en plus** de `eventId` et `eventIds` :
  event-service lit exactement ce qu'il lisait, sans aucune modification (ses 100 tests restent
  verts), et booking-service lit `subjects`.
- La logique commune — lieu publié reconnu, proposition en attente réutilisée, création en
  `PENDING` — est **extraite** dans `PlaceProposalIntake` plutôt que recopiée. Conséquence voulue :
  **une offre et un événement signalés au même endroit partagent le même lieu à valider**, et un
  test le prouve (`offerAndEventShareTheSamePendingPlace`).

| Type | Sujet | Producteur → consommateur | Charge utile |
|---|---|---|---|
| `offer.place_proposed` | `booking.events` | booking → place | `subjectType`, `offerId`, `partnerId`, `ownerUserId`, `name`, `address`, `city`, `countryCode`, `latitude`, `longitude`, `categoryId` |
| `place.validation_requested` | `place.events` | place → admin | `placeId`, `name`, `address`, `countryCode`, `latitude`, `longitude`, `proposedByPartnerId`, **`subjects[]`**, `eventIds[]` |
| `place.proposal_matched` / `_validated` / `_rejected` | `place.events` | place → event **et** booking | `placeId`, **`subjects[]`**, `eventIds[]`, `eventId` (si un seul) |
| `offer.created` / `offer.updated` / `offer.published` / `offer.unpublished` | `booking.events` | booking | `offerId`, `partnerId`, `ownerUserId`, `kind`, `title`, `status`, `placeId`, `unitPrice`, `currency`, `countryCode` |
| `booking.slot.created` / `.closed` / `.reopened` / `.deleted`, `booking.slots.recurrence_created` | `booking.events` | booking | `slotId`, `offerId`, et le détail propre à chacun |

Groupes de consommateurs dédiés : `place-service-offer-proposals` (sur `booking.events`) et
`booking-service-offer-place-decisions` (sur `place.events`).

## Les créneaux

- **Unique** : début futur, fin après le début, capacité ≥ 1.
- **Répétition** `POST …/offers/{id}/slots/recurrence` : jours, heures de début, durée, période,
  capacité. Les heures sont lues à **Africa/Douala** — « 10:00 » veut dire dix heures sur place,
  quel que soit le fuseau du téléphone. 84 jours au plus (422 `SLOT_RECURRENCE_TOO_LONG`), 200
  créneaux au plus (422 `SLOT_RECURRENCE_TOO_MANY`, **rien n'est créé**), et un créneau qui
  commencerait au même instant qu'un existant est **ignoré** : la réponse rend `created` et
  `skipped`. Les occurrences déjà passées sont ignorées aussi.
- **Fermer** / **rouvrir** (refusé sur un créneau passé : `SLOT_PAST`), **changer la capacité**
  (409 `SLOT_CAPACITY_BELOW_RESERVED`), **supprimer** — refusé dès qu'il y a une réservation
  active : 403 `SLOT_CANCEL_ADMIN_ONLY`.
- La contrainte `uk_activity_slot(activity_id, starts_at)`, déjà en base, dit la même chose que la
  règle du doublon : deux créneaux d'une même offre ne peuvent pas commencer à la même seconde.

## Les routes

**Préfixe retenu : `/api/v1/booking-management/offers`** — sous le garde-fou existant
(`/api/v1/booking-management/**` exige `ADMIN` ou `PARTNER`). Les routes de créneaux d'avant
(`/slots`, `/experience-slots`, `/slots/{id}/close`) ne sont pas touchées.

| Route | Rôle |
|---|---|
| `POST /offers` | créer (brouillon) |
| `GET /offers/me?scope=active\|draft\|past` | mes offres |
| `GET /offers/{id}` · `PUT /offers/{id}` | détail, modification |
| `POST /offers/{id}/publish` · `/unpublish` | publication |
| `POST /offers/{id}/slots` · `/slots/recurrence` | créneaux |
| `GET /offers/{id}/slots?from&until` | par période |
| `POST /offers/{id}/slots/{slotId}/close` · `/reopen` | fermeture, réouverture |
| `PATCH /offers/{id}/slots/{slotId}/capacity` | capacité |
| `DELETE /offers/{id}/slots/{slotId}` | suppression |
| `GET /api/v1/offers?kind=` | **lecture publique** : offres publiées de partenaires approuvés, avec au moins un créneau ouvert |
| `GET /api/v1/offers/{id}` | détail public, créneaux ouverts des **30** prochains jours |

`GET /api/v1/activities` n'est pas modifié : il rend des **créneaux** et reste le contrat des
écrans existants.

L'exclusion des partenaires non approuvés est écrite **dans la requête**
(`findPublishedWithOpenSlots`), comme pour les créneaux. `PublicOfferVisibilityTests` l'éprouve sur
une vraie base H2 (schéma généré par Hibernate, les migrations n'étant pas rejouables sur H2).

## Portabilité des migrations

[MigrationPortabilityTest](booking-service/src/test/java/com/yeyamo_mobile/api/booking_service/MigrationPortabilityTest.java),
sur le modèle d'event-service : **à partir de V10**, aucune migration n'emploie `TIMESTAMPTZ`, un
index partiel, `JSONB`, `gen_random_uuid()` ni `plpgsql`. Les trois fichiers historiques fautifs
sont inscrits nommément : `V1__booking_schema.sql` (`TIMESTAMPTZ`, index partiel, trigger plpgsql),
`V4__add_multi_country_bookings.sql` (`TIMESTAMPTZ`, `gen_random_uuid()`),
`V5__add_place_support.sql` (`TIMESTAMPTZ`). Un test échoue si l'une devient portable sans être
retirée de la liste.

---

# Palier 2 — Réservation, annulation, retard, présence

## Le montant, calculé par le serveur

Jamais lu dans la requête :

- `ACTIVITY` : `unitPrice × partySize` ;
- `TABLE` : `plafond(unitPrice × partySize × depositRate / 100)`, **arrondi à l'entier supérieur**
  et porté à 100 FCFA s'il est positif et inférieur. Arrondir vers le bas ferait payer la
  différence au partenaire ; un acompte de 30 FCFA ne serait pas encaissable.

Vérifié : 7 500 × 2 × 20 % = **3 000** ; 3 333 × 15 % = 499,95 → **500** ; 300 × 10 % = 30 →
**100** ; table gratuite → **0**. Un groupe plus grand que `maxPartySize` est refusé en 409
`BOOKING_PARTY_TOO_LARGE`.

## Les conditions sont copiées

[V11__booking_conditions_and_attendance.sql](booking-service/src/main/resources/db/migration/V11__booking_conditions_and_attendance.sql)
ajoute sur `bookings` : `offer_id`, `offer_kind`, `deposit_rate`, `cancellation_window`,
`late_tolerance_minutes`, `slot_starts_at`, `amount_retained`, `checked_in_at`,
`attendance_marked_by`.

L'annulation et le retard lisent **cette copie**, jamais l'offre. Un test le prouve
(`copiedConditionsWin`) : un partenaire qui durcit son délai de 2 h à 48 h après une réservation ne
change rien pour cette réservation.

## Le montant nul : rien à corriger

C'était déjà juste avant P5 : `paymentStatus = NOT_REQUIRED` puis confirmation sur place, sans saga
ni commande de paiement ([BookingEntity.java:72](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookingEntity.java#L72)).
Un seul ajustement : l'opérateur et le numéro ne sont exigés que si le **montant dû** est positif —
une table gratuite porte un créneau marqué payant par le prix de l'offre, mais son acompte vaut
zéro.

## Le QR de contrôle

`BookingQrTokenService` : `YYB1.<charge utile>.<HMAC-SHA256>`, charge utile
`bookingId|slotId|émis_le`. Le préfixe est **distinct** de celui des billets : le scanner sait sans
deviner s'il tient un billet ou une réservation. La comparaison de signature est à temps constant.
Un jeton modifié d'un seul caractère est rejeté (test).

**Nom de la variable du secret : `BOOKING_QR_SECRET`** (propriété `yeyamo.bookings.qr.secret`,
32 octets au moins). Sans elle, **aucun QR n'est émis** et le contrôle répond 503 : un secret par
défaut serait un secret public. Elle est déclarée **par son nom seul** dans
`docker-compose.override.yml` (valeur lue du `.env` local) et ajoutée à `.env.example` sans valeur.

Pour générer une valeur, dans PowerShell (la valeur n'apparaît pas dans ce rapport) :

```powershell
# 32 octets aleatoires, en base64. A coller dans .env, jamais dans le depot.
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes) | Set-Clipboard
```

Routes : `GET /api/v1/bookings/{id}/qr` (propriétaire), `POST /api/v1/bookings/check-in`
(partenaire propriétaire de l'offre) → `CHECKED_IN`, `ALREADY_CHECKED_IN`, `WRONG_SLOT`,
`NOT_CONFIRMED`, `INVALID`, `ACCESS_DENIED`, même forme que le scan des billets.

**`complete` n'a pas été touché** : il sert la fin d'activité et refuse avant la fin
(`ACTIVITY_NOT_ENDED`), ce qui est l'inverse d'un contrôle à l'entrée.

## L'annulation, six cas

`POST /api/v1/bookings/{id}/cancel-offer-booking`, qui rend `refundDue`, `amountRetained` et
`refundAmount`. L'ancienne route `/cancel` garde son contrat pour les créneaux libres et les
expériences : les deux chemins restent explicites.

| Cas | Résultat |
|---|---|
| gratuite, avant le début | `CANCELLED`, place rendue |
| payée, **dans** le délai | `CANCELLED`, place rendue, `REFUND_REQUESTED`, `booking.refund_required` motif `CUSTOMER_CANCELLATION_IN_TIME` |
| `ACTIVITY` payée, hors délai | 409 `BOOKING_CANCELLATION_CLOSED` |
| `TABLE` payée, hors délai, avant la fin de la tolérance | `CANCELLED_LATE`, place rendue, **acompte gardé** (`amountRetained`), aucun remboursement |
| après le début (activité) ou après la tolérance (table) | 409 `BOOKING_CANCELLATION_CLOSED` |
| en attente de paiement | chemin existant d'annulation de saga, inchangé |

Une réservation **gratuite** s'annule jusqu'au début du créneau, quel que soit le délai choisi.

**Aucun appel au fournisseur de paiement** pour un remboursement : c'est manuel en V1. La méthode
existante la plus proche était `requestRefund()`, qui publie `payment.refund.requested` sur
`payment.commands` — je ne l'ai **pas** utilisée, précisément pour ne pas déclencher le
fournisseur. La réservation passe à l'état nouveau **`REFUND_REQUESTED`** (distinct de
`REFUND_PENDING`, qui signifie « commande envoyée au fournisseur », et de `REFUND_NOT_REQUESTED`,
« rien n'est dû »), et `booking.refund_required` reste publié avec son motif pour la liste unique
de P7.

**Le filtre à utiliser dans la console** :
`GET /api/v1/booking-management/bookings?paymentStatus=REFUND_REQUESTED`.
La réponse porte maintenant `refundAmount`, `refundReason` (`CUSTOMER_CANCELLATION_IN_TIME`) et
`amountRetained` : sans eux, l'administrateur voyait un état sans savoir quel montant verser.

## Retard et présence

- `GET /api/v1/booking-management/slots/{slotId}/participants` : nom affiché (identifiant de
  compte en V1), référence, taille du groupe, statut, heure de présence, montant payé, montant
  retenu, et **`noShowAllowed`** — l'écran n'a pas à recalculer la tolérance.
- `POST /api/v1/bookings/{id}/attendance` avec `PRESENT` ou `NO_SHOW` :
  - `PRESENT` à partir de **deux heures** avant le début (409 `BOOKING_ATTENDANCE_TOO_EARLY`) ;
  - `NO_SHOW` seulement après `slotStartsAt + lateToleranceMinutes` (409
    `BOOKING_NO_SHOW_TOO_EARLY`, avec `details.allowedFrom`) ;
  - `NO_SHOW` **garde** le montant payé : `amountRetained` est inscrit, aucune demande de
    remboursement.

**Notifications.** Le chemin existant fonctionne déjà pour `booking.confirmed` et
`booking.cancelled` (`EventNotificationPolicy`, destinataire `payload.userId`). J'ai ajouté
`booking.cancelled_late` → `BOOKING_CANCELLED` : une annulation hors délai est une annulation pour
la personne qui la reçoit, et la charge utile porte `amountRetained` pour que le message puisse
dire que l'acompte reste acquis.

**Rappel avant le créneau : il n'existe aucun mécanisme de rappel** dans notification-service — ni
planificateur, ni file différée, ni trace du mot « reminder ». Conformément à la consigne, je n'en
ai pas créé.

---

# Fichiers

## Créés — booking-service (14)

```
src/main/resources/db/migration/V10__bookable_offers.sql                  (deja present, conserve)
src/main/resources/db/migration/V11__booking_conditions_and_attendance.sql
src/main/java/.../domain/OfferKind.java, OfferStatus.java,
                      CancellationWindow.java, ProposedPlaceStatus.java   (deja presents, conserves)
src/main/java/.../infrastructure/persistence/BookableOfferEntity.java
src/main/java/.../infrastructure/persistence/BookableOfferMediaEntity.java
src/main/java/.../infrastructure/persistence/BookableOfferRepository.java
src/main/java/.../infrastructure/persistence/BookableOfferMediaRepository.java
src/main/java/.../infrastructure/client/OfferMediaClient.java
src/main/java/.../infrastructure/client/PlaceSummaryClient.java
src/main/java/.../infrastructure/security/BookingQrTokenService.java
src/main/java/.../infrastructure/messaging/OfferPlaceDecisionConsumer.java
src/main/java/.../infrastructure/web/OfferController.java
src/main/java/.../infrastructure/web/PublicOfferController.java
src/main/java/.../infrastructure/web/OfferBookingController.java
src/main/java/.../application/OfferDtos.java, OfferService.java,
                      OfferSlotService.java, OfferBookingService.java
```

Tests créés : `OfferServiceTests` (24), `OfferSlotServiceTests` (17),
`OfferBookingServiceTests` (22), `OfferBookingCreationTests` (7),
`PublicOfferVisibilityTests` (6), `MigrationPortabilityTest` (3).

## Créés — place-service (3)

```
src/main/resources/db/migration/V11__place_proposal_subjects.sql
src/main/java/.../proposal/PlaceProposalIntake.java
src/main/java/.../proposal/OfferPlaceProposalConsumer.java
```

Test créé : `OfferPlaceProposalConsumerTests` (5).

## Modifiés

```
booking-service : ActivitySlotEntity (offer_id, reopen, changeCapacity), ActivitySlotRepository,
                  BookingEntity (conditions copiees, annulation, presence), BookingRepository,
                  BookingApplicationService (montant de l'offre), BookingException (statut,
                  details), ApiExceptionHandler (statuts de P5, details), SecurityConfig
                  (/api/v1/offers), AdminBookingDtos et AdminBookingService (remboursement)
place-service   : PlaceEventProposal (cle composite), PlaceEventProposalRepository,
                  PlaceProposalPublisher (subjects[]), EventPlaceProposalConsumer (reduit a sa
                  lecture), PlaceValidationDecisionConsumer
notification-service : EventNotificationPolicy (booking.cancelled_late)
cloud-conf      : booking-service.properties (place.events, URL internes),
                  place-service.properties (booking.events)
racine          : docker-compose.override.yml (BOOKING_QR_SECRET, URL internes), .env.example
```

## Supprimé

`booking-service/src/main/java/.../offer/BookableOfferEntity.java` — **doublon**. Une seconde
entité portant le même nom et la même table `bookable_offers` se trouvait sur le disque dans un
paquet `offer/`. Deux entités JPA de même nom empêchent le démarrage
(`DuplicateMappingException`), et aucune classe ne l'importait. J'ai gardé celle de
`infrastructure/persistence/`, qui est câblée aux dépôts, aux services, aux contrôleurs et aux
tests. Je le signale parce que ce fichier ne venait pas de moi.

---

# Commandes (à lancer par vous)

```powershell
# 1. Le secret du QR, s'il n'est pas encore dans votre .env local.
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes) | Set-Clipboard   # a coller en face de BOOKING_QR_SECRET=

# 2. Arret des services concernes.
docker compose stop booking-service place-service notification-service

# 3. La configuration d'abord : nouveaux sujets et URL internes.
docker compose restart config-server

# 4. Construction, un service a la fois.
docker compose build place-service
docker compose build media-service
docker compose build booking-service
docker compose build notification-service

# 5. Redemarrage par paliers : place-service et media-service AVANT booking-service,
#    qui lit leurs routes internes des la premiere offre.
docker compose up -d place-service media-service
docker compose up -d booking-service
docker compose up -d notification-service

# 6. Flyway : V10 et V11 de booking-service, V11 de place-service.
docker compose logs --tail 80 booking-service | Select-String "Migrating schema|Successfully applied|Current version"
docker compose logs --tail 80 place-service   | Select-String "Migrating schema|Successfully applied|Current version"

# 7. Les nouveaux groupes de consommateurs doivent apparaitre.
docker compose logs --tail 120 place-service   | Select-String "offer-proposals"
docker compose logs --tail 120 booking-service | Select-String "offer-place-decisions"

# 8. Le secret est bien lu (aucune valeur affichee : seule la presence est verifiee).
docker compose exec booking-service sh -lc 'test -n "$BOOKING_QR_SECRET" && echo "BOOKING_QR_SECRET present" || echo "ABSENT"'
```

Suites de tests :

```powershell
mvn -o -f booking-service/pom.xml test
mvn -o -f place-service/pom.xml test
mvn -o -f event-service/pom.xml test
mvn -o -f media-service/pom.xml test
mvn -o -f notification-service/pom.xml test
```
