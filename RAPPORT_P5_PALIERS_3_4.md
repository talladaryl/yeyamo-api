# P5 — Paliers 3 et 4 : mobile partenaire, mobile explorateur

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché, aucune valeur de secret écrite
nulle part — seuls des **noms** de variables. Aucun `git commit`. Aucune image construite, aucun
conteneur redémarré : les commandes sont à la fin.

| Palier | Objet | État |
|---|---|---|
| **0** | Lecture, décision de modèle, nettoyage | **LIVRÉ** (rapport P5 palier 0) |
| **1** | Serveur : offres, lieu, créneaux | **LIVRÉ** (rapport P5 paliers 1-2) |
| **2** | Serveur : réservation, annulation, retard, présence | **LIVRÉ** (rapport P5 paliers 1-2) |
| **3** | Mobile : partenaire | **LIVRÉ** |
| **4** | Mobile : explorateur | **LIVRÉ** |

## Vérifications

| Contrôle | Attendu | Obtenu |
|---|---|---|
| `npx tsc --noEmit` | 17 erreurs préexistantes, pas une de plus | **17** |
| `npx eslint src` | 0 erreur | **0 erreur**, 1 avertissement préexistant |
| booking-service | tous verts | **146 tests**, 0 échec |
| place-service | non-régression | **53 tests**, 0 échec |

L'unique avertissement ESLint est antérieur à P5 :
[partner.api.ts:50](yeyamo-mobile-expo58/src/features/partner-dashboard/partner.api.ts#L50)
(`Array<T>` au lieu de `T[]`). Les 17 erreurs `tsc` sont les mêmes familles qu'avant P5
(`ListFooterComponent: Element | null`, `ViewToken`, `CodeInput`, le typage du `Stack` racine) ;
aucune ne vient d'un fichier créé ou modifié ici. Une seule a **changé de ligne** —
`(profile)/reservations.tsx` passe de la ligne 19 à la ligne 28 — parce que j'ai ajouté un
commentaire au-dessus.

---

# Palier 3 — Mobile partenaire

## Le prérequis serveur : un vrai nom affiché

`GET /api/v1/booking-management/slots/{slotId}/participants` rendait l'identifiant de compte.
Il rend désormais `displayName`, résolu **en lot** chez user-service.

Le mécanisme repris est celui de P4b pour la billetterie. **Précision importante : ce n'était pas
une classe dédiée.** La résolution vit dans un helper du contrôleur,
`PartnerTicketController.staffResponse(EventStaffAssignmentEntity, String auth)`
([PartnerTicketController.java:60](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/PartnerTicketController.java#L60)) :
un `RestClient` appelle `GET /api/v1/users/{id}` en portant l'`Authorization` de l'appelant, lit
`displayName`, et retombe sur l'identifiant en cas de `RuntimeException`.

Je ne l'ai donc pas réutilisé tel quel — un helper privé de contrôleur n'est pas appelable depuis
un autre service, et son repli (afficher l'identifiant) est précisément ce que la précision 1
interdit. J'ai écrit le même mécanisme en classe propre, avec les garanties demandées :
[ParticipantIdentityResolver.java](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/client/ParticipantIdentityResolver.java) :

| Règle | Mise en œuvre |
|---|---|
| Un seul appel par personne | identifiants dédoublonnés avant la boucle |
| Jamais de rafale | `MAXIMUM_LOOKUPS = 60` par requête ; au-delà, repli |
| Jeton de l'appelant | `@RequestHeader(HttpHeaders.AUTHORIZATION)` transmis tel quel |
| Échec, 404, en-tête absent | `"Client " + 4 derniers caractères de la référence` |
| Jamais l'identifiant de compte, jamais l'e-mail | `ParticipantView.userId` **supprimé** du DTO |

Six tests contre un `com.sun.net.httpserver.HttpServer` réel
(`ParticipantIdentityResolverTests`) : résolution, dédoublonnage, plafond, 404, erreur réseau,
en-tête manquant.

## Les écrans

| Écran | Fichier |
|---|---|
| Liste des offres (actives / brouillons / passées) | [offers/index.tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/index.tsx) |
| Création en 5 étapes | [offers/create.tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/create.tsx) |
| Détail et publication | [offers/[id]/index.tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/index.tsx) |
| Modification | [offers/[id]/edit.tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/edit.tsx) |
| Créneaux, semaine par semaine | [offers/[id]/slots.tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/slots.tsx) |
| Participants et présence | [offers/[id]/slots/[slotId].tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/slots/[slotId].tsx) |

L'entrée « **Mes activités et tables** » a été ajoutée à `QUICK_ACTIONS` de
[PartnerProfileDashboard.tsx](yeyamo-mobile-expo58/src/components/partner-dashboard/PartnerProfileDashboard.tsx),
**à côté** de « Mes événements » et dans la même section : elle hérite donc exactement des mêmes
règles d'activation (`locked={!canPublish}`, et le message « Disponible après la validation de
votre dossier » hors `APPROVED`, sauf `SUSPENDED` où le bandeau dit déjà la raison).

## « Absent » ne recalcule rien

`ParticipantView.noShowAllowed` est calculé par le serveur depuis la copie de la tolérance portée
par la réservation. L'écran ne fait que le lire :

```tsx
{participant.noShowAllowed ? (
  <TouchableOpacity onPress={() => absent(participant)} …>Absent</TouchableOpacity>
) : (
  <Text …>« Absent » sera proposé après le délai de retard.</Text>
)}
```

Aucune horloge locale, aucune tolérance redérivée. Une confirmation annonce le montant conservé
avant de marquer l'absence.

## Le scanner

[ticket-scans.tsx](yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx)
aiguille sur le **préfixe**, sans devinette :

```tsx
if (data.startsWith(BOOKING_QR_PREFIX)) {   // 'YYB1.'
  await handleBookingScan(data);            // POST /api/v1/bookings/check-in
  return;
}
// tout le reste garde le chemin des billets d'événement, inchangé
```

Le `slotId` courant part avec le jeton quand l'écran en a un. Les quatre résultats de réservation
ont leur écran : `CHECKED_IN` (vert, avec le nombre de personnes), `ALREADY_CHECKED_IN` (orange,
avec l'heure du premier contrôle), `WRONG_SLOT` (orange) et `NOT_CONFIRMED` (rouge).

`WRONG_SLOT` affiche en seconde ligne « **Cette réservation concerne un autre créneau.** »
**Limite à connaître** : la date et l'heure du bon créneau ne sont **pas** affichées, parce que
`CheckInResult` ne les porte pas — le serveur rend `result`, `bookingId`, `reference`,
`partySize`, `status`, `checkedInAt`, et rien sur le créneau attendu. Les afficher demanderait
d'ajouter un champ à `CheckInResult` ; la précision 5 le conditionnait à « si la réponse les
donne », et elle ne les donne pas.

## Les messages d'erreur

27 codes de P5 ajoutés par le **contrat de compilation**
(`Record<TranslatedErrorCode, string>`), donc un code déclaré sans message ne compile pas :

```
OFFER_TITLE_INVALID · OFFER_DESCRIPTION_TOO_LONG · OFFER_MEDIA_INVALID · OFFER_MEDIA_TOO_MANY
OFFER_PLACE_CONFLICT · OFFER_PLACE_REQUIRED · OFFER_PLACE_INVALID · OFFER_PRICE_TOO_LOW
OFFER_DEPOSIT_RATE_INVALID · OFFER_LATE_TOLERANCE_INVALID · OFFER_PARTY_SIZE_INVALID
OFFER_PUBLISH_REQUIREMENTS_MISSING · OFFER_LOCKED_AFTER_BOOKINGS · OFFER_FORBIDDEN
SLOT_RECURRENCE_TOO_LONG · SLOT_RECURRENCE_TOO_MANY · SLOT_RECURRENCE_INVALID
SLOT_CANCEL_ADMIN_ONLY · SLOT_CAPACITY_BELOW_RESERVED · SLOT_PAST · SLOT_FORBIDDEN
BOOKING_CANCELLATION_CLOSED · BOOKING_NO_SHOW_TOO_EARLY · BOOKING_ATTENDANCE_TOO_EARLY
BOOKING_ATTENDANCE_INVALID · BOOKING_PARTY_TOO_LARGE · BOOKING_NOT_CONFIRMED
```

Les neuf codes nommés par la précision 6 y sont tous.

---

# Palier 4 — Mobile explorateur

## Le choix demandé : un écran neuf

La précision laissait le choix entre `src/app/(offers)/[id].tsx` et la page activité étendue.
**J'ai créé `(offers)/[id].tsx`.** Raison : [activity/[id].tsx](yeyamo-mobile-expo58/src/app/(bookings)/activity/[id].tsx)
est bâti sur `useActivityAvailability`, qui lit `GET /api/v1/activities/{id}/availability` — des
**créneaux libres**, sans offre, sans conditions, sans acompte, sans taille de groupe maximale.
L'étendre aurait mêlé deux contrats dans un écran et mis en risque le parcours des expériences,
que P5 devait laisser intact. L'ancien écran n'a pas été touché.

| Écran | Fichier |
|---|---|
| Liste publique, filtrée par type | [(offers)/index.tsx](yeyamo-mobile-expo58/src/app/(offers)/index.tsx) |
| Page de l'offre, choix du créneau | [(offers)/[id].tsx](yeyamo-mobile-expo58/src/app/(offers)/[id].tsx) |
| Récapitulatif et paiement | [(offers)/[id]/book.tsx](yeyamo-mobile-expo58/src/app/(offers)/[id]/book.tsx) |
| Ma réservation : QR, conditions, annulation | [(bookings)/reservation/[id].tsx](yeyamo-mobile-expo58/src/app/(bookings)/reservation/[id].tsx) |

La liste est atteignable : une catégorie « **À réserver** » a été ajoutée à
`EXPLORE_CATEGORY_DEFINITIONS` et routée vers `/(offers)` dans `openCategory`, comme
« Événements » et « Expériences ».

## La page de l'offre

Photo de couverture, galerie, type, titre, prix (« par personne » / « par couvert en moyenne »),
lieu — avec « **Lieu en cours de vérification par YeYamo** » quand `placePendingVerification` est
vrai — description, conditions d'annulation, puis **date → heure → nombre de personnes**.

Le plafond du compteur est `min(offer.maxPartySize, slot.available)` : impossible de demander un
groupe que le serveur refusera. L'aperçu du montant appelle `amountDue()`, qui reproduit
`BookableOfferEntity.amountFor` — acompte arrondi **vers le haut**, jamais sous 100 FCFA s'il est
positif. Quatre repères sont vérifiés au chargement du module en `__DEV__`
([deposit.ts](yeyamo-mobile-expo58/src/features/offers/deposit.ts)), faute de Jest dans ce dépôt.
Le montant affiché reste un aperçu : c'est le serveur qui décide.

## Le récapitulatif

Créneau, nombre de couverts ou de personnes, montant, et pour une table la phrase « L'acompte est
déduit de votre note ; le solde se règle sur place. »

La **case des conditions est obligatoire pour une réservation payante** : le `MobileMoneyForm`
reste `disabled` tant qu'elle n'est pas cochée, avec la raison écrite dessous. Une réservation
gratuite n'a pas de case — il n'y a aucune somme à faire accepter — et son bouton dit
« Réserver », avec confirmation immédiate puisque le serveur confirme sur place
(`PaymentStatus.NOT_REQUIRED`).

Le parcours de paiement reprend celui de
[(events)/[id]/checkout.tsx](yeyamo-mobile-expo58/src/app/(events)/[id]/checkout.tsx) :
`MobileMoneyForm`, sondage toutes les 5 s, arrêt à 2 minutes avec « **Ne payez pas une seconde
fois** », et une clé d'idempotence **réutilisée** tant que l'opérateur et le numéro ne changent
pas.

## Mes réservations

| Apport | Où |
|---|---|
| QR **plein écran** (230 px, sur fond blanc) + référence | `(bookings)/reservation/[id].tsx` |
| Créneau, nombre de personnes, montant payé, montant conservé, heure d'arrivée | idem |
| Lieu et adresse | idem, lus sur l'offre |
| Conditions d'annulation et date limite | idem, lues dans la **copie** portée par la réservation |
| Bouton « Annuler ma réservation » | idem |

La liste [(profile)/reservations.tsx](yeyamo-mobile-expo58/src/app/(profile)/reservations.tsx)
ouvre cet écran **quand la réservation porte un `offer_id`**, et garde son ancien formulaire
d'annulation pour les autres.

## Le choix de la route d'annulation

Il ne repose sur aucune heuristique :

```tsx
onPress={item.offer_id ? () => router.push(`/(bookings)/reservation/${item.id}`) : undefined}
onRequestCancellation={item.offer_id ? undefined : () => { /* ancien formulaire */ }}
```

| Réservation | Route appelée |
|---|---|
| `offerId` présent | `POST /api/v1/bookings/{id}/cancel-offer-booking` (règles de P5) |
| `offerId` absent | `POST /api/v1/bookings/{id}/cancel` (contrat inchangé) |

**Pour que ce choix soit possible, j'ai dû étendre le serveur** : `BookingDtos.BookingView`
n'exposait pas `offerId`. Neuf champs ont été ajoutés — `offerId`, `offerKind`, `depositRate`,
`cancellationWindow`, `lateToleranceMinutes`, `slotStartsAt`, `cancellationDeadline`,
`amountRetained`, `checkedInAt` — tous lus sur la réservation, donc sur la **copie** de ses
conditions. Un constructeur secondaire garde l'ancienne forme à 19 arguments, et deux tests
vérifient les deux cas (`viewCarriesTheCopiedConditions`, `legacyViewHasNoConditions`).

## Prévision avant, décision après

Deux textes différents, deux sources différentes — c'est le cœur de la précision 3.

**Avant** l'appel, la question posée vient de `forecastCancellation(booking)`
([cancellation.ts](yeyamo-mobile-expo58/src/features/offers/cancellation.ts)), qui ne lit que la
copie portée par la réservation :

| Cas | Question posée |
|---|---|
| `IN_TIME` | « Vous êtes dans le délai : *montant* vous seront remboursés. Le remboursement est traité à la main par notre équipe. » |
| `LATE_RETAINED` (table) | « Le délai est passé : l'acompte de *montant* reste acquis à l'établissement. » |
| `FREE` | « Cette réservation est gratuite : elle sera simplement annulée. » |
| `REFUSED` (activité hors délai) | **le bouton ne s'affiche pas** ; la raison est écrite dans le bloc des conditions |
| `CLOSED` | aucun bouton |

**Après** l'appel, le texte vient de la réponse du serveur, et d'elle seule :

```tsx
{outcome.refundDue
  ? `Un remboursement de ${formatPrice(outcome.refundAmount)} a été demandé. …`
  : outcome.amountRetained > 0
    ? `${formatPrice(outcome.amountRetained)} restent acquis à l'établissement, …`
    : 'Aucun montant n’était en jeu : rien ne vous sera prélevé.'}
```

Quatre repères de la prévision sont vérifiés en `__DEV__` : table dans le délai, table hors délai,
activité hors délai, réservation gratuite après le délai.

## Mises à jour de cache

Ciblées, et dirigées vers le cache **réellement lu** :

| Action | Effet |
|---|---|
| Annulation | `setQueryData` sur `['booking', id]` **et** `setQueriesData` sur `['reservations']` — trois champs écrits, aucun rechargement |
| Réservation créée | la réservation est écrite dans `['booking', id]` ; `['offer', id]` et `['reservations','backend']` sont rechargés |

Les deux rechargements sont assumés et justifiés : les places restantes d'une offre ne sont
connues que du serveur, et la liste « Mes réservations » est servie dans la forme héritée de
`profile.api.ts` (`Reservation`, états en minuscules), qu'on ne peut pas fabriquer depuis la
réponse de création sans dupliquer `mapReservation`.

---

# Défauts trouvés et corrigés en chemin

## 1. `ReservationCard` tombait sur les états de P5

`statusConfig` ne couvrait que `confirmed`, `pending`, `cancelled`, `completed`. Dès qu'une
réservation passait à `CHECKED_IN`, `NO_SHOW` ou `CANCELLED_LATE`, `statusConfig[status]` valait
`undefined` et la carte plantait en lisant `status.label`. Les trois états sont ajoutés, et
`Reservation['status']` les déclare.

## 2. Les réservations contrôlées disparaissaient des deux onglets

Le filtre était `status === activeTab`, avec deux onglets `confirmed` et `pending` : une
réservation `checked_in` n'apparaissait nulle part. L'onglet « Confirmées » montre maintenant
`confirmed`, `checked_in`, `completed` et `no_show` — une réservation contrôlée a bien eu lieu.

## 3. La carte affichait la date de réservation, pas celle du créneau

`reservation_date` vaut `createdAt`. La carte lit désormais `slot_starts_at ?? reservation_date` :
savoir quand on est attendu compte plus que savoir quand on a réservé.

---

# Deux réorganisations, et pourquoi

Rien d'esthétique : les deux côtés avaient besoin du même code.

| Déplacé | De | Vers | Raison |
|---|---|---|---|
| `OfferKind`, `CancellationWindow`, `BookingStatus`, `OfferSlot`, `OFFER_LIMITS`, `BOOKING_QR_PREFIX`, les libellés de délai | `features/partner-offers/partner-offers.types.ts` | `features/offers/offers.types.ts` | c'est le contrat du **serveur**, pas celui d'un côté de l'application |
| `depositAmount`, `amountDue` | `features/partner-offers/deposit.ts` | `features/offers/deposit.ts` | l'aperçu du montant est affiché au partenaire **et** à l'acheteur |

`partner-offers.types.ts` **réexporte** le vocabulaire : les six écrans partenaires et les quatre
composants gardent leurs imports inchangés. Seuls les trois importateurs de `deposit.ts` ont été
réécrits.

**Verrue assumée** : `formatDoualaDateTime` et `formatPrice` vivent dans
`features/partner-shared/douala-time.ts`, et les écrans explorateurs les y lisent. C'est du
formatage, pas de la logique partenaire, et le nom du dossier ment donc un peu — mais ce module
a déjà **17 importateurs**, dont `(events)/[id].tsx` et `(profile)/staff-events.tsx`, qui sont des
écrans explorateurs. Le précédent existait avant P5 ; le déplacer ferait bouger 17 fichiers pour
un gain de lisibilité, et je ne l'ai pas fait de ma propre initiative.

---

# Fichiers

## Créés — palier 3 (serveur, 2)

| Fichier |
|---|
| `booking-service/…/infrastructure/client/ParticipantIdentityResolver.java` |
| `booking-service/…/test/…/infrastructure/client/ParticipantIdentityResolverTests.java` |

## Créés — palier 3 (mobile, 17)

| Fichier |
|---|
| `src/features/partner-offers/partner-offers.types.ts` |
| `src/features/partner-offers/partner-offers.api.ts` |
| `src/features/partner-offers/participants.api.ts` |
| `src/features/partner-offers/usePartnerOffers.ts` |
| `src/features/partner-offers/useSlots.ts` |
| `src/features/partner-offers/useParticipants.ts` |
| `src/features/partner-offers/recurrence.ts` |
| `src/components/partner-offers/PartnerOfferCard.tsx` |
| `src/components/partner-offers/OfferRulesEditor.tsx` |
| `src/components/partner-offers/SlotForm.tsx` |
| `src/components/partner-offers/OfferPreview.tsx` |
| `src/app/(partner-dashboard)/offers/index.tsx` |
| `src/app/(partner-dashboard)/offers/create.tsx` |
| `src/app/(partner-dashboard)/offers/[id]/index.tsx` |
| `src/app/(partner-dashboard)/offers/[id]/edit.tsx` |
| `src/app/(partner-dashboard)/offers/[id]/slots.tsx` |
| `src/app/(partner-dashboard)/offers/[id]/slots/[slotId].tsx` |

## Créés — palier 4 (mobile, 9)

| Fichier |
|---|
| `src/features/offers/offers.types.ts` |
| `src/features/offers/offers.api.ts` |
| `src/features/offers/useOffers.ts` |
| `src/features/offers/cancellation.ts` |
| `src/features/offers/deposit.ts` *(déplacé depuis `partner-offers/`)* |
| `src/app/(offers)/index.tsx` |
| `src/app/(offers)/[id].tsx` |
| `src/app/(offers)/[id]/book.tsx` |
| `src/app/(bookings)/reservation/[id].tsx` |

## Modifiés

| Fichier | Changement |
|---|---|
| `booking-service/…/application/BookingDtos.java` | `BookingView` : 9 champs de P5 + constructeur de compatibilité |
| `booking-service/…/application/BookingApplicationService.java` | `bookingView()` mappe la copie des conditions |
| `booking-service/…/application/OfferBookingService.java` | `ParticipantView.displayName` remplace `userId` ; `participants(slotId, actor, authorization)` |
| `booking-service/…/infrastructure/web/OfferBookingController.java` | en-tête `Authorization` transmis au résolveur |
| `booking-service/…/test/…/OfferBookingCreationTests.java` | +2 tests sur les champs exposés |
| `booking-service/…/test/…/OfferBookingServiceTests.java` | résolveur simulé, signature à 3 arguments |
| `cloud-conf-yeyamo/booking-service.properties` | `yeyamo.services.user-url` |
| `docker-compose.override.yml` | `USER_SERVICE_URL` (nom seul) |
| `src/services/api/server-error-codes.ts` | +27 codes de P5 |
| `src/services/api/errors.ts` | +27 messages français |
| `src/components/partner-dashboard/PartnerProfileDashboard.tsx` | entrée « Mes activités et tables » |
| `src/app/_layout.tsx` | 10 routes déclarées (6 partenaire, 4 explorateur) |
| `src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx` | aiguillage `YYB1.`, 4 résultats, phrase secondaire |
| `src/features/partner-offers/partner-offers.types.ts` | réexporte le vocabulaire partagé |
| `src/components/partner-offers/{OfferPreview,OfferRulesEditor}.tsx`, `src/app/(partner-dashboard)/offers/[id]/index.tsx` | import de `deposit` réécrit |
| `src/features/explore/types.ts` | catégorie « À réserver » |
| `src/app/(tabs)/explore.tsx` | route de la catégorie |
| `src/app/(profile)/reservations.tsx` | onglets, ouverture du détail d'offre |
| `src/components/profile/ReservationCard.tsx` | 7 états, date du créneau |
| `src/features/profile/types.ts` | `offer_id`, `slot_starts_at`, 3 états |
| `src/features/profile/profile.api.ts` | `BackendBooking` et `mapReservation` étendus |

## Déplacés (palier 3, extraction du commun)

| De | Vers |
|---|---|
| `features/partner-events/douala-time.ts` | `features/partner-shared/douala-time.ts` |
| `features/partner-events/places-lookup.ts` | `features/partner-shared/places-lookup.ts` |
| `features/partner-events/fees.ts` | `features/partner-shared/fees.ts` |
| `features/partner-events/event-photos.ts` | `features/partner-shared/media-photos.ts` |
| `components/partner-events/EventPlacePicker.tsx` | `components/partner-shared/PlacePicker.tsx` |
| `components/partner-events/EventPhotosEditor.tsx` | `components/partner-shared/PhotosEditor.tsx` |
| `features/partner-offers/deposit.ts` | `features/offers/deposit.ts` |

## Supprimés

| Fichier | Raison |
|---|---|
| `src/components/partner-dashboard/EventCard.tsx` | mort depuis P4b, supprimé au palier 0 |
| `booking_service/offer/BookableOfferEntity.java` | second mapping de `bookable_offers`, sans importateur — il bloquait le contexte Spring (`DuplicateMappingException`). Ce fichier n'était pas de moi ; je le signale explicitement. |

---

# Liste de test iPhone — P5

Huit scénarios, corrigés là où l'écran diffère de ce qu'annonçait le prompt.

### 1. Créer une activité *(partenaire approuvé)*

Profil → Dashboard → **Mes activités et tables** → « Créer une offre ».
Choisir **Activité**, titre, description, 1 à 5 photos, lieu (existant **ou** proposé), prix par
personne, délai d'annulation (48 h par défaut), taille de groupe maximale. Aperçu, puis
enregistrer en brouillon.
**Attendu** : l'offre apparaît sous « Brouillons ».
**Écart** : l'écran ne propose pas de tolérance de retard pour une activité — le serveur ne
l'applique qu'aux tables.

### 2. Créer une table avec acompte

Même parcours, type **Table** : prix **moyen par couvert**, curseur d'acompte 10-50 % (20 % par
défaut, pas de 5), tolérance 15 ou 30 min (30 par défaut), délai 2 h par défaut.
**Attendu** : l'aperçu annonce l'acompte exact pour un groupe donné, arrondi vers le haut, jamais
sous 100 FCFA.

### 3. Créneaux en série

Offre → **Créneaux** → « Ajouter des créneaux » → onglet répétition : jours de la semaine, heures
de début, durée, période.
**Attendu** : au-delà de 12 semaines → `SLOT_RECURRENCE_TOO_LONG` ; au-delà de 200 créneaux →
`SLOT_RECURRENCE_TOO_MANY`. Le résultat annonce « *n* créés, *m* ignorés ».
**Écart** : les créneaux passés sont **ignorés en silence** et comptés dans « ignorés » — ils ne
produisent pas d'erreur.

### 4. Publier

Offre en brouillon → « Publier ».
**Attendu** : refus tant qu'il manque une photo ou un créneau futur ouvert
(`OFFER_PUBLISH_REQUIREMENTS_MISSING`). Avec les deux, publication immédiate.

### 5. Réserver une table *(explorateur)*

Explorer → **À réserver** → l'offre → date → heure → couverts → « Continuer ».
**Attendu** : le récapitulatif annonce l'acompte ; le bouton de paiement reste **inactif** tant
que la case des conditions n'est pas cochée. Payer avec Mobile Money, puis attendre.
**Écart** : l'écran ne dit pas « Réserver » à cette étape mais « **Continuer** » : la page de
l'offre mène au récapitulatif, et c'est lui qui porte « Payer et réserver ».

### 6. Réserver une activité gratuite

Même parcours sur une offre à 0 FCFA.
**Attendu** : aucune case à cocher, aucun formulaire de paiement, bouton « **Réserver** »,
confirmation immédiate, QR disponible aussitôt.

### 7. Annuler

Profil → **Mes réservations** → une réservation d'offre → « Annuler ma réservation ».
**Attendu** :
— dans le délai : la question annonce le remboursement intégral, puis la confirmation dit
« Un remboursement de *montant* a été demandé » ;
— table hors délai : la question annonce l'acompte conservé, puis la confirmation le confirme ;
— activité hors délai : **aucun bouton** — la raison est écrite dans le bloc des conditions.
**Écart** : le bouton n'est pas grisé mais **absent** quand le serveur refuserait.

### 8. Contrôler à l'entrée

Partenaire : Offre → Créneaux → le créneau → **Participants** → « Scanner ». Explorateur :
ouvrir sa réservation et présenter le QR.
**Attendu** : « Réservation confirmée » en vert, le compteur augmente, le participant passe à
« Présent ». Rescanner → « Déjà contrôlé », avec l'heure du premier contrôle. Scanner le QR d'un
autre créneau → « Autre créneau » + « Cette réservation concerne un autre créneau. »
**Écart** : la date et l'heure du bon créneau ne sont pas affichées (`CheckInResult` ne les
porte pas, cf. palier 3).

---

# Commandes à exécuter

Aucune n'a été lancée : ni construction d'image, ni redémarrage de conteneur.

## 1. Le secret du QR de réservation

Générer 32 octets aléatoires et les placer dans `.env` sous le nom `BOOKING_QR_SECRET`
(`.env.example` porte déjà la ligne, **vide**) :

```powershell
# Affiche une valeur à copier dans .env, et nulle part ailleurs.
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

Sans ce secret, les routes de QR et de contrôle répondent **503 `DEPENDENCY_UNAVAILABLE`** et
rien d'autre ne casse (choix de P5 palier 2, fail-closed).

## 2. Migrations et services

```powershell
# Configuration : les 4 propriétés ajoutées par P5
cd cloud-conf-yeyamo; git add -A; git commit -m "P5: booking-service place/media/user urls, place-service booking topic"; cd ..

# booking-service et place-service (V10, V11 côté booking ; V11 côté place)
docker compose build booking-service place-service
docker compose up -d config-server
docker compose up -d booking-service place-service

# Vérification des migrations
docker compose exec postgres psql -U postgres -d booking_service -c "select version, description, success from flyway_schema_history order by installed_rank desc limit 3;"
docker compose exec postgres psql -U postgres -d place_service   -c "select version, description, success from flyway_schema_history order by installed_rank desc limit 3;"
```

## 3. Mobile

```powershell
cd yeyamo-mobile-expo58
npx tsc --noEmit      # doit rendre exactement 17 erreurs
npx eslint src        # doit rendre 0 erreur
npx expo start -c
```

---

# Ce qui reste hors P5

| Sujet | État |
|---|---|
| Le personnel qui contrôle les réservations | hors périmètre P5 (décision 11) : seul le partenaire propriétaire scanne |
| `booking.refund_required` | publié, **sans consommateur** — prévu pour P7. La surface actionnable reste le filtre `?paymentStatus=REFUND_REQUESTED` de `GET /api/v1/booking-management/bookings` |
| Rappels avant un créneau | **aucun mécanisme n'existe** dans notification-service ; signalé, non créé, conformément à la consigne |
| Reversement au partenaire, frais 3 % + 1,5 % | P6 ; `amountRetained` est déjà enregistré sur chaque réservation pour ce calcul |
| Le créneau attendu dans `WRONG_SLOT` | demande un champ de plus sur `CheckInResult` ; non ajouté, la précision le conditionnait à la réponse du serveur |
