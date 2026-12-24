# T2-C — Requêtes de diagnostic (lecture seule)

Mêmes règles que `T2A.md` et `T2B.md` : uniquement des `SELECT`, aucune donnée personnelle
(pas de nom, pas d'e-mail, pas d'adresse exacte), littéraux via `chr(...)` pour ne pas
imbriquer un troisième niveau de guillemets. Chaque nom de table et de colonne ci-dessous a
été relevé dans les migrations, pas supposé.

```sh
PG=$(docker ps --filter name=postgres --format '{{.Names}}' | head -1)
```

Bases lues : `yeyamo_event`, `yeyamo_ticket`, `yeyamo_messaging`, `yeyamo_content`.

Correspondance `chr(...)` : `chr(37)`=`%`, `chr(80)`=`P`, `chr(65)`=`A`, `chr(68)`=`D`.
Les deux identifiants du test 2 sont des identifiants d'entité, pas des données
personnelles ; ils sont écrits tels quels.

- événement/sortie A = `88266aca-b596-4c4e-ab3e-b913aeadd4c0`
- sortie B = `685c627f-1a6d-4202-9e53-4d5a2084f641`

---

## (a) Sorties et événements : le même table, deux visages

### a1 — Répartition par type d'organisateur, statut et position dans le temps (`yeyamo_event`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT organizer_type, status, visibility, count(*) AS total, count(*) FILTER (WHERE end_at < now()) AS termines, count(*) FILTER (WHERE start_at > now()) AS a_venir, count(partner_id) AS avec_partenaire FROM events GROUP BY organizer_type, status, visibility ORDER BY organizer_type, status, visibility"'
```

**Requête décisive de la phase 2.** `events` n'a AUCUNE colonne de type : `organizer_type`
(`EXPLORER` / `PARTNER`) et `partner_id` sont les seuls discriminants existants. Cette
répartition donne le volume exact à classer en 2.3, et la colonne `termines` donne le volume
concerné par C1.

### a2 — Les événements publiés déjà terminés (cause de C1)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT id, organizer_type, status, start_at, end_at, registered_count, capacity FROM events WHERE status = chr(80)||chr(85)||chr(66)||chr(76)||chr(73)||chr(83)||chr(72)||chr(69)||chr(68) AND end_at < now() ORDER BY end_at DESC LIMIT 40"'
```

Chacune de ces lignes accepte encore une participation aujourd'hui : le statut reste
`PUBLISHED` en base, `COMPLETED` n'étant jamais posé automatiquement.

### a3 — Les dix statuts, et lesquels existent réellement (C8)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT status, count(*), min(created_at) AS premier, max(created_at) AS dernier FROM events GROUP BY status ORDER BY count(*) DESC"'
```

**Requête décisive de la phase 1.3.** Elle dit combien de lignes portent `PENDING` et
combien portent `PENDING_REVIEW`, donc le volume de la migration de fusion, et quels statuts
n'ont jamais été écrits.

### a4 — L'activité A et la sortie B, côte à côte

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT id, organizer_type, status, visibility, start_at, end_at, partner_id IS NOT NULL AS a_un_partenaire, registered_count FROM events WHERE id IN (chr(56)||chr(56)||chr(50)||chr(54)||chr(54)||chr(97)||chr(99)||chr(97)||chr(45)||chr(98)||chr(53)||chr(57)||chr(54)||chr(45)||chr(52)||chr(99)||chr(52)||chr(101)||chr(45)||chr(97)||chr(98)||chr(51)||chr(101)||chr(45)||chr(98)||chr(57)||chr(49)||chr(51)||chr(97)||chr(101)||chr(97)||chr(100)||chr(100)||chr(52)||chr(99)||chr(48))::uuid, chr(54)||chr(56)||chr(53)||chr(99)||chr(54)||chr(50)||chr(55)||chr(102)||chr(45)||chr(49)||chr(97)||chr(54)||chr(100)||chr(45)||chr(52)||chr(50)||chr(48)||chr(50)||chr(45)||chr(57)||chr(101)||chr(53)||chr(51)||chr(45)||chr(52)||chr(100)||chr(50)||chr(48)||chr(56)||chr(52)||chr(97)||chr(53)||chr(102)||chr(54)||chr(52)||chr(49))::uuid"'
```

A doit sortir en `PARTNER`, B en `EXPLORER` : c'est ce qui explique que A ait une billetterie
ET un groupe (C4).

---

## (b) Billetterie (`yeyamo_ticket`)

### b1 — Les événements qui ont une configuration de vente, et ceux qui n'en ont pas

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT c.event_id, c.status AS statut_config, c.max_tickets_per_buyer, c.currency, count(t.id) AS types FROM ticket_sale_configurations c LEFT JOIN ticket_types t ON t.sale_configuration_id = c.id GROUP BY c.event_id, c.status, c.max_tickets_per_buyer, c.currency ORDER BY types DESC LIMIT 40"'
```

**Requête décisive de C3.** Un événement ABSENT de cette liste n'a pas de configuration ;
`GET /partners/{p}/tickets/events/{e}/types` répond alors 500 aujourd'hui
(`TicketManagementService.java:49`, `.orElseThrow()`), au lieu de `200 []`.

### b2 — La configuration de l'activité A existe-t-elle ?

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT count(*) AS configurations FROM ticket_sale_configurations WHERE event_id LIKE chr(56)||chr(56)||chr(50)||chr(54)||chr(54)||chr(97)||chr(99)||chr(97)||chr(37)"'
```

`0` confirme la cause de C3 ; `1` oriente vers la seconde cause de la même ligne (le
`SecurityException` de discordance de partenaire, lui aussi non mappé, donc 500 au lieu de 403).

### b2bis — Quand la configuration de vente a-t-elle été créée ? (confirme C3)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT event_id, status, created_at, updated_at, updated_at > created_at AS deja_modifiee FROM ticket_sale_configurations ORDER BY created_at DESC LIMIT 10"'
```

**La requête qui tranche C3.** L'événement a été créé à 13:33:39 UTC et les trois 500 sont
tombés entre 13:33 et 13:35. Si `created_at` de la configuration est POSTÉRIEUR à 13:35,
alors la configuration n'existait pas au moment des 500 : la cause est bien
`configs.findByEventId(event).orElseThrow()` (`TicketManagementService.java:49`), et non la
discordance de partenaire. Les deux causes sont corrigées de toute façon, mais c'est cette
ligne qui dit laquelle s'est réellement produite.

### b3 — Les types de billets, par prix et par stock

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT code, name, status, price, quantity_total, quantity_reserved, quantity_sold, sales_start_at IS NULL AS sans_debut, sales_end_at IS NULL AS sans_fin, count(*) OVER () AS total_types FROM ticket_types ORDER BY created_at DESC LIMIT 40"'
```

`ticket_types` n'a AUCUNE colonne de catégorie : `code` et `name` sont libres. C'est ce que
la phase 4 ferme, et cette liste donne le volume exact de la migration 4.3.

### b4 — Les billets, par statut

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT status, count(*), count(used_at) AS scannes, count(cancelled_at) AS annules, min(issued_at) AS premier, max(issued_at) AS dernier FROM tickets GROUP BY status ORDER BY count(*) DESC"'
```

Base de la phase 9 : le volume de billets dont `holder` devra valoir `purchaser`, et le
nombre de QR existants à ne jamais invalider.

### b5 — L'équipe de contrôle, par événement et par statut (C5, C6)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT event_id, role, status, count(*), min(valid_from) AS debut, max(valid_until) AS fin, count(*) FILTER (WHERE valid_until < now()) AS expires FROM event_staff_assignments GROUP BY event_id, role, status ORDER BY count(*) DESC LIMIT 40"'
```

**Requête décisive de la phase 6.** Si une affectation existe pour le compte ajouté au test 2,
alors le droit est bien enregistré et le défaut est entièrement dans la notification (6.1) et
dans la garde « partenaire » du mobile (6.3) — pas dans l'attribution.

### b6 — Les scans déjà enregistrés

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT result, count(*), min(created_at) AS premier, max(created_at) AS dernier FROM ticket_scans GROUP BY result ORDER BY count(*) DESC"'
```

---

## (c) Groupes de sortie (`yeyamo_messaging`)

### c1 — Combien de groupes de sortie, et pour quelles activités

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_messaging -c "SELECT count(*) AS liens, count(DISTINCT conversation_id) AS groupes, min(created_at) AS premier, max(created_at) AS dernier FROM outing_group_links"'
```

### c2 — Le lien et les membres de l'activité A (cause de C4)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_messaging -c "SELECT l.outing_id, l.conversation_id, c.id IS NOT NULL AS conversation_existe, c.type, m.status, m.role, count(m.user_id) AS membres FROM outing_group_links l LEFT JOIN conversations c ON c.id = l.conversation_id LEFT JOIN conversation_members m ON m.conversation_id = l.conversation_id WHERE l.outing_id::text LIKE chr(56)||chr(56)||chr(50)||chr(54)||chr(54)||chr(97)||chr(99)||chr(97)||chr(37) GROUP BY l.outing_id, l.conversation_id, c.id, c.type, m.status, m.role"'
```

**Requête décisive de C4.** Trois lectures possibles, et une seule est la bonne cause :

1. `conversation_existe = false` → le lien pointe vers une conversation disparue ;
   `MessagingApplicationService.get` lève `CONVERSATION_NOT_FOUND`, et comme ce refus est
   relancé depuis l'intérieur d'un `catch`, la réponse est 404 — pas 500.
2. aucune ligne → pas de lien, donc 404 « Le groupe de cette sortie n'est pas encore
   disponible », pas 500.
3. lien et conversation présents, mais aucune ligne de membre `ACTIVE` pour l'appelant →
   c'est le chemin de réconciliation d'`OutingGroupAccessService:52-57`, le seul où une
   exception peut échapper au mappage. **C'est la lecture à confirmer.**

### c3 — Le lien et les membres de la sortie B (le 403 attendu)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_messaging -c "SELECT l.outing_id, l.conversation_id, m.status, m.role, count(m.user_id) AS membres FROM outing_group_links l LEFT JOIN conversation_members m ON m.conversation_id = l.conversation_id WHERE l.outing_id::text LIKE chr(54)||chr(56)||chr(53)||chr(99)||chr(54)||chr(50)||chr(55)||chr(102)||chr(37) GROUP BY l.outing_id, l.conversation_id, m.status, m.role"'
```

B a répondu 403 « User is not an active conversation member » : c'est le comportement
CORRECT du serveur. Ce que T2-C corrige pour B est le message côté mobile, pas le statut.

### c4 — Des groupes créés pour des événements de partenaire ?

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_messaging -c "SELECT count(*) AS liens_total FROM outing_group_links"'
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT organizer_type, count(*) FROM events WHERE status = chr(80)||chr(85)||chr(66)||chr(76)||chr(73)||chr(83)||chr(72)||chr(69)||chr(68) AND visibility = chr(80)||chr(85)||chr(66)||chr(76)||chr(73)||chr(67) GROUP BY organizer_type"'
```

Les deux ensemble donnent la réponse de la phase 0.1 : `OutingGroupConsumer.java:59-63`
crée un groupe pour **tout** `event.published` dont la visibilité est `PUBLIC`, sans jamais
regarder `organizer_type`. Si la seconde requête compte des `PARTNER`, alors autant
d'événements de partenaire ont un groupe de sortie qu'ils ne devraient pas avoir.

---

## (d) Publication automatique (`yeyamo_content`) — C7

### d1 — Les publications qui référencent un événement

`content_posts.reference_type` vaut `NOT NULL DEFAULT 'NONE'` : la condition exclut `NONE`,
sinon la requête compte toutes les publications.

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_content -c "SELECT reference_type, count(*), count(DISTINCT reference_id) AS references_distinctes FROM content_posts WHERE reference_type <> chr(78)||chr(79)||chr(78)||chr(69) GROUP BY reference_type ORDER BY count(*) DESC"'
```

### d2 — Les événements publiés sans publication (volume du rattrapage 7.3)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT feed_distribution_status, story_distribution_status, count(*), count(feed_post_id) AS avec_publication FROM events WHERE status = chr(80)||chr(85)||chr(66)||chr(76)||chr(73)||chr(83)||chr(72)||chr(69)||chr(68) GROUP BY feed_distribution_status, story_distribution_status ORDER BY count(*) DESC"'
```

**Requête décisive de C7.** `events.feed_post_id` existe déjà : s'il est nul alors que le
statut de distribution annonce un succès, la publication n'a jamais été créée et le
rattrapage de 7.3 a du travail. S'il est renseigné, le défaut est dans la LECTURE (profil et
fil), pas dans la création.
