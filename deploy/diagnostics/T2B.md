# T2-B — Requêtes de diagnostic (lecture seule)

Mêmes règles que `T2A.md` : uniquement des `SELECT`, aucune donnée personnelle (pas de nom
de partenaire, pas d'e-mail, pas d'adresse exacte), littéraux via `chr(...)` pour ne pas
imbriquer un troisième niveau de guillemets.

```sh
PG=$(docker ps --filter name=postgres --format '{{.Names}}' | head -1)
```

Bases lues : `yeyamo_place`, `yeyamo_catalog`, `yeyamo_discovery`, `yeyamo_booking`,
`yeyamo_event`, `yeyamo_partner`.

Correspondance `chr(...)` utilisée : `chr(37)`=% `chr(39)` n'est jamais nécessaire.
`PUBLISHED` = `chr(80)||chr(85)||chr(66)||chr(76)||chr(73)||chr(83)||chr(72)||chr(69)||chr(68)`,
abrégé ci-dessous en `P_PUBLISHED`. Pour éviter de le réécrire, chaque requête utilise à la
place une comparaison sur le préfixe : `status LIKE chr(80)||chr(37)` (tout statut commençant
par `P`, donc `PENDING` ou `PUBLISHED`), et le `GROUP BY status` montre lequel.

---

## (a) Les lieux, par statut et par source

### a1 — Combien de lieux, dans quel statut (base `yeyamo_place`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_place -c "SELECT status, source, count(*), count(partner_id) AS avec_partenaire, count(proposed_by_partner_id) AS proposes_par_partenaire FROM places GROUP BY status, source ORDER BY status, source"'
```

**C'est la requête décisive de la phase 1.** Un lieu créé par le parcours partenaire est
attendu en `PUBLISHED`. Toute ligne `DRAFT` avec un `partner_id` non nul est un lieu que
l'ancien comportement a laissé invisible — c'est exactement le symptôme B1, et le
rattrapage de la phase 1.6 les publie.

### a2 — Les lieux du partenaire d37633a9-… (base `yeyamo_place`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_place -c "SELECT id, status, source, verified, claimed, created_at, latitude IS NOT NULL AS a_des_coordonnees, category_id IS NOT NULL AS a_une_categorie FROM places WHERE partner_id::text LIKE chr(100)||chr(51)||chr(55)||chr(54)||chr(51)||chr(51)||chr(97)||chr(57)||chr(37) OR proposed_by_partner_id::text LIKE chr(100)||chr(51)||chr(55)||chr(54)||chr(51)||chr(51)||chr(97)||chr(57)||chr(37) ORDER BY created_at DESC"'
```

À lire : le lieu de B1 doit apparaître. Son `status` dit par quel parcours il est passé —
`DRAFT` pour le parcours partenaire (statut envoyé en dur par l'application), `PENDING` pour
une proposition.

### a3 — Les suggestions d'explorateur (base `yeyamo_place`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_place -c "SELECT status, count(*), min(created_at) AS plus_ancienne, max(created_at) AS plus_recente FROM place_suggestions GROUP BY status ORDER BY status"'
```

À lire : les `PENDING` sont celles que la console doit afficher pour modération (phase 1.4).
Si le lieu de B1 est ici et non dans `places`, c'est qu'il est bien passé par le parcours de
SUGGESTION depuis l'onglet Créer.

### a4 — Les catégories réellement disponibles (base `yeyamo_place`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_place -c "SELECT id, slug, is_active FROM place_categories ORDER BY id"'
```

À lire : les catégories qu'Explorer propose. Une catégorie sans aucun lieu publié affichera
son état vide — et c'est juste.

---

## (b) La chaîne d'indexation

### b1 — Les lieux recopiés dans le catalogue (base `yeyamo_catalog`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_catalog -c "SELECT type, status, count(*) FROM catalog_assets GROUP BY type, status ORDER BY type, status"'
```

À lire : `place-service` publie `place.created` / `place.updated`, que
`catalog-service` recopie en `catalog_assets` (`LegacyPlaceEventConsumer`). Un lieu absent
ici n'a jamais franchi la première étape de la chaîne.

### b2 — Ce que l'index de découverte contient (base `yeyamo_discovery`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_discovery -c "SELECT type, active, count(*) FROM discovery_documents GROUP BY type, active ORDER BY type, active"'
```

**C'est la requête décisive de la phase 4.** Explorer → Lieux et les filtres rapides lisent
**uniquement** cet index. Zéro ligne `PLACE` avec `active = true` explique à lui seul que
toutes les catégories affichent 0 lieu (B2). Zéro ligne `EVENT` explique que le filtre
Événements affiche « aucun événement » pendant que « Événements à venir », qui lit
event-service en direct, en affiche (B3).

### b3 — Les événements déjà traités par discovery (base `yeyamo_discovery`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_discovery -c "SELECT event_type, count(*) FROM processed_events GROUP BY event_type ORDER BY count(*) DESC LIMIT 20"'
```

À lire : la liste des types d'événements que l'indexeur a réellement vus. L'absence de tout
`place.*` et de tout `event.*` confirme que ces sujets ne sont pas consommés.

---

## (c) Les offres

### c1 — Les offres par statut, et surtout leurs créneaux (base `yeyamo_booking`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_booking -c "SELECT o.status, o.kind, o.country_code, count(*) AS offres, count(s.id) AS creneaux, count(s.id) FILTER (WHERE s.starts_at > now()) AS creneaux_futurs FROM bookable_offers o LEFT JOIN activity_slots s ON s.offer_id = o.id GROUP BY o.status, o.kind, o.country_code ORDER BY o.status"'
```

**C'est la requête décisive de la phase 3.** `GET /api/v1/offers` exige
`exists (… slot futur, OPEN, non complet …)` : une offre `PUBLISHED` avec
`creneaux_futurs = 0` est **invisible**, sans aucun message. C'est l'explication de B4.

### c2 — Le détail des offres publiées sans créneau futur (base `yeyamo_booking`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_booking -c "SELECT o.id, o.status, o.kind, o.place_id IS NOT NULL AS rattachee_a_un_lieu, o.published_at, count(s.id) AS creneaux FROM bookable_offers o LEFT JOIN activity_slots s ON s.offer_id = o.id GROUP BY o.id, o.status, o.kind, o.place_id, o.published_at HAVING count(s.id) FILTER (WHERE s.starts_at > now() AND s.status = chr(79)||chr(80)||chr(69)||chr(78)) = 0 ORDER BY o.published_at DESC NULLS LAST"'
```

Les `chr(...)` épellent `OPEN`.

À lire : chaque ligne est une offre que son partenaire croit publiée et qu'aucun explorateur
ne peut voir.

### c3 — Les réservations récentes (base `yeyamo_booking`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_booking -c "SELECT status, count(*), max(created_at) AS derniere FROM bookings GROUP BY status ORDER BY status"'
```

À lire : si une réservation existe bien alors que l'application n'a rien confirmé, c'est la
confirmation côté application qui manque (B7), pas la réservation.

---

## (d) Les événements

### d1 — Par statut, visibilité et fenêtre (base `yeyamo_event`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT status, visibility, count(*), count(*) FILTER (WHERE start_at > now()) AS a_venir, count(*) FILTER (WHERE end_at > now()) AS non_termines FROM events GROUP BY status, visibility ORDER BY status, visibility"'
```

À lire : `GET /events/upcoming` filtre sur `status = PUBLISHED`, `visibility = PUBLIC` et
**`start_at > now()`**. Un événement **commencé mais pas terminé** est donc exclu, alors que
la phase 4.1 demande `end_at >= maintenant`. La colonne `non_termines` moins la colonne
`a_venir` donne le nombre d'événements aujourd'hui perdus par ce critère.

### d2 — Le pays des événements (base `yeyamo_event`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT country_code, status, count(*) FROM events GROUP BY country_code, status ORDER BY country_code NULLS FIRST"'
```

À lire : `findUpcoming` ne filtre **pas** par pays. Un `country_code` nul sur un événement
publié signifie qu'aucun filtre pays ne pourra le retenir sans rattrapage.

### d3 — Les partenaires non approuvés qui masquent leurs événements (base `yeyamo_event`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT status, count(*) FROM partner_status_projection GROUP BY status ORDER BY status"'
```

À lire : la requête des événements exclut tout événement dont le partenaire n'est pas
`APPROVED` dans cette projection. Une projection vide ou en retard masque des événements
parfaitement valides.

---

## Ce que Daryl doit conclure

| Requête | Si… | Alors |
|---|---|---|
| a1 | des lignes `DRAFT` avec `partner_id` | B1 confirmé : le parcours partenaire enregistrait en brouillon ; le rattrapage 1.6 les publie |
| a3 | le lieu de B1 est dans `place_suggestions` | il est passé par le parcours de SUGGESTION ; il restera en attente et Daryl le publiera depuis la console |
| b2 | `PLACE active=true` à zéro | B2 entièrement expliqué : l'index ne contient aucun lieu |
| b2 | aucune ligne `EVENT` | B3 expliqué : le filtre lit l'index, « Événements à venir » lit le service |
| b3 | aucun `place.*` ni `event.*` | la chaîne d'indexation ne consomme pas ces sujets |
| c1 | `PUBLISHED` avec `creneaux_futurs = 0` | B4 expliqué : la requête publique exige un créneau futur ouvert |
| d1 | `non_termines` > `a_venir` | des événements en cours sont exclus par `start_at > now()` |
| d2 | `country_code` nul sur des événements publiés | le filtre pays de la phase 4.1 aura besoin d'un repli documenté |
