# T2-A — Requêtes de diagnostic (lecture seule)

Toutes les requêtes ci-dessous sont des `SELECT`. Aucune n'écrit, aucune ne supprime.
Aucune ne lit de donnée personnelle : pas de `display_name`, pas d'`email`, pas de `phone`,
pas d'`avatar_url`, pas de `bio`. Uniquement des identifiants, des statuts, des pays, des
booléens, des dates et des compteurs.

## Préparation

Le nom du conteneur PostgreSQL, une fois pour toutes :

```sh
PG=$(docker ps --filter name=postgres --format '{{.Names}}' | head -1)
echo "$PG"
```

Les bases lues : `yeyamo_auth` (auth-service), `yeyamo_user` (user-service),
`yeyamo_partner` (partner-service). Elles sont **séparées** : aucune requête ne peut
joindre `users` et `user_profiles`. Les sections (a) et (c) donnent donc deux requêtes à
comparer de l'œil, une par base.

## Pourquoi aucun guillemet dans les requêtes

Le modèle de commande imbrique déjà des guillemets simples (shell) et doubles (`psql -c`).
Un troisième niveau casserait la commande. Les littéraux de texte sont donc écrits avec
`chr(...)`, qui ne contient aucun guillemet. Chaque requête indique en commentaire ce que
ses `chr(...)` épellent.

Table de correspondance utilisée ci-dessous :
`chr(48)`=0 `chr(49)`=1 `chr(50)`=2 `chr(51)`=3 `chr(52)`=4 `chr(53)`=5 `chr(54)`=6
`chr(55)`=7 `chr(56)`=8 `chr(57)`=9 `chr(97)`=a `chr(98)`=b `chr(101)`=e `chr(37)`=%
`chr(44)`=virgule.

---

## (a) Les comptes auth 3 et auth 4, et leur profil

### a1 — Le compte auth (base `yeyamo_auth`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_auth -c "SELECT id, status, account_type, country_code, city_id IS NOT NULL AS has_city, created_at, email_verified_at IS NOT NULL AS email_verified, deletion_requested_at, deletion_scheduled_at FROM users WHERE id IN (3,4,5,55,56,57,58) ORDER BY id"'
```

À lire : auth 3 et auth 4 doivent avoir `status = ACTIVE` et un `country_code` non nul.
Un `country_code` **nul** sur auth 3 ou auth 4 et `CM` sur les comptes récents est la
preuve directe du symptôme « publication non disponible dans votre pays » (phase 4.2).
`deletion_requested_at` non nul expliquerait un profil masqué légitimement.

### a2 — Les rôles en base (base `yeyamo_auth`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_auth -c "SELECT ur.user_id, r.code FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE ur.user_id IN (3,4,5,55,56,57,58) ORDER BY ur.user_id, r.code"'
```

À lire : confirme ce qui a déjà été vérifié (auth 5 et auth 57 portent `PARTNER`).
Sert de référence pour la phase 6.

### a3 — Le profil user-service (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT id, auth_user_id, status, visibility, country_code, deleted_at, version, created_at, updated_at, last_active_at FROM user_profiles WHERE auth_user_id IN (chr(51), chr(52), chr(53), chr(53)||chr(53), chr(53)||chr(54), chr(53)||chr(55), chr(53)||chr(56)) ORDER BY length(auth_user_id), auth_user_id"'
```

Les `chr(...)` épellent : 3, 4, 5, 55, 56, 57, 58.

À lire, **c'est la requête décisive de la phase 1** :
- **aucune ligne pour `4`** → le profil n'existe pas : le rattrapage de la phase 1.4 est
  nécessaire, et `resolvedAuthorId null` est expliqué ;
- une ligne pour `4` avec `visibility` autre que `PUBLIC` → le profil existe mais reste
  masqué aux autres comptes ; c'est le défaut corrigé par la phase 1.3 ;
- une ligne pour `4` avec `status` autre que `ACTIVE` → le profil est inactif, et
  « Profil indisponible » est alors la bonne réponse, pas un défaut.

### a4 — Le lien auth ↔ profil, vu de la base `yeyamo_user`

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT auth_user_id, count(*) FROM user_profiles GROUP BY auth_user_id HAVING count(*) > 1 ORDER BY auth_user_id"'
```

À lire : la colonne `auth_user_id` est `UNIQUE` depuis V1, donc le résultat attendu est
**zéro ligne**. Une ligne signalerait deux profils pour un même compte, ce qui ferait
dépendre l'identité résolue de l'ordre de lecture.

---

## (b) Blocages et sourdines entre auth 5 et auth 55

### b1 — Blocages entre ces deux comptes, dans les deux sens (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT b.created_at, pb.auth_user_id AS blocker, pd.auth_user_id AS blocked FROM blocks b JOIN user_profiles pb ON pb.id = b.blocker_id JOIN user_profiles pd ON pd.id = b.blocked_id WHERE pb.auth_user_id IN (chr(53), chr(53)||chr(53)) AND pd.auth_user_id IN (chr(53), chr(53)||chr(53)) ORDER BY b.created_at"'
```

Les `chr(...)` épellent : 5 et 55.

À lire, **c'est la requête décisive de la phase 2** :
- **une ligne** → le blocage est réel, le 403 est juste, et c'est alors la messagerie qui
  est en faute (elle laisse passer ce que l'abonnement refuse) ;
- **zéro ligne** → le 403 vient d'ailleurs que de la table `blocks`, et la cause est dans
  le code.

### b2 — Sourdines entre ces deux comptes (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT m.created_at, pm.auth_user_id AS muter, pt.auth_user_id AS muted FROM mutes m JOIN user_profiles pm ON pm.id = m.muter_id JOIN user_profiles pt ON pt.id = m.muted_id WHERE pm.auth_user_id IN (chr(53), chr(53)||chr(53)) AND pt.auth_user_id IN (chr(53), chr(53)||chr(53)) ORDER BY m.created_at"'
```

À lire : une sourdine ne doit **jamais** empêcher un abonnement. Si b1 est vide et b2 ne
l'est pas, la confusion sourdine/blocage serait la cause — elle est écartée par lecture du
code dans le rapport, cette requête le confirme en production.

### b3 — Tous les blocages impliquant auth 5, quel que soit l'autre compte

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT b.created_at, pb.auth_user_id AS blocker, pd.auth_user_id AS blocked FROM blocks b JOIN user_profiles pb ON pb.id = b.blocker_id JOIN user_profiles pd ON pd.id = b.blocked_id WHERE pb.auth_user_id = chr(53) OR pd.auth_user_id = chr(53) ORDER BY b.created_at"'
```

À lire : donne l'inventaire complet. Un blocage posé par erreur depuis un écran de test
apparaît ici avec sa date.

### b4 — Les blocages dont les deux extrémités ne sont pas jointes

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT count(*) AS total_blocks, count(pb.id) AS blocker_resolved, count(pd.id) AS blocked_resolved FROM blocks b LEFT JOIN user_profiles pb ON pb.id = b.blocker_id LEFT JOIN user_profiles pd ON pd.id = b.blocked_id"'
```

À lire : les trois nombres doivent être égaux. Les clés étrangères de V2 le garantissent ;
un écart signalerait une ligne fantôme.

---

## (c) Comptes sans profil, profils sans compte, pays manquants

### c1 — La liste des identifiants auth (base `yeyamo_auth`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_auth -c "SELECT count(*) AS comptes, string_agg(id::text, chr(44) ORDER BY id) AS identifiants FROM users"'
```

### c2 — La liste des identifiants portés par un profil (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT count(*) AS profils, string_agg(auth_user_id, chr(44) ORDER BY length(auth_user_id), auth_user_id) AS identifiants FROM user_profiles"'
```

À lire : comparer c1 et c2 à l'œil. Tout identifiant présent en c1 et absent en c2 est un
**compte sans profil** — le cas que le rattrapage de la phase 1.4 répare. L'inverse, un
identifiant en c2 absent de c1, serait un profil orphelin : à signaler, le rattrapage n'y
touche pas.

### c3 — Les profils sans pays (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT auth_user_id, status, visibility, created_at FROM user_profiles WHERE country_code IS NULL ORDER BY length(auth_user_id), auth_user_id"'
```

À lire, **c'est la requête décisive de la phase 4.2** : chaque ligne est un compte pour
lequel l'onglet Créer refusait la publication faute de pays.

### c4 — Les comptes auth sans pays (base `yeyamo_auth`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_auth -c "SELECT id, status, account_type, created_at FROM users WHERE country_code IS NULL ORDER BY id"'
```

À lire : si auth 4 apparaît ici **et** en c3, le pays manque des deux côtés, et le
rattrapage de la phase 4.2 doit partir du pays par défaut de la plateforme, pas
d'auth-service.

### c5 — Les profils qui ne sont pas publics (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT visibility, status, count(*) FROM user_profiles GROUP BY visibility, status ORDER BY visibility, status"'
```

À lire : combien de profils sont dans un état qui les rendait « indisponibles » aux autres
comptes. Les lignes dont `visibility` n'est pas `PUBLIC` et dont `status` est `ACTIVE` sont
exactement celles que la phase 1.3 fait réapparaître, nommées, sans ouvrir leur contenu.

---

## (d) Le partenaire d37633a9-…

### d1 — Le dossier (base `yeyamo_partner`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_partner -c "SELECT id, owner_user_id, status, status_changed_at, verified_at, submitted_at, deleted_at FROM partners WHERE id::text LIKE chr(100)||chr(51)||chr(55)||chr(54)||chr(51)||chr(51)||chr(97)||chr(57)||chr(37)"'
```

Les `chr(...)` épellent le préfixe `d37633a9` suivi de `%`.

À lire : `owner_user_id` doit valoir `5` et `status` doit valoir `APPROVED`.

### d2 — L'équipe et ses permissions (base `yeyamo_partner`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_partner -c "SELECT m.user_id, m.status, r.code, r.permissions FROM partner_memberships m JOIN partner_roles r ON r.id = m.role_id WHERE m.partner_id::text LIKE chr(100)||chr(51)||chr(55)||chr(54)||chr(51)||chr(51)||chr(97)||chr(57)||chr(37) ORDER BY m.user_id"'
```

À lire : **zéro ligne est le résultat normal.** Le propriétaire n'a pas besoin d'être
membre de son équipe : `PartnerStaffService.allowed` lui accorde toute permission avant
même de regarder `partner_memberships`. Cette requête sert à prouver que l'absence de
membre n'est pas la cause du 403 de la phase 6 — la cause est dans la passerelle, pas
en base.

### d3 — La projection de statut lue par user-service (base `yeyamo_user`)

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT partner_id, owner_user_id, status, last_event_at FROM partner_status_projection WHERE owner_user_id IN (chr(53), chr(53)||chr(55)) ORDER BY owner_user_id"'
```

Les `chr(...)` épellent : 5 et 57.

À lire : c'est cette projection qui décide du badge « certifié ». Un `status` autre
qu'`APPROVED` ici, alors que d1 dit `APPROVED`, signalerait une projection en retard.

### d4 — Les données du tableau de bord ne sont pas en PostgreSQL

`PartnerAnalytics` est un document **Elasticsearch** (`analytics-service`,
`models/PartnerAnalytics.java`), pas une table. Aucune requête SQL ne peut dire si le
tableau de bord a des chiffres à montrer. Une fois le 403 de la phase 6 levé, un tableau
de bord **vide mais sans erreur** est donc le comportement attendu tant qu'aucun événement
n'a été agrégé ; ce n'est pas une régression.

---

## (e) Le profil 21e30b0e-…

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT id, auth_user_id, status, visibility, version, created_at, updated_at, last_login_at, last_active_at FROM user_profiles WHERE id::text LIKE chr(50)||chr(49)||chr(101)||chr(51)||chr(48)||chr(98)||chr(48)||chr(101)||chr(37)"'
```

Les `chr(...)` épellent le préfixe `21e30b0e` suivi de `%`.

À lire : `version` donne le nombre de réécritures complètes de la ligne depuis sa
création. Une valeur élevée au regard de `created_at` mesure directement le défaut de la
phase 7 : chaque passage au premier plan de l'application incrémentait la version de tout
le profil. Après la correction, `version` doit cesser de croître à chaque ouverture de
l'application, et `last_active_at` doit continuer d'avancer.

### e1 — L'ampleur du même défaut sur l'ensemble des profils

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT auth_user_id, version, created_at, updated_at FROM user_profiles ORDER BY version DESC LIMIT 20"'
```

À lire : les profils dont la `version` est la plus haute sont ceux qui ont le plus souvent
ouvert l'application. C'est la mesure avant/après de la phase 7.

---

## Ce que Daryl doit conclure

| Requête | Si… | Alors |
|---|---|---|
| a3 | aucune ligne pour `4` | le rattrapage de profil (phase 1.4) était nécessaire ; à rejouer après déploiement |
| a3 | `visibility` ≠ `PUBLIC` pour `4` | la phase 1.3 règle le symptôme ; le profil reste privé mais nommé |
| b1 | zéro ligne | le 403 d'abonnement ne venait pas d'un blocage réel ; la correction de la phase 2 est la bonne |
| b1 | une ligne | le blocage est réel ; c'est la messagerie qui doit être alignée, pas l'abonnement |
| c3 | auth 3 ou auth 4 présents | le symptôme « pays » est confirmé ; la phase 4.2 le corrige des deux côtés |
| d2 | zéro ligne | l'équipe n'était pas en cause ; le 403 venait de la passerelle |
| e | `version` élevée | le défaut de la phase 7 est mesuré ; la version doit se stabiliser après déploiement |

---

# Résultats du 22/12/2026, et ce qu'ils ont décidé

Les requêtes ci-dessus ont été exécutées en production. Leurs réponses sont consignées ici
parce qu'elles ont changé le périmètre de trois phases.

| Requête | Réponse | Conséquence |
|---|---|---|
| a1 / a3 | auth 4 : compte `ACTIVE`, `EXPLORER`, `country_code = CM` ; profil `21e30b0e-…` `ACTIVE`, **`visibility = FOLLOWERS_ONLY`**, **`country_code = BJ`**, `version 44` | P1 n'est pas un profil manquant : c'est la visibilité. P8 « pays » n'est pas un pays absent : c'est **BJ** contre **CM** |
| a3 | les sept autres profils : `PUBLIC`, `CM` | le défaut ne touche qu'un profil, mais la règle qui le produit touche tout le monde |
| b1 / b2 | **une** ligne de blocage : `blocker = 55`, `blocked = 5`, 2026-12-08 13:29:22 UTC ; aucune sourdine ; aucune autre ligne dans la table | le 403 d'abonnement est **correct**. Le défaut est que la messagerie, elle, laissait passer |
| c1 / c2 | comptes auth `1,3,4,5,54,55,56,57,58` ; profils `3,4,5,54,55,56,57,58` | **auth 1** est le seul compte sans profil |
| c3 / c4 | aucun profil sans pays ; **auth 1** seul compte auth sans pays (`ACTIVE`, `EXPLORER`, créé le 2026-12-02 11:13) | le rattrapage d'identité ne concerne qu'auth 1, et seulement s'il s'agit d'un compte mobile |
| d1 / d2 / d3 | partenaire `d37633a9-…` : `owner_user_id = 5`, `APPROVED` ; projection `APPROVED` ; aucune ligne `partner_memberships` | les données sont justes. Le 403 du tableau de bord vient de la **passerelle** |
| e / e1 | versions : auth 55 = 63, auth 4 = 44, auth 5 = 19 | la réécriture complète du profil à chaque activité est mesurée |

## Requête ajoutée — les rôles d'auth 1 (base `yeyamo_auth`)

Le rattrapage d'identité ne doit **pas** créer de profil social pour un compte
d'administration. Cette requête décide si auth 1 en est un.

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_auth -c "SELECT u.id, u.status, u.account_type, u.last_login_at IS NOT NULL AS a_deja_ouvert_une_session, r.code FROM users u LEFT JOIN user_roles ur ON ur.user_id = u.id LEFT JOIN roles r ON r.id = ur.role_id WHERE u.id = 1 ORDER BY r.code"'
```

À lire :
- un rôle `ADMIN` ou `SUPER_ADMIN` → auth 1 est un compte de console ; le rattrapage
  l'exclut, et c'est voulu : un administrateur n'a pas de profil social ;
- aucun rôle hors `USER` et `a_deja_ouvert_une_session = f` → compte jamais utilisé depuis
  le mobile ; le rattrapage l'exclut également ;
- `USER` seul et une session déjà ouverte → c'est un vrai compte mobile, et le rattrapage
  lui créera son profil au prochain démarrage d'auth-service.

## Requête de contrôle après déploiement — phase 7 (base `yeyamo_user`)

À exécuter **avant** puis **après** une dizaine d'ouvertures de l'application avec le même
compte. `version` ne doit plus bouger ; `last_active_at` doit avancer.

```sh
docker exec $PG sh -c 'psql -U "$POSTGRES_USER" -d yeyamo_user -c "SELECT auth_user_id, version, last_active_at, updated_at FROM user_profiles WHERE auth_user_id IN (chr(53), chr(53)||chr(53), chr(52)) ORDER BY version DESC"'
```

Les `chr(...)` épellent : 5, 55 et 4.

Avant la correction, `version` augmentait d'une unité par appel d'activité retenu — 63
pour auth 55. Après, l'activité est écrite par un `UPDATE` ciblé qui ne touche ni la
version ni aucune autre colonne : `version` reste figée et `last_active_at` continue
d'avancer. Si `version` grimpe encore, la correction n'est pas déployée.

## Ce qui n'est pas corrigé en base

Le pays `BJ` du profil d'auth 4 n'est **pas** modifié par une migration. C'est une donnée
de compte, et elle se corrige depuis l'application, avec le réglage « Pays » — l'onglet
Créer y conduit désormais directement (phase 4.2 d).
