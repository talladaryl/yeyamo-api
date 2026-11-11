# RAPPORT_GLOBAL_09 — Diagnostic global du backend YeYamo

**Date** : 2026-11-09
**Périmètre** : 41 modules Maven, 34 services conteneurisés, `cloud-conf-yeyamo` (submodule, branche `daryl`, commit `ce77b68`), `docker-compose.yml` (local) et `docker-compose.production.yml` (Dokploy).
**Nature** : audit en **lecture seule**. Aucun fichier modifié, aucun build, aucun réseau, aucun déploiement. Seul fichier créé : ce rapport.
**Branche courante** : `fix/gateway-http-pool-exhaustion` (correctif pool HC5 en cours — non refait ici, mais ses angles morts sont signalés).

---

## 1. Résumé exécutif

1. **P-001 — Le rate limiting est appliqué à l'IP du proxy, pas du client.** `RedisRateLimitFilter.clientHash()` (Gateway) et `SecurityHardeningFilter.clientFingerprint()` (tous les services) utilisent `request.getRemoteAddr()`. Derrière Traefik/Dokploy, **tout le trafic mobile partage un seul compteur** : 120 req/min global à la Gateway, **20 req/min + burst 5 pour `/api/v1/auth/login`** côté Gateway *et* côté auth-service. Le login est inutilisable dès quelques utilisateurs simultanés. BLOQUANT.
2. **P-002 — `CORS_ALLOWED_ORIGINS` et `INTERNAL_SERVICE_TOKEN` ne sont définis dans aucun service de `docker-compose.yml`.** Conséquences fail-closed : toute requête portant un en-tête `Origin` reçoit **403 ORIGIN_NOT_ALLOWED** (admin web mort en local), et **tous les endpoints `/internal/**` renvoient 401** (notifications, éligibilité avis, propriétaire de post). `docker-compose.production.yml` les exige, donc le défaut est local uniquement. BLOQUANT (local).
3. **P-003 — `JWT_JWK_SET_URI` de country-config-service pointe vers une route Keycloak qui n'existe pas.** `docker-compose.yml:267` fixe `http://api-gateway:8083/auth/realms/yeyamo/protocol/openid-connect/certs`. Aucune route Gateway ne couvre `/auth/realms/**`, et le `JwtDecoder` du service est remplacé par `StrictJwtDecoders.create(...)` qui privilégie le JWK set URI dès qu'il est non vide. **Toute requête authentifiée vers country-config-service échoue.** `JWT_ISSUER_URI` est en plus une variable morte (la propriété s'appelle `jwt.issuer`). BLOQUANT.
4. **P-004 — Le budget de timeout de la Gateway est incohérent avec le TimeLimiter et avec le login.** Pire cas HttpClient5 = 1 s (lease) + 2 s (connect) + 4,5 s (read) = **7,5 s > 5 s** (`timelimiter.configs.default`). Et le login cumule Turnstile 5 s + Redis 2 s + 2×BCrypt(12) + 4 requêtes SQL, sur un conteneur à `-XX:ActiveProcessorCount=1` : **un login réussi peut dépasser 4,5 s et renvoyer 503**. Le même plafond de 4,5 s tue aussi les uploads media (`max-file-size=100MB`). BLOQUANT.
5. **P-005 — Les profils Docker rangent des services du parcours critique hors de `core`.** `country-config-service` est en profil `discovery`, `admin-service` en `advanced`, `content/feed/notification/messaging` en `social`. `docker compose --profile core up` démarre la Gateway, auth et user **sans les pays** — l'écran de login mobile n'a pas sa liste de pays. MAJEUR.

Hypothèses du contexte initial **écartées** par le code : la saturation BCrypt du registry (aucun `PasswordEncoder` → `{noop}`), l'absence de `/api/v1/public/feed` (présent, route 12), la désynchronisation `content.events`/`postId` (alignée). Détails en §4 et §7.

---

## 2. Méthode et périmètre

### Lu intégralement
- `docker-compose.yml` (1530 l.), `docker-compose.production.yml` (409 l.), `deploy/service.Dockerfile`, `pom.xml` racine.
- `cloud-conf-yeyamo/` : les 34 `*.properties` (dont `api-gateway.properties`, 674 l., et `application.properties` partagé).
- `api-gateway/src/main/java/**` (6 classes), `registry-service/src/main/java/**`, `config-server/src/main/java/**`, `security-hardening-starter/src/main/java/**` (8 classes).
- `auth-service` : `AuthService.login`, `LoginRequest`, `LoginAttemptService`, `SecurityConfig`.
- `country-config-service/config/SecurityConfig.java`, `feed-service/.../FeedEventConsumer.java`, clients inter-services (`CountryConfigClient`, `ContentOwnerClient`, `UserServiceFollowingAuthorClient`).

### Extrait mécaniquement
- **692 endpoints** (`@*Mapping`) sur 33 services, avec fichier:ligne — extraction sur texte brut, nécessaire car de nombreux contrôleurs sont *minifiés sur une seule ligne* (`FeedController.java:2`, `NotificationController.java:3`…).
- **73 routes** Gateway (indices `routes[0]`…`routes[72]`), croisées avec les endpoints et avec les profils de production.

### Non vérifiable depuis le code (→ §12)
- La valeur réellement servie par le config-server en production : il utilise le backend **git** (`CONFIG_GIT_URI`, branche `daryl`) et non le volume local. Le checkout local est propre sur `ce77b68`, mais **rien ne prouve que la branche distante `daryl` est au même commit** — c'est l'explication la plus probable de l'écart `timeout-duration` 5 s (repo) / 3 s (serveur) rapporté.
- Le contenu de `.env` : lecture refusée par la politique de l'environnement (matérialisation de secrets). Les variables y sont donc traitées comme « inconnues » ; les constats s'appuient sur `docker-compose*.yml` et `.env.example`.
- L'IP réellement enregistrée dans Eureka par la Gateway multi-réseaux, l'auto-création de topics Redpanda, le comportement exact du tie-break d'ordre entre `routes[4]` et `routes[8]`.
- Aucune trace dans le repo de `/tmp/yeyamo-ads.override.yml` : voir §9 et §10 (P-030).

### Correctif de pool HC5 (branche courante) — non réaudité
`GatewayHttpClientConfig` / `GatewayHttpClientProperties` sont lus mais traités comme acquis. Seuls leurs **effets de bord non couverts** sont signalés : P-004 (ordre des timeouts), P-021 (uploads media), P-022 (propriétés non externalisées).

---

## 3. Inventaire des services (Phase 1)

34 conteneurs Java (34 occurrences de `SERVICE_MODULE:` dans `docker-compose.yml`) + 6 conteneurs d'infra (`postgres`, `postgres-init`, `redis`, `opensearch`, `neo4j`, `kafka`, `kafka-init`).

**Classification** : la colonne « Profil prod » reprend `profiles:` de `docker-compose.production.yml` — c'est **la seule définition de « experience » / « advanced » du dépôt** (voir §8.5, P-170 à P-172). `docker-compose.yml` n'a aucun `profiles:`.

| Service (compose) | Module | spring.application.name | Fichier cloud-conf | Nom Eureka | Port build/env | Ports publiés (local) | context-path | Healthcheck compose | Limite mémoire | JAVA_TOOL_OPTIONS | Profil prod / classe | Infra |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| `config-server` | config-server | config-server | **ABSENT** | `CONFIG-SERVER` | 8080 | 8080->8080 | (non défini) | /actuator/health/readiness :8080 | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | core,discovery,social,experience,advanced / core,discovery,social,experience,advanced | - |
| `registry-service` | registry-service | registry-service | oui | `REGISTRY-SERVICE` | 8761 (env 8761) | 8761->8761 | (non défini) | /actuator/health/readiness :8761 | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | core,discovery,social,experience,advanced / core,discovery,social,experience,advanced | - |
| `country-config-service` | country-config-service | country-config-service | oui | `COUNTRY-CONFIG-SERVICE` | 8117 (env 8117) | 8117->8117 | (non défini) | /actuator/health/readiness :8117 | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | discovery / optionnel (discovery) | PG, Redis, Kafka |
| `api-gateway` | api-gateway | api-gateway | oui | `API-GATEWAY` | 8083 | 8083->8083 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | core / experience-indispensable | Redis |
| `auth-service` | auth-service | auth-service | oui | `AUTH-SERVICE` | 8082 | 8082->8082 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | core / experience-indispensable | PG, Redis, Kafka (yeyamo_auth) |
| `user-service` | user-service | user-service | oui | `USER-SERVICE` | 8086 | 8086->8086 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | core / experience-indispensable | PG, Redis, Kafka (yeyamo_user) |
| `partner-service` | partner-service | partner-service | oui | `PARTNER-SERVICE` | 8087 | 8087->8087 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Kafka (yeyamo_partner) |
| `campaign-service` | campaign-service | campaign-service | oui | `CAMPAIGN-SERVICE` | 8110 (env 8110) | (aucun) | (non défini) | **aucun (HEALTHCHECK image)** | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Kafka (yeyamo_campaign) |
| `ads-delivery-service` | ads-delivery-service | ads-delivery-service | **ABSENT** | `ADS-DELIVERY-SERVICE` | 8111 (env 8111) | (aucun) | (non défini) | **aucun (HEALTHCHECK image)** | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Redis, Kafka (yeyamo_ads) |
| `ticket-service` | ticket-service | ticket-service | **ABSENT** | `TICKET-SERVICE` | 8112 (env 8112) | (aucun) | (non défini) | **aucun (HEALTHCHECK image)** | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Redis, Kafka (yeyamo_ticket) |
| `commerce-service` | commerce-service | commerce-service | oui | `COMMERCE-SERVICE` | 8113 (env 8113) | (aucun) | (non défini) | **aucun (HEALTHCHECK image)** | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Kafka (yeyamo_commerce) |
| `admin-service` | admin-service | admin-service | oui | `ADMIN-SERVICE` | 8096 | 8096->8096 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Redis, Kafka (yeyamo_admin) |
| `catalog-service` | catalog-service | catalog-service | oui | `CATALOG-SERVICE` | 8088 | 8088->8088 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | discovery / optionnel (discovery) | PG, Kafka (yeyamo_catalog) |
| `place-service` | place-service | place-service | oui | `PLACE-SERVICE` | 8084 | 8084->8084 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | discovery / optionnel (discovery) | PG, Redis, Kafka (yeyamo_place) |
| `content-service` | content-service | content-service | oui | `CONTENT-SERVICE` | 8090 | 8090->8090 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | social / optionnel (social) | PG, Kafka (yeyamo_content) |
| `interaction-service` | interaction-service | interaction-service | oui | `INTERACTION-SERVICE` | 8091 | 8091->8091 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | social / optionnel (social) | PG, Redis, Kafka (yeyamo_interaction) |
| `feed-service` | feed-service | feed-service | oui | `FEED-SERVICE` | 8092 | 8092->8092 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | social / optionnel (social) | PG, Redis, Kafka (yeyamo_feed) |
| `media-service` | media-service | media-service | oui | `MEDIA-SERVICE` | 8101 | 8101->8101 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | discovery / optionnel (discovery) | PG, Kafka (yeyamo_media) |
| `moderation-trust-service` | moderation-trust-service | moderation-trust-service | oui | `MODERATION-TRUST-SERVICE` | 8100 | 8100->8100 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Kafka (yeyamo_moderation) |
| `event-service` | event-service | event-service | oui | `EVENT-SERVICE` | 8085 | 8085->8085 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Kafka (yeyamo_event) |
| `booking-service` | booking-service | booking-service | oui | `BOOKING-SERVICE` | 8102 | 8102->8102 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Kafka (yeyamo_booking) |
| `payment-service` | payment-service | payment-service | oui | `PAYMENT-SERVICE` | 8103 | 8103->8103 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Kafka (yeyamo_payment) |
| `messaging-service` | messaging-service | messaging-service | oui | `MESSAGING-SERVICE` | 8104 | 8104->8104 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | social / optionnel (social) | PG, Kafka (yeyamo_messaging) |
| `notification-service` | notification-service | notification-service | oui | `NOTIFICATION-SERVICE` | 8094 | 8094->8094 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | social / optionnel (social) | PG, Kafka (yeyamo_notification) |
| `support-service` | support-service | support-service | oui | `SUPPORT-SERVICE` | 8114 (env 8114) | 8114->8114 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG (yeyamo_support) |
| `culture-service` | culture-service | culture-service | oui | `CULTURE-SERVICE` | 8115 (env 8115) | 8115->8115 | (vide) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | experience / optionnel (experience) | PG, Kafka (yeyamo_culture) |
| `gamification-service` | gamification-service | gamification-service | oui | `GAMIFICATION-SERVICE` | 8105 | 8105->8105 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Redis, Kafka (yeyamo_gamification) |
| `mission-reward-service` | mission-reward-service | mission-reward-service | oui | `MISSION-REWARD-SERVICE` | 8098 | 8098->8098 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Kafka (yeyamo_mission) |
| `recommendation-service` | recommendation-service | recommendation-service | oui | `RECOMMENDATION-SERVICE` | 8095 | 8095->8095 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Redis, Kafka (yeyamo_recommendation) |
| `referral-service` | referral-service | referral-service | oui | `REFERRAL-SERVICE` | 8099 | 8099->8099 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Redis, Kafka (yeyamo_referral) |
| `analytics-service` | analytics-service | analytics-service | oui | `ANALYTICS-SERVICE` | 8097 | 8097->8097 | (non défini) | **aucun (HEALTHCHECK image)** | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Redis, Kafka, OpenSearch (yeyamo_analytics) |
| `ingestion-service` | ingestion-service | ingestion-service | oui | `INGESTION-SERVICE` | 8089 | 8089->8089 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | PG, Kafka (yeyamo_ingestion) |
| `discovery-service` | discovery-service | discovery-service | oui | `DISCOVERY-SERVICE` | 8093 | 8093->8093 | (non défini) | **aucun (HEALTHCHECK image)** | **aucune** | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | discovery / optionnel (discovery) | PG, Redis, Kafka, OpenSearch (yeyamo_discovery) |
| `graph-service` | graph-service | graph-service | oui | `GRAPH-SERVICE` | 8116 (env 8116) | 8116->8116 | (non défini) | **aucun (HEALTHCHECK image)** | 512M | ancre *java-service-env (-Xms64m -Xmx256m SerialGC) | advanced / ADVANCED | Kafka, Neo4j |

### Cellules vides ou incohérentes relevées

| Constat | Détail | Statut |
|---|---|---|
| `spring.application.name` = nom du dossier pour **les 37 modules applicatifs** | aucun écart ; `cloud-conf-yeyamo/<name>.properties` existe pour tous sauf 5 | CONFIRMÉ |
| **Fichiers cloud-conf absents** | `ads-delivery-service`, `ticket-service`, `search-service`, `social-service`, `config-server`. Les 3 derniers sont normaux (modules non déployés / le config-server ne se consomme pas lui-même). `ticket-service` et `ads-delivery-service` ne reçoivent donc **que** `application.properties` partagé | CONFIRMÉ |
| **Aucun fichier cloud-conf orphelin** | les 33 fichiers de service correspondent à un module existant | CONFIRMÉ |
| `context-path` | jamais défini, sauf `cloud-conf-yeyamo/culture-service.properties:22` (`server.servlet.context-path=` → vide). Cohérent avec les routes Gateway sans `StripPrefix` | CONFIRMÉ |
| **Healthcheck compose** | seuls `config-server`, `registry-service`, `country-config-service` en ont un. Les 31 autres s'appuient sur le `HEALTHCHECK` de `deploy/service.Dockerfile:76` (`/actuator/health/readiness` sur `$SERVER_PORT`, `start-period=60s`), qui existe bien — donc `condition: service_healthy` reste fonctionnel. L'**api-gateway n'a aucun healthcheck compose** et rien ne dépend de lui | CONFIRMÉ |
| **Limites mémoire** | `deploy: *java-limits` (512 M) sur **7 services seulement** en local : `country-config`, `campaign`, `ads-delivery`, `ticket`, `commerce`, `analytics`, `graph`. **0 occurrence de `mem_limit`** dans tout le dépôt. Les 27 autres conteneurs Java sont **sans plafond mémoire** en local | CONFIRMÉ |
| `JAVA_TOOL_OPTIONS` | identique partout via l'ancre `*java-service-env` (`docker-compose.yml:2`) : `-Xms64m -Xmx256m -XX:+UseSerialGC`. La production y ajoute `-XX:ActiveProcessorCount=1` (`docker-compose.production.yml:62`) ; en local ce flag est déjà imposé par l'`ENTRYPOINT` de l'image (`deploy/service.Dockerfile:77`) | CONFIRMÉ |
| **Profils Spring actifs** | aucun service ne fixe `SPRING_PROFILES_ACTIVE`, sauf `config-server` (`native` en local, `prod` en production) et `payment-service` (`prod` en production). Tous les autres tournent sans profil | CONFIRMÉ |
| **Ports publiés** | 37 bindings `host:container` dans `docker-compose.yml`, dont `5432`, `6379`, `9092`, `9200`, `7474/7687`, `8761`, `8080` et tous les ports applicatifs. `docker-compose.production.yml` les supprime (`ports: !reset []`) sauf `expose: ["8083"]` pour la Gateway | CONFIRMÉ |
| **Port build vs port réel** | aucun écart : `deploy/service.Dockerfile:74` fait `ENV SERVER_PORT=${SERVICE_PORT}`, et toutes les configs lisent `${SERVER_PORT:<défaut>}`. Les deux ports codés en dur (`auth-service.properties:1` = 8082, `ticket-service/application.properties:3` = 8093) sont écrasés par la variable d'environnement, qui a une précédence supérieure. `ticket-service` reçoit `SERVER_PORT=8112`, donc **pas** de collision avec `discovery-service` (8093) | CONFIRMÉ |

---

## 4. Matrice des décalages service ↔ config centralisée ↔ Eureka (Phase 2)

### 4.0 Préalable : l'ordre de précédence effectif

Tous les services utilisent `spring.config.import=configserver:...` (pas de bootstrap legacy). L'ordre, du plus fort au plus faible, est donc :

```
variables d'environnement du conteneur
  > cloud-conf-yeyamo/<service>.properties
    > cloud-conf-yeyamo/application.properties
      > <module>/src/main/resources/application.properties (dans le jar)
```

C'est la clé de lecture de toute cette section : **beaucoup de valeurs manifestement fausses dans `cloud-conf-yeyamo` sont neutralisées par une variable d'environnement du compose** — elles restent des mines, pas des pannes actuelles. Les constats sont classés en conséquence.

### 4.1 Matrice

| ID | Service | Constat | fichier:ligne | Impact | Statut |
|---|---|---|---|---|---|
| **P-010** | **tous** | `eureka.client.service-url.defaultZone=${EUREKA_SERVER_URL}` **sans valeur par défaut**, alors que `EUREKA_SERVER_URL` n'est défini **dans aucun service de `docker-compose.yml`** | `cloud-conf-yeyamo/application.properties:13` | Neutralisé en local parce que chaque service reçoit `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` (env, précédence supérieure) ; la valeur non résoluble est donc masquée et jamais évaluée. Mais tout service qui perdrait cette variable échouerait au démarrage sur un placeholder non résolu. En production, `docker-compose.production.yml:70-72` définit les **trois** variantes (`EUREKA_CLIENT_SERVICEURL_DEFAULTZONE`, `EUREKA_SERVER`, `EUREKA_SERVER_URL`) : correct | CONFIRMÉ |
| **P-011** | auth, event, place | `eureka.client.service-url.defaultZone=http://localhost:8081/eureka/` **en dur** (mauvais hôte **et** mauvais port — Eureka écoute 8761) | `auth-service.properties:19`, `event-service.properties:4`, `place-service.properties:3` | Écrasé par l'env en local et en production. Mine : un déploiement sans `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` fait que ces 3 services **ne s'enregistrent jamais** → `lb://auth-service` introuvable → 503 sur tout le login | CONFIRMÉ |
| **P-012** | admin, analytics | même valeur en dur comme **défaut** : `${EUREKA_SERVER_URL:http://localhost:8081/eureka/}` | `admin-service.properties:4`, `analytics-service.properties:4` | idem P-011 | CONFIRMÉ |
| **P-013** | discovery, feed | défaut `${EUREKA_SERVER_URL:http://discovery-service:8761/eureka/}` — `discovery-service` est un service métier sur 8093, **pas** le registre | `discovery-service.properties:26`, `feed-service.properties:37` | idem P-011. Confusion de nommage historique (`discovery-service` ≠ service discovery) | CONFIRMÉ |
| **P-014** | 5 services | propriété **invalide** `eureka.client.register.with.eureka=true` (points au lieu de tirets) : ignorée silencieusement | `admin-service.properties:3`, `analytics-service.properties:3`, `auth-service.properties:2`, `event-service.properties:3`, `place-service.properties:2` | Nul (le défaut est déjà `true`), mais config morte qui donne une fausse assurance | CONFIRMÉ |
| **P-015** | tous | `eureka.instance.prefer-ip-address=true` global, **sans** `eureka.instance.ip-address`, `instance-id`, `spring.cloud.inetutils.ignored-interfaces` ni `preferred-networks` (0 occurrence dans le dépôt) | `cloud-conf-yeyamo/application.properties:15` | La Gateway est le seul service sur **deux** réseaux (`yeyamo-network` + `dokploy-network`, `docker-compose.production.yml:238`). `InetUtils` retient la première interface site-local non-loopback trouvée : **l'IP enregistrée est non déterministe**. Elle n'est pas utilisée pour joindre la Gateway (Traefik passe par `dokploy-network`), donc l'impact est limité à l'observabilité — mais tout futur appel `lb://api-gateway` serait aléatoire | PROBABLE |
| **P-016** | registry-service | **« client de lui-même » : écarté.** `register-with-eureka=false`, `fetch-registry=false`, et `prefer-ip-address=false` (le service-specific gagne sur `application.properties:15`) | `registry-service.properties:3-5` | Aucun. Le `defaultZone` auto-référent de la ligne 6 est inerte avec register/fetch à false | ÉCARTÉ |
| **P-017** | registry-service | **« saturé par BCrypt » : écarté.** La sécurité est `httpBasic` + `STATELESS` (donc ré-authentification à chaque requête), mais **aucun bean `PasswordEncoder` n'existe dans le contexte de registry-service** (seul `auth-service/security/SecurityConfig.java:64` en déclare un, dans un autre contexte). `UserDetailsServiceAutoConfiguration` préfixe alors `spring.security.user.password` avec `{noop}` : la comparaison est une égalité de chaînes, pas un BCrypt | `registry-service/SecurityConfig.java:14-21`, `registry-service.properties:7-8` | Aucun coût CPU d'authentification. Le registre reste limité par `-Xmx256m` + `ActiveProcessorCount=1`, pas par le hachage | ÉCARTÉ |
| **P-018** | registry-service | `yeyamo.security.enabled=false` du jar est **écrasé** par `yeyamo.security.enabled=true` du config-server | `registry-service/src/main/resources/application.properties:10` vs `cloud-conf-yeyamo/application.properties:28` | `HardeningAutoConfiguration` s'active quand même sur le registre : `SecurityHardeningFilter` (en-têtes, validation d'URI, **rate limiting 600/min par IP**) et `InternalServiceTokenFilter` s'intercalent devant `/eureka/**`. Charge réelle par client : ~4 heartbeats/min (`lease-renewal=15s`) + ~6 fetches/min (`registry-fetch-interval=10s`) = **~10 req/min par IP, loin des 600** → pas de blocage, mais une intention de configuration non respectée et un filtre inutile sur le chemin chaud | CONFIRMÉ |
| **P-019** | registry-service | `eureka.server.response-cache-update-interval-ms` et `use-read-only-response-cache` **non configurés** → défauts (30 s / activé). `eviction-interval-timer-in-ms=60000`, `enable-self-preservation=true` | `registry-service.properties:10-13` | Acceptable. Conséquence à connaître : une instance qui disparaît reste visible jusqu'à 30 s (cache) + 45 s (`lease-expiration`) + 60 s (éviction) ≈ **jusqu'à ~2 min de 503 via `lb://`** après un redéploiement | CONFIRMÉ |
| **P-020** | country-config-service | la variable d'env fournie est `EUREKA_SERVER` (pas `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE`), et c'est bien la forme attendue par sa config | `docker-compose.yml:258` + `country-config-service.properties:59` | Aucun — la chaîne est cohérente. Seule exception de nommage du parc, à harmoniser | ÉCARTÉ |
| **P-021** | api-gateway | conflit de timeouts config-client : le jar demande `request-connect-timeout=3000` / `read-timeout=5000`, `application.properties` partagé demande 10000/30000, le compose impose 30000/180000 par env | `api-gateway/src/main/resources/application.properties:6-7`, `cloud-conf-yeyamo/application.properties:5-6`, `docker-compose.yml:11-12` | L'env gagne (30 s / 180 s) : c'est l'intention documentée dans le compose (pic CPU au démarrage). Les deux autres valeurs sont mortes et trompeuses | CONFIRMÉ |
| **P-022** | 4 services | `spring.config.import=**optional:**configserver:...` | `commerce-service:2`, `graph-service:5`, `country-config-service:6`, `ticket-service:7` (tous `src/main/resources/application.properties`) | Si le config-server est injoignable, ces services **démarrent quand même**, sans `jwt.secret`, sans `defaultZone`, sans datasource centralisée → échecs tardifs et difficiles à diagnostiquer au lieu d'un fail-fast net. Les 29 autres services utilisent `fail-fast=true` sans `optional:` | CONFIRMÉ |
| **P-023** | api-gateway | endpoints actuator de diagnostic **non exposés** : `management.endpoints.web.exposure.include=health,info,metrics,prometheus` ne contient ni `gateway` ni `circuitbreakers` | `cloud-conf-yeyamo/application.properties:18` | `/actuator/gateway/routes` et `/actuator/circuitbreakers` sont inaccessibles **deux fois** : 401 d'abord (`SecurityConfig.java:64` → `anyRequest().authenticated()`, et `/actuator/**` n'est pas dans la liste permitAll de la ligne 53), puis 404 même avec un jeton valide. Explique exactement le 401 observé | CONFIRMÉ |
| **P-024** | auth, admin, analytics, event, place | `management.endpoint.health.show-details=always` écrase le `when-authorized` global | `auth-service.properties:102`, `admin-service.properties:42`, `analytics-service.properties:35`, `event-service.properties:41`, `place-service.properties:55` | `/actuator/health` **non authentifié** expose l'état et les détails de PostgreSQL, Redis, mail et disque. En local ces ports sont publiés sur l'hôte (`8082`, `8096`, `8097`, `8085`, `8084`) | CONFIRMÉ |
| **P-025** | tous | `/actuator/prometheus` exposé sur 28 services | `cloud-conf-yeyamo/application.properties:18` + overrides | En production les ports ne sont pas publiés (`ports: !reset []`), donc l'exposition reste interne. En local, accessible depuis l'hôte/LAN | CONFIRMÉ |
| **P-026** | discovery-service | `logging.level...infrastructure.ads=DEBUG` laissé actif | `discovery-service.properties:51` | Verbosité en production (le seul DEBUG/TRACE du parc ; `show-sql` est à `false` partout) | CONFIRMÉ |

---

## 5. Matrice Gateway ↔ services (Phase 3)

### 5.1 Correction de périmètre

Le contexte parlait de « 72 routes ». Les index vont de `routes[0]` à `routes[72]` **sans trou** : il y a donc **73 routes**. Réparties en 41 routes métier (0–40), 31 routes Swagger (41–71) et 1 route WebSocket (72, déclarée au milieu du fichier, `api-gateway.properties:201`).

Toutes les routes métier portent un filtre `CircuitBreaker(id, fallbackPath)`. **Aucune route n'utilise `StripPrefix`** ; les 31 routes docs utilisent `RewritePath`. Les chemins arrivent donc aux services tels quels, ce qui rend la comparaison avec les `@RequestMapping` directe.

### 5.2 Les 73 routes

Colonne « verdict » : `DECALAGE` = au moins un `Path=` du prédicat ne correspond à aucun endpoint du service cible (404 garanti).

| # | id | uri | order | predicates Path | filtres | profil prod | controleur temoin | verdict |
|---|----|-----|-------|-----------------|---------|-------------|-------------------|---------|
| 0 | `auth-service` | lb://auth-service | (0) | `/api/v1/auth/**` | CircuitBreaker(authService -> /fallback/auth-service) | core | AuthController.java:46 | OK |
| 1 | `event-service-place-events` | lb://event-service | (0) | `/api/v1/places/*/events` | CircuitBreaker(eventService -> /fallback/event-service) | experience | PlaceEventController.java:27 | OK |
| 2 | `event-service` | lb://event-service | -100 | `/api/v1/events/**` `/api/v1/admin/events/**` `/api/v1/admin/events` `/api/v1/events` | CircuitBreaker(eventService -> /fallback/event-service) | experience | EventController.java:49 | OK |
| 3 | `place-service` | lb://place-service | -100 | `/api/v1/places/**` `/api/v1/place-suggestions/**` `/api/v1/place-suggestions` `/api/v1/regions/**` `/api/v1/cities/**` `/api/v1/districts/**` `/api/v1/categories/**` `/api/v1/admin/places/**` `/api/v1/admin/places` `/api/v1/places` `/api/v1/regions` `/api/v1/cities` `/api/v1/districts` `/api/v1/categories` | CircuitBreaker(placeService -> /fallback/place-service) | discovery | PlaceController.java:50 | OK |
| 4 | `admin-service` | lb://admin-service | (0) | `/api/v1/admin/**` | CircuitBreaker(adminService -> /fallback/admin-service) | advanced | AdminUserController.java:34 | OK |
| 5 | `analytics-service` | lb://analytics-service | (0) | `/api/v1/analytics/**` | CircuitBreaker(analyticsService -> /fallback/analytics-service) | advanced | AnalyticsController.java:43 | OK |
| 6 | `user-service` | lb://user-service | (0) | `/api/v1/users/**` `/api/v1/users` | CircuitBreaker(userService -> /fallback/user-service) | core | SocialGraphController.java:53 | OK |
| 7 | `partner-service` | lb://partner-service | -100 | `/api/v1/partners/**` `/api/v1/admin/partners/**` `/api/v1/admin/partners` `/api/v1/partners` | CircuitBreaker(partnerService -> /fallback/partner-service) | experience | ArtisanController.java:2 | OK |
| 8 | `catalog-service` | lb://catalog-service | (0) | `/api/v1/catalog/assets/**` `/api/v1/catalog/regions/**` `/api/v1/catalog/cities/**` `/api/v1/catalog/categories/**` `/api/v1/collections/**` `/api/v1/catalog/assets` `/api/v1/collections` `/api/v1/catalog/regions` `/api/v1/catalog/cities` `/api/v1/catalog/categories` `/api/v1/admin/artwork-materials` `/api/v1/admin/artwork-techniques` | CircuitBreaker(catalogService -> /fallback/catalog-service) | discovery | CatalogAssetController.java:25 | DECALAGE: /api/v1/catalog/regions/**, /api/v1/catalog/cities/**, /api/v1/catalog/categories/**, /api/v1/catalog/regions, /api/v1/catalog/cities, /api/v1/catalog/categories |
| 9 | `ingestion-service` | lb://ingestion-service | (0) | `/api/v1/catalog/imports/**` `/api/v1/catalog/imports` | CircuitBreaker(ingestionService -> /fallback/ingestion-service) | advanced | IngestionController.java:9 | OK |
| 10 | `content-service` | lb://content-service | (0) | `/api/v1/posts/**` `/api/v1/stories/**` `/api/v1/posts` `/api/v1/stories` | CircuitBreaker(contentService -> /fallback/content-service) | social | PostController.java:8 | OK |
| 11 | `interaction-service` | lb://interaction-service | -100 | `/api/v1/interactions/**` `/api/v1/reviews/**` `/api/v1/reviews` `/api/v1/checkins/**` `/api/v1/saves/**` `/api/v1/admin/reviews/**` `/api/v1/admin/reviews` `/api/v1/admin/comments/**` `/api/v1/admin/comments` `/api/v1/checkins` `/api/v1/saves` | CircuitBreaker(interactionService -> /fallback/interaction-service) | social | GenericInteractionController.java:34 | OK |
| 12 | `feed-service` | lb://feed-service | (0) | `/api/v1/feed/**` `/api/v1/feed` `/api/v1/public/feed/**` `/api/v1/public/feed` | CircuitBreaker(feedService -> /fallback/feed-service) | social | FeedController.java:2 | OK |
| 13 | `discovery-service` | lb://discovery-service | -100 | `/api/v1/discovery/**` `/api/v1/maps/**` `/api/v1/admin/search/**` | CircuitBreaker(discoveryService -> /fallback/discovery-service) | discovery | DiscoveryController.java:25 | OK |
| 14 | `recommendation-service` | lb://recommendation-service | (0) | `/api/v1/recommendations/**` `/api/v1/recommendations` `/api/v1/explore/**` `/api/v1/explore` | CircuitBreaker(recommendationService -> /fallback/recommendation-service) | advanced | RecommendationController.java:21 | DECALAGE: /api/v1/explore |
| 15 | `gamification-service` | lb://gamification-service | -100 | `/api/v1/me/xp/**` `/api/v1/me/badges/**` `/api/v1/me/leaderboard/**` `/api/v1/me/passport/**` `/api/v1/me/streaks/**` `/api/v1/me/rewards/**` `/api/v1/admin/gamification/**` `/api/v1/me/xp` `/api/v1/me/badges` `/api/v1/me/leaderboard` `/api/v1/me/passport` `/api/v1/me/streaks` `/api/v1/me/rewards` | CircuitBreaker(gamificationService -> /fallback/gamification-service) | advanced | GamificationController.java:42 | OK |
| 16 | `mission-reward-service` | lb://mission-reward-service | (0) | `/api/v1/missions/**` `/api/v1/me/missions/**` `/api/v1/me/mission-rewards/**` `/api/v1/mission-management/**` `/api/v1/missions` `/api/v1/me/missions` `/api/v1/me/mission-rewards` | CircuitBreaker(missionRewardService -> /fallback/mission-reward-service) | advanced | MissionController.java:6 | OK |
| 17 | `referral-service` | lb://referral-service | (0) | `/api/v1/referrals/**` `/api/v1/me/referrals/**` | CircuitBreaker(referralService -> /fallback/referral-service) | advanced | ReferralController.java:3 | OK |
| 18 | `moderation-trust-service` | lb://moderation-trust-service | (0) | `/api/v1/trust/**` `/api/v1/moderation/**` `/api/v1/trust` | CircuitBreaker(moderationTrustService -> /fallback/moderation-trust-service) | advanced | TrustController.java:2 | OK |
| 19 | `media-service` | lb://media-service | (0) | `/api/v1/media/**` `/api/v1/media` | CircuitBreaker(mediaService -> /fallback/media-service) | discovery | MediaController.java:24 | OK |
| 20 | `notification-service` | lb://notification-service | -100 | `/api/v1/notifications/**` `/api/v1/admin/newsletters/**` `/api/v1/admin/notifications/**` `/api/v1/notifications` `/api/v1/admin/newsletters` `/api/v1/admin/notifications` | CircuitBreaker(notificationService -> /fallback/notification-service) | social | NotificationController.java:3 | OK |
| 21 | `booking-service` | lb://booking-service | (0) | `/api/v1/bookings/**` `/api/v1/activities/**` `/api/v1/activities` `/api/v1/booking-management/**` `/api/v1/bookings` | CircuitBreaker(bookingService -> /fallback/booking-service) | experience | BookingController.java:39 | OK |
| 22 | `payment-service` | lb://payment-service | (0) | `/api/v1/payments/**` `/api/webhook/payment` | CircuitBreaker(paymentService -> /fallback/payment-service) | experience | AdminPaymentController.java:3 | OK |
| 23 | `messaging-service` | lb://messaging-service | (0) | `/api/v1/messaging/**` | CircuitBreaker(messagingService -> /fallback/messaging-service) | social | MessagingController.java:5 | OK |
| 24 | `ticket-service` | lb://ticket-service | -200 | `/api/v1/tickets/**` `/api/v1/partners/*/tickets/**` `/api/v1/partner/tickets/**` `/api/v1/partner/tickets` `/api/v1/admin/events/*/tickets` `/api/v1/admin/events/*/participants` `/api/v1/admin/events/*/ticketing-stats` `/api/v1/tickets` | CircuitBreaker(ticketService -> /fallback/ticket-service) | experience | PublicTicketTypeController.java:18 | DECALAGE: /api/v1/partner/tickets |
| 25 | `campaign-service` | lb://campaign-service | -100 | `/api/v1/campaigns/**` `/api/v1/admin/campaigns/**` `/api/v1/campaigns` `/api/v1/admin/campaigns` | CircuitBreaker(campaignService -> /fallback/campaign-service) | advanced | CampaignController.java:28 | OK |
| 26 | `ads-delivery-service` | lb://ads-delivery-service | (0) | `/api/v1/ads/**` | CircuitBreaker(adsDeliveryService -> /fallback/ads-delivery-service) | advanced | AdDeliveryController.java:25 | OK |
| 27 | `commerce-service` | lb://commerce-service | (0) | `/api/v1/commerce/**` | CircuitBreaker(commerceService -> /fallback/commerce-service) | experience | AdminCommerceController.java:6 | OK |
| 28 | `auth-service-admin-platform-users` | lb://auth-service | -110 | `/api/v1/admin/platform-users/**` `/api/v1/admin/platform-users` | CircuitBreaker(authServiceAdminPlatformUsers -> /fallback/auth-service) | core | AdminPlatformUserController.java:45 | OK |
| 29 | `support-service` | lb://support-service | -100 | `/api/v1/admin/support/**` | CircuitBreaker(supportService -> /fallback/support-service) | advanced | SupportAdminController.java:8 | OK |
| 30 | `culture-service` | lb://culture-service | -120 | `/api/v1/culture/**` `/api/v1/admin/culture/**` | CircuitBreaker(cultureService -> /fallback/culture-service) | experience | CultureChallengeController.java:2 | OK |
| 31 | `graph-service` | lb://graph-service | -120 | `/api/v1/culture-graph/**` `/api/v1/admin/culture-graph/**` | CircuitBreaker(graphServiceCircuitBreaker -> /fallback/graph-service) | advanced | CultureGraphController.java:4 | OK |
| 32 | `catalog-artworks` | lb://catalog-service | -130 | `/api/v1/artworks/**` `/api/v1/artworks` `/api/v1/artwork-materials/**` `/api/v1/artwork-materials` `/api/v1/artwork-techniques/**` `/api/v1/artwork-techniques` | CircuitBreaker(catalogServiceArtworks -> /fallback/catalog-service) | discovery | ArtworkController.java:4 | OK |
| 33 | `catalog-artisan-artworks` | lb://catalog-service | -140 | `/api/v1/artisans/*/artworks` | CircuitBreaker(catalogServiceArtisanArtworks -> /fallback/catalog-service) | discovery | ArtworkController.java:9 | OK |
| 34 | `partner-artisans` | lb://partner-service | -130 | `/api/v1/artisans/**` `/api/v1/admin/artisans/**` `/api/v1/artisan-specialties/**` `/api/v1/partners/me/artisan-profile` `/api/v1/artisans` `/api/v1/artisan-specialties` | CircuitBreaker(partnerServiceArtisans -> /fallback/partner-service) | experience | ArtisanController.java:2 | OK |
| 35 | `commerce-artwork-orders` | lb://commerce-service | -130 | `/api/v1/artwork-orders/**` `/api/v1/artisan/orders/**` `/api/v1/artwork-orders` `/api/v1/artisan/orders` | CircuitBreaker(commerceServiceArtworkOrders -> /fallback/commerce-service) | experience | ArtworkCommerceController.java:75 | OK |
| 36 | `commerce-artwork-offers` | lb://commerce-service | -130 | `/api/v1/artwork-offers/**` `/api/v1/artwork-offers` | CircuitBreaker(commerceServiceArtworkOffers -> /fallback/commerce-service) | experience | ArtworkCommerceController.java:54 | OK |
| 37 | `culture-languages` | lb://culture-service | -130 | `/api/v1/languages/**` | CircuitBreaker(cultureServiceLanguages -> /fallback/culture-service) | experience | - | DECALAGE: /api/v1/languages/** |
| 38 | `culture-traditions` | lb://culture-service | -130 | `/api/v1/traditions/**` | CircuitBreaker(cultureServiceTraditions -> /fallback/culture-service) | experience | - | DECALAGE: /api/v1/traditions/** |
| 39 | `country-config-service` | lb://country-config-service | -150 | `/api/v1/countries/**` `/api/v1/administrative-areas/**` `/api/v1/localities/**` `/api/v1/admin/countries/**` `/api/v1/countries` `/api/v1/admin/countries` | CircuitBreaker(countryConfigService -> /fallback/country-config-service) | discovery | CountryController.java:27 | OK |
| 40 | `country-config-cities` | lb://country-config-service | -160 | `/api/v1/cities/*/localities` `/api/v1/cities/*/localities/**` | CircuitBreaker(countryConfigCities -> /fallback/country-config-service) | discovery | GeographyController.java:116 | OK |
| 41 | `auth-service-docs` | lb://auth-service | (0) | `/docs/auth/v3/api-docs` | RewritePath=/docs/auth/v3/api-docs,/v3/api-docs | core | - | DECALAGE: /docs/auth/v3/api-docs |
| 42 | `user-service-docs` | lb://user-service | (0) | `/docs/users/v3/api-docs` | RewritePath=/docs/users/v3/api-docs,/v3/api-docs | core | - | DECALAGE: /docs/users/v3/api-docs |
| 43 | `partner-service-docs` | lb://partner-service | (0) | `/docs/partners/v3/api-docs` | RewritePath=/docs/partners/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/partners/v3/api-docs |
| 44 | `place-service-docs` | lb://place-service | (0) | `/docs/places/v3/api-docs` | RewritePath=/docs/places/v3/api-docs,/v3/api-docs | discovery | - | DECALAGE: /docs/places/v3/api-docs |
| 45 | `event-service-docs` | lb://event-service | (0) | `/docs/events/v3/api-docs` | RewritePath=/docs/events/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/events/v3/api-docs |
| 46 | `catalog-service-docs` | lb://catalog-service | (0) | `/docs/catalog/v3/api-docs` | RewritePath=/docs/catalog/v3/api-docs,/v3/api-docs | discovery | - | DECALAGE: /docs/catalog/v3/api-docs |
| 47 | `content-service-docs` | lb://content-service | (0) | `/docs/content/v3/api-docs` | RewritePath=/docs/content/v3/api-docs,/v3/api-docs | social | - | DECALAGE: /docs/content/v3/api-docs |
| 48 | `interaction-service-docs` | lb://interaction-service | (0) | `/docs/interactions/v3/api-docs` | RewritePath=/docs/interactions/v3/api-docs,/v3/api-docs | social | - | DECALAGE: /docs/interactions/v3/api-docs |
| 49 | `feed-service-docs` | lb://feed-service | (0) | `/docs/feed/v3/api-docs` | RewritePath=/docs/feed/v3/api-docs,/v3/api-docs | social | - | DECALAGE: /docs/feed/v3/api-docs |
| 50 | `discovery-service-docs` | lb://discovery-service | (0) | `/docs/discovery/v3/api-docs` | RewritePath=/docs/discovery/v3/api-docs,/v3/api-docs | discovery | - | DECALAGE: /docs/discovery/v3/api-docs |
| 51 | `recommendation-service-docs` | lb://recommendation-service | (0) | `/docs/recommendations/v3/api-docs` | RewritePath=/docs/recommendations/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/recommendations/v3/api-docs |
| 52 | `booking-service-docs` | lb://booking-service | (0) | `/docs/bookings/v3/api-docs` | RewritePath=/docs/bookings/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/bookings/v3/api-docs |
| 53 | `payment-service-docs` | lb://payment-service | (0) | `/docs/payments/v3/api-docs` | RewritePath=/docs/payments/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/payments/v3/api-docs |
| 54 | `messaging-service-docs` | lb://messaging-service | (0) | `/docs/messaging/v3/api-docs` | RewritePath=/docs/messaging/v3/api-docs,/v3/api-docs | social | - | DECALAGE: /docs/messaging/v3/api-docs |
| 55 | `notification-service-docs` | lb://notification-service | (0) | `/docs/notifications/v3/api-docs` | RewritePath=/docs/notifications/v3/api-docs,/v3/api-docs | social | - | DECALAGE: /docs/notifications/v3/api-docs |
| 56 | `campaign-service-docs` | lb://campaign-service | (0) | `/docs/campaigns/v3/api-docs` | RewritePath=/docs/campaigns/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/campaigns/v3/api-docs |
| 57 | `ads-delivery-service-docs` | lb://ads-delivery-service | (0) | `/docs/ads/v3/api-docs` | RewritePath=/docs/ads/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/ads/v3/api-docs |
| 58 | `ticket-service-docs` | lb://ticket-service | (0) | `/docs/tickets/v3/api-docs` | RewritePath=/docs/tickets/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/tickets/v3/api-docs |
| 59 | `commerce-service-docs` | lb://commerce-service | (0) | `/docs/commerce/v3/api-docs` | RewritePath=/docs/commerce/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/commerce/v3/api-docs |
| 60 | `culture-service-docs` | lb://culture-service | (0) | `/docs/culture/v3/api-docs` | RewritePath=/docs/culture/v3/api-docs,/v3/api-docs | experience | - | DECALAGE: /docs/culture/v3/api-docs |
| 61 | `graph-service-docs` | lb://graph-service | (0) | `/docs/graph/v3/api-docs` | RewritePath=/docs/graph/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/graph/v3/api-docs |
| 62 | `gamification-service-docs` | lb://gamification-service | (0) | `/docs/gamification/v3/api-docs` | RewritePath=/docs/gamification/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/gamification/v3/api-docs |
| 63 | `mission-reward-service-docs` | lb://mission-reward-service | (0) | `/docs/missions/v3/api-docs` | RewritePath=/docs/missions/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/missions/v3/api-docs |
| 64 | `referral-service-docs` | lb://referral-service | (0) | `/docs/referrals/v3/api-docs` | RewritePath=/docs/referrals/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/referrals/v3/api-docs |
| 65 | `moderation-trust-service-docs` | lb://moderation-trust-service | (0) | `/docs/moderation/v3/api-docs` | RewritePath=/docs/moderation/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/moderation/v3/api-docs |
| 66 | `media-service-docs` | lb://media-service | (0) | `/docs/media/v3/api-docs` | RewritePath=/docs/media/v3/api-docs,/v3/api-docs | discovery | - | DECALAGE: /docs/media/v3/api-docs |
| 67 | `analytics-service-docs` | lb://analytics-service | (0) | `/docs/analytics/v3/api-docs` | RewritePath=/docs/analytics/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/analytics/v3/api-docs |
| 68 | `ingestion-service-docs` | lb://ingestion-service | (0) | `/docs/ingestion/v3/api-docs` | RewritePath=/docs/ingestion/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/ingestion/v3/api-docs |
| 69 | `admin-service-docs` | lb://admin-service | (0) | `/docs/admin/v3/api-docs` | RewritePath=/docs/admin/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/admin/v3/api-docs |
| 70 | `support-service-docs` | lb://support-service | (0) | `/docs/support/v3/api-docs` | RewritePath=/docs/support/v3/api-docs,/v3/api-docs | advanced | - | DECALAGE: /docs/support/v3/api-docs |
| 71 | `country-config-service-docs` | lb://country-config-service | (0) | `/docs/country-config/v3/api-docs` | RewritePath=/docs/country-config/v3/api-docs,/v3/api-docs | discovery | - | DECALAGE: /docs/country-config/v3/api-docs |
| 72 | `messaging-service-websocket` | lb:ws://messaging-service | (0) | `/ws/messaging` | (aucun) | social | - | DECALAGE: /ws/messaging |

#### Faux positifs du tableau à écarter

- **Routes 41–71 (`/docs/.../v3/api-docs`)** : `DECALAGE` attendu — la cible est l'endpoint `springdoc` généré, pas un `@RequestMapping`. Elles sont fonctionnelles par construction (mais mortes en production, voir P-036).
- **Route 72 (`/ws/messaging`)** : la cible est un endpoint STOMP, `messaging-service/.../websocket/WebSocketConfig.java:31` → `registry.addEndpoint("/ws/messaging")`. Elle existe. Voir P-035 pour le vrai problème.
- **Route 8**, pour `/api/v1/catalog/{regions,cities,categories}` : le contrôleur utilise un gabarit regex, `catalog-service/.../CatalogReferenceController.java:23` → `@RequestMapping("/api/v1/catalog/{kind:regions|cities|categories}")`. Couvert.

### 5.3 Décalages réels : routes garanties en 404

| ID | Route | Chemin Gateway | Service cible | Constat | Statut |
|---|---|---|---|---|---|
| **P-030** | 37 `culture-languages` | `/api/v1/languages/**` | culture-service | **Aucun contrôleur.** Les leçons de langue sont exposées sous `/api/v1/culture/languages` (`PublicCultureController.java:6`), déjà couvert par la route 30. La route 37 est morte | CONFIRMÉ |
| **P-031** | 38 `culture-traditions` | `/api/v1/traditions/**` | culture-service | **Aucun contrôleur, et le mot « tradition » n'existe nulle part dans culture-service.** Route morte | CONFIRMÉ |
| **P-032** | 14 | `/api/v1/explore` (exact) | recommendation-service | Seul `/api/v1/explore/adventure-plans` existe (`AdventurePlanController.java:44-79`). `GET /api/v1/explore` → 404 | CONFIRMÉ |
| **P-033** | 24 | `/api/v1/partner/tickets` (exact) | ticket-service | Le contrôleur `presentation/controller/PartnerTicketController.java:29` a la base `/api/v1/partner/tickets` mais aucune méthode sur la racine ; seuls les sous-chemins (`/configurations`, …) répondent. 404 sur l'exact | CONFIRMÉ |
| **P-034** | 24 | `/api/v1/partners/*/tickets/**` | ticket-service | `interfaces/rest/PartnerTicketController.java:3` déclare `/api/v1/partners/{partnerId}/tickets` mais sans méthode exposée détectée sous ce préfixe. À confirmer au démarrage | PROBABLE |
| **P-035** | 72 | `/ws/messaging` avec `uri=lb:ws://messaging-service` | messaging-service | Le schéma `lb:ws://` relève de **Spring Cloud Gateway réactif**. Cette Gateway est `spring-cloud-starter-gateway-server-**webmvc**` (`api-gateway/pom.xml:100`), variante servlet/Tomcat, qui n'embarque pas de filtre de proxy WebSocket. Le handshake STOMP ne devrait pas aboutir | PROBABLE |
| **P-036** | 41–71 | les 31 routes `/docs/**` | tous | `docker-compose.production.yml:92-93` fixe `SPRINGDOC_API_DOCS_ENABLED=false` et `SPRINGDOC_SWAGGER_UI_ENABLED=false` **pour tous les services** → les 31 routes et les 32 entrées `springdoc.swagger-ui.urls[*]` renvoient 404 en production | CONFIRMÉ |

### 5.4 Conflits d'ordre : endpoints routés vers le mauvais service

Rappel du modèle : dans Spring Cloud Gateway, **l'ordre le plus petit gagne**, et à ordre égal c'est l'ordre de déclaration (donc l'index) qui tranche.

| ID | Endpoint réel | Déclaré dans | Route gagnante | Route voulue | Conséquence | Statut |
|---|---|---|---|---|---|---|
| **P-040** | `GET /api/v1/places/{placeId}/events` | `event-service/.../PlaceEventController.java:27` | **route 3** `place-service`, `/api/v1/places/**`, **order −100** | route 1 `event-service-place-events`, `/api/v1/places/*/events`, **order non défini (= 0)** | La route 1 a été créée spécialement pour ce cas et elle est **totalement masquée**. place-service ne connaît pas ce chemin → **404** sur les événements d'un lieu | CONFIRMÉ |
| **P-041** | `GET /api/v1/admin/place-suggestions`, `PATCH .../{id}/approve`, `PATCH .../{id}/reject` | `place-service/.../AdminPlaceSuggestionController.java:31,37,43` | **route 4** `admin-service`, `/api/v1/admin/**`, order 0 | place-service | La route 3 liste `/api/v1/place-suggestions/**` mais **pas** `/api/v1/admin/place-suggestions/**`. La modération des suggestions de lieux part vers admin-service → **404** | CONFIRMÉ |
| **P-042** | `POST /api/v1/admin/artwork-materials`, `POST /api/v1/admin/artwork-techniques` | `catalog-service/.../ArtworkReferenceController.java:7,8` | **route 4** (index 4, order 0) | route 8 `catalog-service` (index 8, order 0) — même ordre, index plus grand | Égalité d'ordre tranchée par l'index : admin-service gagne → **404**. La route 32 couvre bien `/api/v1/artwork-materials` (sans `/admin`), mais pas la variante admin | PROBABLE |
| **P-043** | `GET /api/v1/cities/{id}` | `country-config-service/.../GeographyController.java:106` | **route 3** `place-service`, `/api/v1/cities/**`, order −100 | country-config-service (route 40, order −160, ne couvre que `/api/v1/cities/*/localities`) | Deux services exposent `/api/v1/cities/{id}` avec des modèles différents ; c'est place-service qui répond. Ambiguïté fonctionnelle à arbitrer | CONFIRMÉ |
| **P-044** | `GET /api/v1/countries`, `/{code}`, `/{code}/administrative-areas`, `/{code}/languages` | `place-service/.../CountryController.java:23,29,35,41` | **route 39** `country-config-service`, order −150 | country-config-service (voulu) | Code mort : 4 endpoints de place-service sont définitivement injoignables. Souhaitable (country-config est la source de vérité) mais source de confusion et de divergence de données | CONFIRMÉ |
| **P-045** | — | `api-gateway.properties:207` **et** `:209` | — | — | `routes[24].order` est **déclaré deux fois** (`-10` puis `-200`). Dans un `.properties` la dernière occurrence gagne (`-200`), donc le comportement voulu est bien obtenu, mais la ligne 207 est un piège d'édition | CONFIRMÉ |

Les ~90 autres chevauchements `/api/v1/admin/<domaine>/**` (order −100 à −200) face à `/api/v1/admin/**` (order 0) sont **correctement arbitrés** : la route spécifique gagne. Aucune autre égalité d'ordre inter-services que P-042.

### 5.5 Endpoints orphelins (aucune route Gateway)

| ID | Endpoint | fichier:ligne | Nature | Statut |
|---|---|---|---|---|
| **P-050** | `GET /api/v1/public/search` | `discovery-service/.../PublicSearchController.java:28` | **Non routé alors qu'il est explicitement autorisé sans jeton** par la Gateway (`api-gateway/.../SecurityConfig.java:86`). La route 13 ne couvre que `/api/v1/discovery/**`, `/api/v1/maps/**`, `/api/v1/admin/search/**`. La recherche publique mobile est donc en **404** | CONFIRMÉ |
| P-051 | `GET /internal/users/inactive` | `user-service/.../InternalUserActivityController.java:13` | Volontairement non routé (service-à-service) | ÉCARTÉ |
| P-051 | `GET /internal/posts/{postId}/owner` | `content-service/.../InternalPostController.java:15` | idem | ÉCARTÉ |
| P-051 | `GET /internal/partners/{partnerId}/user-id` + 2 autres | `partner-service/.../PartnerInternalController.java:38,62,77` | idem | ÉCARTÉ |
| P-051 | `GET /internal/review-eligibility/...` | `event-service/.../InternalEventReviewEligibilityController.java:34`, `booking-service/.../InternalBookingEligibilityController.java:31` | idem | ÉCARTÉ |
| **P-052** | `POST /service/v1/media/culture/validate` | `media-service/.../InternalCultureMediaController.java:26` | Endpoint interne qui **n'utilise pas le préfixe `/internal/`** : `InternalServiceTokenFilter` ne filtre que `/internal/` et `/internal` (`InternalServiceTokenFilter.java:32-33`). Il n'est donc **protégé par aucun jeton interne**. Il n'est pas routé par la Gateway, donc l'exposition reste intra-réseau — mais en local le port 8101 est publié sur l'hôte | CONFIRMÉ |
| **P-053** | `/api/v1/messages/**` | *inexistant* | Le contexte mentionne une « inbox messages » côté mobile. Il n'existe **ni route ni contrôleur** pour `/api/v1/messages`. L'inbox réelle est `GET /api/v1/messaging/conversations` (`MessagingController`, route 23). Si le client appelle `/api/v1/messages/inbox`, c'est un 404 Gateway | À VÉRIFIER (code mobile hors dépôt) |

### 5.6 Routes vers des services hors périmètre

9 routes métier visent des services en profil **`advanced`**, donc normalement arrêtés : 4 (`admin-service`), 5 (`analytics-service`), 9 (`ingestion-service`), 14 (`recommendation-service`), 15 (`gamification-service`), 16 (`mission-reward-service`), 17 (`referral-service`), 18 (`moderation-trust-service`), 25 (`campaign-service`), 26 (`ads-delivery-service`), 29 (`support-service`), 31 (`graph-service`).

**Conséquence directe sur le parcours admin (P-060)** : la route 4 `/api/v1/admin/**` pointe vers `admin-service`, en profil `advanced`. Si `advanced` n'est pas activé, **tout `/api/v1/admin/**` non capté par une route plus spécifique renvoie 503** (`/fallback/admin-service`). Les sous-domaines admin couverts par des routes spécifiques (events, places, partners, countries, platform-users, campaigns, reviews, comments, newsletters, notifications, search, culture, gamification, support) restent disponibles **si leur propre service tourne**.

### 5.7 Sécurité des routes publiques

Liste `permitAll` de la Gateway : `api-gateway/.../SecurityConfig.java:34-43` (9 chemins auth exacts) et `:69-111` (prédicat `isPublicMobileRequest`).

| ID | Constat | fichier:ligne | Statut |
|---|---|---|---|
| **P-061** | Le `JwtDecoder` de la Gateway (`SecurityConfig.java:115`, HMAC nu, sans validation d'émetteur) est **remplacé au démarrage** par `StrictJwtDecoders.create(...)` via un `BeanPostProcessor` du starter | `security-hardening-starter/.../HardeningAutoConfiguration.java:24-41` | CONFIRMÉ |
| **P-062** | La validation stricte impose `iss` **et** `aud` **et** `sub` non vide **et** `JwtAccountEligibilityValidator`, avec `jwt.issuer=yeyamo-auth` / `jwt.audience=yeyamo-api` par défaut. auth-service émet avec les mêmes valeurs (`auth-service.properties:34-35`) : **cohérent** | `StrictJwtDecoders.java:74-88` | ÉCARTÉ |
| **P-063** | `/docs/**`, `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html` exigent `hasAnyRole("ADMIN","SUPER_ADMIN","SUPPORT")`. Un navigateur n'envoie pas de `Bearer` sur les sous-ressources : **Swagger UI est inutilisable en pratique**. Aggravé par le CSP `default-src 'none'` appliqué aux chemins `/docs/**` (`SecurityHardeningFilter.java:110-114` ne reconnaît comme « documentation » que `/swagger-ui` et `/v3/api-docs`) | `api-gateway/.../SecurityConfig.java:54-56` | CONFIRMÉ |
| **P-064** | `/api/v1/admin/campaigns/**` n'exige que `authenticated()`, alors que la règle suivante impose `ADMIN/SUPER_ADMIN/MODERATOR` à `/api/v1/admin/**`. Comme la règle la plus spécifique est évaluée d'abord, **tout utilisateur connecté (y compris un simple compte mobile) accède aux campagnes admin** | `api-gateway/.../SecurityConfig.java:58` | CONFIRMÉ |
| **P-065** | country-config-service : le `publicCountryReadFilterChain` (`@Order(1)`) est bien **limité** par `securityMatcher("/api/v1/countries", "/api/v1/countries/**")`, et n'autorise que `GET`. La crainte d'un `permitAll` global sur tous les GET est **écartée**. En revanche cette chaîne n'a pas d'`oauth2ResourceServer`, ce qui est volontaire et documenté (un `Authorization` expiré ne doit pas casser un GET public) | `country-config-service/config/SecurityConfig.java:46-60` | ÉCARTÉ |
| **P-066** | Chaque service revalide bien le JWT : `oauth2ResourceServer().jwt()` présent dans user, content, feed, messaging, country-config, etc., avec un `JwtDecoder` HMAC sur `jwt.secret` **partagé par tous les services**. Source de clés = secret symétrique unique, **pas** un JWK set. Compromission d'un service = capacité d'émettre des jetons valides pour tout le parc | `cloud-conf-yeyamo/application.properties:52` | CONFIRMÉ |
| **P-067** | `/auth/realms/**` : **aucune route Gateway, aucun contrôleur, aucun Keycloak dans le dépôt.** Le chemin de `JWT_JWK_SET_URI` est purement fictif | `docker-compose.yml:267` ; recherche exhaustive de `realms` dans `cloud-conf-yeyamo/` et `*/src/main/java` : 0 résultat | CONFIRMÉ |

### 5.8 CORS, rate limiting, en-têtes, tailles

| ID | Constat | fichier:ligne | Statut |
|---|---|---|---|
| **P-001** | **Rate limiting attaché à l'IP du proxy.** `RedisRateLimitFilter.clientHash()` et `SecurityHardeningFilter.clientFingerprint()` hachent `request.getRemoteAddr()`. Aucun service ne définit `server.forward-headers-strategy` (0 occurrence hors `config-server/application-prod.properties:14`), donc `getRemoteAddr()` **est l'IP de Traefik/Dokploy côté Gateway, et l'IP de la Gateway côté services**. Budgets partagés par toute la flotte : Gateway 120 req/min (`security.rate-limit.requests`) et **20 req/min sur `/api/v1/auth/`** ; auth-service 20/min + **burst 5** (`yeyamo.security.authentication-*`) | `RedisRateLimitFilter.java:183-191`, `SecurityHardeningFilter.java:153-161`, `api-gateway.properties:19-20`, `cloud-conf-yeyamo/application.properties:38-39` | CONFIRMÉ |
| **P-002a** | **CORS fail-closed non configuré en local.** `SecurityHardeningFilter.java:51-54` : si un en-tête `Origin` est présent et absent de `yeyamo.security.allowed-origins`, la requête est rejetée en **403 ORIGIN_NOT_ALLOWED**, *avant* toute logique applicative. Or `yeyamo.security.allowed-origins=${CORS_ALLOWED_ORIGINS:}` et `CORS_ALLOWED_ORIGINS` **n'apparaît dans aucun service de `docker-compose.yml`** → liste vide → tout appel navigateur (admin web) est bloqué sur **tous** les services, Gateway incluse. `docker-compose.production.yml:91` l'impose (`:?... is required`) : production saine | `cloud-conf-yeyamo/application.properties:29`, `SecurityHardeningFilter.java:139-141` | CONFIRMÉ |
| **P-002b** | **Jeton interne fail-closed non configuré en local.** `InternalServiceTokenFilter.isValidToken()` renvoie `false` si le jeton configuré est vide → **401 sur tous les `/internal/**`**. `INTERNAL_SERVICE_TOKEN` est absent de `docker-compose.yml`. `ContentOwnerClient.java:17` lève même `IllegalStateException("INTERNAL_SERVICE_TOKEN_REQUIRED")` avant l'appel. Production : imposé (`docker-compose.production.yml:90`) | `cloud-conf-yeyamo/application.properties:41`, `InternalServiceTokenFilter.java:95-101` | CONFIRMÉ |
| **P-068** | **Double rate limiting au même ordre sur la Gateway.** `RedisRateLimitFilter` (`@Order(HIGHEST_PRECEDENCE+10)`) et `SecurityHardeningFilter` (`FilterRegistrationBean.setOrder(HIGHEST_PRECEDENCE+10)`) ont **le même ordre** : leur ordre relatif est indéfini, et deux compteurs indépendants s'appliquent (120/min Redis + 600/min en mémoire). Les en-têtes `X-RateLimit-*` peuvent donc ne pas refléter le compteur qui a réellement rejeté | `RedisRateLimitFilter.java:29`, `HardeningAutoConfiguration.java:53` | CONFIRMÉ |
| **P-069** | **Redis fail-closed sur la Gateway.** `security.rate-limit.fail-open=false` par défaut : si Redis répond en plus de `spring.data.redis.timeout=1500ms`, `DataAccessException` → `sendError(503)` pour **toutes** les requêtes, login compris. Redis devient un point de défaillance unique de l'edge | `api-gateway.properties:18`, `RedisRateLimitFilter.java:110-117` | CONFIRMÉ |
| **P-070** | **CORS Gateway vide par défaut.** `corsConfigurationSource` met `setAllowedOriginPatterns(List.of())` si `security.cors.allowed-origins` est vide, avec `setAllowCredentials(true)`. Donc : aucune origine autorisée en local ; et si la valeur devenait `*`, la combinaison `allowedOriginPatterns("*")` + `allowCredentials(true)` serait permissive à l'extrême | `api-gateway/.../SecurityConfig.java:166-181` | CONFIRMÉ |
| **P-071** | Propriétés `yeyamo.security.requests-per-minute=300` / `burst-capacity=60` définies spécifiquement pour la Gateway **mais jamais lues** par elle : c'est `HardeningProperties` du starter qui les lit, avec l'override du service — ici 300/60 au lieu de 600/120. Deux systèmes de limites coexistent sous deux préfixes (`security.rate-limit.*` et `yeyamo.security.*`) | `api-gateway.properties:14-15` vs `cloud-conf-yeyamo/application.properties:36-37` | CONFIRMÉ |
| **P-072** | `X-Correlation-ID` : propagé correctement. `CorrelationIdFilter` (ordre `HIGHEST_PRECEDENCE`) normalise et **réinjecte** l'en-tête dans la requête via un `HttpServletRequestWrapper`, donc il traverse le proxy. `Authorization` est transmis tel quel (aucun filtre de suppression) | `CorrelationIdFilter.java:33-49` | ÉCARTÉ |
| **P-073** | **Taille des uploads vs timeout.** media-service accepte `max-file-size=100MB`, mais le `readTimeout` global du client proxy est de **4,5 s** et le TimeLimiter de 5 s, sans exception par route. Un upload de plusieurs Mo sur réseau mobile dépasse mécaniquement ce budget → `503 SERVICE_UNAVAILABLE` (`reason=UPSTREAM_READ_TIMEOUT`). Aucune limite de taille n'est par ailleurs imposée côté Gateway | `cloud-conf-yeyamo/media-service.properties:46-47`, `GatewayHttpClientProperties.java:189` | CONFIRMÉ |

### 5.9 Circuit breakers et TimeLimiter

**Toutes** les configurations Resilience4j du parc tiennent en 5 lignes (`api-gateway.properties:665-669`) : `circuitbreaker.configs.default` (fenêtre 20, minimum 10 appels, seuil 50 %, open 15 s) et `timelimiter.configs.default.timeout-duration=5s`.

| ID | Constat | Statut |
|---|---|---|
| **P-080** | **Aucun `resilience4j.circuitbreaker.instances.*` ni `timelimiter.instances.*`.** Les 40 identifiants (`authService`, `countryConfigService`, `mediaService`, …) partagent donc **une seule** configuration `default`. Impossible de donner au login un budget différent d'un appel à `/api/v1/ads` | CONFIRMÉ |
| **P-004a** | **Ordre des timeouts violé dans le pire cas.** `connectionRequestTimeout=1s` + `connectTimeout=2s` + `readTimeout=4,5s` = **7,5 s**, alors que le TimeLimiter coupe à **5 s**. La règle que le correctif en cours documente lui-même (`GatewayHttpClientProperties.java:184-187` : le read timeout doit rester strictement sous le budget du TimeLimiter) n'est respectée **que** si la connexion est obtenue instantanément et déjà établie. Dès qu'il y a attente de bail ou connexion TCP neuve, le TimeLimiter gagne la course, annule le worker, et la connexion louée est orpheline — exactement le mécanisme de fuite que le correctif visait | CONFIRMÉ |
| **P-004b** | Écart possible entre la valeur du dépôt (5 s) et la valeur servie (3 s rapportée). Si le serveur sert 3 s, alors `readTimeout=4,5s` est **supérieur** au TimeLimiter et la fuite se produit à chaque appel lent. Non démontrable hors serveur : le config-server de production lit la **branche git distante `daryl`**, pas ce checkout | À VÉRIFIER (§12, C-03) |
| **P-081** | `fallbackPath` : **tous valides.** `FallbackController` expose un unique `@RequestMapping("/fallback/{service}")` (`FallbackController.java:87`) qui capte les 40 valeurs utilisées. Aucun fallback manquant | ÉCARTÉ |
| **P-082** | `FallbackController` renvoie **503 pour tout** (`FallbackController.java:116`) : pas de distinction 502 (upstream en erreur) / 504 (timeout) / 503 (circuit ouvert). La cause est toutefois exposée dans l'en-tête `X-Gateway-Fallback-Reason` et le champ `reason` (7 valeurs, dont `CONNECTION_POOL_EXHAUSTED` et `TIME_LIMITER_TIMEOUT`) — bon niveau de diagnostic, mauvais code HTTP pour un client qui voudrait distinguer « réessayable » de « définitif » | CONFIRMÉ |
| **P-083** | `spring.cloud.circuitbreaker.resilience4j.disable-threadpool` n'est défini nulle part. Le TimeLimiter est donc actif avec exécution sur un pool séparé, ce que confirme l'existence du motif `TIME_LIMITER_TIMEOUT` dans l'énumération du fallback | PROBABLE |
| **P-022b** | `yeyamo.gateway.httpclient.*` **n'est présent ni dans `api-gateway.properties` ni dans `application.properties`**. Les valeurs du correctif ne sont donc modifiables qu'en recompilant la Gateway — alors que c'est précisément le réglage qu'il faudra ajuster sous charge | CONFIRMÉ |

### 5.10 Appels inter-services

| ID | Appel | fichier:ligne | Timeout | Découverte | Constat | Statut |
|---|---|---|---|---|---|---|
| **P-090** | feed → user (`/api/v1/users/social/following/content-author-ids`) | `feed-service/.../UserServiceFollowingAuthorClient.java:23` | **aucun** (`RestClient.builder()` nu → lecture infinie) | URL en dur `${yeyamo.user-service.base-url:http://localhost:8086}` | Sur le chemin `GET /api/v1/feed?audience=FOLLOWING`. Si user-service ralentit, feed-service bloque indéfiniment ; c'est le TimeLimiter de la Gateway qui coupe à 5 s → thread et connexion orphelins **des deux côtés**. Défaut par ailleurs `localhost:8086`, inopérant en conteneur (corrigé par `feed-service.properties:53`) | CONFIRMÉ |
| **P-091** | notification → content (`/internal/posts/{id}/owner`) | `notification-service/.../ContentOwnerClient.java:13-16` | **aucun** | URL en dur, défaut `http://content-service:**8080**` | **Mauvais port** : content-service écoute **8090**. Corrigé par `notification-service.properties:50`… qui contient **la même erreur** (`http://content-service:8080`) | CONFIRMÉ |
| **P-092** | notification → user | `cloud-conf-yeyamo/notification-service.properties:51` | — | `http://user-service:**8080**` | **Mauvais port** : user-service écoute **8086** | CONFIRMÉ |
| **P-093** | feed → ads, discovery → ads | `feed-service.properties:48`, `discovery-service.properties:36` | — | `http://ads-delivery-service:**8080**` | **Mauvais port** (ads écoute 8111) **et** service en profil `advanced` qui ne doit pas tourner. Atténué par `yeyamo.ads.enabled=false` par défaut (`feed-service.properties:42`) | CONFIRMÉ |
| **P-094** | admin → analytics | `admin-service.properties:48` | — | `http://**localhost**:8097` | `localhost` dans un conteneur ne joint rien | CONFIRMÉ |
| **P-095** | place → catalog (lien de dépréciation) | `place-service.properties:46` | — | `http://**localhost**:8088/api/v1/catalog/assets` | idem | CONFIRMÉ |
| **P-096** | tous → country-config | `shared-lib/.../CountryConfigClient.java:40-56` | **2 s** connect + 2 s read, circuit breaker, cache 60 s | URL en dur `http://country-config-service:8117` (port correct) | **Seul client inter-services correctement durci.** À prendre comme modèle | ÉCARTÉ |
| **P-097** | — | — | — | — | **Aucun appel inter-services n'utilise `lb://` ni `@LoadBalanced`.** Eureka ne sert donc **qu'à la Gateway** ; toute la communication service-à-service passe par des noms DNS Docker codés en dur. Conséquence : aucun équilibrage, aucun retrait d'instance malsaine, et 4 URL erronées (P-091 à P-095) qu'Eureka aurait rendues impossibles | CONFIRMÉ |

---

## 6. Authentification, pays et flux critiques (Phase 4)

### 6.1 `POST /api/v1/auth/login`

**DTO** — `auth-service/.../dto/LoginRequest.java` : record à 3 champs.

| Champ | Validation |
|---|---|
| `identifier` | `@NotBlank @Size(max = 254)` — email **ou** téléphone (résolution par essais successifs) |
| `password` | `@NotBlank @Size(min = 8, max = 128)` |
| `turnstileToken` | `@Size(max = 4096)`, optionnel |

**Chemin complet** (`auth-service/.../service/AuthService.java`, méthode `login`) :

| # | Étape | Appel externe | Timeout configuré | Coût pire cas |
|---|---|---|---|---|
| 1 | `antiBotVerifier.verify(turnstileToken, LOGIN, null)` | HTTP Cloudflare Turnstile | `security.turnstile.timeout=5s` appliqué **à la fois** en connect et en read (`TurnstileHttpConfiguration.java:17-19`) | **10 s** si activé ; **0** par défaut (`security.turnstile.enabled=false`, `auth-service.properties:73`) |
| 2 | `loginAttemptService.assertAllowed(identifier)` → `redisTemplate.hasKey(lockKey)` | Redis | `spring.data.redis.timeout=2000ms` (`auth-service.properties:26`) | **2 s**. Aucun fail-open : une `RedisConnectionFailureException` remonte en 500 |
| 3 | `userRepository.findByEmail(...)` puis `.or(findByPhone(...))` | PostgreSQL | `hikari.connection-timeout` par défaut (30 s), pool **5** (`SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE: 5`) | 1 à 2 requêtes + attente de connexion |
| 4 | *(statut `INACTIVE` uniquement)* `passwordEncoder.matches(...)` | CPU | — | **1er BCrypt(12)** |
| 5 | `authenticationManager.authenticate(...)` → `CustomUserDetailsService` + `BCryptPasswordEncoder(12)` | PostgreSQL + CPU | — | 1 requête + **BCrypt(12)** |
| 6 | `loginAttemptService.succeeded(identifier)` | Redis | 2 s | **2 s** |
| 7 | `userRepository.save(user)` (`lastLoginAt`) | PostgreSQL | — | 1 écriture |
| 8 | `tokensFor(user)` → signature JWT + persistance du refresh token | PostgreSQL | — | 1 écriture |

**Budget cumulé vs plafonds** (`auth-service/security/SecurityConfig.java:64` → `new BCryptPasswordEncoder(12)`) :

- BCrypt coût 12 = 4096 itérations, soit **4× le coût 10**. Sur un conteneur `-Xmx256m` avec `-XX:ActiveProcessorCount=1` et `UseSerialGC`, compter de l'ordre de **0,3 à 1 s par vérification**, et surtout **sérialisées** : 1 seul cœur logique. Un pic de 10 logins concurrents ⇒ ~3 à 10 s pour le dernier servi.
- Plafonds en aval : `readTimeout` HttpClient5 **4,5 s**, TimeLimiter Resilience4j **5 s**, limite client mobile **15 s**.
- **Sans Turnstile** : 2 s (Redis) + 2 s (Redis) + BCrypt + 5 requêtes SQL ⇒ le chemin nominal tient, mais **tout ralentissement de Redis ou toute concurrence sur BCrypt fait franchir les 4,5 s** et le client reçoit un **503 `SERVICE_UNAVAILABLE`** sur un login par ailleurs valide.
- **Avec Turnstile activé** : 10 s de Turnstile seuls ⇒ **dépassement garanti** des 4,5 s/5 s. Activer `TURNSTILE_ENABLED=true` en l'état revient à casser le login.

**Et surtout** : avant même d'atteindre ce code, la requête traverse deux limiteurs calés sur l'IP du proxy (P-001) — **20 req/min à la Gateway et 20 req/min + burst 5 sur auth-service, pour l'ensemble des utilisateurs**. C'est le plafond effectif du login en production.

### 6.2 `GET /api/v1/countries`

| Aspect | Constat |
|---|---|
| Contrôleur | `country-config-service/.../controller/CountryController.java:17` (base `/api/v1/countries`), méthode racine ligne 27 |
| Route Gateway | `routes[39]`, `order=-150`, `lb://country-config-service`, CB `countryConfigService` → `/fallback/country-config-service` |
| Sécurité Gateway | public : `api-gateway/.../SecurityConfig.java:98` → `path.matches("^/api/v1/countries(?:/.*)?$")` en GET |
| Sécurité service | chaîne dédiée `@Order(1)` avec `securityMatcher("/api/v1/countries", "/api/v1/countries/**")` et `GET → permitAll`, **sans** `oauth2ResourceServer` : un `Authorization` expiré ne peut pas faire échouer le GET public (`config/SecurityConfig.java:46-60`). Bien conçu |
| Cache | `management.endpoints...include=...,caches` (`country-config-service.properties:66`) atteste d'un cache applicatif ; côté appelants, `CountryConfigClient` ajoute un cache local de 60 s |
| Source de données | PostgreSQL `yeyamo_country_config` + Flyway (`ddl-auto=validate`, `flyway.enabled=true`) |
| **Pourquoi la 1re requête est lente** | (a) `start_period: 90s` sur le healthcheck, (b) Hikari `minimum-idle=2` ⇒ ouverture de connexion à froid, (c) premier chargement de cache, (d) `registry-fetch-interval=10s` : la Gateway peut ne pas encore connaître l'instance ⇒ 503 puis succès, (e) après redéploiement, jusqu'à ~2 min de cache de registre obsolète (P-019) |
| **Risque bloquant** | country-config-service est en profil **`discovery`**, pas `core` (P-005). Et `JWT_JWK_SET_URI` casse toutes ses requêtes authentifiées (P-003) — le GET public, lui, reste fonctionnel puisque la chaîne `@Order(1)` ne décode aucun jeton |

### 6.3 `/users/me`, `/posts/me`, `/stories`, inbox messages

| Appel mobile | Route | Service / contrôleur | Sécurité | Si jeton invalide |
|---|---|---|---|---|
| `GET /api/v1/auth/me` | 0 | `auth-service/.../AuthController.java` | Gateway : `anyRequest().authenticated()` | **401** (`oauth2ResourceServer`) |
| `GET /api/v1/users/me` | 6 | `user-service/.../UserProfileController.java` (base `/api/v1/users`) | authentifié des deux côtés | **401** |
| `GET /api/v1/posts/me`, `/posts/me/{id}` | 10 | `content-service/.../PostController.java` | `requestMatchers("/api/v1/posts/**").authenticated()` | **401** |
| `GET /api/v1/stories` (+ POST, `/{id}`, `/{id}/view`) | 10 | `content-service/.../StoryController.java:21` | authentifié | **401** |
| **inbox** = `GET /api/v1/messaging/conversations` (et `/conversations/page`) | 23 | `messaging-service/.../MessagingController.java` | `requestMatchers("/api/v1/messaging/**").authenticated()` | **401** |
| `GET /api/v1/feed` | 12 | `feed-service/.../FeedController.java:2` | authentifié | **401** |

**401 vs 5xx** : le décodage de jeton se fait dans la chaîne de filtres Spring Security, **avant** le proxy. Un jeton invalide produit donc bien un **401** propre, pas un 5xx — sauf pour **country-config-service**, où `StrictJwtDecoders` tentera de récupérer un JWK set inexistant : l'échec se produit pendant le décodage et remonte en 401 également, mais avec une latence de connexion réseau et pour **tout** jeton, y compris valide (P-003).

**Parcours admin web** : connexion via `POST /api/v1/auth/login` (même endpoint), puis `GET /api/v1/admin/platform-users` (route 28 → auth-service, rôles `ADMIN/SUPER_ADMIN/SUPPORT`). Les autres écrans tapent `/api/v1/admin/**` (route 4 → **admin-service, profil `advanced`**, P-060). En local, **aucun** appel navigateur n'aboutit à cause de P-002a (403 `ORIGIN_NOT_ALLOWED`).

### 6.4 Homogénéité des réponses d'erreur

Trois formats JSON distincts coexistent :

| Producteur | Format | fichier:ligne |
|---|---|---|
| `FallbackController` (Gateway) | `{code, reason, message, service, timestamp, correlationId}` | `FallbackController.java:108-115` |
| `RedisRateLimitFilter` (Gateway) | `{code, message}` — ni `timestamp` ni `correlationId` | `RedisRateLimitFilter.java:107` |
| `SecurityHardeningFilter` (tous services) | `{timestamp, status, code, message, correlationId, errors}` | `SecurityHardeningFilter.java:195-199` |
| `InternalServiceTokenFilter` | `ErrorResponse.of(code, message, correlationId)` | `InternalServiceTokenFilter.java:117-121` |
| Contrôleurs Spring | `ProblemDetail` RFC 7807 (`spring.mvc.problemdetails.enabled=true`) | `cloud-conf-yeyamo/application.properties:50` |

→ **P-100 (MINEUR)** : un client doit gérer 5 enveloppes différentes. Le champ `code` est le seul commun ; `correlationId` manque dans la réponse 429 de la Gateway et dans les `ProblemDetail`. `server.error.include-message=never` est bien positionné (pas de fuite de message interne).

→ **P-082 (déjà listé)** : le `FallbackController` renvoie **503 pour les 7 causes**. Un client ne peut pas distinguer « circuit ouvert, réessaie dans 15 s » de « timeout upstream, la requête a peut-être été exécutée » — ce qui est précisément ce qu'il faut savoir pour un POST non idempotent.

---

## 7. Kafka, bases de données, Redis, OpenSearch, Neo4j (Phase 5)

### 7.1 Kafka

`kafka-init` (`docker-compose.yml:1069-1088`) crée **17 topics** : 11 `.DLT` + `culture.events`, `artisan.events`, `catalog.events`, `commerce.events`, `interaction.events`, `partner-events`, `moderation.events`.

| ID | Constat | fichier:ligne | Statut |
|---|---|---|---|
| **P-110** | **22 topics utilisés ne sont pas créés par `kafka-init`** : `content.events`, `user-events`, `user.events`, `event.events`, `place.events`, `feed.events`, `payment.events`, `payment.commands`, `admin.events`, `admin.audit.events`, `gamification.events`, `mission.events`, `referral.events`, `recommendation.events`, `media.events`, `messaging.events`, `auth.events`, `newsletter.dispatch`, `campaign-events`, `catalog.ingestion.events`, `audit-events`, `post-events`. Leur existence dépend entièrement de l'auto-création par Redpanda, qui n'est **pas** activée explicitement (`cluster_property auto_create_topics_enabled` absent du `command:`) | `docker-compose.yml:1074-1082` vs 24 valeurs `yeyamo.kafka.topics.*` dans `cloud-conf-yeyamo/` | À VÉRIFIER (C-06) |
| **P-111** | **feed-service ne reçoit jamais les événements sociaux de user-service.** `FeedEventConsumer.java:146` écoute `${yeyamo.kafka.topics.user-events:user.events}` ; `feed-service.properties` **ne définit pas** cette propriété, donc le topic effectif est **`user.events`**. Or user-service et auth-service produisent sur **`user-events`** (`user-service.properties:28`, `auth-service.properties:92`). Les événements `social.muted` / `social.unmuted` n'atteignent donc pas la projection de feed → les utilisateurs masqués continuent d'apparaître dans le feed | `FeedEventConsumer.java:146` + `feed-service.properties:33-34` (la propriété manque) | CONFIRMÉ |
| **P-112** | **La même propriété `yeyamo.kafka.topics.user-events` désigne deux topics différents selon le service** : `user-events` (auth, user) et `user.events` (gamification:16, recommendation:20, referral:28). Ces trois derniers s'en sortent en ajoutant `legacy-user-events=user-events`, mais la convention est piégeuse : tout nouveau consommateur qui ne déclare pas les **deux** propriétés écoutera le mauvais topic, comme feed-service | `gamification-service.properties:16-17`, `recommendation-service.properties:20,22`, `referral-service.properties:28-29` | CONFIRMÉ |
| **P-113** | `yeyamo.kafka.topics.post-events=post-events` déclaré mais **aucun `@KafkaListener` ni producteur n'utilise cette propriété** : config morte | `feed-service.properties:33` | CONFIRMÉ |
| **P-114** | Topics produits **sans consommateur identifié** : `media.events` (media-service), `recommendation.events`, `referral.events`, `mission.events` (consommé par referral uniquement), `audit-events` (analytics), `newsletter.dispatch` (interne à notification) | `media-service.properties:28`, `recommendation-service.properties:23`, `referral-service.properties:31`, `analytics-service.properties:30` | PROBABLE |
| **P-115** | Topics consommés **sans producteur identifié** : `auth.events` (attendu par `notification-service.properties:16` — auth-service produit sur `user-events`, pas `auth.events`) → les notifications liées à l'authentification (vérification email, reset) ne partent jamais par ce canal | `notification-service.properties:16` vs `auth-service.properties:92` | PROBABLE |
| **P-116** | **`content.events` / `postId` : écarté.** content-service et feed-service convergent bien sur `content.events` (`content-service.properties:29` et défaut du listener). Le producteur écrit bien `payload.postId` (`content-service/.../outbox/JpaContentOutboxAdapter.java:8`) et le consommateur lit `required(payload,"postId")` (`FeedEventConsumer.java:71`). Schéma aligné, avec idempotence (`ProcessedEventRepository`) et filtrage par `eventType` | — | ÉCARTÉ |
| **P-117** | `spring.kafka.listener.concurrency` défini **sur un seul service** (analytics, 2). Partout ailleurs : 1 consommateur par listener. Avec `ActiveProcessorCount=1` c'est cohérent, mais aucun rattrapage possible en cas de retard de partition | `analytics-service.properties:17` | CONFIRMÉ |

### 7.2 PostgreSQL

| Aspect | Constat |
|---|---|
| Bases | 30 bases créées par `scripts/init-multiple-databases.sh` via `POSTGRES_MULTIPLE_DATABASES` (`docker-compose.yml:30-37`), une par service, nom `yeyamo_<domaine>` |
| Utilisateur | **`postgres` (superutilisateur) pour tous les services** — aucune isolation de privilèges entre domaines |
| `max_connections` | **300** (`docker-compose.yml:39-42`), `shared_buffers=256MB` |
| Hikari | `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE: 5` et `MINIMUM_IDLE: 0` sur **23 services** ; country-config utilise 10/2 (`country-config-service.properties:12-13`) ; les autres prennent le défaut Hikari (**10**) |
| **Total potentiel** | 23×5 + 10 + ~7×10 ≈ **195 connexions** < 300. **Pas de risque d'épuisement** |
| Migrations | `ddl-auto=validate` sur 28 services et `spring.flyway.enabled=true` : **aucun risque de migration involontaire par Hibernate**. `feed-service` et `discovery-service` utilisent `ddl-auto=none` ; discovery n'a pas de ligne `flyway.enabled` mais possède bien `V1__discovery_schema.sql` → `V3__culture_artisan_support.sql` et Flyway est actif par défaut dès que `flyway-core` est présent |
| **P-120 (MINEUR)** | `spring.datasource.username=postgres` est écrit **en clair** dans `cloud-conf-yeyamo/auth-service.properties:5` (le mot de passe, lui, est un placeholder) |

### 7.3 Redis

| ID | Constat | fichier:ligne | Statut |
|---|---|---|---|
| Usages | Gateway : compteur de rate limit (`gateway:rate:<bucket>:<hash>`, script Lua `INCR`+`PEXPIRE`). auth-service : tentatives de login et verrous. country-config, place, interaction, feed, gamification, recommendation, referral, discovery, admin, ads, ticket : caches | — | — |
| **P-130** | **Aucune limite mémoire ni politique d'éviction Redis.** 0 occurrence de `maxmemory` / `maxmemory-policy` / `appendonly` dans tout le dépôt. En production `REDIS_MEMORY_LIMIT` plafonne le **conteneur** à 256 Mo : Redis ne sait pas qu'il doit évincer, il sera donc **OOM-killé** par Docker au lieu de supprimer des clés. La perte du conteneur Redis déclenche P-069 (503 sur tout l'edge, fail-closed) **et** des 500 sur le login (`LoginAttemptService` n'a pas de fail-open) | `docker-compose.yml:81-93`, `docker-compose.production.yml:26-29` | CONFIRMÉ |
| **P-131** | `spring.data.redis.jedis.pool.*` configuré sur auth-service (`:27-29`) et place-service (`:27-29`), et `spring.data.redis.lettuce.pool.*` sur country-config (`:38-40`). Or **aucun `pom.xml` ne déclare `jedis`** (donc Lettuce est le client → config jedis morte) **ni `commons-pool2`** (donc le pool Lettuce n'est pas activable → config lettuce morte aussi). Le vrai comportement est une connexion unique multiplexée par service — acceptable pour Redis, mais la configuration décrit un dispositif inexistant | `auth-service/pom.xml`, `place-service/pom.xml`, `country-config-service/pom.xml` | CONFIRMÉ |
| Timeouts | Gateway 1500 ms (`api-gateway.properties:10`), auth 2000 ms (`auth-service.properties:26`), country-config 2000 ms. Cohérents | — | ÉCARTÉ |

### 7.4 OpenSearch et Neo4j

| Service | Dépendance | Comportement si absent |
|---|---|---|
| discovery-service | OpenSearch (`discovery.opensearch.base-url`), profil `discovery` | `depends_on: opensearch condition: service_healthy` ⇒ **le conteneur ne démarre pas du tout** sans OpenSearch sain. `start_period: 10m` sur le healthcheck OpenSearch : jusqu'à 10 min d'attente au premier démarrage |
| analytics-service | OpenSearch (`opensearch.uris`, timeouts 2 s/10 s — `analytics-service.properties:9-10`), profil `advanced` | idem `service_healthy` |
| graph-service | Neo4j (`bolt://neo4j:7687`), profil `advanced` | idem ; Neo4j n'est démarré que par le profil `advanced` |
| **P-140 (MINEUR)** | OpenSearch tourne avec `DISABLE_SECURITY_PLUGIN: "true"` (`docker-compose.yml:105`) et, en local, les ports **9200** et **9600** publiés sur l'hôte : cluster **sans authentification accessible depuis le LAN** | | CONFIRMÉ |
| **P-141** | Aucun service n'a de dégradation gracieuse documentée en l'absence d'OpenSearch : la stratégie est le refus de démarrage (`service_healthy`), ce qui est cohérent mais rend `--profile discovery` tout-ou-rien | | CONFIRMÉ |

---

## 8. Ressources et démarrage (Phase 6)

### 8.1 Budget mémoire chiffré

Plafonds de `docker-compose.production.yml` (lignes 7-59). Tous les conteneurs Java tournent avec `-Xms64m -Xmx256m -XX:+UseSerialGC -XX:ActiveProcessorCount=1`.

| Profil | Conteneurs ajoutés | Plafond ajouté | Plafond cumulé |
|---|---|---|---|
| **core** | postgres 1024 + postgres-init 256 + redis 256 + kafka 768 + kafka-init 128 + config-server 512 + registry 512 + **api-gateway 512 + auth 512 + user 512** | 4 992 Mo | **4 992 Mo (4,9 GiB)** |
| **+ discovery** | opensearch 768 + catalog, place, discovery, media, country-config (5 × 512) | 3 328 Mo | **8 320 Mo (8,1 GiB)** |
| **+ social** | content, interaction, feed, notification, messaging (5 × 512) | 2 560 Mo | **10 880 Mo (10,6 GiB)** |
| **+ experience** | partner, ticket, commerce, event, booking, payment, culture (7 × 512) | 3 584 Mo | **14 464 Mo (14,1 GiB)** |
| **+ advanced** | neo4j 768 + campaign, ads-delivery, admin, recommendation, gamification, mission-reward, referral, moderation-trust, support, graph, analytics, ingestion (12 × 512) | 6 912 Mo | **21 376 Mo (20,9 GiB)** |

**Hors Docker Compose** : Dokploy ≈ 750 Mo, Traefik ≈ 100 Mo, système ≈ 1 Go ⇒ **≈ 1,85 GiB**, soit **≈ 9,85 GiB disponibles** sur les 11,7 GiB du serveur.

| ID | Verdict | Statut |
|---|---|---|
| **P-150** | `core` (4,9 GiB) et `core+discovery` (8,1 GiB) tiennent. **`core+discovery+social` (10,6 GiB) dépasse déjà les ~9,85 GiB disponibles.** `+experience` (14,1 GiB) dépasse de 43 %, et **l'ensemble des profils (20,9 GiB) demande plus du double de la RAM du serveur.** Le parc n'est pas déployable intégralement sur cette machine | CONFIRMÉ |
| **P-151** | **Marge heap → plafond trop faible.** 512 Mo de plafond − 256 Mo de heap = 256 Mo pour metaspace (70-120 Mo pour un contexte Spring Boot 4 + Hibernate + Kafka), code cache (~50 Mo), piles de threads (Tomcat à **200 threads max**, défaut non surchargé : aucun `server.tomcat.*` dans tout le dépôt), buffers directs Netty/Lettuce et structures GC. Un RSS de **400 à 480 Mo** est le régime normal : **l'OOM observé est attendu**, pas accidentel | CONFIRMÉ |
| **P-152** | En **local**, 27 des 34 conteneurs Java n'ont **aucun** plafond mémoire (`deploy: *java-limits` sur 7 services seulement, `mem_limit` nulle part). Sur un Docker Desktop limité à ~12 GiB, le `docker compose up` complet sature l'hôte au lieu de faire échouer un conteneur identifiable. Les fichiers `hs_err_pid*.log` et `replay_pid*.log` à la racine du dépôt sont la trace de ces crashs | CONFIRMÉ |

### 8.2 Pools de threads

| Pool | Valeur | Source |
|---|---|---|
| Tomcat | **200 threads (défaut)** sur les 34 services — aucun `server.tomcat.threads.max` dans le dépôt | défaut Spring Boot |
| Hikari | 5 (23 services via env), 10 (country-config et les services sans env) | `docker-compose.yml` ×23, `country-config-service.properties:12` |
| Redis | **non poolé** : Lettuce avec connexion unique multiplexée (ni `jedis` ni `commons-pool2` au classpath — P-131) | poms |
| Kafka | 1 consommateur par listener, sauf analytics (2) | `analytics-service.properties:17` |
| HttpClient5 Gateway | maxTotal 200, maxPerRoute 50 | `GatewayHttpClientProperties.java:163,169` |
| **P-153** | 200 threads Tomcat sur un conteneur à `ActiveProcessorCount=1` et 512 Mo : la file d'attente absorbe des requêtes que le CPU ne peut pas traiter, ce qui transforme une surcharge en latence croissante puis en timeout Gateway (503) plutôt qu'en refus franc. Sur auth-service, 200 threads × BCrypt(12) sérialisé est la configuration la plus défavorable possible | CONFIRMÉ |

### 8.3 Démarrage : dépendances et healthchecks

- `depends_on` avec `condition: service_healthy` est utilisé systématiquement vers `postgres-init` (`service_completed_successfully`), `redis`, `kafka`, `config-server`, `registry-service`, `opensearch`, `neo4j`.
- Les healthchecks existent pour **tous** les services Java, soit via compose (3 services) soit via l'image (`deploy/service.Dockerfile:76`, `interval=15s timeout=5s start-period=60s retries=10`).
- `start_period` : postgres **10 m**, opensearch **10 m**, registry **120 s**, config-server **90 s**, country-config **90 s**, image par défaut **60 s**.
- `/actuator/health/readiness` est bien `permitAll` sur config-server (`SecurityConfig.java:18`) et registry-service (`SecurityConfig.java:18`), donc les healthchecks ne sont pas cassés par la sécurité.

| ID | Constat | Statut |
|---|---|---|
| **P-160** | `api-gateway` **n'a pas de healthcheck compose**, et aucun service ne dépend de lui. Son état n'est donc pas surveillé par Compose ; Traefik route vers lui dès que le conteneur existe, y compris pendant les ~60 s de chargement du contexte Spring ⇒ fenêtre de 502/503 à chaque redéploiement | CONFIRMÉ |
| **P-161** | `start_period: 60s` par défaut face à un `SPRING_CLOUD_CONFIG_REQUEST_READ_TIMEOUT: 180000` : un service qui attend 180 s le config-server sera déclaré `unhealthy` (60 s + 10 × 15 s = 210 s) dans une marge très étroite. Au premier `up --build` de 30 JVM, c'est le scénario attendu | PROBABLE |
| **P-162** | Avec les profils de production, plusieurs services d'un profil dépendent de services d'un autre profil (ex. feed-service en `social` dépend de redis/kafka en `core` — acceptable ; mais aucune dépendance déclarée vers `country-config-service` alors que 6 services l'appellent en HTTP). Le comportement de Compose quand une cible `depends_on` n'est pas dans le profil actif doit être vérifié sur la version installée | À VÉRIFIER (C-07) |

### 8.4 Ensemble minimal pour le parcours « experience » et ordre de démarrage

Le parcours visé (login mobile + admin, pays, profil, feed) a besoin de : **gateway, auth, user, country-config, registry, config-server, admin, feed, content, media, notification, messaging**. Or ces 12 services sont répartis sur **4 profils différents** (`core`, `discovery`, `social`, `advanced`) — c'est le cœur de P-005 et P-060.

Ordre échelonné proposé (chaque palier attend que le précédent soit `healthy`) :

```bash
# Palier 1 — données (attendre postgres healthy : start_period 10 m au 1er lancement)
docker compose up -d postgres
docker compose up -d postgres-init redis kafka
docker compose up -d kafka-init

# Palier 2 — plan de contrôle (config-server puis registry, dans cet ordre)
docker compose up -d config-server
docker compose up -d registry-service

# Palier 3 — identité (chemin de login)
docker compose up -d auth-service user-service

# Palier 4 — référentiel pays (prérequis de l'écran de login)
docker compose up -d country-config-service

# Palier 5 — edge (en dernier : il a besoin du registre peuplé)
docker compose up -d api-gateway

# Palier 6 — contenu et feed
docker compose up -d content-service feed-service media-service

# Palier 7 — relationnel
docker compose up -d notification-service messaging-service interaction-service

# Palier 8 — back-office (uniquement si l'admin web est nécessaire)
docker compose up -d admin-service
```

Budget de ce sous-ensemble : 14 conteneurs Java × 512 Mo + infra 2 432 Mo ≈ **9,6 GiB** de plafonds, **≈ 5,6 GiB** de consommation réelle attendue (≈ 400 Mo/JVM). Tient sur le serveur.

Équivalent en production (une seule commande) :

```bash
docker compose -f docker-compose.production.yml --profile core --profile social up -d
# puis, séparément, les deux services « hors profil » du parcours :
docker compose -f docker-compose.production.yml up -d country-config-service   # profil discovery
docker compose -f docker-compose.production.yml up -d admin-service            # profil advanced
```

Le fait de devoir nommer deux services à la main est exactement le symptôme de P-005 : **la carte des profils ne correspond pas au parcours produit**.

### 8.5 Exclusion durable des services `advanced`

| ID | Constat | Statut |
|---|---|---|
| **P-170** | `ads-delivery-service`, `graph-service`, `campaign-service` et 9 autres sont en profil `advanced` dans `docker-compose.production.yml`. Avec Compose, **un service porteur de `profiles:` ne démarre que si son profil est explicitement activé** (`--profile advanced` ou `COMPOSE_PROFILES`) **ou s'il est nommé sur la ligne de commande**. L'exclusion est donc déjà effective tant qu'on ne fait ni l'un ni l'autre | CONFIRMÉ |
| **P-171** | `docker-compose.yml` (local) n'a **aucun** `profiles:` : un `docker compose up` local démarre **tout**, y compris ads-delivery et graph-service (et donc Neo4j) | CONFIRMÉ |
| **P-172** | **Aucune trace de `/tmp/yeyamo-ads.override.yml` dans le dépôt** : recherche sur `*.sh`, `*.bat`, `*.ps1`, `*.yml`, `*.md`, `Makefile`, `.github/workflows/`, `scripts/`, `deploy/` ⇒ 0 résultat. Le mécanisme par lequel ads-delivery-service a pu tourner ne provient donc pas d'un fichier versionné : soit un `-f` ajouté à la main, soit une configuration Dokploy (hors dépôt), soit un fichier créé directement sur le serveur. **Je ne peux pas le déterminer depuis le code** | À VÉRIFIER (C-08) |

---

## 9. Sécurité et hygiène (Phase 7)

*Aucune valeur de secret n'est reproduite ci-dessous. Les mots de passe dans les URL sont masqués par `***`.*

### 9.1 Identifiants en clair dans des fichiers versionnés

| ID | Fichier:ligne | Propriété / variable | Nature | Statut |
|---|---|---|---|---|
| **P-180** | `docker-compose.yml:227` | `EUREKA_PASSWORD` | **valeur en clair présente** (mot de passe Eureka) | CONFIRMÉ |
| **P-181** | `docker-compose.yml:258, 302, 335, 395, 433, 469, 500, 531, 566, 593, 635, 669, 710, 744, 781, 822, 858, 896, 930, 964, 1003, 1035, 1103, 1135, 1173, 1210, 1244, 1285, 1323, 1365, 1399, 1471` (32 occurrences) | `EUREKA_SERVER`, `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` = `http://eureka:***@registry-service:8761/eureka` | **identifiants Eureka en clair, répétés 32 fois** | CONFIRMÉ |
| **P-182** | `docker-compose.yml:28-29` | `POSTGRES_USER`, `POSTGRES_PASSWORD` | **valeur en clair présente**, identique à l'utilisateur ⇒ **mot de passe par défaut / faible** | CONFIRMÉ |
| **P-183** | `docker-compose.yml:62-63` | `POSTGRES_USER`, `PGPASSWORD` (service `postgres-init`) | idem, **faible/par défaut** | CONFIRMÉ |
| **P-184** | `docker-compose.yml` (23 services) | `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | idem, **faible/par défaut**, répété par service | CONFIRMÉ |
| **P-185** | `docker-compose.yml:133`, `:1472` | `NEO4J_AUTH`, `NEO4J_PASSWORD` | défaut en clair explicitement nommé « à changer » ⇒ **valeur de remplacement faible** | CONFIRMÉ |
| **P-186** | `cloud-conf-yeyamo/auth-service.properties:5` | `spring.datasource.username` | **nom d'utilisateur de base en clair** (superutilisateur). Le mot de passe est un placeholder | CONFIRMÉ |
| **P-187** | `cloud-conf-yeyamo/country-config-service.properties:11` | `spring.datasource.password` | placeholder **avec une valeur par défaut non vide** ⇒ **mot de passe par défaut** utilisable si la variable n'est pas fournie | CONFIRMÉ |
| **P-188** | `cloud-conf-yeyamo/graph-service.properties:4` | `spring.neo4j.authentication.password` | idem, **défaut non vide** | CONFIRMÉ |
| **P-189** | `.env` | (non lisible) | La lecture de `.env` a été **refusée par la politique de l'environnement**. Le fichier est bien exclu par `.gitignore`, mais `docker-compose.yml` publie quand même les secrets en clair indépendamment de lui | À VÉRIFIER (C-09) |

**`cloud-conf-yeyamo` ne contient aucun secret en dur** : les 86 propriétés sensibles recensées (`password`, `secret`, `secret-key`, `api-key`, `token`, `credential`) sont **toutes** des placeholders `${VAR}` ou `${VAR:}`, à l'exception des deux défauts non vides P-187 et P-188. C'est un bon point pour un dépôt de configuration partagé — **le risque est concentré dans `docker-compose.yml`**, qui est versionné dans le dépôt principal.

### 9.2 Secrets communs à plusieurs services

| ID | Constat | Statut |
|---|---|---|
| **P-066** | `jwt.secret=${JWT_SECRET}` est **le même secret HMAC pour les 33 services et la Gateway** (`cloud-conf-yeyamo/application.properties:52`). Tout service compromis peut forger un jeton accepté par tous les autres, y compris des jetons `ADMIN`. `jwt.previous-secrets` permet la rotation, mais `jwt.jwk-set-uri` (asymétrique) n'est utilisé nulle part sauf par erreur sur country-config | CONFIRMÉ |
| **P-190** | `INTERNAL_SERVICE_TOKEN` est également **unique pour tout le parc** (`yeyamo.security.internal-token`, `application.properties:41`) : un seul jeton partagé pour tous les `/internal/**` de tous les services, sans portée ni rotation | CONFIRMÉ |
| **P-191** | `CONFIG_SERVER_USERNAME` / `CONFIG_SERVER_PASSWORD` : un seul compte Basic pour les 33 clients. Le config-server sert **tous** les fichiers à ce compte, donc n'importe quel service peut lire la configuration (et les secrets résolus) de n'importe quel autre, p. ex. `GET /auth-service/default` | CONFIRMÉ |
| **P-192** | `POSTGRES_USER=postgres` : les 30 bases sont accédées par **le superutilisateur**. Un service compromis a accès en lecture/écriture à toutes les bases des autres domaines | CONFIRMÉ |

### 9.3 Ports publiés inutilement (`docker-compose.yml`)

37 bindings `host:container`. Les publications à supprimer en priorité :

| Port | Service | Risque |
|---|---|---|
| **5432** | postgres | base accessible depuis le LAN avec un mot de passe faible (P-182) |
| **6379** | redis | **aucune authentification** (`spring.data.redis.password` est vide par défaut, et le conteneur n'a pas de `requirepass`) |
| **9092** | kafka (Redpanda) | broker ouvert, aucune SASL/ACL |
| **9200 / 9600** | opensearch | `DISABLE_SECURITY_PLUGIN: "true"` (`docker-compose.yml:105`) ⇒ **cluster sans authentification** |
| **7474 / 7687** | neo4j | mot de passe par défaut (P-185) |
| **8761** | registry-service | Basic auth avec un mot de passe en clair dans le dépôt (P-180) |
| **8080** | config-server | Basic auth ; expose toute la configuration résolue |
| **8082, 8084, 8085, 8096, 8097** | auth, place, event, admin, analytics | + `show-details=always` (P-024) ⇒ détails d'infrastructure sans authentification |
| 8086, 8088…8117 | 23 autres services | contournement total de la Gateway : **les contrôles de sécurité de l'edge (rôles, rate limit) ne s'appliquent pas** |

`docker-compose.production.yml` corrige l'ensemble (`ports: !reset []`, seule la Gateway est en `expose: ["8083"]`). **Le problème est donc strictement local** — mais un poste de développement sur un réseau partagé expose tout.

### 9.4 Endpoints actuator et mode debug

| ID | Constat | Statut |
|---|---|---|
| **P-024** | `show-details=always` sur auth, admin, analytics, event, place (5 services) ⇒ détails d'infra non authentifiés | CONFIRMÉ |
| **P-025** | `/actuator/prometheus` exposé sur 28 services | CONFIRMÉ |
| **P-193** | `management.info.env.enabled=true` sur config-server (`config-server/src/main/resources/application.properties:47`) : `/actuator/info` révèle des propriétés d'environnement — protégé par Basic auth, mais le compte est unique et partagé (P-191) | CONFIRMÉ |
| **P-026** | Un seul `DEBUG` résiduel (`discovery-service.properties:51`). Aucun `TRACE`, aucun `show-sql=true` | CONFIRMÉ |
| **P-194** | `spring-boot-devtools` déclaré dans 18 `pom.xml`, mais en `<scope>runtime</scope> <optional>true</optional>` : le `spring-boot-maven-plugin` l'exclut du jar exécutable. **Absent des images** | ÉCARTÉ |
| **P-195** | Durcissement présent et correct : `server.error.include-message/stacktrace/exception=never`, `max-http-request-header-size=16KB`, `max-uri-length=2048`, détection de traversée de chemin et de caractères de contrôle, en-têtes `X-Content-Type-Options`, `X-Frame-Options`, CSP, `Referrer-Policy`, `Permissions-Policy`, HSTS conditionnel (`SecurityHardeningFilter.java:104-126`) | ÉCARTÉ |
| **P-196** | Les fichiers de crash JVM **`hs_err_pid12752.log`, `hs_err_pid24792.log`, `hs_err_pid316.log`, `hs_err_pid9912.log`, `hs_err_pid9988.log`, `replay_pid12752.log`, `replay_pid316.log`, `replay_pid9912.log`** (jusqu'à 1,1 Mo) sont **versionnés à la racine du dépôt**. Ils contiennent la ligne de commande complète de la JVM, les variables d'environnement et la carte mémoire du processus — donc potentiellement des secrets passés en arguments | CONFIRMÉ |
---

## 10. Liste consolidée des problèmes

**Répartition** : **7 BLOQUANT · 44 MAJEUR · 36 MINEUR · 14 ÉCARTÉ** (comptés par ligne de tableau ; la ligne P-180 → P-185 regroupe 6 identifiants distincts de secrets en clair, soit 49 identifiants MAJEUR au total).
Colonne « login/pays » : impact sur le parcours `POST /api/v1/auth/login` + `GET /api/v1/countries`.

### 10.1 BLOQUANT

| ID | Problème | Statut | Fichiers | Impact login/pays |
|---|---|---|---|---|
| **P-001** | Rate limiting calé sur l'IP du proxy : 20 req/min + burst 5 sur `/api/v1/auth/**` pour **toute la flotte**, 120 req/min global à l'edge | CONFIRMÉ | `api-gateway/.../filter/RedisRateLimitFilter.java:183-191` ; `security-hardening-starter/.../SecurityHardeningFilter.java:153-161` ; `cloud-conf-yeyamo/api-gateway.properties:19-20` ; `cloud-conf-yeyamo/application.properties:38-39` | **Direct.** Au-delà de ~20 logins/min cumulés, 429 pour tous. Le 6ᵉ login simultané est refusé (burst 5) |
| **P-003** | `JWT_JWK_SET_URI` de country-config-service pointe vers `/auth/realms/yeyamo/...` sur la Gateway : route inexistante. `StrictJwtDecoders` privilégie le JWK set URI dès qu'il est non vide | CONFIRMÉ | `docker-compose.yml:267` ; `security-hardening-starter/.../StrictJwtDecoders.java:30-33` ; `security-hardening-starter/.../HardeningAutoConfiguration.java:33-38` ; `country-config-service/.../config/SecurityConfig.java:33` | **Direct.** `GET /api/v1/countries` public reste OK (chaîne `@Order(1)` sans décodage), mais **toute** requête porteuse d'un jeton vers country-config échoue, y compris `/api/v1/admin/countries` |
| **P-002a** | `CORS_ALLOWED_ORIGINS` absent de `docker-compose.yml` ⇒ `SecurityHardeningFilter` rejette en **403 ORIGIN_NOT_ALLOWED** toute requête portant un `Origin`, sur tous les services | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:29` ; `SecurityHardeningFilter.java:52-55,139-141` | **Direct en local pour l'admin web.** Le mobile n'envoie pas d'`Origin` : non impacté |
| **P-002b** | `INTERNAL_SERVICE_TOKEN` absent de `docker-compose.yml` ⇒ **401 sur tous les `/internal/**`** (politique fail-closed) | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:41` ; `InternalServiceTokenFilter.java:95-101` ; `notification-service/.../ContentOwnerClient.java:17` | Indirect : notifications, éligibilité aux avis, résolution de propriétaire de post cassées |
| **P-004a** | Ordre des timeouts violé : lease 1 s + connect 2 s + read 4,5 s = **7,5 s > TimeLimiter 5 s** ⇒ le TimeLimiter peut encore annuler le worker et orpheliner une connexion louée | CONFIRMÉ | `api-gateway/.../config/GatewayHttpClientProperties.java:176,179,189` ; `cloud-conf-yeyamo/api-gateway.properties:669` | **Direct.** C'est le mécanisme de fuite que le correctif en cours visait, encore atteignable dans le pire cas |
| **P-069** | Rate limiter Redis **fail-closed** (`fail-open=false`, timeout 1500 ms) : Redis lent ou absent ⇒ 503 sur **toutes** les requêtes de l'edge | CONFIRMÉ | `cloud-conf-yeyamo/api-gateway.properties:18,10` ; `RedisRateLimitFilter.java:110-117` | **Direct.** Redis devient un point de défaillance unique du login |
| **P-150** | Budget mémoire : `core+discovery+social` = 10,6 GiB de plafonds pour ~9,85 GiB disponibles ; tous profils = 20,9 GiB pour 11,7 GiB de RAM | CONFIRMÉ | `docker-compose.production.yml:7-59` + `profiles:` par service | Indirect : OOM-kill aléatoire, dont auth ou country-config |

### 10.2 MAJEUR

| ID | Problème | Statut | Fichiers | Impact login/pays |
|---|---|---|---|---|
| **P-005 / P-060** | `country-config-service` en profil `discovery` et `admin-service` en `advanced` : `--profile core` démarre la Gateway + auth + user **sans les pays** ; `/api/v1/admin/**` renvoie 503 | CONFIRMÉ | `docker-compose.production.yml` (profils par service) ; `api-gateway.properties:54` (route 4) | **Direct** : écran de login mobile sans liste de pays |
| **P-004b** | Écart possible entre `timeout-duration` du dépôt (5 s) et la valeur servie par le config-server git (3 s rapportée) ⇒ `readTimeout` 4,5 s **au-dessus** du TimeLimiter | À VÉRIFIER | `cloud-conf-yeyamo/api-gateway.properties:669` ; `config-server/src/main/resources/application-prod.properties:1-2` | Direct si confirmé : fuite à chaque appel lent |
| **P-011** | `defaultZone=http://localhost:8081/eureka/` en dur (hôte **et** port faux) | CONFIRMÉ | `auth-service.properties:19`, `event-service.properties:4`, `place-service.properties:3` | Mine : sans variable d'env, auth ne s'enregistre pas ⇒ 503 sur tout le login |
| **P-012** | même valeur en défaut de placeholder | CONFIRMÉ | `admin-service.properties:4`, `analytics-service.properties:4` | idem |
| **P-013** | défaut `http://discovery-service:8761/eureka/` (service métier, pas le registre) | CONFIRMÉ | `discovery-service.properties:26`, `feed-service.properties:37` | idem |
| **P-010** | `${EUREKA_SERVER_URL}` sans défaut, variable absente du compose local | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:13` | idem |
| **P-018** | `yeyamo.security.enabled=false` du registre écrasé par le config-server ⇒ filtres de durcissement actifs devant `/eureka/**` | CONFIRMÉ | `registry-service/src/main/resources/application.properties:10` vs `cloud-conf-yeyamo/application.properties:28` | Indirect |
| **P-022** | `optional:configserver` sur 4 services : démarrage silencieux sans configuration centralisée | CONFIRMÉ | `commerce:2`, `graph:5`, `country-config:6`, `ticket:7` (`src/main/resources/application.properties`) | **Direct** pour country-config |
| **P-022b** | `yeyamo.gateway.httpclient.*` non externalisé : réglages du pool non modifiables sans recompiler | CONFIRMÉ | absent de `api-gateway.properties` | Direct pour l'exploitation |
| **P-023** | `/actuator/gateway/routes` et `/actuator/circuitbreakers` non exposés **et** non autorisés ⇒ 401 puis 404 | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:18` ; `api-gateway/.../SecurityConfig.java:53,64` | Indirect : diagnostic impossible |
| **P-024** | `show-details=always` ⇒ détails d'infra non authentifiés | CONFIRMÉ | `auth:102`, `admin:42`, `analytics:35`, `event:41`, `place:55` | — |
| **P-030** | Route 37 `/api/v1/languages/**` : aucun contrôleur (réel : `/api/v1/culture/languages`) | CONFIRMÉ | `api-gateway.properties:313` ; `culture-service/.../PublicCultureController.java:6` | — |
| **P-031** | Route 38 `/api/v1/traditions/**` : aucun contrôleur, concept inexistant | CONFIRMÉ | `api-gateway.properties:321` | — |
| **P-035** | Route 72 `uri=lb:ws://` : schéma réactif sur une Gateway **Server MVC** (servlet) | PROBABLE | `api-gateway.properties:201` ; `api-gateway/pom.xml:100` | — |
| **P-040** | `/api/v1/places/*/events` (route 1, order 0) **masquée** par `/api/v1/places/**` (route 3, order −100) ⇒ 404 | CONFIRMÉ | `api-gateway.properties:31` et `:46-48` ; `event-service/.../PlaceEventController.java:27` | — |
| **P-041** | `/api/v1/admin/place-suggestions/**` capté par `/api/v1/admin/**` (admin-service) ⇒ 404 | CONFIRMÉ | `api-gateway.properties:54` ; `place-service/.../AdminPlaceSuggestionController.java:31,37,43` | — |
| **P-042** | `/api/v1/admin/artwork-{materials,techniques}` : égalité d'ordre (0) entre routes 4 et 8, index 4 gagne ⇒ 404 | PROBABLE | `api-gateway.properties:54` et `:83` ; `catalog-service/.../ArtworkReferenceController.java:7-8` | — |
| **P-050** | `GET /api/v1/public/search` autorisé sans jeton par la Gateway mais **sans route** ⇒ 404 | CONFIRMÉ | `api-gateway/.../SecurityConfig.java:86` ; `discovery-service/.../PublicSearchController.java:28` | — |
| **P-052** | Endpoint interne hors convention `/internal/**` ⇒ non protégé par le jeton interne | CONFIRMÉ | `media-service/.../InternalCultureMediaController.java:15,26` ; `InternalServiceTokenFilter.java:32-33` | — |
| **P-063** | Swagger UI exige un rôle qu'un navigateur ne peut pas transmettre, et le CSP `default-src 'none'` s'applique à `/docs/**` | CONFIRMÉ | `api-gateway/.../SecurityConfig.java:54-56` ; `SecurityHardeningFilter.java:110-114` | — |
| **P-064** | `/api/v1/admin/campaigns/**` n'exige que `authenticated()` au lieu d'un rôle admin ⇒ **élévation de privilège horizontale** | CONFIRMÉ | `api-gateway/.../SecurityConfig.java:58` | — |
| **P-066** | Secret HMAC `jwt.secret` **unique** pour les 34 services | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:52` | — |
| **P-073** | `max-file-size=100MB` côté media vs `readTimeout` 4,5 s / TimeLimiter 5 s sans exception par route ⇒ 503 sur les uploads | CONFIRMÉ | `media-service.properties:46-47` ; `GatewayHttpClientProperties.java:189` | — |
| **P-080** | Aucun `resilience4j.*.instances.*` : 40 identifiants de breaker partagent une seule configuration | CONFIRMÉ | `api-gateway.properties:665-669` | **Direct** : impossible d'allonger le budget du login seul |
| **P-082** | `FallbackController` renvoie **503 pour les 7 causes** (pas de 502/504) | CONFIRMÉ | `api-gateway/.../FallbackController.java:116` | Indirect |
| **P-090** | feed → user **sans aucun timeout** (`RestClient.builder()` nu) | CONFIRMÉ | `feed-service/.../UserServiceFollowingAuthorClient.java:23` | — |
| **P-091** | notification → content sur le **port 8080** (réel : 8090) | CONFIRMÉ | `notification-service/.../ContentOwnerClient.java:14` ; `notification-service.properties:50` | — |
| **P-092** | notification → user sur le **port 8080** (réel : 8086) | CONFIRMÉ | `notification-service.properties:51` | — |
| **P-094** | admin → analytics sur `localhost:8097` | CONFIRMÉ | `admin-service.properties:48` | — |
| **P-095** | place → catalog sur `localhost:8088` | CONFIRMÉ | `place-service.properties:46` | — |
| **P-097** | **Aucun appel inter-services n'utilise `lb://` ni `@LoadBalanced`** : Eureka ne sert qu'à la Gateway | CONFIRMÉ | 57 fichiers clients ; 0 occurrence de `lb://` hors `api-gateway.properties` | — |
| **P-110** | 22 topics Kafka utilisés mais non créés par `kafka-init` | À VÉRIFIER | `docker-compose.yml:1074-1082` | — |
| **P-111** | feed-service écoute `user.events` alors que user/auth produisent sur `user-events` ⇒ `social.muted`/`unmuted` jamais reçus | CONFIRMÉ | `FeedEventConsumer.java:146` ; `user-service.properties:28` ; `auth-service.properties:92` | — |
| **P-130** | Redis sans `maxmemory` ni politique d'éviction, conteneur plafonné à 256 Mo ⇒ OOM-kill au lieu d'éviction | CONFIRMÉ | `docker-compose.yml:81-93` ; `docker-compose.production.yml:26-29` | **Direct** via P-069 |
| **P-151** | Marge 512 Mo − 256 Mo de heap insuffisante (metaspace + 200 threads Tomcat + code cache + direct) ⇒ OOM attendu | CONFIRMÉ | `docker-compose.yml:2` ; `deploy/service.Dockerfile:77` | Indirect |
| **P-152** | 27 des 34 conteneurs Java **sans plafond mémoire** en local | CONFIRMÉ | `docker-compose.yml` (7 `deploy: *java-limits`, 0 `mem_limit`) | Indirect |
| **P-153** | 200 threads Tomcat (défaut) sur `ActiveProcessorCount=1`, avec BCrypt(12) sur auth-service | CONFIRMÉ | aucun `server.tomcat.*` dans le dépôt ; `auth-service/security/SecurityConfig.java:64` | **Direct** |
| **P-160** | `api-gateway` sans healthcheck compose ⇒ Traefik route pendant le démarrage | CONFIRMÉ | `docker-compose.yml:290-320` | Direct au redéploiement |
| **P-140** | OpenSearch sans authentification (`DISABLE_SECURITY_PLUGIN`), ports 9200/9600 publiés en local | CONFIRMÉ | `docker-compose.yml:105,110-112` | — |
| **P-180 → P-185** | Identifiants Eureka et PostgreSQL **en clair** dans `docker-compose.yml` (32 occurrences pour Eureka), mots de passe **par défaut/faibles** | CONFIRMÉ | `docker-compose.yml:28-29,62-63,133,227,258,…,1472` | — |
| **P-190** | `INTERNAL_SERVICE_TOKEN` unique pour tout le parc, sans portée ni rotation | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:41` | — |
| **P-191** | Un seul compte Basic config-server : tout service peut lire la configuration résolue de tout autre | CONFIRMÉ | `config-server/.../SecurityConfig.java:17-19` | — |
| **P-192** | Les 30 bases accédées par le **superutilisateur** `postgres` | CONFIRMÉ | `docker-compose.yml` (23 services) | — |
| **P-196** | **8 fichiers de crash JVM versionnés** (`hs_err_pid*.log`, `replay_pid*.log`, jusqu'à 1,1 Mo) contenant ligne de commande et environnement du processus | CONFIRMÉ | `git ls-files` : 8 entrées à la racine | — |

### 10.3 MINEUR

| ID | Problème | Statut | Fichiers |
|---|---|---|---|
| P-014 | `eureka.client.register.with.eureka` (points au lieu de tirets) : propriété invalide ignorée | CONFIRMÉ | `admin:3`, `analytics:3`, `auth:2`, `event:3`, `place:2` |
| P-015 | `prefer-ip-address=true` sans `ip-address`/`instance-id`/`ignored-interfaces` ; Gateway sur 2 réseaux | PROBABLE | `cloud-conf-yeyamo/application.properties:15` ; `docker-compose.production.yml:236-238` |
| P-019 | Cache de réponse Eureka par défaut : jusqu'à ~2 min de 503 via `lb://` après redéploiement | CONFIRMÉ | `registry-service.properties:10-13` |
| P-021 | Trois valeurs concurrentes pour les timeouts du config-client (jar / partagé / env) | CONFIRMÉ | `api-gateway/.../application.properties:6-7` ; `cloud-conf-yeyamo/application.properties:5-6` ; `docker-compose.yml:11-12` |
| P-025 | `/actuator/prometheus` exposé sur 28 services | CONFIRMÉ | `cloud-conf-yeyamo/application.properties:18` |
| P-026 | `DEBUG` résiduel | CONFIRMÉ | `discovery-service.properties:51` |
| P-032 | Route 14 `/api/v1/explore` exact sans contrôleur | CONFIRMÉ | `api-gateway.properties:129` |
| P-033 | Route 24 `/api/v1/partner/tickets` exact sans méthode racine | CONFIRMÉ | `ticket-service/.../presentation/controller/PartnerTicketController.java:29` |
| P-034 | Route 24 `/api/v1/partners/*/tickets/**` sans endpoint détecté | PROBABLE | `ticket-service/.../interfaces/rest/PartnerTicketController.java:3` |
| P-036 | Les 31 routes `/docs/**` mortes en production (`SPRINGDOC_*_ENABLED=false`) | CONFIRMÉ | `docker-compose.production.yml:92-93` |
| P-043 | `/api/v1/cities/{id}` servi par place-service alors que country-config l'expose aussi | CONFIRMÉ | `api-gateway.properties:48` ; `country-config-service/.../GeographyController.java:106` |
| P-044 | 4 endpoints `/api/v1/countries*` de place-service définitivement injoignables (code mort) | CONFIRMÉ | `place-service/.../CountryController.java:23,29,35,41` |
| P-045 | `routes[24].order` déclaré deux fois (−10 puis −200) | CONFIRMÉ | `api-gateway.properties:207,209` |
| P-053 | Aucun `/api/v1/messages/**` (ni route ni contrôleur) ; l'inbox est `/api/v1/messaging/conversations` | À VÉRIFIER | — |
| P-068 | Double rate limiting **au même ordre** sur la Gateway (ordre relatif indéfini) | CONFIRMÉ | `RedisRateLimitFilter.java:29` ; `HardeningAutoConfiguration.java:53` |
| P-070 | CORS Gateway vide par défaut, et `allowCredentials(true)` combiné à des patterns d'origine | CONFIRMÉ | `api-gateway/.../SecurityConfig.java:166-181` |
| P-071 | Deux systèmes de limites sous deux préfixes ; `yeyamo.security.requests-per-minute` de la Gateway non lu par son propre filtre | CONFIRMÉ | `api-gateway.properties:14-15` |
| P-093 | feed/discovery → ads sur le port 8080 (réel 8111), service `advanced` ; atténué par `yeyamo.ads.enabled=false` | CONFIRMÉ | `feed-service.properties:48`, `discovery-service.properties:36`, `feed-service.properties:42` |
| P-100 | **5 enveloppes d'erreur JSON** différentes ; `correlationId` absent du 429 et des `ProblemDetail` | CONFIRMÉ | `FallbackController.java:108` ; `RedisRateLimitFilter.java:107` ; `SecurityHardeningFilter.java:195` ; `InternalServiceTokenFilter.java:117` |
| P-112 | `yeyamo.kafka.topics.user-events` désigne deux topics différents selon le service | CONFIRMÉ | `gamification:16-17`, `recommendation:20,22`, `referral:28-29` |
| P-113 | `yeyamo.kafka.topics.post-events` : config morte | CONFIRMÉ | `feed-service.properties:33` |
| P-114 | Topics produits sans consommateur (`media.events`, `recommendation.events`, `referral.events`, `audit-events`) | PROBABLE | `media:28`, `recommendation:23`, `referral:31`, `analytics:30` |
| P-115 | `auth.events` consommé mais jamais produit (auth produit sur `user-events`) | PROBABLE | `notification-service.properties:16` vs `auth-service.properties:92` |
| P-117 | `listener.concurrency` défini sur un seul service | CONFIRMÉ | `analytics-service.properties:17` |
| P-120 | `spring.datasource.username=postgres` en clair | CONFIRMÉ | `auth-service.properties:5` |
| P-131 | Pools Redis configurés (jedis **et** lettuce) alors que ni `jedis` ni `commons-pool2` ne sont au classpath : config morte | CONFIRMÉ | `auth:27-29`, `place:27-29`, `country-config:38-40` + poms |
| P-141 | Pas de dégradation gracieuse sans OpenSearch : refus de démarrage (`service_healthy`) | CONFIRMÉ | `docker-compose.yml:1414-1423` |
| P-161 | `start_period` 60 s vs `CONFIG_REQUEST_READ_TIMEOUT` 180 s : marge très étroite au premier démarrage | PROBABLE | `deploy/service.Dockerfile:76` ; `docker-compose.yml:12` |
| P-162 | Dépendances implicites entre profils ; aucun `depends_on` vers country-config pourtant appelé par 6 services | À VÉRIFIER | `docker-compose.production.yml` |
| P-170 | Exclusion des services `advanced` effective en production tant que le profil n'est pas activé | CONFIRMÉ | `docker-compose.production.yml` |
| P-171 | `docker-compose.yml` local sans aucun `profiles:` ⇒ `up` démarre tout, y compris ads et graph | CONFIRMÉ | `docker-compose.yml` (0 occurrence) |
| P-172 | Aucune trace de `/tmp/yeyamo-ads.override.yml` dans le dépôt | À VÉRIFIER | — |
| P-186 | Nom d'utilisateur de base en clair dans la config partagée | CONFIRMÉ | `auth-service.properties:5` |
| P-187 | Mot de passe de base avec **valeur par défaut non vide** | CONFIRMÉ | `country-config-service.properties:11` |
| P-188 | Mot de passe Neo4j avec **valeur par défaut non vide** | CONFIRMÉ | `graph-service.properties:4` |
| P-193 | `management.info.env.enabled=true` sur le config-server | CONFIRMÉ | `config-server/src/main/resources/application.properties:47` |

### 10.4 ÉCARTÉ (hypothèses du contexte initial invalidées par le code)

| ID | Hypothèse | Pourquoi écartée |
|---|---|---|
| **P-017** | « Registry Eureka saturé par BCrypt » | Aucun bean `PasswordEncoder` dans le contexte de registry-service ⇒ `UserDetailsServiceAutoConfiguration` préfixe le mot de passe par `{noop}`. La comparaison est une égalité de chaînes. Seul `auth-service/security/SecurityConfig.java:64` déclare un `BCryptPasswordEncoder(12)`, dans un autre contexte |
| **P-016** | « Registry configuré comme client de lui-même » | `register-with-eureka=false` et `fetch-registry=false` (`registry-service.properties:4-5`) : le `defaultZone` auto-référent de la ligne 6 est inerte |
| **P-116** | « `content.events` / `postId` désynchronisés » | Topic aligné (`content-service.properties:29` ↔ défaut du listener) et champ présent (`JpaContentOutboxAdapter.java:8` ↔ `FeedEventConsumer.java:71`), avec idempotence et filtrage par `eventType` |
| **P-xxx** | « `/api/v1/public/feed` absent de la config Gateway » | Présent : `routes[12]` couvre `/api/v1/public/feed` **et** `/api/v1/public/feed/**` (`api-gateway.properties:114`), et la Gateway l'autorise sans jeton (`SecurityConfig.java:86-88`). Le vrai trou est `/api/v1/public/**search**` (P-050) |
| **P-xxx** | « `mem_limit 512m` pour la plupart des services » | **0 occurrence de `mem_limit`** dans le dépôt. En local, 7 services sur 34 ont `deploy: *java-limits` ; en production, tous ont 512 Mo via `*private-service` |
| **P-xxx** | « 72 routes » | 73 routes (`routes[0]`…`routes[72]`, sans trou) |
| **P-065** | Soupçon d'un `permitAll` sur tous les GET de country-config | La règle est bornée par `securityMatcher("/api/v1/countries", "/api/v1/countries/**")` (`config/SecurityConfig.java:50-52`) |
| **P-062** | Soupçon d'incohérence `iss`/`aud` entre émetteur et validateurs | auth-service émet avec `jwt.issuer=yeyamo-auth` / `jwt.audience=yeyamo-api` (`auth-service.properties:34-35`), valeurs identiques aux défauts de `StrictJwtDecoders` |
| **P-020** | Conflit `EUREKA_SERVER` vs `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` sur country-config | La chaîne est cohérente : le compose fournit `EUREKA_SERVER`, qui est la forme lue par `country-config-service.properties:59` |
| **P-081** | `fallbackPath` manquants | `@RequestMapping("/fallback/{service}")` capte les 40 valeurs |
| **P-072** | Propagation de `X-Correlation-ID` | Réinjecté dans la requête via `HttpServletRequestWrapper` (`CorrelationIdFilter.java:44-49`) |
| **P-194** | `spring-boot-devtools` en production | `<scope>runtime</scope> <optional>true</optional>` ⇒ exclu du jar exécutable |
| **P-096** | Clients inter-services tous mal durcis | `CountryConfigClient` est un contre-exemple correct : 2 s/2 s, circuit breaker, cache 60 s, port exact |
| **P-195** | Durcissement HTTP absent | Présent et complet (`SecurityHardeningFilter.java:104-126`) |

---

## 11. Plan de correction par lots

*Recommandations uniquement — aucun correctif n'a été appliqué. Les lots sont ordonnés : bloquants du parcours login/pays, puis Eureka/registre, puis Gateway, puis mémoire/démarrage, puis sécurité.*

### Lot 1 — Débloquer le parcours login/pays (P-001, P-003, P-069, P-002a, P-002b)

**Problèmes traités** : P-001, P-003, P-067, P-069, P-002a, P-002b, P-130.

**Fichiers à modifier**
- `api-gateway/src/main/java/.../filter/RedisRateLimitFilter.java` (méthode `clientHash`)
- `security-hardening-starter/src/main/java/.../SecurityHardeningFilter.java` (méthode `clientFingerprint`)
- `cloud-conf-yeyamo/application.properties` (ajouter `server.forward-headers-strategy=framework`)
- `docker-compose.yml` : retirer `JWT_ISSUER_URI` et `JWT_JWK_SET_URI` du bloc `country-config-service` (lignes 266-267) ; ajouter `CORS_ALLOWED_ORIGINS` et `INTERNAL_SERVICE_TOKEN` à l'ancre `*java-service-env`
- `cloud-conf-yeyamo/api-gateway.properties:18` (`security.rate-limit.fail-open`)
- `docker-compose.yml` service `redis` : ajouter `command: ["redis-server","--maxmemory","200mb","--maxmemory-policy","allkeys-lru"]`

**Justification technique**
1. `forward-headers-strategy=framework` fait que `request.getRemoteAddr()` retourne l'IP du client réelle extraite de `X-Forwarded-For`. C'est le seul moyen de rendre les deux limiteurs utilisables derrière Traefik. À ne déployer **qu'avec** une liste d'IP de confiance côté Traefik, sinon l'en-tête devient falsifiable et le limiteur contournable.
2. `JWT_JWK_SET_URI` non vide fait entrer `StrictJwtDecoders.create` dans la branche JWK (`StrictJwtDecoders.java:30-33`). Le supprimer rétablit la validation HMAC sur `jwt.secret`, cohérente avec les 33 autres services. `JWT_ISSUER_URI` ne correspond à aucune propriété (`jwt.issuer` est la bonne clé) : suppression sans effet fonctionnel.
3. `fail-open=true` sur le rate limiter évite qu'un incident Redis ne devienne une panne totale de l'edge. Compromis assumé : pendant l'incident, aucune limite n'est appliquée — acceptable face à un 503 généralisé, et c'est le comportement standard d'un limiteur d'edge.
4. `maxmemory-policy` permet à Redis d'évincer au lieu d'être OOM-killé.

**Risques**
- Changer la clé du limiteur **réinitialise tous les compteurs** : pic d'acceptation au déploiement.
- `fail-open=true` ouvre une fenêtre d'abus pendant une panne Redis.
- Si Traefik ne positionne pas `X-Forwarded-For`, `getRemoteAddr()` reste l'IP du proxy : vérifier avant/après (C-01).

**Impact sur les autres services** : `forward-headers-strategy` dans `application.properties` partagé modifie `getRemoteAddr()` pour **les 34 services**. Cela affecte les journaux (`client=` dans `SecurityHardeningFilter.java:188`) et les verrous de login. Souhaitable, mais à déployer en un seul passage pour éviter des comportements mixtes.

**Tests de non-régression**
- `GatewayFallbackIntegrationTest` et `GatewayConnectionPoolRegressionTest` (déjà présents) doivent rester verts.
- Nouveau test : 25 requêtes `POST /api/v1/auth/login` depuis **deux** `X-Forwarded-For` distincts ⇒ aucune des deux séries ne doit déclencher de 429.
- Nouveau test : `GET /api/v1/countries` **sans** jeton ⇒ 200 ; `GET /api/v1/admin/countries` **avec** un jeton ADMIN ⇒ 200 (valide la suppression du JWK set URI).
- Test Redis coupé ⇒ `POST /api/v1/auth/login` doit répondre 200/401, jamais 503.

**Retour arrière** : les 4 changements sont des variables d'environnement et des propriétés ⇒ `git revert` du commit + redéploiement. Les deux changements Java (`clientHash`, `clientFingerprint`) sont isolés dans une méthode privée chacun, sans changement de signature.

### Lot 2 — Budget de timeouts cohérent (P-004a, P-004b, P-080, P-022b, P-073)

**Fichiers à modifier** : `cloud-conf-yeyamo/api-gateway.properties` uniquement (aucun code Java).

**Justification technique** — rendre l'inégalité vraie dans **tous** les cas, pas seulement sur connexion chaude :

```properties
# Budget : lease 500ms + connect 1500ms + read 6000ms = 8000ms < timeLimiter 9000ms
yeyamo.gateway.httpclient.connection-request-timeout=500ms
yeyamo.gateway.httpclient.connect-timeout=1500ms
yeyamo.gateway.httpclient.read-timeout=6000ms
resilience4j.timelimiter.configs.default.timeout-duration=9s

# Le login a besoin de plus : Redis 2s + BCrypt(12) + 5 requetes SQL
resilience4j.timelimiter.instances.authService.timeout-duration=12s
resilience4j.circuitbreaker.instances.authService.base-config=default
resilience4j.circuitbreaker.instances.authService.failure-rate-threshold=70

# Les uploads media ne peuvent pas tenir dans un budget d'API
resilience4j.timelimiter.instances.mediaService.timeout-duration=60s
```

Externaliser `yeyamo.gateway.httpclient.*` règle P-022b : les valeurs deviennent ajustables sans recompilation. Les `instances.*` règlent P-080 et P-073. **Attention** : un `read-timeout` unique côté HttpClient5 ne peut pas être dépassé par une instance de TimeLimiter plus longue ; pour `mediaService`, il faut soit remonter le `read-timeout` global à ~60 s (ce qui dégrade la détection de lenteur partout), soit **sortir l'upload de la Gateway** (URL pré-signée R2 délivrée par media-service, le binaire ne traversant plus l'edge). La seconde option est la bonne : `R2_*` est déjà configuré (`docker-compose.production.yml:341-346`).

**Risques** : allonger le TimeLimiter à 9 s augmente le nombre de connexions simultanément louées (maxTotal 200 suffit pour ~22 req/s soutenues par route). Surveiller `httpcomponents.httpclient.pool.total.pending` publié par `GatewayHttpClientConfig.java:134-139`.

**Tests de non-régression** : `GatewayConnectionPoolRegressionTest` avec un upstream artificiellement lent à 7 s ⇒ attendre `reason=UPSTREAM_READ_TIMEOUT` (HttpClient5 gagne la course) et **jamais** `TIME_LIMITER_TIMEOUT`, et vérifier que le compteur `leased` revient à 0.

**Retour arrière** : purement propriétés ⇒ revert dans `cloud-conf-yeyamo` + `POST /actuator/refresh` ou redémarrage de la Gateway.

### Lot 3 — Eureka et registre (P-010 à P-013, P-015, P-018, P-019, P-097)

**Fichiers à modifier** : `cloud-conf-yeyamo/{auth,event,place,admin,analytics,discovery,feed}-service.properties` (supprimer les lignes `defaultZone` erronées), `cloud-conf-yeyamo/application.properties:13` (donner un défaut sûr), `registry-service/src/main/resources/application.properties`.

**Justification** : une seule source de vérité. Supprimer les 7 surcharges de `defaultZone` et laisser `application.properties` porter la valeur avec un défaut cohérent (`http://registry-service:8761/eureka/`). Ajouter `eureka.instance.instance-id=${spring.application.name}:${random.uuid}` et, pour la Gateway, `spring.cloud.inetutils.preferred-networks` pour rendre l'IP enregistrée déterministe (P-015). Réduire `eureka.server.response-cache-update-interval-ms` à 5000 pour raccourcir la fenêtre de 503 post-déploiement (P-019).

**Risques** : baisser le cache de réponse augmente la charge CPU du registre — mais P-017 étant écarté, il a de la marge. Changer `instance-id` crée des doublons transitoires dans le registre le temps de l'expiration des baux (45 s).

**Impact sur les autres services** : tous consomment `application.properties`. Déploiement en une passe, registre d'abord.

**Tests** : après démarrage, `/eureka/apps` doit lister exactement les services attendus, une instance chacun, avec le bon `instanceId` (C-02).

**Retour arrière** : revert `cloud-conf-yeyamo` ; les variables d'environnement du compose continuent de masquer les valeurs du dépôt, donc le risque réel est faible.

### Lot 4 — Routes Gateway (P-030, P-031, P-040, P-041, P-042, P-050, P-032, P-033, P-045, P-035, P-064)

**Fichier à modifier** : `cloud-conf-yeyamo/api-gateway.properties` ; `api-gateway/.../SecurityConfig.java` pour P-064.

**Justification, route par route**
- **P-040** : donner à `routes[1]` un `order` strictement inférieur à −100 (p. ex. `-110`), comme cela a été fait pour `routes[40]` face à `routes[3]`. C'est la correction minimale et cohérente avec la convention déjà en place dans le fichier.
- **P-041** : ajouter `/api/v1/admin/place-suggestions/**` et `/api/v1/admin/place-suggestions` aux prédicats de `routes[3]` (déjà en order −100, donc gagnant contre `routes[4]`).
- **P-042** : donner un `order` explicite à `routes[8]` (p. ex. `-100`) plutôt que de compter sur l'index.
- **P-030 / P-031** : supprimer `routes[37]` et `routes[38]` (chemins inexistants), ou les réécrire vers `/api/v1/culture/languages/**`. La route 30 couvre déjà le besoin.
- **P-050** : ajouter `/api/v1/public/search` aux prédicats de `routes[13]` (discovery-service), en cohérence avec l'autorisation déjà présente dans `SecurityConfig.java:86`.
- **P-032 / P-033** : retirer les prédicats exacts sans contrôleur, ou ajouter la méthode racine côté service.
- **P-045** : supprimer la ligne 207 (`routes[24].order=-10`) redondante.
- **P-035** : si le WebSocket est nécessaire, exposer `/ws/messaging` directement via Traefik vers messaging-service plutôt qu'au travers d'une Gateway servlet.
- **P-064** : supprimer la règle `/api/v1/admin/campaigns/**` → `authenticated()` pour que la règle `/api/v1/admin/**` → rôles admin s'applique.

**Risques** : tout changement d'`order` peut déplacer d'autres chemins. La matrice §5.2 et §5.4 doit être rejouée après modification.

**Tests de non-régression** : un test paramétré qui, pour chacun des **73** prédicats, appelle la Gateway avec un upstream bouchonné et vérifie l'identité du service cible — c'est la seule protection durable contre ce type de régression. À défaut, vérifier au minimum les 6 chemins corrigés et les 5 chemins du parcours critique.

**Retour arrière** : revert du fichier dans `cloud-conf-yeyamo` + rafraîchissement de la Gateway.

### Lot 5 — Mémoire et démarrage (P-150, P-151, P-152, P-153, P-160, P-005/P-060)

**Fichiers à modifier** : `docker-compose.yml` (ancre `*java-limits` appliquée partout, healthcheck Gateway), `docker-compose.production.yml` (réaffectation des profils), `cloud-conf-yeyamo/application.properties` (threads Tomcat).

**Justification**
1. **Profils** : déplacer `country-config-service` de `discovery` vers `core` (prérequis de l'écran de login) et `admin-service` de `advanced` vers un nouveau profil `backoffice`. Cela supprime les deux `up -d <service>` manuels de §8.4.
2. **Threads** : `server.tomcat.threads.max=50` et `accept-count=100` dans `application.properties` partagé. Sur `ActiveProcessorCount=1`, 200 threads ne font que convertir la surcharge en latence ; 50 threads refusent plus tôt et plus clairement, et réduisent la mémoire de pile réservée (P-151, P-153).
3. **Plafonds** : appliquer `deploy: *java-limits` aux 27 services locaux qui n'en ont pas, et **monter le plafond à 640 Mo** pour les services avec `-Xmx256m` (256 heap + ~120 metaspace + ~50 code cache + piles + direct). Alternative préférable : garder 512 Mo et descendre à `-Xmx192m`, ce qui tient mieux dans le budget serveur.
4. **Healthcheck Gateway** : ajouter le même bloc que `country-config-service` pour que Traefik ne route pas pendant le démarrage.

**Risques** : baisser `-Xmx` à 192 Mo peut provoquer des pauses GC plus fréquentes sur les services à cache (country-config, feed). Mesurer avant/après sur `jvm_memory_used_bytes` (`/actuator/prometheus`).

**Impact** : `server.tomcat.threads.max` dans la configuration partagée touche les 34 services ; vérifier que media-service (uploads longs) et messaging-service (WebSocket) ne sont pas étranglés — leur donner une surcharge dédiée si besoin.

**Tests** : démarrage échelonné de §8.4, puis `docker stats` et comparaison du RSS au plafond ; `GET /api/v1/countries` et `POST /api/v1/auth/login` sous 20 requêtes concurrentes sans 503.

**Retour arrière** : valeurs d'origine restaurables par revert ; aucun changement de schéma ni de données.

### Lot 6 — Appels inter-services (P-090, P-091, P-092, P-094, P-095, P-097, P-052)

**Fichiers à modifier** : `feed-service/.../UserServiceFollowingAuthorClient.java`, `notification-service/.../ContentOwnerClient.java`, `cloud-conf-yeyamo/{notification,admin,place,feed,discovery}-service.properties`, `media-service/.../InternalCultureMediaController.java`.

**Justification** : les 4 URL erronées (P-091 à P-095) ne sont possibles que parce qu'aucun appel ne passe par Eureka (P-097). Deux options :
- **Minimale** : corriger les ports (8090, 8086, 8111) et remplacer les deux `localhost` par les noms de service. Ajoute aussi des timeouts explicites sur les deux clients nus, en reprenant le patron de `CountryConfigClient` (2 s/2 s + circuit breaker + cache).
- **Structurelle** (recommandée) : introduire un `RestClient.Builder` `@LoadBalanced` partagé dans `shared-lib` et basculer les URL en `lb://<service>`. Les ports disparaissent de la configuration et une instance malsaine est retirée automatiquement.

Renommer `/service/v1/media/culture` en `/internal/media/culture` place l'endpoint sous `InternalServiceTokenFilter` (P-052).

**Risques** : l'option structurelle rend tous les appels inter-services dépendants de la fraîcheur du registre (P-019). Le renommage de l'endpoint media est un **changement de contrat** : identifier les appelants (culture-service `MediaAssociationClient`, place-service `MediaServiceSuggestionMediaVerifier`) et les modifier dans le même commit.

**Tests** : un test d'intégration par paire appelant/appelé ; vérifier qu'un appel vers un service arrêté échoue en moins de 3 s au lieu de pendre.

**Retour arrière** : par fichier ; le renommage d'endpoint doit être revert en bloc avec ses appelants.

### Lot 7 — Kafka (P-110, P-111, P-112, P-113, P-115)

**Fichiers à modifier** : `docker-compose.yml` (bloc `kafka-init`), `cloud-conf-yeyamo/feed-service.properties`, `cloud-conf-yeyamo/notification-service.properties`.

**Justification** : compléter `kafka-init` avec les 22 topics manquants (idempotent : `rpk topic create ... || true`) pour ne plus dépendre de l'auto-création. Ajouter à `feed-service.properties` les deux propriétés manquantes (`yeyamo.kafka.topics.user-events=user-events` **ou** l'alignement inverse selon la convention retenue) afin que les événements sociaux arrivent (P-111). Trancher une convention unique `<domaine>.events` et faire migrer `user-events`/`partner-events`/`campaign-events` (P-112).

**Risques** : renommer un topic en production **perd les offsets** du groupe de consommateurs et peut rejouer ou sauter des événements. Faire une migration en double-écriture : produire sur l'ancien **et** le nouveau topic pendant une fenêtre, basculer les consommateurs, puis retirer l'ancien. Ne pas renommer dans le même lot que la correction de P-111, qui est une simple propriété manquante.

**Tests** : publier un `social.muted` et vérifier la projection dans feed ; `rpk topic list` doit couvrir l'union des topics configurés.

### Lot 8 — Sécurité et hygiène (P-180 à P-196, P-024, P-025, P-063, P-066, P-190, P-191, P-192)

**Fichiers à modifier** : `docker-compose.yml`, `cloud-conf-yeyamo/{auth,admin,analytics,event,place}-service.properties`, `.gitignore`, `scripts/init-multiple-databases.sh`.

**Justification, par ordre de rapport bénéfice/risque**
1. **Immédiat, sans risque** : retirer les 8 fichiers `hs_err_pid*.log` / `replay_pid*.log` du suivi git (`git rm --cached`) et les ajouter à `.gitignore` (P-196). Ils exposent la ligne de commande et l'environnement des JVM.
2. **Immédiat** : remplacer les 32 occurrences `http://eureka:***@...` par `http://${EUREKA_USERNAME}:${EUREKA_PASSWORD}@...` dans `docker-compose.yml`, comme le fait déjà `docker-compose.production.yml:70-72`. Idem pour `POSTGRES_PASSWORD` et `NEO4J_PASSWORD`. Puis **faire tourner les secrets exposés** : ils sont dans l'historique git.
3. **Immédiat** : passer `show-details=always` à `when-authorized` sur les 5 services concernés (P-024), et retirer `prometheus` de la liste exposée au profit d'un `management.server.port` séparé, non publié.
4. **Court terme** : supprimer les publications de ports d'infrastructure de `docker-compose.yml` (5432, 6379, 9092, 9200, 9600, 7474, 7687, 8761, 8080) et ne garder que 8083. Pour le développement, garder un fichier `docker-compose.ports.yml` **non versionné** ou un profil `debug` explicite.
5. **Moyen terme** : un utilisateur PostgreSQL par service avec droits restreints à sa base (P-192), via `scripts/init-multiple-databases.sh`.
6. **Moyen terme** : passer la signature des JWT en asymétrique (RS256 / `jwt.jwk-set-uri`), auth-service seul détenteur de la clé privée, les autres services ne connaissant que la clé publique (P-066). L'infrastructure est déjà là (`StrictJwtDecoders` gère les deux modes) — et c'est précisément l'intention derrière le `JWT_JWK_SET_URI` mal câblé de P-003.
7. **Moyen terme** : jeton interne par appelant au lieu d'un secret unique (P-190) ; compte config-server par service (P-191).

**Risques**
- La rotation de `JWT_SECRET` **invalide toutes les sessions** : la supporter via `jwt.previous-secrets` (déjà prévu, `application.properties:56`) sur une fenêtre couvrant la durée de vie du refresh token (**90 jours**, `auth-service.properties:38`). Autrement dit : prévoir la rotation **avant** d'en avoir besoin en urgence.
- Le passage à des utilisateurs PostgreSQL dédiés casse le démarrage si les `GRANT` sont incomplets : tester base par base.
- Retirer les ports publiés casse les scripts locaux (`scripts/verify-local-stack.ps1`, `scripts/smoke-mobile-local.ps1`) : les adapter dans le même lot.

**Tests** : `git ls-files | grep -E 'hs_err|replay_pid'` doit être vide ; `curl` sans authentification sur `/actuator/health` d'auth-service ne doit plus montrer de détails ; chaque service doit démarrer avec son utilisateur de base dédié.

**Retour arrière** : la rotation de secret est la seule opération non triviale à annuler — conserver l'ancien secret dans `jwt.previous-secrets` est précisément le mécanisme de retour arrière.

---

## 12. À vérifier sur le serveur ou en local — commandes de LECTURE SEULE

*Aucune de ces commandes ne modifie quoi que ce soit. Les mots de passe sont saisis à la demande (`-u user` sans `:password`, curl invite alors à les taper) et ne sont jamais écrits sur la ligne de commande.*

### C-01 — P-001 : le limiteur voit-il l'IP du client ou celle du proxy ?

```bash
docker logs --since 10m yeyamo-production-api-gateway-1 2>&1 | grep -E "security_request_rejected|RATE_LIMIT" | tail -20
docker exec -it yeyamo-production-api-gateway-1 sh -c 'env | grep -i forward'
```
**Résultat qui confirme** : la même valeur `client=<hash>` pour des utilisateurs différents, et aucun `server.forward-headers-strategy` dans l'environnement.
**Résultat qui écarte** : des hachés `client=` variés sur une même minute.

### C-02 — P-010 à P-013, P-015 : contenu réel du registre

```bash
curl -s -u eureka -H 'Accept: application/json' http://localhost:8761/eureka/apps \
  | jq -r '.applications.application[] | "\(.name) \(.instance[].instanceId) \(.instance[].ipAddr) \(.instance[].status)"'
```
**Confirme P-015** : un `ipAddr` appartenant au sous-réseau `dokploy-network` (et non `yeyamo-network`) pour `API-GATEWAY`.
**Confirme P-010/P-011** : un service attendu **absent** de la liste, ou présent en double.
**Écarte** : 1 instance `UP` par service attendu, toutes sur le même sous-réseau `yeyamo-network`.

### C-03 — P-004b : valeur de `timeout-duration` réellement servie

```bash
curl -s -u <config-user> http://localhost:8080/api-gateway/default \
  | jq -r '.propertySources[].source | to_entries[] | select(.key|test("timelimiter|httpclient")) | "\(.key)=\(.value)"'
git -C cloud-conf-yeyamo fetch --dry-run origin daryl
git -C cloud-conf-yeyamo log --oneline -1 origin/daryl
```
**Confirme P-004b** : `timeout-duration=3s` servi alors que le dépôt contient `5s`, ou `origin/daryl` en avance sur `ce77b68`.
**Écarte** : `5s` servi et `origin/daryl` à `ce77b68`.

### C-04 — P-003 : la route `/auth/realms/**` existe-t-elle vraiment ?

```bash
curl -s -o /dev/null -w '%{http_code}\n' \
  http://localhost:8083/auth/realms/yeyamo/protocol/openid-connect/certs
docker logs --since 30m yeyamo-production-country-config-service-1 2>&1 \
  | grep -iE "jwk|openid-connect|realms|InvalidBearerToken" | tail -20
```
**Confirme** : `401` ou `404` sur le premier appel, et des erreurs de récupération de JWK dans les journaux de country-config.
**Écarte** : `200` avec un JSON de type JWKS.

### C-05 — P-004a, P-150, P-151 : pool de connexions et mémoire sous charge

```bash
curl -s -u <admin-token-ou-basic> http://localhost:8083/actuator/prometheus \
  | grep -E 'httpcomponents_httpclient_pool_(total|route)'
docker stats --no-stream --format 'table {{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}\t{{.CPUPerc}}'
docker inspect $(docker ps -q) --format '{{.Name}} {{.HostConfig.Memory}} {{.Config.Env}}' | grep -i xmx
```
*(`/actuator/prometheus` est exposé mais la Gateway exige une authentification sur tout sauf `/actuator/health/**` — cf. P-023. Si le 401 bloque, lire les jauges depuis les journaux de démarrage : `gateway_httpclient_pool_configured`.)*
**Confirme P-004a** : `pool_total_connections{state="leased"}` qui ne redescend pas à 0 après l'arrêt du trafic.
**Confirme P-151** : `MemPerc` > 85 % sur des conteneurs à `-Xmx256m`.

### C-06 — P-110 : topics Kafka réellement présents

```bash
docker exec -it yeyamo-production-kafka-1 rpk topic list
docker exec -it yeyamo-production-kafka-1 rpk cluster config get auto_create_topics_enabled
docker exec -it yeyamo-production-kafka-1 rpk group list
```
**Confirme** : `auto_create_topics_enabled false` **et** l'absence de `content.events` / `user-events` dans `rpk topic list`.
**Écarte** : tous les topics configurés sont listés.

### C-07 — P-162, P-005 : ce que démarrent réellement les profils

```bash
docker compose -f docker-compose.production.yml --profile core config --services
docker compose -f docker-compose.production.yml --profile core --profile social config --services
docker compose -f docker-compose.production.yml ps --all --format 'table {{.Service}}\t{{.State}}\t{{.Health}}'
```
**Confirme P-005** : `country-config-service` absent de la sortie `--profile core`.
**Confirme P-162** : une erreur de dépendance non résolue, ou au contraire un service hors profil démarré implicitement.

### C-08 — P-172 : par quel mécanisme ads-delivery-service a-t-il tourné ?

```bash
ls -la /tmp/yeyamo-*.yml 2>/dev/null
docker inspect $(docker ps -aq --filter 'name=ads-delivery') \
  --format '{{.Name}} {{index .Config.Labels "com.docker.compose.project.config_files"}} {{index .Config.Labels "com.docker.compose.service"}}'
grep -rn "COMPOSE_PROFILES\|COMPOSE_FILE\|--profile" /etc/dokploy 2>/dev/null
docker ps -a --filter 'name=ads' --format '{{.Names}}\t{{.CreatedAt}}\t{{.Status}}'
```
**Confirme** : le label `config_files` du conteneur nomme le fichier d'override exact qui l'a démarré. C'est la preuve directe, et c'est ce fichier (ou la variable Dokploy) qu'il faut supprimer pour l'exclure durablement.

### C-09 — P-189 : variables réellement injectées

```bash
docker exec -it yeyamo-production-country-config-service-1 sh -c 'env | cut -d= -f1 | sort'
docker exec -it yeyamo-production-api-gateway-1 sh -c 'env | cut -d= -f1 | sort'
```
*(`cut -d= -f1` n'affiche que les **noms** de variables, jamais les valeurs.)*
**Confirme P-003** : `JWT_JWK_SET_URI` présent dans l'environnement de country-config-service en production — ce que la fusion `extends` de Compose laisse prévoir mais que seul le conteneur peut prouver.
**Confirme P-002a/b** : `CORS_ALLOWED_ORIGINS` et `INTERNAL_SERVICE_TOKEN` absents.

### C-10 — P-130 : état de Redis

```bash
docker exec -it yeyamo-production-redis-1 redis-cli INFO memory | grep -E 'used_memory_human|maxmemory_human|maxmemory_policy'
docker exec -it yeyamo-production-redis-1 redis-cli DBSIZE
docker exec -it yeyamo-production-redis-1 redis-cli CONFIG GET requirepass
```
**Confirme** : `maxmemory_human:0B` et `maxmemory_policy:noeviction`, `requirepass` vide.

### C-11 — P-040, P-041, P-050 : routage réel d'un chemin

```bash
for p in /api/v1/places/00000000-0000-0000-0000-000000000000/events \
         /api/v1/admin/place-suggestions /api/v1/public/search \
         /api/v1/languages /api/v1/traditions ; do
  printf '%s -> ' "$p"
  curl -s -o /dev/null -w '%{http_code} %header{X-Gateway-Fallback-Reason}\n' "http://localhost:8083$p"
done
```
**Confirme** : `404` (le chemin atteint le mauvais service, qui ne le connaît pas) ou `503` avec un `service=` inattendu dans le corps. Comparer le champ `service` du corps JSON au service attendu.

### C-12 — P-024 : fuite de détails sur `/actuator/health`

```bash
for port in 8082 8084 8085 8096 8097 ; do
  printf '%s: ' "$port"
  curl -s "http://localhost:$port/actuator/health" | head -c 200 ; echo
done
```
**Confirme** : la réponse contient une clé `components` avec `db`, `redis`, `mail`, `diskSpace` sans authentification.

---

## 13. Annexe — commandes utilisées pour reproduire chaque constat

Toutes les commandes ci-dessous sont en lecture seule et s'exécutent à la racine du dépôt.

### Inventaire et configuration

```bash
# Services du compose et absence de profils (P-171)
grep -nE "^  [a-z0-9_-]+:" docker-compose.yml
grep -rn "profiles:" docker-compose.yml          # 0 resultat
grep -rn "profiles:" docker-compose.production.yml

# spring.application.name, ports, config.import, eureka (Phase 1 et 2)
for f in */src/main/resources/application.properties; do echo "=== $f";
  grep -nE "spring\.application\.name|server\.port|spring\.config\.import|eureka\." "$f"; done

# Ports et context-path cote config centralisee
grep -n "server.port\|context-path" cloud-conf-yeyamo/*.properties

# Limites memoire et healthchecks (P-150 a P-152, P-160)
grep -c "SERVICE_MODULE:" docker-compose.yml            # 34
grep -c "deploy: \*java-limits" docker-compose.yml      # 7
grep -c "mem_limit" docker-compose.yml                  # 0
grep -cE '^      - "[0-9]+:[0-9]+"' docker-compose.yml  # 37
```

### Eureka et config centralisée

```bash
# P-010 a P-014 : toutes les proprietes eureka de la config centralisee
grep -n "eureka" cloud-conf-yeyamo/*.properties

# P-010, P-002a, P-002b : variables absentes du compose local
grep -n "EUREKA_SERVER_URL\|CORS_ALLOWED_ORIGINS\|INTERNAL_SERVICE_TOKEN" docker-compose.yml  # 0 resultat
grep -n "EUREKA" docker-compose.yml | sed 's/eureka123/***/g'

# P-015 : absence de pilotage de l'interface reseau
grep -rn "ignored-interfaces\|preferred-networks\|instance-id\|ip-address" cloud-conf-yeyamo/   # seul prefer-ip-address

# Correspondance modules <-> fichiers de config (section 3)
python - <<'PY'
import os,re,glob
conf={os.path.basename(f)[:-11] for f in glob.glob('cloud-conf-yeyamo/*.properties')}-{'application'}
names={}
for d in (d for d in os.listdir('.') if os.path.isfile(os.path.join(d,'pom.xml'))):
    p=os.path.join(d,'src','main','resources','application.properties')
    if os.path.exists(p):
        m=re.search(r'^spring\.application\.name=(\S+)',open(p,encoding='utf-8').read(),re.M)
        if m: names[d]=m.group(1)
print('sans fichier cloud-conf :', sorted(set(names.values())-conf))
print('fichiers orphelins      :', sorted(conf-set(names.values())))
print('name != dossier         :', {d:n for d,n in names.items() if d!=n})
PY
```

### Routes Gateway et contrôleurs

```bash
# Nombre et bornes des routes (section 5.1)
grep -oE "routes\[[0-9]+\]" cloud-conf-yeyamo/api-gateway.properties | sort -u -t'[' -k2 -n | tail -3

# order declare deux fois (P-045)
grep -n "routes\[24\]\.order" cloud-conf-yeyamo/api-gateway.properties

# Extraction des 692 endpoints : NB l'extraction doit se faire sur le texte brut,
# de nombreux controleurs etant minifies sur une seule ligne.
grep -c "" feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/interfaces/rest/FeedController.java  # 2 lignes

# Les deux routes mortes (P-030, P-031)
grep -rn "languages\|traditions" --include=*.java culture-service/src/main/java/ \
  | grep -oE '"[^"]*(languages|traditions)[^"]*"' | sort -u

# /api/v1/public/search sans route (P-050)
grep -n "public/search" cloud-conf-yeyamo/api-gateway.properties          # 0 resultat
grep -rn "public/search" --include=*.java discovery-service/src/main/java/
grep -n "public/search" api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/SecurityConfig.java

# /auth/realms inexistant (P-067)
grep -rn "realms" cloud-conf-yeyamo/ */src/main/java/ 2>/dev/null         # 0 resultat
grep -n "JWT_JWK_SET_URI\|JWT_ISSUER_URI" docker-compose.yml

# /ws/messaging (P-035)
grep -rn "addEndpoint" --include=*.java messaging-service/src/main/java/
grep -n "gateway-server" api-gateway/pom.xml
```

### Sécurité, filtres, timeouts

```bash
# P-001 : cle du limiteur
grep -n "getRemoteAddr" api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/filter/RedisRateLimitFilter.java \
  security-hardening-starter/src/main/java/com/yeyamo/security/hardening/SecurityHardeningFilter.java
grep -rn "forward-headers-strategy" . --include=*.properties   # seul config-server/application-prod.properties

# P-017 : absence de PasswordEncoder hors auth-service
grep -rn "PasswordEncoder" --include=*.java . | grep -v /target/

# P-061, P-003 : remplacement du JwtDecoder et branche JWK
grep -n "JwtDecoder\|jwk-set-uri" security-hardening-starter/src/main/java/com/yeyamo/security/hardening/*.java

# P-080, P-004a : configuration resilience4j complete du parc
grep -rn "resilience4j" cloud-conf-yeyamo/ */src/main/resources/   # 5 lignes au total
grep -rn "yeyamo.gateway" cloud-conf-yeyamo/ api-gateway/src/main/resources/   # 0 resultat

# P-024, P-025 : actuator
grep -rn "management.endpoints.web.exposure\|show-details" cloud-conf-yeyamo/*.properties

# P-180 a P-188 : classification placeholder / valeur en clair, sans afficher les valeurs
grep -nE "(password|secret|secret-key|api-key|token|credential)[^=]*=" cloud-conf-yeyamo/*.properties \
  | sed -E 's/=\$\{[^}]*\}$/= PLACEHOLDER/; s/=\$\{.*/= PLACEHOLDER_AVEC_DEFAUT/; s/=.+$/= VALEUR_EN_CLAIR/'

# P-196 : fichiers de crash versionnes
git ls-files | grep -E "hs_err|replay_pid"
```

### Kafka, bases, Redis

```bash
# P-110 : topics crees vs topics utilises
sed -n '1069,1090p' docker-compose.yml
grep -rn "kafka.topics" cloud-conf-yeyamo/*.properties
grep -rhoE '@KafkaListener\([^)]*' --include=*.java */src/main/java/ \
  | grep -oE 'topics\s*=\s*[^,)]*' | sort | uniq -c

# P-111 : topic effectif de feed-service
grep -n "user-events" feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/infrastructure/messaging/FeedEventConsumer.java
grep -n "kafka.topics" cloud-conf-yeyamo/feed-service.properties
grep -n "topics.user-events" cloud-conf-yeyamo/user-service.properties cloud-conf-yeyamo/auth-service.properties

# P-116 : schema postId aligne
grep -rn "postId" --include=*.java content-service/src/main/java/ | grep "payload.put"

# Bases et Hikari
grep -rn "ddl-auto\|flyway.enabled" cloud-conf-yeyamo/*.properties
grep -oE "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE: [0-9]+" docker-compose.yml | sort | uniq -c
grep -n "max_connections" docker-compose.yml

# P-130, P-131 : Redis
grep -rn "maxmemory\|requirepass" docker-compose.yml docker-compose.production.yml   # 0 resultat
grep -rn "lettuce\|jedis" cloud-conf-yeyamo/*.properties
grep -ln "jedis\|commons-pool2" */pom.xml                                            # 0 resultat

# P-153 : pools de threads
grep -rn "server.tomcat\|threads.max" cloud-conf-yeyamo/ */src/main/resources/       # 0 resultat

# Appels inter-services (P-090 a P-097)
grep -rnE "^yeyamo\.[a-z.-]*url|SERVICE_URL|BASE_URL" cloud-conf-yeyamo/*.properties | grep -v swagger
grep -rln "RestClient\|WebClient\|RestTemplate\|@FeignClient" --include=*.java */src/main/java/
grep -rn "lb://" --include=*.java */src/main/java/                                   # 0 resultat
```

### Profils et périmètre « experience » / « advanced »

```bash
# Ou sont definis les profils (P-170 a P-172)
grep -rniE "\bexperience\b|\badvanced\b|COMPOSE_PROFILES|yeyamo-ads.override" \
  --include=*.sh --include=*.bat --include=*.ps1 --include=*.yml --include=*.md \
  --include=Makefile --include=*.json . | grep -v "^./.git"
# -> uniquement docker-compose.production.yml ; aucune trace de yeyamo-ads.override.yml

# Reseaux
grep -rn "dokploy" --include=*.yml --include=*.sh --include=*.md . | grep -v "^./.git"

# Etat du submodule de configuration
git -C cloud-conf-yeyamo rev-parse --abbrev-ref HEAD
git -C cloud-conf-yeyamo log --oneline -3
git -C cloud-conf-yeyamo status --porcelain
git ls-tree HEAD cloud-conf-yeyamo
```
