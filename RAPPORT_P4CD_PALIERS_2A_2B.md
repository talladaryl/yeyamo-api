# P4cd — Paliers 2A et 2B : parcours mobile complet des événements de partenaire

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché, aucune clé ni valeur de secret.
Aucune dépendance mobile ajoutée. Aucune image construite, aucun conteneur redémarré : les
commandes sont à la fin.

## État palier par palier

| Palier | Objet | État |
|---|---|---|
| **0** | Correctifs de P4b | **LIVRÉ** (rapport précédent) |
| **1** | Lieu existant ou proposé — serveur | **LIVRÉ** (rapport précédent) |
| **2A** | Mobile : « Mes événements », création en 5 étapes, détail, modification | **LIVRÉ** |
| **2B** | Mobile : billets, équipe, contrôle des billets, billet gratuit | **LIVRÉ** |

## Vérifications

| Vérification | Résultat |
|---|---|
| `npx tsc --noEmit` | **17 erreurs**, exactement les 17 préexistantes, aucune nouvelle |
| `npx eslint src` | **0 erreur**. 1 avertissement, préexistant, dans `features/partner-dashboard/partner.api.ts` (`Array<T>`), fichier non touché |
| event-service | 100 tests, tous verts |
| media-service | 129 tests, tous verts |
| place-service | 48 tests, tous verts |
| admin-service | 18 tests, tous verts |
| ticket-service | 79 tests, tous verts |

Les 17 erreurs `tsc` se répartissent comme avant : 9 dans `src/app/**` (dont `_layout.tsx`),
3 dans `components/auth/CodeInput.tsx`, 2 dans `components/feed/FeedList.tsx`, 2 dans
`components/feed/VerticalFeedList.tsx`, 1 dans `features/culture/components/CatalogListScreen.tsx`.
Aucune ne touche un fichier de ces deux paliers.

---

# Ce que le serveur a dû apprendre d'abord

Deux manques rendaient le parcours mobile infaisable. Ils sont corrigés **au début** du palier
concerné, avec leurs tests, avant le premier écran.

## 2A — le détail ne disait pas où en était le lieu proposé

`EventResponse` ne portait ni `proposedPlaceStatus`, ni la galerie, ni le type d'organisateur :
l'écran ne pouvait donc pas afficher « Lieu en cours de vérification », et l'écran de modification
aurait perdu l'ordre des photos.

- [EventResponse.java](event-service/src/main/java/com/yeyamo_mobile/api/event_service/dto/EventResponse.java) :
  cinq champs ajoutés — `organizerType`, `partnerId`, `countryCode`, `proposedPlaceStatus`,
  `mediaIds` (position 0 = couverture). La fabrique sans galerie rend une liste **vide**, jamais
  `null` : le client la parcourt sans garde.
- `EventService` répond par un `respond(event)` unique qui joint la galerie. Une sortie
  d'explorateur garde exactement la même réponse qu'avant, avec ses champs anciens inchangés.
- [PartnerEventDetailResponseTests.java](event-service/src/test/java/com/yeyamo_mobile/api/event_service/dto/PartnerEventDetailResponseTests.java) :
  3 tests — lieu proposé en attente et galerie ordonnée, lieu publié sans statut de proposition,
  sortie d'explorateur inchangée.

## 2B — le billet gratuit était inatteignable

`CreateOrderRequest` exigeait `@NotBlank` sur `operator` et `phoneNumber`. La requête d'un billet
gratuit, qui n'en porte aucun, était **refusée par la validation avant d'atteindre
`OrderService`** — lequel sait pourtant traiter un total nul depuis P4. La décision « billets
gratuits autorisés » était donc morte côté API.

- [UserTicketController.java](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/UserTicketController.java) :
  les deux champs deviennent facultatifs ; leur **forme** reste vérifiée quand ils sont présents.
- Pour qu'un billet **payant** sans moyen de paiement reste un refus clair et non une erreur
  serveur, `OrderService` lève désormais `PaymentDetailsRequiredException`, rendue en **400**
  `PAYMENT_OPERATOR_REQUIRED` ou `PAYMENT_PHONE_REQUIRED`. Sans cela, l'assouplissement
  ci-dessus aurait transformé un 400 en 500.
- Tests : 4 ajoutés dans `FreeTicketAndFeeTests` (le schéma accepte l'absence des deux champs, un
  opérateur mal écrit reste refusé, et les deux refus de paiement portent leur code), et
  `OrderServiceMobileMoneyTest` mis à jour pour le nouveau type d'exception.

## Palier 1 — un défaut trouvé en construisant l'écran du lieu

En écrivant la tuile « Nouveau lieu », j'ai vérifié ce que le consommateur enregistre vraiment :
`EventPlaceProposalConsumer` créait un `Place` **sans région ni ville**, alors que
`places.region_id` et `places.city_id_uuid` sont `NOT NULL`. L'insertion aurait échoué en
production et Kafka aurait rejoué la proposition indéfiniment. Mes tests du palier 1, écrits sur un
dépôt simulé, ne pouvaient pas le voir.

- [PlaceLocationResolver.java](place-service/src/main/java/com/yeyamo_mobile/api/place_service/proposal/PlaceLocationResolver.java) :
  la ville est reconnue par son **nom** (sans accents ni casse), sinon par la **plus proche** du
  point parmi les villes actives du pays ; la région vient de la ville. Le client n'envoie jamais
  d'identifiant de ville, il n'en a pas.
- Sans aucune ville dans le pays, **aucun lieu n'est créé** : la proposition est relâchée par
  `place.proposal_rejected` (`PlaceProposalPublisher.unplaceable`), l'événement garde son adresse
  et cesse d'attendre — plutôt qu'un enregistrement incomplet ou un partenaire bloqué en
  « vérification » pour toujours.
- La catégorie choisie par le partenaire (`proposedPlace.categoryId`) est désormais posée sur le
  lieu ; un identifiant illisible est ignoré sans faire échouer la proposition.
- Tests : `PlaceLocationResolverTests` (5) et 3 de plus dans `EventPlaceProposalConsumerTests`
  (ville et région posées, pays sans ville, catégorie appliquée ou ignorée).

---

# Palier 2A — « Mes événements », création, modification

## Organisation

```
src/features/partner-events/
  partner-events.types.ts     partner-events.api.ts     usePartnerEvents.ts
  ticket-types.api.ts         useTicketTypes.ts
  staff.api.ts                useEventStaff.ts
  fees.ts                     douala-time.ts            event-photos.ts
  places-lookup.ts            public-partner.ts
src/components/partner-events/
  PartnerEventCard.tsx  EventPlacePicker.tsx  TicketTypeSheet.tsx
  EventPhotosEditor.tsx EventPreview.tsx
src/app/(partner-dashboard)/events/
  index.tsx  create.tsx  [id]/index.tsx  [id]/edit.tsx  [id]/tickets.tsx  [id]/staff.tsx
```

Trois fichiers de plus que le découpage annoncé, pour une raison chacun : `douala-time.ts`
(l'heure de Douala et le format des prix, utilisés par six écrans), `event-photos.ts` (choix,
réduction, envoi et attente de `READY`), `places-lookup.ts` et `public-partner.ts` (les lectures
de place-service et partner-service, qui ne sont pas des écritures d'événement).

## Types : le DTO serveur fait foi

Trois écarts par rapport au modèle annoncé, chacun imposé par le serveur **tel qu'il est
aujourd'hui** :

| Champ annoncé | Réalité serveur | Décision |
|---|---|---|
| `PartnerEventInput.categoryId`, `PartnerEventDetail.categoryId` | **`EventRequest` et `EventUpdateRequest` n'ont aucun `categoryId`** | Retiré. La seule catégorie que le serveur accepte est celle d'un **lieu** proposé (`ProposedPlaceRequest.categoryId`) : le sélecteur de catégorie vit donc dans la tuile « Nouveau lieu », pas à l'étape 1 |
| `PartnerEventSummary.locationAddress` | `PartnerEventSummaryResponse` ne porte que `locationName` | Retiré du résumé ; l'adresse est lue dans le détail |
| `PartnerEventDetail extends PartnerEventSummary` (`presentedStatus`, `soldCount`) | `EventResponse` n'a ni l'un ni l'autre | `PartnerEventDetail` est aligné sur `EventResponse`. L'écran de détail calcule le vendu depuis `quantitySold` des types de billets, qui est la source de vérité, et lit `presentedStatus` dans la liste |

Les contraintes de `ProposedPlaceRequest` sont reproduites à l'identique côté mobile
(`PROPOSED_PLACE_LIMITS`) : `name` non vide et ≤ 255, `address` non vide et ≤ 500, `city` ≤ 160,
`latitude` et `longitude` **obligatoires**, de -90 à 90 et de -180 à 180. Les bornes du titre et de
la description viennent de `EventService.validatePartnerEvent` : titre de 3 à 120, description
≤ 5 000, cinq images au plus.

**Lieu** : pour un lieu existant le mobile envoie **seulement** `placeId` — le serveur recopie nom,
adresse et coordonnées, et remplace tout champ `location*` envoyé. Pour un nouveau lieu, il envoie
**seulement** `proposedPlace`. Les deux ensemble sont refusés (`EVENT_PLACE_CONFLICT`), aucun des
deux aussi (`EVENT_PLACE_REQUIRED`).

## Clés React Query, et mises à jour ciblées

`['partner-events', scope]`, `['partner-event', id]`, `['ticket-types', eventId]`,
`['event-staff', eventId]`, `['ticket-fees']` (24 h de fraîcheur), `['staff-events']`.

Aucune invalidation large. Une création ne touche que la liste `draft` ; une publication, les deux
listes concernées et le détail ; une écriture de type de billet **pose la réponse du serveur** dans
la liste en cache (`setQueryData`) et ne rafraîchit que le détail de cet événement. Le Feed n'est
jamais invalidé.

## Les écrans

**Liste** — trois onglets (À venir, Brouillons, Passés), carte de rayon 12 avec couverture 16:9
(image de remplacement unie si absente), titre, « sam. 15 janv. · 19 h 00 », lieu, pastille de
statut d'après `presentedStatus`, et « 37 / 100 vendus » — ou « 37 vendus » sans capacité, ou
**rien** quand `soldCount` est `null`, parce qu'un zéro ferait croire à une absence de vente alors
que la billetterie s'est seulement tue. Tirer pour actualiser, état vide par onglet, bouton
flottant « Créer un événement ». Un partenaire suspendu voit ses événements, sans bouton de
création.

**Création en 5 étapes**, un seul écran à état d'étape. « Étape n sur 5 » partout ;
« Enregistrer en brouillon » à partir de l'étape 3.

1. **Informations** : titre (compteur, 3 à 120) et description (compteur, 5 000).
2. **Date et lieu** : début et fin à l'heure de **Douala** (fin proposée 3 h après le début,
   contrôle début futur et début < fin), capacité facultative derrière un interrupteur, puis les
   deux tuiles en rôle radio — « Lieu existant sur YeYamo » (`map-pin`) et « Nouveau lieu »
   (`plus-circle`). Lieu existant : recherche par nom, lieux proches d'abord
   (`/places/nearby`, qui ne rend que des lieux **publiés**). Nouveau lieu : nom, adresse, ville,
   catégorie facultative, et une carte où l'on **pose** le point. En quittant l'étape,
   `/places/nearby` à **200 m** : s'il existe des lieux, le panneau « Est-ce l'un de ces lieux ? »
   les liste avec « Non, c'est un nouveau lieu ». La mention fixe est affichée. L'événement est
   alors créé en brouillon (`POST /api/v1/events`, `organizerType: 'PARTNER'`, `mediaIds: []`) et
   son identifiant conservé ; revenir aux étapes 1 et 2 enregistre par `PUT`.
3. **Billets** : liste des types, et le panneau d'ajout (nom, interrupteur « Gratuit », prix ≥ 100
   si payant, quantité ≥ 1, période de vente repliée avec « Par défaut : dès maintenant et
   jusqu'au début de l'événement »). Sous un prix payant valide : **« Vous recevez environ
   {part} FCFA par billet »** et « Commission YeYamo 3 % et frais de paiement 1,5 % déduits.
   L'acheteur paie le prix affiché. ». Le `code` est dérivé du nom (majuscules, sans accents,
   tirets bas, suffixe numérique en cas de doublon).
4. **Photos** : 1 à 5, galerie (sélection multiple) ou appareil photo, réordonnables par flèches,
   la première portant « Couverture ». Chaque image est réduite à 1600 px en JPEG 0,85
   (`expo-image-manipulator`) puis envoyée avec son état visible. Les identifiants partent par
   `PUT /api/v1/events/{id}` dans l'ordre affiché.
5. **Aperçu et publication** : rendu proche de la page publique, « Publier » puis retour au détail
   avec « Événement publié ». Un `EVENT_PUBLISH_REQUIREMENTS_MISSING` renvoie à l'étape indiquée
   par `details.missing` (`TICKET_TYPE` → 3, `MEDIA` → 4).

Quitter ouvre « Votre brouillon est enregistré. Vous pourrez le reprendre depuis Mes événements. »

**Images et `READY`** — le serveur refuse depuis le palier 0 une image qui n'est pas `READY`. Le
mobile le sait par la **réponse de l'envoi** : `POST /api/v1/media` rend un `MediaResponse` qui
porte `status`, et media-service fabrique la vignette dans la même requête, donc l'image est
normalement `READY` au retour. Quand elle ne l'est pas, l'état est relu sur
`GET /api/v1/media/{id}` jusqu'à six fois, à 800 ms d'intervalle, avant d'abandonner. Un
identifiant n'entre dans `mediaIds` **qu'une fois prêt**. Un `EVENT_MEDIA_INVALID` ramène à
l'étape 4 et encadre en rouge les images de `details.mediaIds`, avec « Réessayer » sur chacune.

**`DEPENDENCY_UNAVAILABLE`** — sur la création comme sur la modification, le message
« Service momentanément indisponible. Réessayez dans un instant. » s'affiche avec
« Réessayer », et **toute la saisie est conservée** : l'état vit dans l'écran, l'échec n'efface
rien, et l'écriture refusée n'a rien enregistré à moitié.

**Détail** — couverture, titre, date, lieu, statut ; « Lieu en cours de vérification par YeYamo »
quand `proposedPlaceStatus = PENDING` (et une phrase pour `REJECTED` : l'événement garde son
adresse) ; résumé des ventes et une ligne par type (`quantitySold / quantityTotal`) ; actions en
cibles de 48 px : Modifier, Billets, Équipe, **Scanner les billets**, Voir la page publique,
Publier (brouillon) ou Repasser en brouillon (publié sans vente). « Annuler l'événement » n'est
pas proposé ; après une vente, une phrase renvoie à l'assistance. Un brouillon offre en plus
« Reprendre la création », qui réouvre l'assistant sur cet événement.

« Scanner les billets » est **toujours** proposé au partenaire : depuis le palier 0.1,
`ScanService` autorise le partenaire propriétaire sans qu'il soit affecté à son propre événement.

**Modification** — mêmes champs que les étapes 1, 2 et 4. Dès la première vente, date, heure et
lieu passent en **lecture seule**, avec l'icône `lock` et « Ce champ ne peut plus être modifié
après la première vente. Contactez le support. ». La capacité ne peut descendre ni sous le vendu ni
sous la somme des quantités (contrôle local, et message du serveur si le serveur tranche
autrement). Un `EVENT_LOCKED_AFTER_SALES` encadre en couleur de danger les champs de
`details.fields`.

## Entrée dans l'Espace partenaire

La carte « Mes événements » du tableau de bord mène à la nouvelle liste. Hors `APPROVED`, les
entrées de création restent inertes et leur sous-titre devient « Disponible après la validation de
votre dossier. » ; pour un partenaire `SUSPENDED`, le bandeau de P3 dit déjà pourquoi et le
sous-titre n'est pas remplacé. L'icône reste celle du jeu Ionicons du tableau de bord
(`calendar-outline`) : `calendar` est un nom Feather, et mélanger les deux jeux dans cette grille
se verrait.

## Anciens écrans supprimés

`src/app/(partner)/add-event-step1..4.tsx` appelaient `usePartnerStore` (un brouillon local),
`useMyPartnerPlaces`, `eventsApi.createEvent`, `postApi` et `toMediaFormData` : un assistant à
état local, sans brouillon serveur, sans billetterie et sans lieu proposé.

Leurs trois entrées pointent maintenant vers `events/create` :
`(partner)/choice.tsx`, `(profile)/menu.tsx`, et la carte du tableau de bord. Plus aucun appelant
ne subsistant, les quatre fichiers sont **supprimés**, avec leurs quatre `Stack.Screen`.
`(partner-dashboard)/events.tsx` est supprimé aussi : `events/index.tsx` occupe la même route.

---

# Palier 2B — billets, équipe, contrôle des billets, billet gratuit

**Billets (`events/[id]/tickets.tsx`)** — liste (nom, prix ou « Gratuit »,
`quantitySold / quantityTotal`, période de vente ou la mention par défaut), ajout et modification
par le **même panneau** que l'étape 3, interrupteur « En vente » (`PATCH …/types/{id}/active`).
« Supprimer » n'apparaît que si `quantitySold = 0` ; sinon « Désactivez ce type pour arrêter sa
vente. ». Erreurs traduites : `TICKET_TYPE_HAS_SALES`, `TICKET_QUANTITY_BELOW_SOLD`,
`TICKET_CAPACITY_EXCEEDED`, `TICKET_SALES_PERIOD_INVALID`, `TICKET_PRICE_TOO_LOW`.

**Équipe (`events/[id]/staff.tsx`)** — membres actifs avec « Contrôle des billets » et
« Retirer » (confirmation). L'ajout se fait par **adresse e-mail**
(`keyboardType="email-address"`, `autoCapitalize="none"`), par `POST …/tickets/staff/by-email` :
l'adresse ne voyage que dans le corps de la requête. Confirmation
« {displayName} peut maintenant contrôler les billets de cet événement. ». Erreurs traduites :
`STAFF_ACCOUNT_NOT_FOUND`, `STAFF_LOOKUP_RATE_LIMITED` (« Trop de recherches. Réessayez dans une
heure. »), `STAFF_ROLE_FORBIDDEN`. La mention est affichée en tête : « Un membre d'équipe peut
seulement scanner les billets de cet événement. Il ne voit ni vos ventes ni vos revenus. »

**Contrôle des billets (membre d'équipe)** — l'entrée du menu du profil n'apparaît que si
`GET /api/v1/tickets/staff/me/events` renvoie au moins un événement, **quel que soit le type de
compte** : un membre d'équipe est un compte ordinaire. L'écran
[`(profile)/staff-events.tsx`](yeyamo-mobile-expo58/src/app/(profile)/staff-events.tsx) liste les
événements du jour puis ceux à venir, chacun avec « Scanner » (icône `maximize`), qui ouvre le
scanner existant pour cet `eventId` — avec son titre, désormais passé en paramètre plutôt qu'un
identifiant brut en en-tête.

Le scanner rend déjà les résultats en français avec un retour haptique distinct (`expo-haptics`,
installé) : succès pour un billet valide, avertissement pour « Déjà utilisé », erreur pour les
refus. Deux précisions apportées : le refus d'autorisation s'appelle « Scan non autorisé » /
« Vous ne contrôlez pas cet événement » et ajoute « Demandez à l'organisateur de vous ajouter à
l'équipe de cet événement », et le code `TICKET_SCAN_FORBIDDEN` est reconnu en plus du 403.

> **Écart signalé** : un scanneur non autorisé reçoit en réalité un **200** portant
> `result: ACCESS_DENIED` dans la réponse de scan ; `TICKET_SCAN_FORBIDDEN` n'est émis par aucune
> classe de ticket-service. Les deux chemins sont traités, et le code reste dans le dictionnaire
> pour le jour où la route le renverra.

**Billet gratuit côté explorateur** — un type à 0 affiche « Gratuit » sur la page de l'événement
et dans la liste des billets, dont le bouton devient « Réserver ce billet ». Dans
`checkout.tsx`, quand le prix est nul : le formulaire `MobileMoneyForm` **n'est pas affiché**, un
encadré explique qu'aucun paiement n'est demandé, le bouton devient **« Réserver »**, la commande
part **sans opérateur ni numéro**, et la confirmation s'affiche sur place —
« Billet réservé » / « 2 billets réservés » — avec un bouton « Voir mes billets ». La mise à jour
du cache reste ciblée sur `ticketingKeys.mine`. `FREE_TICKET_LIMIT_REACHED` est traduit.

**Un événement de partenaire sur sa page publique** affiche « Organise par {partenaire} »
(`GET /api/v1/partners/{id}`, sans relance : une page lisible sans ce nom vaut mieux qu'une page
en erreur), son adresse, et **son point sur la carte** même quand aucun lieu n'y est rattaché —
avec « Ce lieu est en cours de vérification par YeYamo. » tant que la proposition attend. Les
coordonnées viennent de l'événement lui-même (`locationLatitude`, `locationLongitude`), que
event-service recopie à la création.

## Messages ajoutés au contrat de compilation

`serverMessages` est un `Record<TranslatedErrorCode, string>` : un code listé sans phrase française
fait échouer `tsc`. Codes ajoutés aux paliers 2A et 2B :

| Code | Phrase |
|---|---|
| `EVENT_MEDIA_INVALID` | Une des images ne peut pas être utilisée. Réessayez de l'ajouter. |
| `EVENT_PLACE_INVALID` | Ce lieu n'est pas disponible. Choisissez-en un autre. |
| `EVENT_PLACE_CONFLICT` | Choisissez un lieu existant ou un nouveau lieu, pas les deux. |
| `EVENT_PLACE_REQUIRED` | Choisissez un lieu pour votre événement. |
| `DEPENDENCY_UNAVAILABLE` | Service momentanément indisponible. Réessayez dans un instant. |
| `EVENT_TITLE_INVALID` | Le titre doit compter de 3 à 120 caractères. |
| `EVENT_DESCRIPTION_TOO_LONG` | La description ne peut pas dépasser 5 000 caractères. |
| `EVENT_MEDIA_TOO_MANY` | Cinq photos au maximum par événement. |
| `EVENT_CAPACITY_BELOW_TICKET_QUANTITIES` | La capacité ne peut pas être inférieure au total des billets mis en vente. |
| `CAPACITY_REQUIRED` | Indiquez le nombre de places. |
| `TICKET_TYPE_HAS_SALES` | Ce type a déjà été vendu : désactivez-le pour arrêter sa vente. |
| `TICKET_QUANTITY_BELOW_SOLD` | La quantité ne peut pas descendre sous le nombre de billets déjà vendus. |
| `TICKET_SALES_PERIOD_INVALID` | La période de vente doit se terminer après son début et avant le début de l'événement. |
| `STAFF_LOOKUP_RATE_LIMITED` | Trop de recherches. Réessayez dans une heure. |
| `STAFF_ROLE_FORBIDDEN` | Vous ne pouvez accorder que le contrôle des billets. |

Les codes de P4b demandés à la vérification **manquaient tous les six** : `TICKET_SALES_PERIOD_INVALID`,
`TICKET_TYPE_HAS_SALES`, `TICKET_QUANTITY_BELOW_SOLD`, `STAFF_LOOKUP_RATE_LIMITED`,
`STAFF_ROLE_FORBIDDEN` et `EVENT_CAPACITY_BELOW_TICKET_QUANTITIES` sont désormais listés et
traduits. `PAYMENT_OPERATOR_REQUIRED` et `PAYMENT_PHONE_REQUIRED` sont rattachés à ticket-service,
qui les renvoie maintenant lui aussi.

`AppApiError` expose trois listes de détails, sans lesquelles un écran saurait qu'il a échoué sans
savoir où pointer : `lockedFields` (`details.fields`), `invalidMediaIds` (`details.mediaIds`) et
`missingRequirements` (`details.missing`).

## Le barème, vérifié

`partnerShare(price, fees) = Math.floor(price × (1 − 0,045))`, et 0 pour un prix nul. Ce dépôt n'a
ni Jest, ni `tsx`, ni `ts-node`, et P4cd n'autorise aucune dépendance nouvelle : le contrôle est
donc une vérification **réelle** au chargement du module en développement, sur quatre repères —
100 → 95, 2 500 → **2 387**, 5 000 → 4 775, 0 → 0. Elle parle dans la console si le barème dérive.
Je n'ai pas écrit de pseudo-contrôle de types : une multiplication ne s'exprime pas dans le système
de types, et un `as 95` n'aurait rien prouvé.

---

# Fichiers

## Créés — serveur (4)

```
event-service/src/test/java/.../event_service/dto/PartnerEventDetailResponseTests.java
place-service/src/main/java/.../place_service/proposal/PlaceLocationResolver.java
place-service/src/test/java/.../place_service/proposal/PlaceLocationResolverTests.java
admin-service/src/test/java/.../admin_service/event/PlaceValidationRequestedConsumerTests.java   (palier 1)
```

## Créés — mobile (24)

```
src/features/partner-events/partner-events.types.ts
src/features/partner-events/partner-events.api.ts
src/features/partner-events/usePartnerEvents.ts
src/features/partner-events/ticket-types.api.ts
src/features/partner-events/useTicketTypes.ts
src/features/partner-events/staff.api.ts
src/features/partner-events/useEventStaff.ts
src/features/partner-events/fees.ts
src/features/partner-events/douala-time.ts
src/features/partner-events/event-photos.ts
src/features/partner-events/places-lookup.ts
src/features/partner-events/public-partner.ts
src/components/partner-events/PartnerEventCard.tsx
src/components/partner-events/EventPlacePicker.tsx
src/components/partner-events/TicketTypeSheet.tsx
src/components/partner-events/EventPhotosEditor.tsx
src/components/partner-events/EventPreview.tsx
src/app/(partner-dashboard)/events/index.tsx
src/app/(partner-dashboard)/events/create.tsx
src/app/(partner-dashboard)/events/[id]/index.tsx
src/app/(partner-dashboard)/events/[id]/edit.tsx
src/app/(partner-dashboard)/events/[id]/tickets.tsx
src/app/(partner-dashboard)/events/[id]/staff.tsx
src/app/(profile)/staff-events.tsx
```

## Modifiés — serveur (8)

```
event-service/.../dto/EventResponse.java                 cinq champs de detail, fabrique avec galerie
event-service/.../service/EventService.java              respond(event) joint la galerie
place-service/.../proposal/EventPlaceProposalConsumer.java  region, ville, categorie
place-service/.../proposal/PlaceProposalPublisher.java   unplaceable(eventId)
place-service/.../proposal/EventPlaceProposalConsumerTests.java
ticket-service/.../rest/UserTicketController.java        operateur et numero facultatifs
ticket-service/.../application/OrderService.java         PaymentDetailsRequiredException
ticket-service/.../rest/TicketBusinessExceptionHandler.java  400 PAYMENT_*_REQUIRED
ticket-service/.../application/FreeTicketAndFeeTests.java, OrderServiceMobileMoneyTest.java
```

## Modifiés — mobile (15)

```
src/app/_layout.tsx                                      six routes ajoutees, quatre retirees
src/app/(partner)/choice.tsx                             redirection vers events/create
src/app/(profile)/menu.tsx                               redirection + « Controle des billets »
src/app/(profile)/staff-events.tsx                       (cree)
src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx  titre, messages, TICKET_SCAN_FORBIDDEN
src/app/(events)/[id].tsx                                organisateur, carte, « Gratuit »
src/app/(events)/[id]/tickets.tsx                        « Gratuit », « Reserver ce billet »
src/app/(events)/[id]/checkout.tsx                       parcours du billet gratuit
src/components/partner-dashboard/PartnerProfileDashboard.tsx  carte « Mes evenements »
src/features/events/types.ts, events.api.ts              coordonnees, organizerType, partnerId
src/features/ticketing/types.ts, ticketing.api.ts        operateur et numero facultatifs
src/services/api/server-error-codes.ts, errors.ts        codes et phrases
src/types/api.types.ts                                   lockedFields, invalidMediaIds, missingRequirements
```

## Supprimés — mobile (5)

```
src/app/(partner)/add-event-step1.tsx
src/app/(partner)/add-event-step2.tsx
src/app/(partner)/add-event-step3.tsx
src/app/(partner)/add-event-step4.tsx
src/app/(partner-dashboard)/events.tsx
```

## Devenu inutilisé, non supprimé

`src/components/partner-dashboard/EventCard.tsx` n'a plus aucun appelant depuis la suppression de
`(partner-dashboard)/events.tsx`, son seul utilisateur. Je ne l'ai pas supprimé : la consigne ne
visait que les quatre anciennes étapes, et ce composant peut resservir. À vous de trancher.

Aucune migration de base, aucun sujet Kafka et aucune route interne **nouveaux** dans ces deux
paliers : tout cela a été livré aux paliers 0 et 1 et figure dans leur rapport.

---

# Tests sur l'iPhone

Tels que P4cd les demande, corrigés là où un écran diffère. Comptes : un partenaire **approuvé**,
un explorateur, un membre d'équipe.

1. **« Mes événements »** : les trois onglets sont vides. Créer un événement dans un **lieu
   existant** (rechercher par nom, choisir dans la liste), deux types de billets — 2 500 FCFA, qui
   affiche **« Vous recevez environ 2 387 FCFA par billet »**, et un gratuit —, deux photos dont
   l'ordre est changé par les flèches, puis l'aperçu et « Publier ». Le détail s'ouvre avec
   « Événement publié ».
2. **Explorateur** : l'événement apparaît. Réserver 2 billets gratuits : **aucun formulaire de
   paiement**, le bouton dit « Réserver », et l'écran confirme « 2 billets réservés » avec
   « Voir mes billets ». Les billets sont dans « Mes billets ».
3. **Second événement dans un nouveau lieu** : poser le point près d'un lieu connu fait apparaître
   « Est-ce l'un de ces lieux ? » ; choisir « Non, c'est un nouveau lieu », puis publier. Le détail
   affiche « Lieu en cours de vérification par YeYamo ». L'explorateur voit l'événement avec son
   adresse **et son point sur la carte**, et le lieu n'est pas dans la liste des lieux. Dans la
   console administrateur, valider le lieu : il apparaît sur la carte, et l'événement y est
   rattaché (le détail n'affiche plus la mention).
   *Corrigé* : la page publique montre aussi « Organise par {partenaire} ».
4. **Modifier le premier événement** : date et lieu sont en lecture seule, avec le cadenas et la
   phrase. Changer la description : accepté. Dans « Billets », désactiver le type gratuit avec
   l'interrupteur « En vente » : accepté. Tenter de supprimer le type vendu : le bouton
   « Supprimer » **n'est pas proposé**, la mention « Désactivez ce type pour arrêter sa vente. »
   prend sa place.
   *Corrigé* : le refus n'est pas un message d'erreur après coup — l'action n'existe pas.
5. **Équipe** : ajouter le membre par son adresse e-mail ; la confirmation nomme la personne. Sur
   son compte, « Contrôle des billets » apparaît dans le menu du profil, liste l'événement, et le
   scan du billet gratuit réussit avec un retour haptique de succès. Un second scan du même billet
   affiche « Déjà utilisé » avec « Ce billet a déjà servi à entrer ». Depuis un compte non membre,
   le scan affiche « Scan non autorisé ».
   *Corrigé* : le partenaire propriétaire scanne aussi ses propres billets, sans être membre de sa
   propre équipe (palier 0.1).
6. **Brouillon abandonné à l'étape 3** : il réapparaît dans « Brouillons ». L'ouvrir mène au
   détail, où « Reprendre la création » réouvre l'assistant **à l'étape 3**, titre, dates et lieu
   déjà remplis.
   *Corrigé* : la reprise passe par le détail, pas directement par la carte — le détail est le
   seul endroit où un brouillon montre aussi ses ventes, ses billets et son équipe.

À vérifier aussi, parce que ces chemins sont nouveaux :

7. **Service muet** : couper event-service pendant l'étape 2 et continuer. Le message
   « Service momentanément indisponible. Réessayez dans un instant. » s'affiche avec
   « Réessayer », **et la saisie est intacte** — titre, dates, lieu, point sur la carte.
8. **Dossier non validé** : sur un compte partenaire en `DRAFT`, la carte « Mes événements » est
   inerte et affiche « Disponible après la validation de votre dossier. ».

---

# Commandes (à lancer par vous)

Aucune image construite, aucun conteneur redémarré. Dans PowerShell, à la racine du dépôt :

```powershell
# 1. Arret des services concernes.
docker compose stop event-service ticket-service place-service media-service admin-service

# 2. Configuration d'abord : les sujets et les URL internes en viennent.
#    (cloud-conf-yeyamo est un sous-module ; ses 4 fichiers modifies sont a valider chez vous.)
docker compose restart config-server

# 3. Construction, un service a la fois.
docker compose build place-service
docker compose build media-service
docker compose build event-service
docker compose build ticket-service
docker compose build admin-service

# 4. Redemarrage par paliers : place-service et media-service AVANT event-service,
#    qui lit leurs routes internes au premier evenement de partenaire.
docker compose up -d place-service media-service
docker compose up -d event-service
docker compose up -d ticket-service admin-service

# 5. Flyway : les migrations des paliers 0 et 1 s'appliquent au demarrage.
docker compose logs --tail 80 place-service | Select-String "Migrating schema|Successfully applied|Current version"
docker compose logs --tail 80 event-service | Select-String "Migrating schema|Successfully applied|Current version"

# 6. Les consommateurs des nouveaux groupes doivent apparaitre.
docker compose logs --tail 120 place-service | Select-String "place-proposals|place-decisions"
docker compose logs --tail 120 event-service | Select-String "place-proposals"
docker compose logs --tail 120 admin-service | Select-String "place-proposals"

# 7. La passerelle, pour l'ordre de route corrige au palier 0.
docker compose restart api-gateway
```

Mobile, depuis `yeyamo-mobile-expo58` :

```powershell
npx tsc --noEmit        # 17 erreurs preexistantes attendues, aucune de plus
npx eslint src          # 0 erreur, 1 avertissement preexistant
npx expo start -c       # cache vide : de nouvelles routes sont apparues
```

Serveur, si vous voulez rejouer les suites :

```powershell
mvn -o -f event-service/pom.xml test
mvn -o -f place-service/pom.xml test
mvn -o -f admin-service/pom.xml test
mvn -o -f ticket-service/pom.xml test
mvn -o -f media-service/pom.xml test
```
