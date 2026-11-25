# P5 — Palier 0 : lecture préalable, décision de modèle, nettoyage

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché. Aucun `git commit`, aucune image
construite, aucun conteneur redémarré. **Aucune modification de code serveur dans ce palier** :
seule la suppression demandée au point 3 touche le dépôt.

| Palier | Objet | État |
|---|---|---|
| **0** | Lecture préalable, décision de modèle, nettoyage | **LIVRÉ** |
| **1** | Serveur : offres, lieu et créneaux | **NON COMMENCÉ** |
| **2** | Serveur : réservation, annulation, retard, présence | **NON COMMENCÉ** |
| **3** | Mobile : partenaire | **NON COMMENCÉ** |
| **4** | Mobile : explorateur | **NON COMMENCÉ** |

---

# 1. Ce que booking-service contient aujourd'hui

## 1.1 Il n'y a aucune entité « activité »

C'est le fait qui commande tout le reste. Une « activité » n'existe pas dans booking-service :
`activity_slots.activity_id` est une **chaîne de 120 caractères** qui désigne un objet détenu
ailleurs.

- [V1__booking_schema.sql:2](booking-service/src/main/resources/db/migration/V1__booking_schema.sql#L2) :
  `activity_id VARCHAR(120) NOT NULL` — pas de clé étrangère, pas de table d'activités.
- [ActivitySlotEntity.java:16-17](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/ActivitySlotEntity.java#L16-L17) :
  `@Column(name = "activity_id", length = 120) private String activityId;`
- Pour une **expérience** (`ActivityType.EXPERIENCE`), cet identifiant est celui d'une expérience
  de catalog-service, lue par
  [ExperienceCatalogClient.java:29](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/client/ExperienceCatalogClient.java#L29)
  (`requireExperience`), qui fournit prix, devise, pays, lieu et propriétaire
  ([BookingApplicationService.java:145-156](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L145-L156)).
- Pour une **activité** (`ActivityType.ACTIVITY`), rien ne valide l'identifiant : le partenaire
  envoie la chaîne qu'il veut dans `CreateSlot.activityId`
  ([BookingDtos.java:14](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingDtos.java#L14)),
  et **le prix, la capacité, le lieu et le pays vivent sur le créneau**, pas sur une offre
  ([ActivitySlotEntity.java:23-58](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/ActivitySlotEntity.java#L23-L58)).

Conséquence directe : deux créneaux de la « même » activité peuvent avoir deux prix différents, et
rien ne porte un titre, une description ni des images.

## 1.2 `activity_slots`

| Élément | Où |
|---|---|
| Table et contraintes | [V1:1-8](booking-service/src/main/resources/db/migration/V1__booking_schema.sql#L1-L8) : `CHECK(capacity>0)`, `CHECK(reserved_count>=0)`, `CONSTRAINT ck_slot_reservations CHECK(reserved_count<=capacity)`, **`CONSTRAINT uk_activity_slot UNIQUE(activity_id, starts_at)`** |
| `place_id` | [V5:1](booking-service/src/main/resources/db/migration/V5__add_place_support.sql#L1) |
| `is_paid`, `amount` | [V6](booking-service/src/main/resources/db/migration/V6__add_activity_pricing.sql) |
| `activity_type` + `CHECK ('ACTIVITY','EXPERIENCE')` | [V8](booking-service/src/main/resources/db/migration/V8__add_experience_booking_type.sql) |
| Statuts du créneau | `SlotStatus{OPEN,CLOSED}` — [SlotStatus.java:1](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/domain/SlotStatus.java#L1). **Pas de `CANCELLED`** |
| Réservation de place | `reserve(int)` — [ActivitySlotEntity.java:112-118](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/ActivitySlotEntity.java#L112-L118) : refuse si `status != OPEN`, si `startsAt` est passé, ou si la capacité est dépassée (`SLOT_UNAVAILABLE`) |
| Libération | `release(int)` — ligne 120 ; `close()` — ligne 125 ; `available()` — ligne 130 |
| Verrou pessimiste | `findLocked` — [ActivitySlotRepository.java:13-15](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/ActivitySlotRepository.java#L13-L15) |
| Lectures publiques excluant les partenaires non approuvés | `findVisibleByActivityId`, `findVisibleAfter`, `findVisibleByPlaceIdAfter` — [ActivitySlotRepository.java:47-67](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/ActivitySlotRepository.java#L47-L67) ; l'exclusion est faite **dans la requête**, par `ownerUserId` |

`uk_activity_slot UNIQUE(activity_id, starts_at)` est à retenir pour la répétition du palier 1 :
deux créneaux d'une même offre au même instant sont **impossibles en base**, ce qui donne
gratuitement le « ignoré » (`skipped`) demandé — à condition que l'offre soit la clé de
regroupement.

## 1.3 `bookings`

- Entité : [BookingEntity.java:26-48](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookingEntity.java#L26-L48) —
  `reference` (unique, 24), `userId`, `activityId`, `activityType`, `slot` (`@ManyToOne`),
  `quantity`, `unitPrice`, `totalAmount`, `currency`, `countryCode`, trois champs de paiement
  (`paymentCountryCode`, `paymentOperator`, `paymentPhoneNumber`), `status`, `paymentStatus`,
  `cancellationReason`, quatre horodatages, `@Version`.
- Statuts : `BookingStatus{PENDING,CONFIRMED,CANCELLED,COMPLETED}` ;
  `PaymentStatus{AUTHORIZATION_PENDING,AUTHORIZED,FAILED,REFUND_PENDING,REFUNDED,REFUND_NOT_REQUESTED,NOT_REQUIRED}`.
- Montant : `totalAmount = unitPrice × quantity`, calculé **dans l'entité**
  ([BookingEntity.java:65](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookingEntity.java#L65)),
  jamais lu dans la requête. `CreateBooking` ne porte que `slotId`, `quantity`, `operator`,
  `phoneNumber` ([BookingDtos.java:38-47](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingDtos.java#L38-L47)).
- Transitions : `confirm()` l.78, `paymentFailed` l.79, `cancel(reason)` l.83 (remboursement
  **automatique** : `REFUND_PENDING`), `cancelWithoutAutomaticRefund(reason)` l.85 (paiement
  **conservé** : `REFUND_NOT_REQUESTED`), `refunded()` l.86, `complete()` l.87.
- `booking_history` est **append-only**, garanti par un déclencheur
  ([V1:32-33](booking-service/src/main/resources/db/migration/V1__booking_schema.sql#L32-L33)).

## 1.4 Comment une réservation devient confirmée, et le cas du montant nul

`BookingApplicationService.create`
([l.196-241](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L196-L241)) :

1. rejeu par `CommandReceiptEntity` (clé d'idempotence + utilisateur + opération) — l.193-195 ;
2. `slots.findLocked(slotId)` — verrou pessimiste ;
3. **garde de P3** : `partnerStatus.requireSellableOwner(slot.getOwnerUserId())` — l.201 ;
4. si `slot.isPaid()`, opérateur, numéro et pays du compte sont exigés (l.206-210) ;
5. `slot.reserve(quantity)` puis `BookingEntity.pending(...)` ;
6. `paymentStatus` vaut **`NOT_REQUIRED` quand `totalAmount == 0`**
   ([BookingEntity.java:72](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookingEntity.java#L72)) ;
7. **montant nul** : `booking.confirm()` immédiatement, trace `CONFIRMED / Free booking`, et
   `booking.confirmed` publié — l.218-223. **Déjà correct : rien à corriger** pour le point
   « réservation gratuite confirmée sans paiement » du palier 2. Ce qui manque est le QR.
8. montant positif : `PaymentSagaEntity.authorization(booking)` et
   `payment.authorization.requested` sur `payment.commands` — l.224-239.

Confirmation par le paiement : `paymentAuthorized`
([l.284-313](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L284-L313)).
Le cas « payé après annulation » est traité à part : `authorizationAfterCancellationWithoutRefund`,
log `event=BOOKING_PAYMENT_WITHOUT_SLOT` (l.296) et `booking.refund_required` (l.300) avec
`reason: "SLOT_CAPACITY_RELEASED"`.

Expiration : `BookingExpiryService`, grâce de **15 minutes**
(`yeyamo.bookings.payment-grace-minutes:15`,
[l.63](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingExpiryService.java#L63)),
balayage par cron chaque minute (l.76), par lots de 50, et annulation par le chemin existant.
La requête de sélection est `findStalePendingPaymentIds`
([BookingRepository.java:17-20](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookingRepository.java#L17-L20)).

**Annulation actuelle** : `cancel`
([l.244-266](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L244-L266))
appelle **`cancelWithoutAutomaticRefund`** — donc, aujourd'hui, **une annulation ne déclenche
jamais de remboursement automatique**, quel que soit le délai. La place est rendue
(`slot.release`), la saga d'autorisation est annulée si le paiement est encore en attente, et
`booking.cancelled` est publié. Il n'y a **aucune notion de délai d'annulation** dans le service.

## 1.5 Routes existantes

| Route | Fichier:ligne | Accès |
|---|---|---|
| `GET /api/v1/activities` | [BookingController.java:29](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/web/BookingController.java#L29) | authentifié |
| `GET /api/v1/activities/{activityId}/availability` | l.37 | authentifié |
| `POST /api/v1/bookings` | l.42 | authentifié, `Idempotency-Key` obligatoire |
| `GET /api/v1/bookings/me` | l.53 | authentifié |
| `GET /api/v1/bookings/partner/me` | l.58 | authentifié (filtré par `slot.ownerUserId`) |
| `GET /api/v1/bookings/{id}`, `/history` | l.63, l.68 | propriétaire ou administrateur |
| `POST /api/v1/bookings/{id}/cancel` | l.73 | propriétaire ou administrateur |
| `POST /api/v1/bookings/{id}/complete` | l.84 | propriétaire ou administrateur |
| `POST /api/v1/booking-management/slots` | l.94 | `ADMIN` ou `PARTNER` + `requireWritable` |
| `POST /api/v1/booking-management/experience-slots` | l.105 | idem |
| `POST /api/v1/booking-management/slots/{id}/close` | l.116 | idem |
| `GET/POST /api/v1/booking-management/bookings/**` | [AdminBookingController.java:3](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/web/AdminBookingController.java#L3) | `ADMIN`, `SUPER_ADMIN`, `SUPPORT` |
| `GET /internal/review-eligibility/experiences/{id}/users/{id}` | [InternalBookingEligibilityController.java:20-31](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/web/InternalBookingEligibilityController.java#L20-L31) | `X-Internal-Token` |

Sécurité : [SecurityConfig.java:28-33](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/security/SecurityConfig.java#L28-L33).
`/internal/**` est **déjà** en `permitAll` (l.29), et `/api/v1/booking-management/**` est réservé à
`ADMIN` et `PARTNER` (l.32) : rien à ouvrir pour le palier 1.

**Il n'existe aucune route de liste des offres d'un partenaire, ni de détail d'offre** : un
partenaire ne peut que créer des créneaux et lire ses réservations.

## 1.6 Garde de statut du partenaire (P3)

[PartnerStatusGuard.java](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/partner/PartnerStatusGuard.java) :
`requireWritable(ownerUserId)` l.25 (403 `PARTNER_NOT_APPROVED`),
`requireWritablePartner(partnerId)` l.37, `requireSellable(partnerId)` l.49 (409
`PARTNER_UNAVAILABLE`), `requireSellableOwner(ownerUserId)` l.60, `byOwner` l.82.

Un point à connaître : `requireSellableOwner` **laisse passer un propriétaire inconnu de la
projection** (l.63-66, « un créneau sans partenaire connu n'est pas une offre de partenaire »).
Pour les offres du palier 1, le partenaire sera toujours connu, puisque son identifiant viendra de
la projection ; mais une offre ne devra jamais s'appuyer sur ce chemin permissif pour sa propre
garde.

## 1.7 Jeton de contrôle ou QR sur une réservation : **il n'y en a aucun**

- La seule chose qu'une réservation porte est une **référence lisible** :
  `BookingReferenceGenerator` produit `YY-` + 12 caractères d'un alphabet sans ambiguïté
  ([BookingReferenceGenerator.java:1](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingReferenceGenerator.java#L1)).
- Aucun champ de jeton, aucune table de justificatif, aucune route `/qr`, aucun contrôle de
  présence : `grep -rn "qr\|hmac"` sur `booking-service/src/main` ne rend que la référence et le
  jeton **interservices** (`X-Internal-Token`).
- Le modèle cité par P5, `QrTokenService` de ticket-service, est en réalité un **JWT signé en
  RS256** avec un gestionnaire de clés et rotation, pas un HMAC :
  [infrastructure/security/QrTokenService.java:45-60](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/security/QrTokenService.java#L45-L60).
  Il en existe **deux copies** dans ticket-service (`infrastructure/security` et
  `infrastructure/crypto`), toutes deux JWT/RSA ; c'est celle de `infrastructure/crypto` que le
  scan utilise réellement
  ([ScanService.java:5](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/ScanService.java#L5)).
  Au palier 2 j'écrirai donc un HMAC-SHA256 comme P5 le demande — plus simple, un seul secret —
  et je ne recopierai pas le gestionnaire de clés RSA ; je le signalerai dans le rapport du
  palier 2.

## 1.8 `booking.refund_required` dans la console administrateur : **il n'y apparaît pas**

- L'événement est **produit** à un seul endroit
  ([BookingApplicationService.java:300](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L300)),
  sur le sujet `booking.events`, avec `reason: "SLOT_CAPACITY_RELEASED"`.
- `grep -rn "booking.refund_required" */src/main` ne trouve **aucun consommateur**. Les trois
  services qui écoutent `booking.events` sont analytics-service, gamification-service et
  notification-service, et aucun ne traite ce type.
- Côté administration, la seule visibilité est indirecte : `AdminBookingController` liste les
  réservations et accepte un filtre `paymentStatus`, donc un opérateur peut chercher
  `REFUND_NOT_REQUESTED` ou `REFUND_PENDING` à la main. Il n'y a **ni file de remboursements, ni
  alerte**.
- Le seul signal fiable aujourd'hui est le **journal** : `log.error("event=BOOKING_PAYMENT_WITHOUT_SLOT …
  action=MANUAL_REFUND_REQUIRED")` (l.293-298).

**Conséquence pour P5** : le palier 2 doit publier `booking.refund_required` avec le motif
`CUSTOMER_CANCELLATION_IN_TIME`, mais cela ne le fera **pas** apparaître dans la console. Le test
sur iPhone n° 4 (« la demande apparaît dans la console administrateur ») demande donc un travail
supplémentaire côté admin-service : un consommateur idempotent de `booking.events` et une file de
remboursements à traiter. Je le ferai au palier 2 et je le signalerai comme un ajout, puisque sans
lui la décision n° 6 (« remboursement intégral à la main par un administrateur ») resterait une
intention sans personne pour la voir.

## 1.9 Notifications existantes, à ne pas recréer

[EventNotificationPolicy.java:119-120](notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/EventNotificationPolicy.java#L119-L120)
traduit déjà `booking.confirmed` → `BOOKING_CONFIRMED` et `booking.cancelled` →
`BOOKING_CANCELLED`, avec le destinataire lu dans `payload.userId` (l.147), et
[PushChannelSender.java:26](notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/PushChannelSender.java#L26)
en fait une notification poussée. Le `payload(b)` de booking-service porte bien `userId`
([l.411-429](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L411-L429)).

Donc : **confirmation et annulation sont déjà notifiées**, sans rien écrire — il suffira de
continuer à publier ces deux types et d'enrichir la charge utile (mention du remboursement ou de
l'acompte conservé). En revanche, **aucun mécanisme de rappel avant un créneau n'existe** dans
notification-service : conformément à la consigne, je n'en créerai pas, et le rappel restera hors
P5.

## 1.10 Tests existants (13 classes)

`AdminBookingServiceTest`, `BookingApplicationServiceTest`, `BookingExpiryServiceTest`,
`ExperienceBookingCancellationTest`, `PlaceActivityIntegrationTest`, `BookingServiceApplicationTests`,
`ActivitySlotEntityTest`, `BookingEntityTest`, `PaymentEventConsumerTest`,
`BookingPaymentCommandKafkaTest`, `AdminBookingSecurityTest`, `BookingLegacyCountryClaimTest`,
`PartnerStatusProjectionTests`.

Il n'y a **pas** de `MigrationPortabilityTest` dans booking-service : P5 en demande un, et les
offenseurs historiques à y inscrire sont déjà identifiés — `TIMESTAMPTZ` partout dans V1, V5, V9,
et un **index partiel** à [V1:37](booking-service/src/main/resources/db/migration/V1__booking_schema.sql#L37)
(`... ON booking_outbox(occurred_at) WHERE published_at IS NULL`).

## 1.11 Outbox : déjà là, et complète

[JpaBookingOutboxAdapter.java](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/outbox/JpaBookingOutboxAdapter.java)
écrit dans `booking_outbox` une enveloppe
`{eventId, eventType, eventVersion, occurredAt, producer, aggregateId, correlationId, payload}`,
avec un `target_topic` par message (`booking.events` ou `payment.commands`, configurables par
`yeyamo.kafka.topics.booking-events` et `…payment-commands`). Le port est
`BookingOutboxPort.append(topic, type, aggregate, correlation, payload)`.

Deux différences avec l'outbox d'event-service, sans conséquence : l'enveloppe porte
`aggregateId` en plus, et **pas** `actorId`. Rien à créer au palier 1 : le sujet `booking.events`
et son outbox existent.

---

# 2. Décision de modèle

> **Je crée `bookable_offers` et j'y rattache `activity_slots` par une colonne `offer_id`
> nullable.** Je n'étends pas « l'entité d'activité existante », pour une raison simple : **elle
> n'existe pas**. `activity_slots.activity_id` est une chaîne libre (V1:2), sans table ni clé
> étrangère ; pour une expérience, elle désigne un objet de catalog-service, et pour une activité,
> rien ne la valide.
>
> Porter sur le créneau les treize champs d'une offre (titre, description, images, lieu, acompte,
> délai d'annulation, tolérance de retard…) les dupliquerait sur chacun des 200 créneaux d'une
> répétition, rendrait impossible le verrouillage « après la première réservation » — il faudrait
> le vérifier créneau par créneau — et laisserait deux créneaux de la même offre divergents.
>
> `offer_id` **nullable** est ce qui garde les deux chemins existants intacts : un créneau
> d'expérience (`ActivityType.EXPERIENCE`) et un créneau d'activité ancienne gardent `offer_id`
> vide et continuent de fonctionner sans migration de données. Les tests actuels de
> booking-service restent valables mot pour mot.

Correspondance des statuts, pour ne pas inventer un vocabulaire parallèle :

| P5 | booking-service |
|---|---|
| Offre `DRAFT` / `PUBLISHED` | nouveau champ `bookable_offers.status` : `DRAFT`, `PUBLISHED`, `ARCHIVED`. Aucun statut d'offre n'existe aujourd'hui |
| Créneau ouvert / fermé | `SlotStatus.OPEN` / `SlotStatus.CLOSED`, inchangés |
| Réservation confirmée | `BookingStatus.CONFIRMED` |
| `CANCELLED_LATE` (table hors délai) | **nouveau** : `BookingStatus` gagne `CANCELLED_LATE`, et `PaymentStatus.REFUND_NOT_REQUESTED` dit déjà « payé, non remboursé » |
| `CHECKED_IN`, `PRESENT`, `NO_SHOW` | **nouveaux**. `PRESENT` et `CHECKED_IN` ne sont pas deux états distincts en base : je retiendrai `CHECKED_IN` (scan ou marquage manuel) avec `checked_in_at`, et le mobile affichera « Présent ». Je le signalerai dans le palier 2 plutôt que d'ajouter deux statuts que rien ne distingue |
| `kind` `ACTIVITY` / `TABLE` | nouveau champ sur l'offre. **Sans rapport avec `ActivityType{ACTIVITY,EXPERIENCE}`**, qui dit d'où vient le créneau, pas ce qu'on y vend. Un créneau d'offre gardera `activity_type = 'ACTIVITY'` et portera `offer_id` |

Le dernier point est le piège du palier 1 : deux énumérations porteront la valeur `ACTIVITY` pour
deux sens différents. Je nommerai la nouvelle `OfferKind` et je ne la mêlerai jamais à
`ActivityType`.

---

# 3. Nettoyage

`yeyamo-mobile-expo58/src/components/partner-dashboard/EventCard.tsx` est **supprimé** du dépôt.

Vérification faite d'abord, et refaite après : `grep -rn "partner-dashboard/EventCard" src` ne
rend rien, et aucun import de `EventCard` ne vise ce chemin (les trois autres `EventCard.tsx` —
`components/events/`, `components/explore/`, `components/partner-events/PartnerEventCard.tsx` —
ont leurs propres appelants et ne sont pas touchés).

À signaler : quand j'ai lancé la suppression, le fichier **avait déjà disparu** du disque, et
l'arbre de travail portait déjà sa suppression. Elle est donc en place, mais ce n'est pas ma
commande qui l'a produite.

Vérifications après coup :

| Vérification | Résultat |
|---|---|
| `npx tsc --noEmit` | **17 erreurs**, exactement les 17 préexistantes |
| `npx eslint src` | **0 erreur**, 1 avertissement préexistant (`features/partner-dashboard/partner.api.ts`) |

---

# 4. Ce que le palier 1 devra créer, d'après cette lecture

Rien de tout cela n'est écrit : c'est le plan que la lecture impose.

1. `bookable_offers` (migration V10) + `activity_slots.offer_id` nullable + index.
2. `OfferKind`, `CancellationWindow`, et un statut d'offre.
3. Un `MediaOwnershipClient` pour booking-service, copié du modèle d'event-service
   (`GET /internal/media/{id}/summary`, 422 `OFFER_MEDIA_INVALID`, 503
   `DEPENDENCY_UNAVAILABLE`), et un `PlaceSummaryClient` (lieu publié, 422 `OFFER_PLACE_INVALID`).
   **Les URL internes de booking-service devront être ajoutées à sa configuration** : au palier 0
   de P4cd, les clients d'event-service visaient `:8080` au lieu des ports réels, et toute écriture
   était refusée en 503. Je vérifierai ce point avant d'écrire la moindre ligne de client.
4. `place_event_proposals.subject_type` (place-service, migration) et la clé
   `(subject_type, subject_id)`, en gardant les lignes existantes en `EVENT`.
5. Les décisions de place-service enrichies d'un tableau `subjects`, **en plus** de `eventId` et
   `eventIds`, pour qu'event-service reste vert sans modification — c'est la contrainte la plus
   délicate du palier 1.
6. Un `MigrationPortabilityTest` pour booking-service, avec V1, V5 et V9 inscrits comme
   offenseurs historiques.

---

# 5. Commandes

Aucune : ce palier n'a ni compilé, ni migré, ni redémarré quoi que ce soit. La seule modification
du dépôt est la suppression d'un fichier mobile, déjà prise en compte par `tsc` et ESLint
ci-dessus.
