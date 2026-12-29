# YeYamo — API

Monorepo des services YeYamo (Spring Boot 4.1.0, Java 21) et de l'application
mobile `yeyamo-mobile-expo58` (Expo SDK 58).

Le dépôt contient 40 modules Maven déclarés dans le `pom.xml` racine, plus deux
dépôts distincts montés à côté :

| Chemin | Nature |
|---|---|
| `cloud-conf-yeyamo` | Sous-module git (branche `daryl`), dépôt séparé : la configuration des services |
| `yeyamo-admin` | Dépôt séparé, Next.js, partagé avec un collègue |
| `yeyamo-mobile-expo58` | Application mobile, dans ce dépôt |

## Construire et tester les services

Un module et ses dépendances :

```bash
mvn -B -ntp clean -pl <modules> -am verify
```

Les modules se listent séparés par des virgules. `-am` construit aussi ce dont
ils dépendent — en pratique toujours `shared-lib`, `domain-foundation` et
`security-hardening-starter`.

Toujours `clean`. Sans lui, et surtout avec `-o`, Maven réutilise des classes
compilées périmées : un test peut passer au vert sur du code qui n'existe plus.

Un test précis :

```bash
mvn -B -ntp clean -pl <module> -am test -Dtest=NomDuTest \
    -DfailIfNoTests=false -Dsurefire.failIfNoSpecifiedTests=false
```

Plusieurs tests se séparent par des **virgules** (`-Dtest=A,B`), jamais par `+`.
Les deux drapeaux `failIfNoTests` évitent que `-am` échoue sur les modules
dépendants, qui ne contiennent pas le test demandé.

### Docker et Testcontainers : `-Dapi.version=1.44`

Quelques tests d'intégration démarrent un vrai PostgreSQL jetable avec
Testcontainers (portée `test` uniquement — rien n'entre dans les images
livrées) :

| Module | Test |
|---|---|
| `content-service` | `MigrationsApplyOnPostgresTest` |
| `feed-service` | `MigrationsApplyOnPostgresTest` |
| `recommendation-service` | `MigrationsApplyOnPostgresTest` |
| `catalog-service` | `CatalogAssetSearchPostgresTest`, `InternalCatalogReferencesDoNotTouchLazyCollectionsTest` |
| `culture-service` | `CulturePostgresIntegrationTest` |
| `graph-service` | `GraphProjectionIntegrationTest` |
| `partner-service` | `AdminPartnerSearchPostgresTest` |
| `place-service` | `MigrationsApplyOnPostgresTest` (F0.2) |

**Sur une machine équipée de Docker Engine 29, il faut ajouter
`-Dapi.version=1.44` à la commande Maven :**

```bash
mvn -B -ntp clean -pl content-service,feed-service,recommendation-service -am verify -Dapi.version=1.44
```

Pourquoi : Docker Engine 29 a relevé la version minimale de son API à 1.40
(`docker version` affiche `API version: 1.56 (minimum version 1.40)`). La
version de Testcontainers utilisée ici négocie par défaut une version
antérieure, que le démon refuse. `-Dapi.version=1.44` force une version
acceptée. Sans ce drapeau, les tests ne tombent pas en échec : ils sont
**ignorés**, parce que la détection de Docker avale l'erreur — ce qui est le
comportement voulu sur une machine sans Docker, mais trompeur ici. Vérifier la
ligne `Tests run` du module : un `MigrationsApplyOnPostgresTest` ignoré ne
protège rien.

**Il faut en plus `TESTCONTAINERS_RYUK_DISABLED=true` sur cette machine.**
Avec le seul `-Dapi.version=1.44`, le client Docker se crée bien, mais le
conteneur de nettoyage de Testcontainers — *Ryuk* — échoue à l'inspection avec
un `Status 500`, et la détection de Docker avale cette erreur comme les autres :
le test repart **ignoré**. Mesuré sur `place-service` le 28/12 — ignoré avec le
seul drapeau, 2 tests verts en 15,9 s avec les deux :

```bash
TESTCONTAINERS_RYUK_DISABLED=true \
  mvn -B -ntp test -pl place-service -Dapi.version=1.44 -Dtest=MigrationsApplyOnPostgresTest
```

Ce que Ryuk fait : il supprime les conteneurs de test après coup. Le désactiver
ne change rien au résultat des tests, mais les conteneurs survivent à un build
interrompu ; `docker ps` puis `docker rm` les enlève.

| Module | Image utilisée | Pourquoi |
|---|---|---|
| content, feed, recommendation | `postgres:16-alpine` | Aucune colonne géométrique. |
| `place-service` | `postgis/postgis:16-3.4` | `V1__create_legacy_place_schema.sql:1` fait `CREATE EXTENSION postgis` et déclare `geometry(Point,4326)` : sur l'image simple, `V1` échoue dès sa première ligne. C'est l'image de la production (`docker-compose.yml:49`). |

Les tests qui demandent en plus `RUN_TESTCONTAINERS=true` (catalog, culture,
graph, partner) restent sur ce garde-fou explicite.

## Construire et tester l'application mobile

```bash
cd yeyamo-mobile-expo58
npm run test:harness     # harnais maison, doit finir à 0 échec
npx tsc --noEmit         # 16 erreurs attendues, c'est la ligne de base
npx eslint .             # 0 erreur
```

`npm run test:harness` découvre automatiquement tout fichier
`scripts/tests/_test_*.js`. Les harnais lisent le vrai TypeScript via
`sucrase/register/ts`, mais seulement les `.ts` — pas les `.tsx`, qui sont donc
vérifiés par lecture de source.

## Migrations de base de données

Règles en vigueur, sans exception :

- idempotentes, en `TIMESTAMP WITH TIME ZONE` ;
- jamais de `DELETE`, jamais de `TRUNCATE`, jamais d'index partiel ;
- ne jamais écraser une valeur existante ;
- `ADD COLUMN` ne remplit rien : toute colonne ajoutée a besoin de son
  rattrapage ;
- les `INSERT` de modèles passent par `ON CONFLICT DO NOTHING`, avec des UUID
  vérifiés uniques contre **tous** les modèles existants ;
- **ne jamais modifier une migration déjà appliquée** ;
- vérifier le numéro suivant avec `ls <module>/src/main/resources/db/migration | sort -V`
  (l'ordre alphabétique place `V10` avant `V2`).

Deux garde-fous automatiques :

- `MigrationTablesExistTest` (content, discovery, feed, recommendation) lit les
  migrations dans leur ordre d'application et vérifie que chaque
  `ALTER TABLE`, `CREATE INDEX ... ON` et `INSERT INTO` désigne une table créée
  par une migration **précédente**. Il tourne partout, sans Docker, en quelques
  millisecondes. C'est le défaut qui a cassé content-service en production :
  `V18__post_reference_state.sql` visait `posts`, la vraie table est
  `content_posts`.
- `MigrationsApplyOnPostgresTest` (content, feed, recommendation) applique
  vraiment **toutes** les migrations depuis une base vide, et vérifie que le
  nombre appliqué est exactement le nombre de fichiers `V*.sql`.

Un incident de production a aussi été causé par un UUID de modèle de
notification en double (`notification-service` V13). Tout nouvel UUID de modèle
se vérifie contre l'inventaire complet avant d'être écrit.

## Configuration et secrets

La configuration vit dans `cloud-conf-yeyamo`, dépôt séparé. Les fichiers
`.env` ne sont ni lus, ni affichés, ni commités : seuls les **noms** de
variables circulent.

Ne jamais modifier `JWT_SECRET`, `BOOKING_QR_SECRET`, `TICKET_QR_*` ni
`INTERNAL_SERVICE_TOKEN`. Les routes `/internal/**` ne sont jamais exposées par
la passerelle : elles exigent l'en-tête `X-Internal-Token`, imposé par
`InternalServiceTokenFilter` de `security-hardening-starter`.

Les journaux ne contiennent aucune donnée personnelle : ni adresse, ni
téléphone, ni jeton push, ni position, ni URL signée.

## Ports des services

| Service | Port | Service | Port |
|---|---|---|---|
| auth | 8082 | notification | 8094 |
| api-gateway | 8083 | recommendation | 8095 |
| place | 8084 | analytics | 8097 |
| event | 8085 | media | 8101 |
| user | 8086 | booking | 8102 |
| partner | 8087 | messaging | 8104 |
| catalog | 8088 | ticket | 8112 |
| content | 8090 | commerce | 8113 |
| interaction | 8091 | culture | 8115 |
| feed | 8092 | country-config | 8117 |
| discovery | 8093 | | |
