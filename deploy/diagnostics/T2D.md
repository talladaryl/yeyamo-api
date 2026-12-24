# T2-D — Requêtes de diagnostic (lecture seule)

Mêmes règles que `T2A.md`, `T2B.md` et `T2C.md` : uniquement des `SELECT`, aucune donnée
personnelle (pas de nom, pas d'e-mail, pas d'adresse), littéraux via `chr(...)`. Chaque nom
de table et de colonne ci-dessous a été relevé dans les migrations, pas supposé.

```sh
PG=$(docker ps --filter name=postgres --format '{{.Names}}' | head -1)
```

Bases lues : `yeyamo_media`, `yeyamo_auth`, `yeyamo_user`, `yeyamo_event`, `yeyamo_ticket`.

Correspondance `chr(...)` : `chr(37)`=`%`, `chr(73)`=`I`, `chr(86)`=`V`.

---

## (a) Médias : dimensions présentes ou absentes (`yeyamo_media`)

### a1 — Combien de médias ont leurs dimensions, par type et par statut

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_media -c "SELECT type, status, thumbnail_status, count(*) AS total, count(width) AS avec_largeur, count(height) AS avec_hauteur, count(duration_ms) AS avec_duree FROM media_assets WHERE deleted_at IS NULL GROUP BY type, status, thumbnail_status ORDER BY type, status"'
```

**La requête décisive de la phase 3.** `media_assets.width` et `height` existent depuis `V1`, mais
ne sont renseignées que par la chaîne de miniature. Attendu :

- `IMAGE` / `READY` → `avec_largeur` = `total` : `ImageThumbnailStrategy` rend les dimensions de
  la SOURCE, donc elles sont justes.
- `VIDEO` / `READY` → `avec_largeur` = **0** : `VideoThumbnailStrategy:91` construit
  `new Thumbnail(bytes, "image/jpeg", null, null, null)`. Aucune vidéo n'a de dimensions ni de
  durée, bien que ffmpeg soit déjà appelé.

L'écart entre ces deux lignes **est** le volume du rattrapage de 3.1.

### a2 — Les médias dont la miniature a échoué, qui n'auront jamais de dimensions par cette voie

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_media -c "SELECT type, thumbnail_status, count(*), min(created_at) AS premier, max(created_at) AS dernier FROM media_assets WHERE deleted_at IS NULL AND thumbnail_status <> chr(82)||chr(69)||chr(65)||chr(68)||chr(89) GROUP BY type, thumbnail_status ORDER BY count(*) DESC"'
```

Ces médias seront rendus **en carré** par la règle de 3.2, faute de mieux. Le nombre dit si cela
concerne quelques fichiers ou une part visible du fil.

### a3 — La forme réelle des images, pour dimensionner les bornes de 3.2

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_media -c "SELECT CASE WHEN width IS NULL OR height IS NULL THEN chr(63) WHEN width::numeric / height < 0.8 THEN chr(80) WHEN width::numeric / height > 1.91 THEN chr(76) ELSE chr(78) END AS forme, count(*) FROM media_assets WHERE deleted_at IS NULL AND type = chr(73)||chr(77)||chr(65)||chr(71)||chr(69) GROUP BY 1 ORDER BY count(*) DESC"'
```

`P` = plus haut que 4:5 (sera affiché en entier dans le cadre borné), `L` = plus large que 1,91:1
(idem), `N` = dans les bornes (affiché au ratio réel), `?` = sans dimensions. Si `P` et `L` sont
rares, la règle de bornage ne concerne presque personne — ce qui est une information utile avant
d'écrire du code.

---

## (b) Identifiant public d'un partenaire (`yeyamo_auth`)

### b1 — Il n'y a AUCUNE colonne de pseudo à interroger

Relevé dans les migrations : ni `user-service` ni `auth-service` ne portent de colonne
`username`. Le `@…` affiché est calculé **sur le téléphone**, par
`auth.service.ts:22-25` — `displayName` passé en minuscules, caractères non alphanumériques
remplacés par `_`, et le repli littéral `'Explorateur'`. `AdminPlatformUserService:211` fait le
même calcul côté console d'administration, pour son propre affichage.

La requête ci-dessous liste donc ce qui EXISTE — les comptes partenaires et leur nom
d'affichage — sans prétendre lire un pseudo :

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_auth -c "SELECT u.id, u.account_type, length(p.display_name) AS longueur_nom, p.display_name IS NULL AS sans_nom, u.created_at FROM users u LEFT JOIN user_profiles p ON p.user_id = u.id WHERE u.account_type = chr(80)||chr(65)||chr(82)||chr(84)||chr(78)||chr(69)||chr(82) ORDER BY u.created_at"'
```

`display_name` vit sur `user_profiles`, pas sur `users` : la jointure est nécessaire.
`length(display_name)` et non le nom lui-même : la longueur suffit à savoir si un identifiant
dérivable existe, sans écrire de donnée personnelle dans un terminal.

### b2 — Les partenaires approuvés, qui recevront un identifiant à la phase 1.2

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_partner -c "SELECT status, count(*), min(created_at) AS premier, max(updated_at) AS dernier FROM partners GROUP BY status ORDER BY count(*) DESC"'
```

**La requête décisive de la phase 1.2.** Elle donne le volume exact du rattrapage.

---

## (c) Médias d'un événement (`yeyamo_event` et `yeyamo_media`)

### c1 — Combien de médias par événement, et de quel type

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT count(DISTINCT event_id) AS evenements_avec_media, count(*) AS medias, max(position) AS position_max FROM event_media"'
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_event -c "SELECT count(*) AS evenements, count(cover_media_id) AS avec_couverture FROM events"'
```

### c2 — Le type réel de ces médias

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_media -c "SELECT type, count(*) FROM media_assets WHERE deleted_at IS NULL AND aggregate_type IS NOT NULL GROUP BY type ORDER BY count(*) DESC"'
```

Attendu : **aucune `VIDEO`** rattachée à un événement. `MediaOwnershipClient:55` refuse tout média
dont `mediaType` n'est pas `IMAGE` — c'est la cause de E4, et cette requête le confirme par
l'absence.

---

## (d) Invitations d'équipe refusées (`yeyamo_ticket`) — E5

### d1 — Les recherches par e-mail, qui sont tracées ; les refus, qui ne le sont pas

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT count(*) AS tentatives, count(DISTINCT partner_id) AS partenaires, min(attempted_at) AS premiere, max(attempted_at) AS derniere FROM staff_lookup_attempts"'
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_ticket -c "SELECT status, role, count(*) FROM event_staff_assignments GROUP BY status, role ORDER BY count(*) DESC"'
```

**Ce que Daryl doit y lire.** `staff_lookup_attempts` compte les recherches, pas leur résultat :
une adresse sans compte y laisse une trace de tentative mais **aucune** affectation. L'écart entre
les deux requêtes est donc le nombre d'invitations perdues — celles que la phase 5.1 rattrape en
créant une invitation en attente. Aucune adresse n'est stockée dans cette table, et c'est
volontaire : la phase 5.1 en ajoutera une qui en contient, avec sa justification.
