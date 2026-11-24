# P4cd — Correctifs de P4b et lieu existant ou proposé (serveur)

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché, aucune clé ni valeur de secret
écrite dans un fichier — seulement des **noms** de variables. Aucune image construite, aucun
conteneur redémarré : les commandes sont à la fin.

## État palier par palier

| Palier | Objet | État |
|---|---|---|
| **0** | Correctifs de P4b (scan, passerelle, images, migrations) | **LIVRÉ** |
| **1** | Lieu existant ou proposé — serveur (place, admin, event) | **LIVRÉ** |
| **2A** | Mobile : « Mes événements », création en 5 étapes, détail, édition | **NON COMMENCÉ** |
| **2B** | Mobile : billets, équipe, contrôle des billets, billet gratuit | **NON COMMENCÉ** |

Je me suis arrêté à la fin du palier 1, complet et vérifié, comme la règle de livraison le
demande. Les paliers 2A et 2B n'ont **aucune** ligne écrite : rien n'est à moitié fait.

Tests exécutés à la fin du palier 1, suites complètes :

| Service | Tests | Résultat |
|---|---|---|
| event-service | 97 | tous verts |
| ticket-service | 75 | tous verts |
| place-service | 40 | tous verts |
| admin-service | 18 | tous verts |
| media-service | 129 | tous verts (palier 0, inchangé depuis) |

---

# Palier 0 — Correctifs de P4b

## 0.1 Le scan était fermé à tout le monde

`ticket:scan` n'est accordé par **aucun** rôle dans `RoleAuthorities`. L'exiger dans la chaîne de
sécurité fermait la route de scan à tous les comptes, y compris aux administrateurs : la
fonctionnalité livrée en P4b était inatteignable.

- [ticket-service/.../config/SecurityConfig.java](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/config/SecurityConfig.java)
  demande maintenant `authenticated()` sur `POST /api/v1/tickets/scan` et `GET /api/v1/tickets/scans/**`.
  Le commentaire dit pourquoi : **la décision appartient à `ScanService`**, qui connaît le
  partenaire propriétaire et les affectations actives — pas à un scope que personne ne possède.
- [ticket-service/.../application/ScanService.java](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/ScanService.java) :
  le partenaire propriétaire de l'événement peut scanner ses propres billets, en plus de son
  équipe affectée. `isOwningPartner` lit la configuration de billetterie de l'événement et la
  projection de statut partenaire ; sans l'une des deux, il répond non (jamais oui par défaut).
- 6 tests : équipe affectée, partenaire propriétaire, **autre** partenaire refusé, compte
  quelconque refusé, affectation révoquée refusée, événement sans configuration refusé.

## 0.2 Clé dupliquée dans la passerelle

`api-gateway.properties` portait `routes[24].order` **deux fois** (`-200` puis `-10`). Spring garde
la dernière valeur lue : le routage des billets de partenaire ne fonctionnait que par l'ordre des
lignes du fichier. La ligne `-10` est supprimée, `-200` reste. Un balayage de **toutes** les clés du
fichier n'a trouvé que ce doublon.

## 0.3 Les images d'un événement sont vérifiées chez media-service

Avant, event-service acceptait n'importe quel identifiant d'image : rien ne garantissait qu'elle
existe, qu'elle appartienne au partenaire, ni qu'elle soit affichable.

- Nouveau `GET /internal/media/{id}/summary` dans
  [media-service/.../InternalMediaSummaryController.java](media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/InternalMediaSummaryController.java).
  La `visibility` rendue est **déduite** (`PUBLIC` si l'objet est `READY` et non supprimé, sinon
  `UNAVAILABLE`) : media-service n'a pas de colonne de visibilité, et le document le dit pour que
  personne ne croie lire un champ stocké.
- `/internal/**` était fermé par le JWT dans media-service : ajout de
  `.requestMatchers("/internal/**").permitAll()`, la vérification restant au filtre partagé
  `InternalServiceTokenFilter` (`com.yeyamo.security.hardening`, en-tête `X-Internal-Token`).
- [event-service/.../partner/MediaOwnershipClient.java](event-service/src/main/java/com/yeyamo_mobile/api/event_service/partner/MediaOwnershipClient.java) :
  refuse en 422 `EVENT_MEDIA_INVALID` (avec `details.mediaIds`) si une image manque, appartient à
  un autre compte, n'est pas une image ou n'est pas affichable ; refuse en 503
  `DEPENDENCY_UNAVAILABLE` si media-service est muet ou si le jeton interne est absent — **jamais
  d'acceptation à l'aveugle**. Liste vide : aucun appel.
- Appelé à la **création**, à la **mise à jour** (partenaire) et à la **publication** : une image
  retirée entre le brouillon et la publication ne peut pas atteindre une page publique.
- 8 tests contre un vrai serveur HTTP de test.

## 0.4 Migrations : ce qui est vérifiable l'est, le reste est dit

Le test Flyway demandé (rejouer toutes les migrations d'event-service sur H2) **n'est pas
réalisable** et je ne l'ai pas simulé :

- `TIMESTAMPTZ` (V1, V4, V5, V8…) peut être contourné par un `CREATE DOMAIN`, mais
- `V1__create_event_schema.sql` crée un **index partiel** (`... WHERE published_at IS NULL`), que H2
  ne sait pas faire et qu'aucun artifice ne remplace ;
- réécrire ces migrations déjà appliquées changerait leurs sommes de contrôle Flyway et bloquerait
  le démarrage sur toute base existante.

À la place, [event-service/.../MigrationPortabilityTest.java](event-service/src/test/java/com/yeyamo_mobile/api/event_service/MigrationPortabilityTest.java)
(3 tests) **empêche la dette de grandir** : toute migration à partir de V11 doit éviter
`TIMESTAMPTZ`, les index partiels, `gen_random_uuid()` et `JSONB` ; les six fichiers historiques
fautifs (V1, V4, V5, V8, V9, V10) sont inscrits nommément et le test échoue si l'un redevient
portable sans être retiré de la liste. V13 est vérifiée champ par champ.

---

# Palier 1 — Lieu existant ou proposé (serveur)

Le partenaire choisit **un** lieu de YeYamo déjà publié, **ou** signale un lieu qui n'existe pas
encore. Jamais les deux, jamais aucun. Son événement est visible tout de suite dans les deux cas ;
seul le **lieu** signalé attend une validation.

## place-service

**Migration** [V10__proposed_places.sql](place-service/src/main/resources/db/migration/V10__proposed_places.sql) :
`places.proposed_by_partner_id`, `places.claimed` (défaut `TRUE`, donc les lieux existants ne
changent pas de sens), `places.source` + contrainte `CHECK`, index partiel, et la table
`place_event_proposals` dont la **clé primaire est `event_id`** — l'idempotence vient de là, sans
table de reçus séparée.

**Rattachement** [EventPlaceProposalConsumer.java](place-service/src/main/java/com/yeyamo_mobile/api/place_service/proposal/EventPlaceProposalConsumer.java),
sujet `event.events`, groupe `…-place-proposals`. Dans l'ordre : rejeu ignoré → lieu **publié**
reconnu (rattachement, rien de créé) → lieu déjà **en attente** reconnu (réutilisé, pas de second
dossier) → création en `PENDING`, `claimed = false`, `source = PARTNER_EVENT`, slug unique.

**Reconnaissance** [PlaceMatching.java](place-service/src/main/java/com/yeyamo_mobile/api/place_service/proposal/PlaceMatching.java) :
le même nom **et** moins de 100 m. Le nom est comparé sans accents, sans ponctuation et sans casse ;
la distance est une Haversine. Les deux conditions ensemble, parce que chacune seule se trompe — le
même nom à 150 m est un autre établissement, deux noms différents à la même adresse sont deux lieux.

**Décision** [PlaceValidationDecisionConsumer.java](place-service/src/main/java/com/yeyamo_mobile/api/place_service/proposal/PlaceValidationDecisionConsumer.java),
sujet `admin.events`, groupe `…-place-decisions` : approuvé → `PUBLISHED`, refusé → `ARCHIVED`, et
dans les deux cas tous les événements concernés sont prévenus. Un rejeu ne republie rien (le statut
cible est comparé avant d'écrire).

**Défaut trouvé au passage** : valider un lieu dans la console ne changeait **rien** côté
place-service. Aucun événement n'était publié à la décision, aucun consommateur n'existait, et un
lieu ne pouvait entrer dans la file de validation que par un appel REST d'administrateur. Les deux
bouts manquants sont posés : `PlaceProposalPublisher` (écrit dans l'outbox existant `place_outbox`)
et le consommateur ci-dessus.

**Route interne** `GET /internal/places/{id}/summary`, et `/internal/**` ouvert au filtre de jeton
interne (il était fermé par le JWT, comme dans ticket-service, auth-service et media-service).

## admin-service

- `ValidationService.createPlaceValidationFromEvent(placeId, proposedByPartnerId, name)` :
  idempotent — un dossier `PENDING`/`UNDER_REVIEW` déjà ouvert pour ce lieu est réutilisé.
- `reviewPlace` **publie** maintenant sa décision dans l'outbox : `place.validation_approved` ou
  `place.validation_rejected`.
- [PlaceValidationRequestedConsumer.java](admin-service/src/main/java/com/yeyamo_mobile/api/admin_service/event/PlaceValidationRequestedConsumer.java),
  sujet `place.events`, groupe `…-place-proposals`, idempotent par `eventId` via
  `AdminProcessedEventRepository` — le même mécanisme que `PartnerSubmittedConsumer`, repris tel quel.

## event-service

**Migration** [V14__proposed_place.sql](event-service/src/main/resources/db/migration/V14__proposed_place.sql) :
`events.proposed_place_status` (`PENDING`, `MATCHED`, `VALIDATED`, `REJECTED`) + `CHECK` + index.
Conforme au test de portabilité du palier 0.

**Choix du lieu** : `EventRequest.placeId` **ou** `EventRequest.proposedPlace`.
`requireExactlyOnePlace` refuse les deux ensemble (400 `EVENT_PLACE_CONFLICT`) et l'absence des deux
(400 `EVENT_PLACE_REQUIRED`).

- Lieu existant : [PlaceSummaryClient.java](event-service/src/main/java/com/yeyamo_mobile/api/event_service/partner/PlaceSummaryClient.java)
  lit la route interne et n'accepte qu'un lieu **publié** — 422 `EVENT_PLACE_INVALID` sinon, 503
  `DEPENDENCY_UNAVAILABLE` si place-service est muet. Nom, adresse et coordonnées sont **recopiés**
  sur l'événement, qui reste donc affichable même si place-service se tait plus tard.
- Lieu proposé : l'adresse est recopiée immédiatement, `proposed_place_status = PENDING`, et
  `event.place_proposed` part par l'**outbox** — même transaction que l'enregistrement, donc jamais
  publié pour un événement qui n'existe pas, et jamais perdu.
- [PlaceProposalDecisionConsumer.java](event-service/src/main/java/com/yeyamo_mobile/api/event_service/partner/PlaceProposalDecisionConsumer.java)
  applique les trois issues. **`REJECTED` garde l'adresse et l'événement reste visible** : c'est le
  lieu qui n'entre pas au catalogue, pas l'événement qui disparaît.
- Verrous après la première vente : `placeId`, `proposedPlace`, `locationName`, `locationAddress`,
  `locationLatitude`, `locationLongitude` rejoignent `startAt` et `capacity` dans
  `EVENT_LOCKED_AFTER_SALES`. Un acheteur a payé pour une adresse.

**Deux règles anciennes corrigées, parce qu'elles rendaient le lieu proposé impossible :**

1. `PLACE_REQUIRED` et `EVENT_LOCATION_REQUIRED` refusaient une demande qui ne porte **que** un lieu
   proposé — exactement ce que le formulaire mobile envoie. Le lieu proposé compte maintenant comme
   une localisation ; il porte lui-même nom, adresse et coordonnées, validés par les annotations de
   `ProposedPlaceRequest`.
2. `EVENT_LOCATION_AMBIGUOUS` refusait `placeId` **accompagné** de champs d'adresse. Pour un
   partenaire, le lieu publié fait foi : ces champs sont **remplacés**, pas refusés. Pour une sortie
   d'explorateur, la règle ancienne est inchangée (`EventPlaceCreationContractTest` le vérifie
   toujours).
3. `validatePlace` (modèle de lecture local des lieux) ne s'applique plus aux événements de
   partenaire : ce modèle est alimenté par projection, donc un lieu tout juste validé n'y est pas
   encore, et l'exiger aurait refusé un lieu pourtant publié. La vérité vient de place-service.

## Sujets, enveloppes et clés

Enveloppe commune `{eventId, eventType, eventVersion, occurredAt, producer, correlationId, actorId, payload}`.
`correlationId` et `actorId` sont renseignés quand l'écriture vient d'une requête (c'est le cas de
`event.place_proposed`) ; les événements produits par un consommateur n'ont pas d'acteur humain et
ne les portent pas. Clé Kafka = identifiant de l'agrégat, donc les décisions d'un même lieu ou d'un
même événement restent ordonnées.

| Type | Sujet | Producteur → consommateur | Charge utile |
|---|---|---|---|
| `event.place_proposed` | `event.events` | event → place | `eventId`, `partnerId`, `ownerUserId`, `name`, `address`, `city`, `countryCode`, `latitude`, `longitude`, `categoryId` |
| `place.proposal_matched` | `place.events` | place → event | `placeId`, `eventId` |
| `place.validation_requested` | `place.events` | place → admin | `placeId`, `name`, `address`, `countryCode`, `latitude`, `longitude`, `proposedByPartnerId`, `eventIds[]` |
| `place.validation_approved` / `_rejected` | `admin.events` | admin → place | `placeId`, `status` |
| `place.proposal_validated` / `_rejected` | `place.events` | place → event | `placeId`, `eventIds[]` |

Groupes de consommateurs dédiés, pour ne pas voler les messages des consommateurs existants :
`place-service-place-proposals`, `place-service-place-decisions`, `admin-service-place-proposals`,
`event-service-place-proposals`.

## Routes internes

Toutes protégées par l'en-tête `X-Internal-Token`, vérifié par **`InternalServiceTokenFilter`**
(`shared-lib`, paquet `com.yeyamo.security.hardening`), réutilisé tel quel — aucune nouvelle
vérification écrite.

| Route | Service | Lue par |
|---|---|---|
| `GET /internal/places/{id}/summary` | place-service | event-service |
| `GET /internal/media/{id}/summary` | media-service | event-service |

Aucune de ces routes n'est exposée par la passerelle.

## Configuration

Ajouts dans `cloud-conf-yeyamo` (**noms** de variables seulement, aucune valeur de secret) :

- `event-service.properties` : `yeyamo.kafka.topics.place-events`, et les URL des routes internes
  `yeyamo.services.place-service.url`, `…media-service.url`, `…ticket-service.url`.
  **Défaut du code faux** : les clients P4b visaient `:8080`, alors que les services écoutent 8084,
  8101 et 8112 ; sans ces lignes, toute écriture d'événement de partenaire était refusée en 503.
  Chaque valeur reste surchargeable par variable d'environnement.
- `place-service.properties` : `yeyamo.kafka.topics.event-events`, `yeyamo.kafka.topics.admin-events`.
- `admin-service.properties` : `yeyamo.kafka.topics.place-events`.
- `api-gateway.properties` : suppression du `routes[24].order` dupliqué (palier 0).

Le jeton interne lui-même reste `yeyamo.security.internal-token` dans `application.properties`,
alimenté par la variable `INTERNAL_SERVICE_TOKEN` — déjà en place, non modifié.

## Tests écrits au palier 1

| Classe | Tests | Ce qu'elle garde |
|---|---|---|
| `PlaceMatchingTests` | 6 | normalisation du nom, Haversine, 80 m reconnu, 150 m refusé, noms différents, nom vide |
| `EventPlaceProposalConsumerTests` | 7 | lieu publié rattaché sans rien créer, même nom à 150 m créé, lieu créé invisible et non revendiqué, seconde proposition réutilisée, rejeu, autre type, proposition sans coordonnées |
| `PlaceValidationDecisionConsumerTests` | 5 | validation → `PUBLISHED` + `eventIds`, refus → `ARCHIVED`, rejeu sans republication, autre type, lieu inconnu |
| `PlaceValidationRequestedConsumerTests` | 4 | entrée dans la file avec son partenaire, rejeu sans doublon, autre type, proposition sans partenaire |
| `EventPlaceSelectionTests` | 14 | lieu publié accepté et recopié, lieu non publié refusé, les deux ensemble refusés, aucun lieu refusé, lieu proposé seul suffisant, outbox `event.place_proposed` vérifiée enveloppe et clé comprises, explorateur sans proposition, `MATCHED`/`VALIDATED` rattachent, `REJECTED` garde l'adresse, événement disparu, lieu verrouillé après vente (identifiant et proposition), lieu encore modifiable sans vente |

`EventPlaceSelectionTests` branche un **vrai** `EventPublisher` sur un dépôt d'outbox simulé : le
test lit ce qui est réellement écrit dans l'outbox, pas un appel de méthode.

---

# Ce qui reste

**Palier 2A — NON COMMENCÉ.** Mobile : `features/partner-events/`, les écrans
`(partner-dashboard)/events/*`, la création en 5 étapes, le détail, l'édition, la redirection puis
la suppression des anciens `add-event-step*`.

**Palier 2B — NON COMMENCÉ.** Mobile : billets, équipe, « Contrôle des billets », paiement d'un
billet gratuit, et les nouveaux messages d'erreur `EVENT_MEDIA_INVALID`, `EVENT_PLACE_INVALID`,
`EVENT_PLACE_CONFLICT`, `EVENT_PLACE_REQUIRED`, `DEPENDENCY_UNAVAILABLE` dans
`src/services/api/errors.ts` et `server-error-codes.ts`.

Rien n'a été écrit côté mobile : `tsc` et ESLint y sont donc exactement dans l'état d'avant.

---

# Commandes (à lancer par vous)

Aucune image n'a été construite, aucun conteneur redémarré. Dans PowerShell, à la racine du dépôt :

```powershell
# 1. La configuration d'abord : les nouveaux sujets et URL en viennent.
#    (cloud-conf-yeyamo est un sous-module ; ses 4 fichiers modifiés sont à valider chez vous.)
docker compose restart config-server

# 2. Les quatre services du serveur, reconstruits puis redémarrés.
docker compose build place-service admin-service event-service ticket-service media-service
docker compose up -d place-service admin-service event-service ticket-service media-service

# 3. Les migrations Flyway s'appliquent au démarrage. Vérification :
docker compose logs --tail 80 place-service | Select-String "Migrating schema|Successfully applied"
docker compose logs --tail 80 event-service | Select-String "Migrating schema|Successfully applied"

# 4. Les consommateurs des nouveaux groupes doivent apparaître.
docker compose logs --tail 120 place-service | Select-String "place-proposals|place-decisions"
docker compose logs --tail 120 event-service | Select-String "place-proposals"

# 5. La passerelle, pour que la route des billets reprenne son ordre corrigé.
docker compose restart api-gateway
```

Les suites de tests, si vous voulez les rejouer :

```powershell
mvn -o -f place-service/pom.xml test
mvn -o -f admin-service/pom.xml test
mvn -o -f event-service/pom.xml test
mvn -o -f ticket-service/pom.xml test
```
