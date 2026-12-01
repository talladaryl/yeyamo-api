# R2 — Palier 0 : audit en lecture seule

Branche `fix/local-stack-bootstrap`.

## Fichiers modifiés depuis le début de R2

Tenue à jour à chaque palier.

| Fichier | Palier | Changement |
|---|---|---|
| `.gitignore` | 0 | exclusion de `yeyamo-admin/`, avec la raison écrite dans le fichier |
| `deploy/YEYAMO_ADMIN_ENV.md` | 0 | **créé** : variables de l'application Dokploy `yeyamo-admin` |
| `ENV_INVENTORY.md` | 0 | **créé** : inventaire des 375 variables |
| `RAPPORT_R2_PALIER_0.md` | 0 | **créé** : ce rapport |
| `cloud-conf-yeyamo/application.properties` | 1 | `yeyamo.payments.enabled=${PAYMENTS_ENABLED:false}` | Aucun `.env` lu ni affiché —
y compris celui ouvert dans l'éditeur. Aucun `git commit`, aucune image construite, aucun
conteneur démarré. SQL : aucune requête (le démon Docker est arrêté). `curl` : aucun appel.

Inventaire complet des variables : [ENV_INVENTORY.md](ENV_INVENTORY.md).

> **Avertissement de couverture.** Sont **complets** : 0.A, 0.B, 0.C, 0.D.1, 0.D.3, 0.D.4,
> 0.D.5, 0.E côté serveur et côté web, 0.F, 0.I, 0.L.
> Restent **incomplets** : 0.D.2 (le tracé de la validation — premier point du palier 1),
> 0.E côté **mobile** écran par écran, 0.G (géocodage et itinéraires), 0.H (somme des
> limites, actuator, Swagger, WebSocket), 0.J (7 des 8 parcours), 0.K (comparaison de la
> page de confidentialité). Ce qui suit est ce que j'ai **prouvé**, pas ce que je suppose.

---

# 0.A — État du dépôt

## Deux constats, dont un qui empêche le déploiement

| | Résultat |
|---|---|
| Dépôt principal | **propre**, 0 fichier non commité. Dernier commit `142e6ae evolution R1` |
| Branche | `fix/local-stack-bootstrap` |
| `cloud-conf-yeyamo` | sous-module déclaré dans `.gitmodules`, pointeur `91e8ba8`, **propre** |
| `yeyamo-admin` | **enregistré comme sous-module dans l'index Git (`160000 612b7aa7…`) mais ABSENT de `.gitmodules`** |
| `yeyamo-mobile-expo58` | **pas** un sous-module : 848 fichiers suivis par le dépôt principal |

**R2-001 — REPORTABLE** *(reclassé après réponse de Daryl ; je l'avais classé
BLOQUANT)*. `git submodule status` **échoue** :

```
fatal: no submodule mapping found in .gitmodules for path 'yeyamo-admin'
```

J'avais conclu que le site serait absent du serveur. **C'est faux** : `yeyamo-admin` est un
**dépôt Git séparé**, déployé sur Dokploy comme une application indépendante, avec son
propre historique et son propre `git push`. Le backend ne dépend pas de lui pour se
déployer, et un clone du dépôt principal n'a jamais eu à le ramener.

Ce qui reste vrai, et qui justifie le constat : le dossier est enregistré dans l'index du
dépôt principal comme *gitlink* (`160000 612b7aa7`) **sans entrée dans `.gitmodules`**. Git
ne peut donc ni le suivre comme sous-module, ni l'ignorer. Toute commande de sous-module
échoue bruyamment sur ce chemin.

**Correction appliquée** : `yeyamo-admin/` est ajouté au `.gitignore` du dépôt principal,
avec la raison écrite dans le fichier. **Aucune entrée dans `.gitmodules`.** Le retrait du
gitlink de l'index demande une commande qui touche l'index, donc hors de ce palier :

```bash
git rm --cached yeyamo-admin      # le dossier et son historique restent intacts
```

Elle figure dans la liste finale des commandes, non exécutée. Les variables que
l'application Dokploy doit recevoir sont décrites dans
[deploy/YEYAMO_ADMIN_ENV.md](deploy/YEYAMO_ADMIN_ENV.md).

**R2-002 — REPORTABLE.** `yeyamo-mobile-expo58/.git.worktree-casse` est **suivi par Git**
(1 fichier). C'est le reliquat d'un worktree cassé, commité par accident.

## Verdict `eas build` : **OUI**

| Fait | Conséquence |
|---|---|
| `yeyamo-mobile-expo58` est **dans** le dépôt Git racine et ses fichiers y sont suivis | EAS résout le dépôt vers le haut ; l'absence de `.git` dans le dossier mobile est sans effet |
| `eas.json` ne déclare **pas** `cli.requireCommit` | il vaut `false` : EAS n'exige pas un arbre propre |
| Pas de `.easignore` | l'archive part du dossier du projet |
| `cli.appVersionSource: "remote"` | le `versionCode` est géré par EAS, pas par le dépôt |

Aucune commande corrective n'est nécessaire pour l'archivage. En revanche, voir R2-014 :
`google-services.json` n'est **pas suivi par Git**, et c'est précisément ce qu'EAS pourrait
ne pas embarquer.

---

# 0.B — Tests

## Backend : 40 modules, **1694 tests, 1 échec**

```
admin-service           18   ads-delivery-service    29   analytics-service       48
api-gateway             42   auth-service           127   booking-service        146
campaign-service        26   catalog-service         52   commerce-service        37
config-server            1   content-service         75   country-config-service  35
culture-service         30   discovery-service       36   domain-foundation        3
event-contracts          2   event-service          101   feed-service            70
gamification-service    45   graph-service           11   ingestion-service        8
interaction-service     51   media-service          129   messaging-service       73
mission-reward-service  21   moderation-trust-svc    26   notification-service    45
partner-service         42   payment-service         92   place-service           53
recommendation-service  43   referral-service        23   registry-service         1
search-service           1   security-hardening-st.  20   shared-lib               2
social-service           1   support-service          1   ticket-service          79
user-service            49
```

**Un piège méthodologique que je dois signaler.** `mvn test` sans `clean` **ne supprime pas**
les rapports Surefire d'une exécution antérieure. Ma première agrégation annonçait « 1 échec
et 1 erreur » : l'erreur venait d'un rapport **périmé**,
`event-service/target/surefire-reports/…FlywaySchemaValidationTest.txt`, seul fichier plus
vieux que trois heures sur les 40 modules. Le fichier source correspondant **n'existe plus**
dans `event-service/src/test`. event-service compte donc **101 tests, 0 échec, 0 erreur**.

Ce rapport périmé apporte toutefois une information : un `FlywaySchemaValidationTest` a
**existé** dans event-service, il **échouait** — `org.flywaydb…` puis
`org.h2.jdbc.JdbcSQLSyntaxErrorException`, malgré le contournement
`spring.flyway.init-sqls=CREATE DOMAIN IF NOT EXISTS TIMESTAMPTZ AS TIMESTAMP WITH TIME ZONE`
— et il a été **supprimé plutôt que corrigé**. C'est un argument de plus pour R2-003.

### L'échec : `catalog-service`

```
LegacyPlaceEventConsumerTests.mapsVersionTwoPlaceEventsToCatalogAssets
Argument(s) are different! Wanted: catalogAssetService.synchronizeLegacyPlace(…)
```

Désaccord d'arguments Mockito sur la synchronisation d'un lieu « legacy » de version 2.
C'est le premier des deux échecs que vous annonciez. **REPORTABLE** : il porte sur la
projection d'un événement de place vers le catalogue, pas sur un parcours critique, et aucun
autre test de catalog-service ne tombe (52 tests, 1 échec).

## `yeyamo-admin` : **95 tests, 2 échecs** ; build **réussi**

| Contrôle | Résultat |
|---|---|
| `npx vitest run` | 26 fichiers, **25 réussis**, 1 en échec — **95 tests, 2 échecs** |
| `npm run build` | **réussi**, sortie `standalone`, middleware 34,1 kB |

Les deux échecs sont dans `tests/hero-video-background.test.tsx:32` : un `waitFor` sur
`.home-hero__video` qui n'apparaît jamais. C'est le second échec que vous annonciez — et il
est **dans `yeyamo-admin`, pas dans le mobile** : le projet mobile ne contient aucun fichier
`hero-video`. **REPORTABLE** : vidéo d'arrière-plan de la page d'accueil, pur affichage.

## Mobile

`tsc` à **17** et ESLint à **0 erreur** ont été mesurés plusieurs fois dans cette session
(R1, P5). Le projet mobile contient **7 fichiers `.test.mts`** et **aucun script `test`**
dans son `package.json` : `lint`, `start`, `android`, `ios`, `web` seulement. Ces sept
fichiers ne sont donc lancés par **aucune commande du projet** — **REPORTABLE (R2-018)**.

---

# 0.C — Démarrage sur une base vide

## 0.C.1 — Migrations

**30 services** portent des migrations Flyway. Aucun **doublon de version** — le seul défaut
réellement fatal pour Flyway. Deux trous de numérotation, sans conséquence sur une base
vide :

| Service | Versions manquantes |
|---|---|
| admin-service | V5 |
| feed-service | V5, V6 |

**R2-003 — AVANT DÉPLOIEMENT.** **Un seul service sur trente** possède un test qui prouve
que ses migrations s'appliquent sur une base vide :
[`ticket-service/…/FlywaySchemaValidationTest.java`](ticket-service/src/test/java/com/yeyamo_mobile/api/ticket_service/FlywaySchemaValidationTest.java).
Son modèle est bon et réutilisable :

```java
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.datasource.url=jdbc:h2:mem:ticket_service_flyway_only;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
```

Les 29 autres services construisent leur schéma de test par `ddl-auto=create-drop` avec
Flyway **désactivé** : leurs tests passent sans jamais exécuter une seule migration. Un
`CREATE TABLE` fautif en V8 de `partner-service` ne serait découvert qu'au démarrage en
production.

Deux services portent en plus un garde-fou de portabilité
(`MigrationPortabilityTest`) : **booking-service** et **event-service**.

## 0.C.2 — Données de référence

| Donnée | Mécanisme | Verdict |
|---|---|---|
| Pays, dont le Cameroun | `country-config-service/V2__seed_cameroon_and_african_countries.sql`, réparé par `V8` | **OK** |
| Régions et villes | `country-config-service/V4` : 5 `administrative_areas`, 4 `cities`, 2 `localities` | **OK** |
| Yaoundé et Douala | présents nommément dans V4 (23 occurrences) | **OK** |
| Localités | 2 dans V4 | **OK** |
| Catégories de lieux | `place-service/V9__seed_core_place_categories.sql` | **OK** |
| Langues | `culture-service/V5__seed_cameroon_configured_languages.sql` | **OK** |
| Types d'entreprise (11) | constante mobile `src/features/partner-dashboard/business-types.ts` | **OK**, aucune dépendance serveur |
| Types de pièce d'identité | énumération `IdentityDocumentKind` + défauts de `CountryKycRequirementsService:125-126` | **OK** |
| Centres d'intérêt | `user_interest_categories` est une table de **liaison** à codes libres (V7) ; le catalogue est côté mobile | **OK** |
| **Catégories d'événements** | **aucune table `event_categories` n'existe**, aucun `INSERT` | voir ci-dessous |
| Références de catalogue | `catalog-service/V2` : l'`INSERT` est un **backfill** `FROM catalog_assets` → **n'insère rien** sur une base vide | **REPORTABLE** |

**R2-004 — REPORTABLE** *(et non BLOQUANT, contrairement à ce que le prompt supposait).*
Il n'existe **aucune table de catégories d'événements** dans tout le dépôt.
`events.category_id` est une colonne `BIGINT` **nullable** (`event-service/V3:5`), et
`categoryId` n'apparaît que dans le DTO **administrateur**, sans `@NotNull`
([AdminEventRequest.java:3](event-service/src/main/java/com/yeyamo_mobile/api/event_service/dto/AdminEventRequest.java#L3)).
**La création d'un événement par un partenaire n'exige donc aucune catégorie** : le parcours
critique n'est pas bloqué. Ce qui manque, c'est un catalogue à proposer dans le filtre de la
console d'administration. Les catégories de l'onglet Explorer sont une constante mobile
(`EXPLORE_CATEGORY_DEFINITIONS`).

## 0.C.3 — Sujets Kafka

Créés **explicitement** par un service `kafka-init`
([docker-compose.yml:1177-1191](docker-compose.yml#L1177)), repris en production
([docker-compose.production.yml:196](docker-compose.production.yml#L196)).

**R2-005 — AVANT DÉPLOIEMENT.** La liste de `kafka-init` est **incomplète**. Elle crée les
files de rebut (`*.DLT`) et quelques sujets, mais **pas** `booking.events`,
`payment.commands`, `payment.events`, `ticket.events`, `media.events`, `place.events` ni
`event.events` — tous utilisés par les outbox. Redpanda crée les sujets à la demande par
défaut, et aucun `--set redpanda.auto_create_topics_enabled=false` n'apparaît dans sa
configuration : **ça fonctionnera**, mais par accident et avec les réglages par défaut
(partitions, réplication), pas par décision.

---

# 0.D — Compte administrateur et validation des partenaires

## 0.D.1 — Amorçage : **sain**, et meilleur que ce que le prompt supposait

[`auth-service/…/config/LocalAdminBootstrap.java`](auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/config/LocalAdminBootstrap.java)

| Cas | Comportement exact | Ligne |
|---|---|---|
| `ENABLED=true`, base vide | crée le compte, `ACTIVE`, **e-mail vérifié**, rôles `USER` + `SUPER_ADMIN` | 61-69 |
| `ENABLED=true`, compte existant | **le mot de passe EST réécrit**, et les rôles sont ajoutés (`Set.add`) | 61, 64, 67-68 |
| `ENABLED=true`, mot de passe absent ou < 12 caractères | **`IllegalStateException` → le service refuse de démarrer** | 54-57 |
| `ENABLED=false` | le bean n'existe pas (`@ConditionalOnProperty`) | 26 |

- **Hachage** : `PasswordEncoder` injecté (BCrypt dans ce service, facteur 12 d'après la
  configuration locale relevée en R1). Le mot de passe **n'est jamais journalisé** : la seule
  trace est `log.warn("Local SUPER_ADMIN bootstrap applied for {}. Disable it after
  provisioning.", normalizedEmail)` — l'adresse, pas le secret (ligne 71).
- **Rôle exigé par la console** : `privilegedRoles` contient `SUPER_ADMIN`
  ([lib/server/backend.ts:18](yeyamo-admin/lib/server/backend.ts#L18)). Le compte amorcé
  peut donc se connecter à `/admin`. **OK**.
- **Les rôles existent-ils ?** Oui : [`RoleSeeder`](auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/config/RoleSeeder.java)
  est `@Order(0)` et l'amorçage `@Order(10)`. Spring exécute les `CommandLineRunner` et les
  `ApplicationRunner` dans une **même** liste triée par `@Order`, donc les huit rôles sont
  insérés avant. Sans cela, `requiredRole(SUPER_ADMIN)` aurait levé
  « Required role is missing ».
- **Route publique de création d'administrateur** : aucune trouvée.

**Ce que le palier 1.B.3 demandait est donc déjà fait**, sauf un point : l'écrasement du mot
de passe d'un compte existant n'est **pas documenté** dans la classe. Le prompt autorise ce
comportement s'il est délibéré — il l'est visiblement (c'est un mécanisme de reprise de
contrôle) — mais il mérite une javadoc, car un redéploiement avec `ENABLED=true` resté par
inadvertance réinitialiserait silencieusement le mot de passe de l'administrateur.
**R2-006 — AVANT DÉPLOIEMENT.**

## 0.D.3 — Comment la console appelle l'API

**Par un relais côté serveur Next.js**, et c'est le bon choix : le navigateur ne voit jamais
le jeton.

| Point | Valeur | Ligne |
|---|---|---|
| URL de l'API | `API_BASE_URL` → `API_URL` → `NEXT_PUBLIC_API_URL` → `NEXT_PUBLIC_API_BASE_URL` → **`http://localhost:8083`** | [backend.ts:9-16](yeyamo-admin/lib/server/backend.ts#L9) |
| Cookie d'accès | `yeyamo_admin_access`, `httpOnly`, `secure` si `NODE_ENV=production`, `SameSite=Lax`, `Path=/` | [backend.ts:22](yeyamo-admin/lib/server/backend.ts#L22) |
| Cookie de rafraîchissement | `yeyamo_admin_refresh`, `httpOnly`, `secure`, **`SameSite=Strict`**, 30 jours | [backend.ts:23](yeyamo-admin/lib/server/backend.ts#L23) |
| Protection de `/admin/**` | `middleware.ts` redirige vers `/admin/login` **sans cookie** | [middleware.ts:10-14](yeyamo-admin/middleware.ts#L10) |
| Contrôle du rôle | à la **connexion** et au **rafraîchissement** : 403 `ADMIN_ACCESS_REQUIRED` + cookies effacés | [login/route.ts:19](yeyamo-admin/app/api/auth/login/route.ts#L19), [refresh/route.ts:11](yeyamo-admin/app/api/auth/refresh/route.ts#L11) |
| CORS de la Gateway | `CORS_ALLOWED_ORIGINS` **obligatoire en production** (`:?`), sans défaut `*` | [docker-compose.production.yml:91](docker-compose.production.yml#L91) |

**R2-007 — AVANT DÉPLOIEMENT.** `backendBaseUrl()` retombe sur **`http://localhost:8083`**.
Si `API_BASE_URL` n'est pas posée dans Dokploy, la console démarre sans erreur et **tout
échoue en silence**, en parlant à elle-même. Un défaut qui doit devenir une erreur de
démarrage.

Le contrôle du rôle **uniquement** à la connexion est acceptable : sans rôle privilégié,
aucun cookie n'est jamais émis. Le `middleware` n'a donc qu'à vérifier leur présence.

## 0.D.4 — Déploiement de `yeyamo-admin`

| Point | État |
|---|---|
| `Dockerfile` | **présent** |
| Sortie `standalone` de Next.js | **oui**, [next.config.ts:4](yeyamo-admin/next.config.ts#L4) |
| Compose de production dédié | [yeyamo-admin/docker-compose.production.yml](yeyamo-admin/docker-compose.production.yml) : `expose: 3000`, `restart: unless-stopped`, `healthcheck` |
| Dans le compose de production **principal** | **ABSENT, et c'est voulu** — application Dokploy séparée, dépôt Git séparé |
| `NEXT_PUBLIC_*` | passées en `args` de build **et** en `environment` : lues au build **et** au démarrage |

**R2-008 — AVANT DÉPLOIEMENT** *(reclassé sur votre décision)*. `NEXT_PUBLIC_APP_URL` a pour
défaut `https://admin.yeyamo.com`,
alors que la décision est que `yeyamo-admin` serve **tout** `yeyamo.com`, console incluse
sous `/admin`. Le défaut contredit l'architecture retenue.

## 0.D.5 — La future route `/partenaire`

Rien n'est construit ici ; le prompt demande seulement de relever ce qui gênerait.

**Une console partenaire existe déjà**, en anglais, sous `/partner` :
`app/(user)/partner/page.tsx`, `partner/profile`, `partner/bookings`, `partner/artworks`.
Elle s'appuie sur une authentification **distincte** de celle de l'administration :

| | Administration | Explorateur et partenaire |
|---|---|---|
| Cookies | `yeyamo_admin_access`, `yeyamo_admin_refresh`, `yeyamo_admin_user` | `yeyamo_user_access`, `yeyamo_user_refresh`, `yeyamo_user_csrf` |
| `Path` du rafraîchissement | **`/`** | **`/api/user`** |
| Jeton anti-CSRF | aucun | `yeyamo_user_csrf`, non `httpOnly` |
| Rôles acceptés à la connexion | `privilegedRoles` (6 rôles d'administration) | les comptes ordinaires |

**R2-016 — REPORTABLE.** Deux points gêneraient `/partenaire`, aucun n'est bloquant :

1. **Le `matcher` du `middleware` est une liste explicite**
   ([middleware.ts:20](yeyamo-admin/middleware.ts#L20)) : `/`, une quinzaine de pages
   publiques, et `/admin/:path*`. Ni `/partner` ni `/partenaire` n'y figurent. Le middleware
   ne s'exécute donc pas pour elles : **aucune redirection vers la connexion** au bord, et
   **pas d'en-tête `x-yeyamo-lang`** — donc pas de bascule `?lang=en` héritée. Chaque page
   doit se garder elle-même côté serveur. Ajouter `/partenaire/:path*` au `matcher` sera
   nécessaire, et il faudra alors distinguer quels cookies déclenchent la redirection : le
   bloc actuel ne teste que les cookies **d'administration**.
2. **Une console partenaire web existe déjà sous `/partner`, en anglais** :
   `app/(user)/partner/{page,profile,bookings,artworks}`, servie par
   `features/partner-portal`, avec son propre relais (`/api/user/partner/{status,profile,
   documents,requirements,submit,bookings,artworks}`). **À reprendre plutôt qu'à
   reconstruire** : le parcours KYC complet y est déjà câblé, y compris la soumission du
   dossier. Je ne la traduis pas et je ne crée pas `/partenaire`.
3. **Les cookies d'administration portent `Path=/`**
   ([backend.ts:22-24](yeyamo-admin/lib/server/backend.ts#L22)). Ils sont donc envoyés sur
   **toutes** les requêtes du domaine, `/partenaire` comprise. Les noms différant, il n'y a
   pas de confusion de session ; mais un jeton d'administration voyage sur chaque page
   publique sans aucun besoin. Le cookie de rafraîchissement explorateur, lui, est
   correctement borné à `/api/user` : c'est le modèle à suivre.

## 0.D.2 — Parcours de validation

> **Corrigé par la seconde passe** : voir [RAPPORT_R2.md](RAPPORT_R2.md). Ce que j'écris
> plus bas sur les tests de projection était **faux** — les cinq projections sont testées,
> 58 cas au total.

Les pages existent : `app/(dashboard)/admin/partners/page.tsx` (liste) et
`admin/partners/[id]/page.tsx` (dossier), plus
`features/partner-portal/components/identity-documents.tsx`. **Le tracé complet
écran → API → Gateway → contrôleur → événement → projections reste à établir**, ainsi que
le point 6 (mise à jour du rôle `PARTNER` du jeton sans reconnexion), qui est le point le
plus susceptible de casser le parcours. Seconde passe.

---

# 0.E — Chemins de paiement

## Le drapeau existant, et pourquoi il ne suffit pas

**Il n'existe aucun `yeyamo.payments.enabled`.** Mais il existe un drapeau **par pays** :
`Country.paymentsEnabled`, défaut `false` en base
([country-config V1:22](country-config-service/src/main/resources/db/migration/V1__create_country_schema.sql#L22)).

**Deux raisons pour lesquelles il ne peut pas servir de coupe-circuit :**

1. **Le seed du Cameroun le met à `true`** — `V2` ligne 17 et `V8` ligne 22 passent
   `payments_enabled = true`. Sur une base neuve, les paiements sont **ouverts**.
2. **Un seul service le vérifie** : booking-service, à une seule ligne —
   `if (booking.getPaymentStatus() != PaymentStatus.NOT_REQUIRED) validate(countryCode, CountryFeature.PAYMENTS);`
   ([BookingApplicationService.java:229](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L229)).
   ticket-service et commerce-service ne le consultent **pas**.

Le drapeau dédié demandé par le palier 1 est donc bien nécessaire. Côté mobile, le fichier
[`src/config/features.ts`](yeyamo-mobile-expo58/src/config/features.ts) offre déjà le bon
motif : `V1_FEATURES`, `enabled()` lisant `EXPO_PUBLIC_FEATURE_*`, **faux par défaut**.

## Les points d'entrée relevés

| Service | Route / point | Fichier:ligne |
|---|---|---|
| booking-service | `POST /api/v1/bookings` → saga de paiement si montant > 0 | `BookingApplicationService:220-232` |
| ticket-service | `POST /api/v1/tickets/orders` (deux contrôleurs : `interfaces/rest` et `presentation/controller`) | `UserTicketController:83` et `:42` |
| ticket-service | **prix d'un type de billet** : `@DecimalMin("0") BigDecimal price` — un prix > 0 est accepté | [PartnerTicketController.java:6](ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/PartnerTicketController.java#L6) |
| commerce-service | `POST /api/v1/artwork-orders`, `/artwork-offers`, `/artwork-orders/{id}/cancel` | `ArtworkCommerceController:58,76,94` |
| commerce-service | `outbox.append("payment.commands", "payment.authorization.requested", …)` | `CommerceService:375` |
| commerce-service | `outbox.append("payment.commands", "payment.refund.requested", …)` | `CommerceService:206` |
| commerce-service (admin) | `POST /admin/promotions`, `/admin/commissions` | `AdminCommerceController:8,13` |
| payment-service | `GET /{id}`, `/mine`, `/{id}/refunds` et **`POST /{id}/refunds`** | `PaymentController` |

Variables de l'agrégateur, par leurs **noms** seulement
([cloud-conf-yeyamo/payment-service.properties](cloud-conf-yeyamo/payment-service.properties)) :
`payment.aggregator.base-url`, `payment.aggregator.key-a`, `payment.aggregator.key-b`,
`payment.aggregator.mode`, `payment.aggregator.webhook-secret`,
`payment.aggregator.cash-in-capabilities`, `payment.provider.name`,
`payment.webhook.secret`, `payment.webhook.tolerance-seconds`.

## Côté web (`yeyamo-admin`) : **aucun paiement ne peut être lancé**

C'est le constat le plus net de cette passe, et il réduit beaucoup le travail du palier 1.

**Aucun bouton « Payer », « Acheter », « Commander » ni aucun `checkout`** n'existe dans
`app/(public)`, `app/(user)`, `features/explorer` ni `features/culture-market`. La recherche
ne rend rien.

### Ce qui n'affiche que des montants, sans action

| Page | Ce qui est affiché | Fichier:ligne |
|---|---|---|
| `/partner/bookings` | `totalAmount`, `currency`, `status`, `paymentStatus` de chaque réservation | [partner-bookings-page.tsx:9](yeyamo-admin/features/partner-portal/components/partner-bookings-page.tsx#L9) |
| `/admin/reservations` | colonnes « Montant » et « Paiement » | [reservations-page.tsx:3](yeyamo-admin/features/reservations/components/reservations-page.tsx#L3) |
| `/admin/payments`, `/admin/payments/[id]`, `/admin/payments/anomalies` | la console des paiements | `app/(dashboard)/admin/payments/**` |

### Ce que le portail partenaire web dit lui-même

> « Les revenus, commandes et statistiques ne sont pas affichés faute de source Partner
> fiable et isolée. »
> — [partner-portal.tsx:27](yeyamo-admin/features/partner-portal/components/partner-portal.tsx#L27)

**Il n'y a donc aucun écran de revenus ni de versements à masquer sur le web**, et **aucun
écran de création de type de billet** : le portail partenaire web ne fait que lire.

### Trois routes relais dormantes, qui porteraient de l'argent si une page les appelait

| Route relais | Vers | Méthodes | Appelée par une page ? |
|---|---|---|---|
| `/api/user/bookings` | `GET /api/v1/bookings/me`, **`POST /api/v1/bookings`** | GET, **POST** | **non** |
| `/api/user/payments` | `GET /api/v1/payments/mine` | GET | **non** |
| `/api/user/payments/[id]` | un paiement | GET | **non** |

Le `POST /api/user/bookings` est le seul chemin web capable de créer une réservation — donc
de déclencher le calcul d'un acompte. **Aucun composant ne l'appelle** aujourd'hui : la
recherche de `api/user/bookings` hors de `app/api` ne rend rien. Il doit néanmoins être
gardé au palier 1, parce qu'une route relais ouverte est atteignable directement, sans page.

`/api/user/tickets` est en **lecture seule** (`GET` uniquement) : aucune commande de billet
sur le web.

## Offres sans acompte : **difficulté SIMPLE** — un drapeau et une branche

C'est la question qui conditionnait un arrêt. **Il n'y a pas d'arrêt à faire.**

Le chemin sans paiement **existe déjà et est testé** :

```java
boolean paymentExpected = slot.isPaid() && amountDueFor(slot, c.quantity()).signum() > 0;
if (paymentExpected) { … saga de paiement … }
if (booking.getPaymentStatus() != PaymentStatus.NOT_REQUIRED) validate(…, CountryFeature.PAYMENTS);
if (booking.getPaymentStatus() == PaymentStatus.NOT_REQUIRED) { … confirmation immédiate … }
```
([BookingApplicationService.java:220-232](booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java#L220))

Quand le montant dû vaut zéro : `PaymentStatus.NOT_REQUIRED`, statut `CONFIRMED`
immédiatement, **aucune saga**, **aucune réservation de place de 15 minutes**, et le QR
`YYB1.` est disponible aussitôt. Le test `freeOfferIsConfirmedImmediately`
(`OfferBookingCreationTests`, livré en P5) le vérifie déjà nommément.

L'acompte est calculé à un seul endroit — `BookableOfferEntity.amountFor(int partySize)`,
avec le taux de 10 à 50 % et le plancher de 100 FCFA. **Il suffit que ce calcul rende zéro
quand le drapeau est éteint** pour que tout le reste du cycle de vie — délai d'annulation,
tolérance de retard, check-in, `amountRetained` — continue de fonctionner sans modification.
Aucune refonte d'états.

---

# 0.F — Variables d'environnement

**375 variables** référencées par le code. Détail complet dans
[ENV_INVENTORY.md](ENV_INVENTORY.md).

| Fichier | Noms déclarés |
|---|---|
| `.env.example` (racine) | 59 |
| `yeyamo-mobile-expo58/.env.example` | 12 |
| `yeyamo-admin/.env.example` | 5 (le fichier **existe**) |
| **Référencées mais absentes des trois** | **305** |

La grande majorité des 305 sont des réglages de confort avec un défaut sain (noms de sujets
Kafka, délais d'outbox, seuils de disjoncteur). Les **31 variables réellement sans défaut**,
donc à fournir sous peine d'échec au démarrage :

```
ADS_DB_PASSWORD · DISCOVERY_DB_PASSWORD · DISCOVERY_DB_USERNAME · FEED_DB_PASSWORD
FEED_DB_USERNAME · SPRING_DATASOURCE_PASSWORD · BOOKING_QR_SECRET
APP_ENV · BUNDLE_SUFFIX · PROJECT_ID · PRODUCTION_API_HOST
EXPO_PUBLIC_API_BASE_URL · EXPO_PUBLIC_APP_ENV · EXPO_PUBLIC_MESSAGING_WS_URL
EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY · EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG
EXPO_PUBLIC_TURNSTILE_ENABLED · EXPO_PUBLIC_TURNSTILE_SITE_KEY
EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL · EXPO_PUBLIC_TICKETING_ENABLED
EXPO_PUBLIC_CAMPAIGNS_ENABLED · EXPO_PUBLIC_PROMOTIONS_ENABLED
EXPO_PUBLIC_ADS_DELIVERY_ENABLED · EXPO_PUBLIC_EVENT_STAFF_ENABLED
EXPO_PUBLIC_PARTNER_FINANCE_ENABLED · EXPO_PUBLIC_DEV_FORCE_CLEAN_SESSION
EXPO_PUBLIC_FEATURE_PARTNER_{RESERVATIONS,REVIEWS,TICKET_ORDERS,EVENT_ANALYTICS,MULTISTEP_REGISTRATION}
```

*(Le balayage relève aussi `detail`, `line`, `localHost`, `name`, `path`, `platform`,
`port`, `protocol`, `requiredPath` : ce sont des faux positifs, des `${}` de gabarits
TypeScript, et non des variables d'environnement.)*

**R2-009 — AVANT DÉPLOIEMENT.** `BOOKING_QR_SECRET` est **toujours vide** :
`docker compose config` l'a signalé de lui-même — « The "BOOKING_QR_SECRET" variable is not
set. Defaulting to a blank string. » Sans lui, les QR de réservation de P5 répondent 503. Je
ne l'ai pas lu dans `.env` ; c'est Docker qui l'a dit.

**R2-010 — AVANT DÉPLOIEMENT.** Défauts dangereux en production, relevés dans
`cloud-conf-yeyamo` : `ANALYTICS_SERVICE_URL=http://localhost:8097`,
`CATALOG_SERVICE_URL=http://localhost:8088/…`, `DB_HOST=localhost`,
`DB_PASSWORD=postgres`, `DB_USERNAME=postgres` (country-config-service). Ils fonctionnent en
local et sont faux ou risqués en ligne. La liste complète figure dans l'inventaire.

---

# 0.G — Carte et géolocalisation

| Point | Constat |
|---|---|
| Bibliothèque | `react-native-maps` **1.29.11** ([package.json:49](yeyamo-mobile-expo58/package.json#L49)) |
| Fournisseur Android | Google Maps, par `android.config.googleMaps.apiKey` |
| Fournisseur iOS | **Apple Maps** — `provider: undefined` dans `NativeMap.tsx`, et l'absence de clé iOS est **documentée et volontaire** ([app.config.ts:166-168](yeyamo-mobile-expo58/app.config.ts#L166)) |
| Clé Android | `process.env.EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY` ([app.config.ts:158](yeyamo-mobile-expo58/app.config.ts#L158)) |
| Déclarée dans `.env.example` | **oui**, ligne 21 |
| Déclarée dans `eas.json` pour `preview`/`production` | **NON** — les blocs `env` ne portent que `EXPO_PUBLIC_APP_ENV`. Elle doit venir des **variables d'environnement EAS** des environnements `preview` et `production` |

**R2-011 — BLOQUANT** (le prompt classe tout réglage natif de la carte à ce niveau).
`app.config.ts` **n'échoue pas** quand la clé est absente : il n'y a aucun `throw` lié à la
carte. Un build `production` se terminerait donc **avec succès** et livrerait une carte
**noire**, sans aucun signal — le pire des cas, puisque le défaut n'apparaît qu'entre les
mains d'un utilisateur.

**Géocodage et itinéraires : non audité dans cette passe.** Le service qui répond à
`/maps/geocode`, `/maps/reverse-geocode`, `/maps/route` et `/places/directions`, son
fournisseur, sa clé, son délai, son cache et son `User-Agent` restent à établir. **Verdict
INCERTAIN**, à lever en seconde passe.

---

# 0.H — Configuration de production du backend

## Ports publiés : **sain**

Chaque service hérite de l'ancre `*private-service`, qui pose **`ports: !reset []`**
([docker-compose.production.yml:126](docker-compose.production.yml#L126)). Aucun service ne
publie de port sur l'hôte — ni PostgreSQL, ni Redpanda, ni Redis, ni aucun service interne.
La Gateway utilise `expose: ["8083"]` et rejoint `dokploy-network`
([:231-238](docker-compose.production.yml#L231)) : le proxy l'atteint par le réseau partagé.
**Conforme, rien à corriger.**

## media-service : les valeurs de R1 confirmées

| Réglage | Production | Source |
|---|---|---|
| Tas | **`-Xmx256m`** | ancre `x-production-java-env`, [:62](docker-compose.production.yml#L62) |
| Conteneur | **512 Mio** | ancre `x-java-limits`, [:11](docker-compose.production.yml#L11) |
| CPU | **0,5** | [:10](docker-compose.production.yml#L10) |
| `MaxMetaspaceSize`, `ReservedCodeCacheSize` | **non bornés** | absents de l'ancre |
| `ExitOnOutOfMemoryError` | **absent** | absent de l'ancre |

media-service reçoit le traitement commun aux 33 autres services (`<<: *private-service`,
[:338](docker-compose.production.yml#L338)) alors qu'il est le seul à charger un fichier
entier en mémoire, jusqu'à 50 Mo depuis R1. **R2-012 — AVANT DÉPLOIEMENT**, à corriger au
palier 2 comme prévu.

La somme des limites mémoire, le profil Spring actif, `ddl-auto`, l'exposition d'actuator et
de Swagger, et la route WebSocket `wss://api.yeyamo.com/ws/messaging` **restent à établir**.
Seconde passe.

---

# 0.I — Configuration du build mobile

| Point | Valeur | Verdict |
|---|---|---|
| `name` | `YeYamo` | OK |
| `android.package` / `ios.bundleIdentifier` | `com.yeyamo.mobile` | OK |
| `version` | `1.0.0` | OK |
| `versionCode` | géré par EAS (`appVersionSource: "remote"` + `autoIncrement: true` en `production`) | OK |
| `runtimeVersion` | `{ policy: 'appVersion' }` ([app.config.ts:126](yeyamo-mobile-expo58/app.config.ts#L126)) | **OK** — une OTA ne peut pas atteindre un natif incompatible |
| `updates` | posé depuis `PROJECT_ID` ([:127](yeyamo-mobile-expo58/app.config.ts#L127)) | OK |
| Canaux | `development`, `preview`, `production` — un par profil | OK |
| `android.buildType` | `apk` en `preview`, **`app-bundle`** en `production` | **OK** pour Play |
| Trafic en clair | aucune exception ATS en release ; `env.ts` refuse une URL non `https://` | OK |
| `privacyManifests` iOS | présents (`NSPrivacyTracking: false`, types déclarés) | OK |

## Permissions

**Aucun tableau `android.permissions` explicite.** Les permissions viennent uniquement des
plugins : `expo-image-picker` (photos, caméra), `expo-location`, `expo-camera` (caméra,
micro), `expo-notifications`, `expo-splash-screen`, `expo-navigation-bar`, `expo-video`.

**R2-013 — BLOQUANT à vérifier.** `expo-location` est configuré avec
**`locationAlwaysAndWhenInUsePermission`** ([app.json:59](yeyamo-mobile-expo58/app.json#L59))
— la formulation « toujours ». Sur Android, selon la version du plugin, elle peut entraîner
`ACCESS_BACKGROUND_LOCATION`, qui **exige une déclaration auprès de Google** et un
justificatif vidéo. Aucun `isAndroidBackgroundLocationEnabled: false` n'est posé. À
confirmer sur le manifeste produit, puis à verrouiller au premier plan seulement.

De même, `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` peuvent être ajoutées par
`expo-image-picker` ; Google demande le sélecteur système à la place. À confirmer.

Les textes d'explication sont **en français et clairs** — par exemple « YeYamo accède à vos
photos pour que vous puissiez en publier. »

## Notifications push

| Point | Constat |
|---|---|
| `android.googleServicesFile` | **déclaré** : `./google-services.json` ([app.json:32](yeyamo-mobile-expo58/app.json#L32)) |
| Fichier présent localement | **oui**, 699 octets |
| **Suivi par Git** | **NON** |

**R2-014 — BLOQUANT.** `google-services.json` n'est pas suivi par Git. Il est référencé par
`app.json`, donc **le build EAS échouera** s'il n'est pas embarqué dans l'archive, ou pire,
réussira avec un fichier absent et livrera une application sans FCM.

*(J'avais ajouté que ses 699 octets suggéraient un fichier incomplet. **C'est retiré** :
699 octets est une taille normale pour un `google-services.json` à une seule application.
Je ne l'ai pas ouvert, et je n'avais donc aucun élément pour en douter.)*

**Correction prévue au palier 3** : une variable EAS de **type fichier**,
`GOOGLE_SERVICES_JSON`, lue par `app.config.ts`. Le fichier ne sera jamais commité et
n'aura pas à voyager dans l'archive.

**Verdict « une notification arrivera sur un téléphone Android avec le build de
production » : NON**, en l'état. Il manque au minimum la certitude que le fichier parvient
au build et la clé de compte de service FCM V1 dans `eas credentials`.

---

# 0.J — Parcours critiques

**Section non traitée dans cette passe**, sauf le point que vous avez ajouté.

## `/partner` : le parcours partenaire web tient-il avec le nouveau backend ?

Simple constat, sans correction. Les trois conditions sont **réunies au niveau du code** :

| Condition | État |
|---|---|
| Connexion | relais dédié `/api/user/auth/login`, cookies `yeyamo_user_*`, jeton anti-CSRF `yeyamo_user_csrf`, cookie de rafraîchissement borné à `Path=/api/user` |
| Rôle `PARTNER` | les routes `/api/user/partner/**` existent toutes : `status`, `profile`, `requirements`, `documents`, `documents/[id]`, `submit`, `bookings`, `artworks` |
| Statut `APPROVED` | `partner-portal.tsx:27` affiche `status.profile.status` et porte un `SuspensionBanner` : le portail **lit** le statut et réagit à la suspension |

Aucune page ne plante au build — `npm run build` réussit et liste `/partner`,
`/partner/artworks`, `/partner/bookings`, `/partner/profile`. **Le parcours ne peut pas être
déclaré fonctionnel sans l'avoir joué contre un backend vivant** : c'est un cas de la recette
du palier 5, pas une conclusion de lecture de code.

---

# 0.K — Exigences de la Play Console

La page `/confidentialite` existe dans `yeyamo-admin`. **Son contenu n'a pas encore été
comparé ligne à ligne** avec ce que l'application collecte — seconde passe. Un point est
déjà confirmé par le code :

**R2-015 — AVANT DÉPLOIEMENT.** **Deux adresses de contact contradictoires**, comme annoncé :

| Adresse | Où |
|---|---|
| `Support@yeyamo.com` (majuscule initiale) | [footer.tsx:41](yeyamo-admin/components/landing/footer.tsx#L41), [data.ts:157,159](yeyamo-admin/components/landing/data.ts#L157) |
| `hello@yeyamo.cm` | [resource-page.tsx:32](yeyamo-admin/components/landing/resource-page.tsx#L32) |

Aucune des deux n'est `support@yeyamo.com` en minuscules, la forme retenue. La casse n'a pas
d'effet sur l'acheminement, mais une page publique qui écrit `Support@…` et une autre
`hello@yeyamo.cm` donne deux adresses différentes à un examinateur Google.

---

# 0.L — Synthèse

| Id | Niveau | Domaine | Constat | Preuve | Palier |
|---|---|---|---|---|---|
| **R2-011** | **BLOQUANT** | Mobile / carte | `app.config.ts` n'échoue pas sans `EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY` : build réussi, carte noire | [app.config.ts:158](yeyamo-mobile-expo58/app.config.ts#L158) | 3 |
| **R2-013** | **BLOQUANT** (à confirmer) | Mobile / permissions | `locationAlwaysAndWhenInUsePermission` peut entraîner `ACCESS_BACKGROUND_LOCATION` | [app.json:59](yeyamo-mobile-expo58/app.json#L59) | 3 |
| **R2-014** | **BLOQUANT** | Mobile / push | `google-services.json` référencé par `app.json` mais **non suivi par Git** | [app.json:32](yeyamo-mobile-expo58/app.json#L32) | 3 |
| **R2-003** | AVANT DÉPLOIEMENT | Base vide | 1 service sur 30 prouve ses migrations sur une base vide | `FlywaySchemaValidationTest` | 1 |
| **R2-005** | AVANT DÉPLOIEMENT | Kafka | `kafka-init` ne crée pas `booking.events`, `payment.*`, `ticket.events`, `media.events`, `place.events` | [docker-compose.yml:1183-1191](docker-compose.yml#L1183) | 2 |
| **R2-006** | AVANT DÉPLOIEMENT | Admin | l'écrasement du mot de passe d'un compte existant n'est pas documenté | [LocalAdminBootstrap.java:64](auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/config/LocalAdminBootstrap.java#L64) | 1 |
| **R2-007** | AVANT DÉPLOIEMENT | Admin web | `backendBaseUrl()` retombe sur `http://localhost:8083` | [backend.ts:15](yeyamo-admin/lib/server/backend.ts#L15) | 2 |
| **R2-009** | AVANT DÉPLOIEMENT | Secrets | `BOOKING_QR_SECRET` toujours vide (signalé par `docker compose` lui-même) | avertissement de `docker compose config` | 2 |
| **R2-010** | AVANT DÉPLOIEMENT | Config | défauts `localhost` et `postgres/postgres` dans `cloud-conf-yeyamo` | [ENV_INVENTORY.md](ENV_INVENTORY.md) | 2 |
| **R2-012** | AVANT DÉPLOIEMENT | Mémoire | media-service en production : 256 Mio de tas, 0,5 CPU, sans `ExitOnOutOfMemoryError` | [docker-compose.production.yml:62](docker-compose.production.yml#L62) | 2 |
| **R2-008** | AVANT DÉPLOIEMENT *(était REPORTABLE)* | Admin web | `NEXT_PUBLIC_APP_URL` par défaut `admin.yeyamo.com`, contraire à l'architecture retenue | [docker-compose.production.yml](yeyamo-admin/docker-compose.production.yml) | 2 |
| **R2-017** | AVANT DÉPLOIEMENT | Admin web | aucune redirection `www.yeyamo.com` → `yeyamo.com` : deux origines, donc deux jeux de cookies. À régler dans le domaine Dokploy, pas dans le code | `next.config.ts` sans `redirects()`, `middleware.ts` ne lit jamais l'hôte | 2 |
| **R2-015** | AVANT DÉPLOIEMENT | Play / web | deux adresses de contact contradictoires sur le site public | [footer.tsx:41](yeyamo-admin/components/landing/footer.tsx#L41), [resource-page.tsx:32](yeyamo-admin/components/landing/resource-page.tsx#L32) | 4 |
| **R2-001** | REPORTABLE *(était BLOQUANT)* | Dépôt | gitlink `yeyamo-admin` absent de `.gitmodules` ; dépôt séparé, donc le site n'est pas en jeu. `.gitignore` corrigé ; `git rm --cached` à la fin | `git ls-files --stage yeyamo-admin` → `160000 612b7aa7` | 0 (fait) |
| **R2-002** | REPORTABLE | Dépôt | `.git.worktree-casse` commité | `git ls-files` | — |
| **R2-019** | REPORTABLE | Tests | `catalog-service LegacyPlaceEventConsumerTests` : désaccord d'arguments Mockito sur un lieu « legacy » v2 | `catalog-service/target/surefire-reports` | — |
| **R2-020** | REPORTABLE | Tests | `yeyamo-admin hero-video-background.test.tsx:32` : 2 échecs, vidéo d'arrière-plan de l'accueil. **Dans `yeyamo-admin`, pas dans le mobile** | `npx vitest run` | — |
| **R2-018** | REPORTABLE | Tests | les 7 `.test.mts` du mobile ne sont lancés par aucun script de son `package.json` | `yeyamo-mobile-expo58/package.json` | — |
| **R2-021** | REPORTABLE | Tests | un `FlywaySchemaValidationTest` d'event-service a existé, échouait, et a été **supprimé** plutôt que corrigé | rapport Surefire périmé du 0.B | — |
| **R2-016** | REPORTABLE | Admin web | `/partenaire` : absente du `matcher` du middleware ; cookies d'administration en `Path=/` ; **une console `/partner` existe déjà en anglais, à reprendre** | [middleware.ts:20](yeyamo-admin/middleware.ts#L20), [backend.ts:22](yeyamo-admin/lib/server/backend.ts#L22) | — |
| **R2-004** | REPORTABLE | Données | aucune table de catégories d'événements ; **la création par un partenaire n'en exige pas** | [AdminEventRequest.java:3](event-service/src/main/java/com/yeyamo_mobile/api/event_service/dto/AdminEventRequest.java#L3) | — |

## Ce qui reste à auditer, et pourquoi

| Section | Manque | Raison |
|---|---|---|
| 0.D.2 | le tracé complet de la validation, et la mise à jour du rôle `PARTNER` du jeton | chaîne longue sur 6 services |
| 0.E | l'inventaire **mobile** écran par écran (le web est fait) | volume |
| 0.G | géocodage, itinéraires, fournisseur, cache, `User-Agent` | non commencé |
| 0.H | somme des limites mémoire, actuator, Swagger, WebSocket | non commencé |
| 0.J | les 8 parcours critiques, dont la liste exacte des données supprimées (point 7) | volume ; nourrit le palier 4 |
| 0.K | comparaison ligne à ligne de la page de confidentialité | non commencé |

**Aucune décision produit ne me manque pour continuer** : la seule question qui pouvait
imposer un arrêt — la difficulté des offres sans acompte — est tranchée, et elle est
**simple**.
