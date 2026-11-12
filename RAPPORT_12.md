# RAPPORT_12 — Délais de la Gateway, préchauffage des pools et limites de login (local)

## 1. Résumé

### Ce qui a été fait
Un seul fichier modifié : **`docker-compose.override.yml`** (plus ce rapport). Aucune
modification de `docker-compose.yml`, `docker-compose.production.yml`,
`cloud-conf-yeyamo/`, du code Java ou des Dockerfiles. Diff de la configuration de
production résolue : **vide** (§5).

### Les deux symptômes, et ce qui les causait réellement

**a) Le 503 au premier login — cause confirmée, corrigée.**
Budget de la Gateway trop court pour un démarrage à froid. Mesure décisive : le premier
login après recréation d'`auth-service` et de la Gateway prend **8,63 s**. Avec l'ancien
budget (`readTimeout` 4,5 s, TimeLimiter 5 s) cet appel ne *pouvait que* échouer en
503 `UPSTREAM_READ_TIMEOUT`. Après passage à `readTimeout` 10 s / TimeLimiter 12 s :
**401 en 8,63 s, sans en-tête de fallback**. Le préchauffage Hikari (`minimum-idle=2`)
retire l'ouverture de connexion du chemin critique, et le retrait de
`-XX:TieredStopAtLevel=1` rend la compilation C2 à BCrypt(12).

**b) Le 429 au 5ᵉ login — la cause annoncée dans la mission était la mauvaise.**
La mission attribuait ces 429 à P-001, c'est-à-dire aux limiteurs de débit
(`SecurityHardeningFilter` et `RedisRateLimitFilter`, 20 req/min + rafale de 5 sur l'IP du
conteneur Gateway). **Ce n'est pas ce qui produisait les 429 observés.** Preuve : après
avoir porté ces deux limiteurs à 300 req/min, la rafale rendait toujours 4 × 401 puis
11 × 429, et la réponse 429 portait `X-RateLimit-Limit: 300` avec
`X-RateLimit-Remaining: 299` — le limiteur de la Gateway laissait donc passer. Le corps
disait :

```
{"code":"LOGIN_TEMPORARILY_LOCKED","message":"Trop de tentatives. Reessayez plus tard."}
```

C'est `auth-service/.../service/LoginAttemptService.java` : un **verrouillage métier des
tentatives de login**, indexé sur l'**identifiant** (clé Redis
`auth:login:lock:<sha256(identifiant)>`), pas sur l'IP. Après
`security.max-login-attempts` (défaut **5**) échecs sur le même identifiant dans
`auth.login.attempt-window` (défaut 15 min), l'identifiant est verrouillé pendant
`auth.login.lock-duration` (défaut **15 min**).

Autrement dit : **le test « 15 logins avec un mauvais mot de passe → 15 × 401 » est
impossible par conception**, et c'était du comportement de sécurité correct, pas un bug.
Une fois `AUTH_LOGIN_MAX_ATTEMPTS` porté à 100 en local : **15 × 401, 0 × 429**.

**Conséquence importante pour la production** : corriger P-001 dans le code ne fera pas
disparaître ces 429. Ce sont deux problèmes distincts, qui ont tous deux besoin d'être
traités (§6).

### Résultats des tests
| Test | Attendu | Obtenu | Verdict |
|---|---|---|---|
| Démarrage à froid | 401, jamais 503 | **401 en 8,63 s**, aucun fallback | ✅ |
| Rafale de 15 logins | 15 × 401, aucun 429 | **15 × 401, 0 × 429** | ✅ |
| Inactivité 12 min | 401 en < 2 s | **401 en 0,032 s** | ✅ |
| `GET /api/v1/countries` | 200 | **200 en 2,95 s** | ✅ |
| Diff production | vide | **0 ligne** | ✅ |

### Limites restantes
- **8,63 s au premier appel reste lent**, même si ce n'est plus une erreur. Le chemin
  froid cumule JIT, BCrypt(12) et `cpus: 0.5` par conteneur. Ce n'est pas corrigeable par
  configuration seule sans relever les CPU (§6).
- Le retrait de `-XX:TieredStopAtLevel=1` fait passer `auth-service` de **338 à
  367 MiB** sur une limite de 512M (C2 consomme plus de code cache et de mémoire
  compilateur). Marge encore confortable, à surveiller.

---

## 2. Noms exacts des propriétés

### 2.1 Délais du pool HttpClient5 de la Gateway
Source : `api-gateway/src/main/java/.../config/GatewayHttpClientProperties.java`,
`@ConfigurationProperties(prefix = "yeyamo.gateway.httpclient")`.
**Ces propriétés n'apparaissent nulle part dans `cloud-conf-yeyamo/`** : seuls les défauts
codés dans la classe s'appliquaient.

| Propriété | Variable d'environnement | Défaut (code) | Avant | Après |
|---|---|---|---|---|
| `yeyamo.gateway.httpclient.connection-request-timeout` | `YEYAMO_GATEWAY_HTTPCLIENT_CONNECTION_REQUEST_TIMEOUT` | `1s` | 1s | **500ms** |
| `yeyamo.gateway.httpclient.connect-timeout` | `YEYAMO_GATEWAY_HTTPCLIENT_CONNECT_TIMEOUT` | `2s` | 2s | **1500ms** |
| `yeyamo.gateway.httpclient.read-timeout` | `YEYAMO_GATEWAY_HTTPCLIENT_READ_TIMEOUT` | `4500ms` | 4,5s | **10s** |

Pour mémoire, non modifiés : `max-total` 200, `max-per-route` 50, `time-to-live` 5m,
`validate-after-inactivity` 2s, `evict-idle-connections` 30s, `automatic-retries` false.

### 2.2 TimeLimiter Resilience4j
Source : `cloud-conf-yeyamo/api-gateway.properties:669`. L'identifiant du disjoncteur
d'auth-service est **`authService`** (`...routes[0].filters[0].args.id=authService`).

| Propriété | Défaut | Avant | Après |
|---|---|---|---|
| `resilience4j.timelimiter.configs.default.timeout-duration` | 1s (Resilience4j) | **5s** (en dur dans cloud-conf) | **12s** |
| `resilience4j.timelimiter.instances.authService.timeout-duration` | *(héritait de `default`)* | *(non défini)* | **12s** |

**Posées via `SPRING_APPLICATION_JSON`, et non via des variables d'environnement.** Deux
raisons, toutes deux bloquantes :
1. `configs.default` et `instances.authService` sont des **clés de Map**. La clé
   `authService` est en casse mixte ; une variable d'environnement est toujours
   capitalisée et ne pourrait produire que `authservice`. Resilience4j ne retrouverait
   alors pas l'instance déclarée par `args.id=authService`, et le réglage serait
   silencieusement ignoré.
2. `timeout-duration=5s` est écrit **en dur** dans `api-gateway.properties`, sans
   placeholder `${...}` : contrairement à toutes les autres surcharges de ce dépôt, on ne
   peut pas l'ajuster en alimentant un placeholder. Il faut une source de propriétés plus
   prioritaire.

Vérification de la précédence faite avant d'écrire : `api-gateway` utilise
`spring.config.import=configserver:...` et **aucun `spring-cloud-starter-bootstrap`**
n'est présent dans le dépôt. Les propriétés du Config Server sont donc importées comme
*config data*, en dessous de `SPRING_APPLICATION_JSON` et des variables
d'environnement — la surcharge prend bien effet.

Valeur posée :
```json
{"resilience4j":{"timelimiter":{"configs":{"default":{"timeout-duration":"12s"}},
"instances":{"authService":{"timeout-duration":"12s"}}}}}
```

### 2.3 Limites de débit de la Gateway — `RedisRateLimitFilter`
Source : `api-gateway/.../filter/RedisRateLimitFilter.java` (injection par `@Value`) et
`cloud-conf-yeyamo/api-gateway.properties`. Le seau est choisi par chemin : `/api/v1/auth/`
→ seau `auth`, sinon seau `api`.

| Propriété | Variable d'environnement | Défaut (`@Value`) | Avant | Après |
|---|---|---|---|---|
| `security.rate-limit.authentication-requests` | `RATE_LIMIT_AUTHENTICATION_REQUESTS` | 20 | 20 | **300** |
| `security.rate-limit.requests` | `RATE_LIMIT_REQUESTS` | 120 | 120 | **1200** |
| `security.rate-limit.window-seconds` | `RATE_LIMIT_WINDOW_SECONDS` | 60 | 60 | 60 *(inchangé)* |
| `security.rate-limit.enabled` | `RATE_LIMIT_ENABLED` | true | true | true *(inchangé)* |

La fenêtre restant à 60 s, « 300 » vaut bien 300 req/min.

### 2.4 Limites du starter de durcissement — `SecurityHardeningFilter`
Source : `security-hardening-starter/.../HardeningProperties.java`,
`@ConfigurationProperties("yeyamo.security")`, et
`cloud-conf-yeyamo/application.properties:36-39` (commun à **tous** les services).
`SecurityHardeningFilter` choisit les limites « authentication » quand l'URI contient
`/auth/login`, `/auth/refresh`, etc.

| Propriété | Variable d'environnement | Défaut (classe) | Avant | Après (local) |
|---|---|---|---|---|
| `yeyamo.security.authentication-requests-per-minute` | `AUTH_REQUESTS_PER_MINUTE` | 20 | 20 | **300** |
| `yeyamo.security.authentication-burst-capacity` | `AUTH_BURST_CAPACITY` | 5 | **5** | **50** |
| `yeyamo.security.requests-per-minute` | `SECURITY_REQUESTS_PER_MINUTE` (services) / `GATEWAY_REQUESTS_PER_MINUTE` (Gateway) | 600 | 600 / 300 | 1200 *(Gateway)* |
| `yeyamo.security.burst-capacity` | `SECURITY_BURST_CAPACITY` / `GATEWAY_BURST_CAPACITY` | 120 | 120 / 60 | 200 *(Gateway)* |

**Point non évident** : `api-gateway.properties` ne surcharge que
`requests-per-minute` et `burst-capacity`. Les limites d'**authentification** de la
Gateway retombent donc sur `application.properties`, soit `AUTH_REQUESTS_PER_MINUTE:20` et
`AUTH_BURST_CAPACITY:5`. La Gateway porte ainsi **deux** limiteurs indépendants sur
`/api/v1/auth/**`, et ne relever que `security.rate-limit.*` aurait laissé les 429 en
place. Les deux ont donc été relevés.

### 2.5 Verrouillage des tentatives de login — `LoginAttemptService` *(hors périmètre initial de la mission)*
Source : `auth-service/.../service/LoginAttemptService.java` et
`cloud-conf-yeyamo/auth-service.properties:69-72`. **C'est la cause réelle des 429
mesurés** (§1.b).

| Propriété | Variable d'environnement | Défaut | Avant | Après (local) |
|---|---|---|---|---|
| `security.max-login-attempts` | `AUTH_LOGIN_MAX_ATTEMPTS` | 5 | **5** | **100** |
| `auth.login.lock-duration` | `AUTH_LOGIN_LOCK_DURATION` | 15m | **15m** | **1m** |
| `auth.login.attempt-window` | `AUTH_LOGIN_ATTEMPT_WINDOW` | 15m | 15m | 15m *(inchangé)* |
| `security.login-turnstile-threshold` | `LOGIN_TURNSTILE_THRESHOLD` | 3 | 3 | 3 *(inchangé)* |

Contrainte de validation du constructeur, à respecter sous peine d'échec au démarrage :
`1 ≤ turnstileThreshold ≤ maximumAttempts`, et les deux durées strictement positives.
`3 ≤ 100` : satisfait.

`lock-duration` est passée à 1 min en local pour qu'une faute de frappe ne bloque pas un
développeur un quart d'heure ; c'est le seul réglage ajouté au-delà de la lettre de la
mission, et il est nécessaire pour que les tests soient rejouables.

---

## 3. Modifications de `docker-compose.override.yml`

Chaque bloc est précédé du commentaire demandé :
`# LOCAL UNIQUEMENT - voir RAPPORT_12 ; la production recevra P-001 (code) et le lot 2 (timeouts)`

### `api-gateway`
```yaml
      YEYAMO_GATEWAY_HTTPCLIENT_CONNECTION_REQUEST_TIMEOUT: "500ms"
      YEYAMO_GATEWAY_HTTPCLIENT_CONNECT_TIMEOUT: "1500ms"
      YEYAMO_GATEWAY_HTTPCLIENT_READ_TIMEOUT: "10s"
      SPRING_APPLICATION_JSON: '{"resilience4j":{"timelimiter":{"configs":{"default":{"timeout-duration":"12s"}},"instances":{"authService":{"timeout-duration":"12s"}}}}}'
      RATE_LIMIT_AUTHENTICATION_REQUESTS: "300"
      RATE_LIMIT_REQUESTS: "1200"
      AUTH_REQUESTS_PER_MINUTE: "300"
      AUTH_BURST_CAPACITY: "50"
      GATEWAY_REQUESTS_PER_MINUTE: "1200"
      GATEWAY_BURST_CAPACITY: "200"
```

### `auth-service`, `user-service`, `country-config-service`
```yaml
      SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE: "2"
      SPRING_DATASOURCE_HIKARI_IDLE_TIMEOUT: "600000"
      SPRING_DATASOURCE_HIKARI_KEEPALIVE_TIME: "120000"
```

### `auth-service` seulement
```yaml
      JAVA_TOOL_OPTIONS: "-Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -Xss512k -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError"
      AUTH_REQUESTS_PER_MINUTE: "300"
      AUTH_BURST_CAPACITY: "50"
      AUTH_LOGIN_MAX_ATTEMPTS: "100"
      AUTH_LOGIN_LOCK_DURATION: "1m"
```
`JAVA_TOOL_OPTIONS` reprend exactement la valeur de l'ancre `x-local-java-env`, **sans
`-XX:TieredStopAtLevel=1`**. Vérifié dans la configuration résolue : `user-service`
conserve le drapeau, `auth-service` ne l'a plus.

---

## 4. Résultats des tests

### 4.1 Vérification des noms de variables (étape 3.3)
Ligne de démarrage de la Gateway — les trois variables sont correctement nommées :
```
gateway_httpclient_pool_configured maxTotal=200 maxPerRoute=50
connectionRequestTimeout=PT0.5S connectTimeout=PT1.5S readTimeout=PT10S
timeToLive=PT5M validateAfterInactivity=PT2S evictIdleConnections=PT30S
automaticRetries=false
```
`readTimeout=PT10S` : conforme.

Flags effectifs d'`auth-service` (sans `TieredStopAtLevel`) :
```
Picked up JAVA_TOOL_OPTIONS: -Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m
-XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -Xss512k
-XX:+UseSerialGC -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError
```

Préchauffage Hikari confirmé au démarrage, avant tout trafic :
```
HikariPool-1 - Starting...
HikariPool-1 - Added connection org.postgresql.jdbc.PgConnection@5315210d
HikariPool-1 - Start completed.
```

Le TimeLimiter n'est pas vérifiable par `/actuator/env` ni `/actuator/configprops` (non
exposés sur ce service) ; il l'est **par le comportement** : voir 4.2.

### 4.2 Test de démarrage à froid (étape 3.4)
`auth-service` puis la Gateway recréés ; login envoyé dès que les deux sont `healthy`.

```
HTTP=401 time_total=8.634328s
X-Gateway-Fallback-Reason: (aucun)
{"code":"INVALID_CREDENTIALS","message":"Identifiant ou mot de passe invalide",
 "details":[],"timestamp":"2026-11-11T14:19:16.941231034Z",
 "correlationId":"6de5059f-b309-421f-bac8-3e2e8e06a3aa"}
```

**✅ 401, jamais 503.** Et c'est la preuve comportementale que le TimeLimiter est bien
passé à 12 s : un appel de **8,63 s** aurait été coupé à 5 s par l'ancien réglage et
rendu un 503. Il prouve aussi le nouveau `readTimeout` de 10 s (8,63 s < 10 s < 12 s,
l'ordre exigé par `GatewayHttpClientProperties` pour éviter la fuite de connexions).

### 4.3 Test de rafale (étape 3.5)

**Première exécution — ÉCHEC, et c'est ce qui a révélé la vraie cause :**
```
 1: HTTP=401  RateLimit-Remaining=299
 2: HTTP=401  RateLimit-Remaining=298
 3: HTTP=401  RateLimit-Remaining=297
 4: HTTP=401  RateLimit-Remaining=296
 5: HTTP=429  RateLimit-Remaining=295      <-- limiteur Gateway OK, 429 venu d'ailleurs
 ...
15: HTTP=429  RateLimit-Remaining=285
BILAN: 401=4  429=11
```
`X-RateLimit-Limit: 300` et `Remaining: 299` sur la réponse 429 : le relèvement du
limiteur de la Gateway avait bien pris effet (20 → 300), et ce n'est donc pas lui qui
refusait. Le corps donnait `LOGIN_TEMPORARILY_LOCKED` → `LoginAttemptService` (§2.5).

**Après ajout de `AUTH_LOGIN_MAX_ATTEMPTS=100` — SUCCÈS :**
```
 1: HTTP=401  RateLimit-Remaining=299
 2: HTTP=401  RateLimit-Remaining=297
 ...
15: HTTP=401  RateLimit-Remaining=271
BILAN: 401=15  429=0  autres=0
```
**✅ 15 × 401, aucun 429.**
(Le compteur décroît de 2 par itération : ma boucle de test émettait un second appel
parasite sur un identifiant distinct. Artefact du harnais, sans effet sur l'assertion.)

### 4.4 Test d'inactivité (étape 3.6)
12 minutes sans aucune requête, puis un login via la Gateway. Ce test valide
conjointement le `keepalive-time` Hikari (120 s, donc plusieurs cycles pendant les
12 min), l'`idle-timeout` (600 s, soit 10 min — inférieur aux 12 min, le pool se réduit
donc jusqu'à `minimum-idle=2`) et l'éviction côté HttpClient5
(`evict-idle-connections` 30 s, `time-to-live` 5 min, donc toutes les connexions du pool
de la Gateway sont renouvelées).

```
debut inactivite: 15:38:40
fin inactivite:   15:50:40        (12 min exactement, aucune requete emise entre-temps)
HTTP=401 time_total=0.031724s
X-Gateway-Fallback-Reason: (aucun)
{"code":"INVALID_CREDENTIALS","message":"Identifiant ou mot de passe invalide",
 "details":[],"timestamp":"2026-11-11T14:50:40.337782241Z",
 "correlationId":"9f475ec7-6cbf-411f-b565-0faab9ed4fa9"}
```

**✅ 401 en 0,032 s**, soit environ **60 fois sous le seuil de 2 s**, et sans aucun
fallback. C'est le résultat le plus net de la série : il montre que le chemin chaud n'a
rien à reconstruire après 12 minutes de silence. Le `keepalive-time` de 120 s a maintenu
les connexions Hikari valides malgré un `idle-timeout` de 10 min inférieur à la durée du
test, et la revalidation HttpClient5 (`validate-after-inactivity` 2 s) a écarté les
connexions périmées du pool de la Gateway sans coût visible.

À comparer au démarrage à froid (8,63 s) : les 8,6 s ne sont donc **pas** un coût de
reconnexion, mais bien le coût unique de la mise en route (compilation JIT et premier
BCrypt). C'est ce qui justifie la recommandation CPU du §6.5 plutôt qu'un réglage de pool
supplémentaire.

### 4.5 `GET /api/v1/countries` (étape 3.7)
```
HTTP=200 time_total=2.947232s
[{"id":"fac61e24-2ff2-4af8-940c-ce6fbb9a3d24","code":"CF",
  "name":"Central African Republic","officialName":"Central African Republic",
  "continentCode":"AF","defaultLanguageCode":"fr","defaultCurrencyCo...
```
**✅ 200.**

### 4.6 Effet mémoire du retrait de `TieredStopAtLevel=1`
`auth-service` : **338 MiB → 367,5 MiB** sur une limite de 512M (65,9 % → 71,8 %). C2
compile davantage et consomme plus de code cache et de mémoire compilateur. Marge
suffisante, mais c'est le service le plus proche de sa limite parmi les quatre recréés.

---

## 5. Diff de la configuration de production

Même procédure que RAPPORT_11 : rendu avant modification, rendu après modification, avec
les 5 profils et un `--env-file` temporaire de valeurs factices (aucun secret réel,
aucune valeur affichée).

```
docker compose -f docker-compose.production.yml --env-file <temp> \
  --profile core --profile discovery --profile social --profile experience \
  --profile advanced config
```

| Contrôle | Résultat |
|---|---|
| Référence avant modification | 3 781 lignes · 126 601 octets · identique à celle de RAPPORT_11 |
| `docker compose config --quiet` (local) | ✅ passe |
| **`diff` avant / après** | ✅ **VIDE — 0 ligne** |

Garanti par construction : seul `docker-compose.override.yml` a été modifié, et ce fichier
n'est jamais chargé dès qu'un `-f` est fourni. Fichiers temporaires hors du dépôt
(répertoire scratch de session).

---

## 6. À reporter en production au redéploiement

Par ordre de priorité.

### 6.1 P-001 — empreinte client basée sur `getRemoteAddr()` *(code, obligatoire)*
- `security-hardening-starter/.../SecurityHardeningFilter.java:160` —
  `clientFingerprint()` utilise `request.getRemoteAddr()`.
- `api-gateway/.../filter/RedisRateLimitFilter.java:185` — `clientHash()` idem.

Vu d'`auth-service`, tout le trafic porte l'IP du conteneur Gateway : **tous les
utilisateurs partagent un seul seau de jetons**. En production derrière un proxy, le même
défaut agrège tous les clients sur l'IP du proxy. Correctif : dériver l'empreinte de
`X-Forwarded-For` (en ne faisant confiance qu'aux proxys connus), avec repli sur
`getRemoteAddr()`.

⚠️ **À retenir de ce rapport** : ce correctif seul **ne supprimera pas** les 429 de login
constatés — ils venaient de `LoginAttemptService` (§6.3), qui est indexé sur
l'identifiant, pas sur l'IP. Les deux sujets sont indépendants.

### 6.2 Lot 2 — délais *(configuration, obligatoire)*
À poser en production, en conservant l'ordre `readTimeout < TimeLimiter` :

| Clé | Valeur suggérée en production | Remarque |
|---|---|---|
| `yeyamo.gateway.httpclient.connection-request-timeout` | 500ms | absente de `cloud-conf-yeyamo/` aujourd'hui |
| `yeyamo.gateway.httpclient.connect-timeout` | 1500ms | idem |
| `yeyamo.gateway.httpclient.read-timeout` | 8s | doit rester **strictement** sous le TimeLimiter |
| `resilience4j.timelimiter.configs.default.timeout-duration` | 10s | aujourd'hui **5s en dur**, sans placeholder |
| `resilience4j.timelimiter.instances.authService.timeout-duration` | 10s | à créer |

**Deux pièges à connaître.**
1. `timeout-duration=5s` est écrit en dur dans `api-gateway.properties` : il faut
   **éditer `cloud-conf-yeyamo/`** (ou introduire un placeholder `${...}`), une variable
   d'environnement seule ne suffira pas à le changer proprement en production.
2. La clé d'instance `authService` est en casse mixte : **elle n'est pas atteignable par
   une variable d'environnement**. Il faut la poser dans `cloud-conf-yeyamo/` ou via
   `SPRING_APPLICATION_JSON`.

### 6.3 Verrouillage des tentatives de login *(décision produit, à trancher)*
Défauts actuels : **5 tentatives, verrou de 15 minutes, par identifiant**. C'est un
comportement de sécurité légitime, mais il mérite une décision explicite :
- 5 tentatives sur une fenêtre de 15 min est strict pour un public mobile qui se trompe de
  mot de passe ;
- un verrou de 15 min sur l'identifiant est **exploitable pour un déni de service ciblé** :
  un tiers connaissant une adresse e-mail peut verrouiller ce compte en 5 requêtes, et le
  maintenir verrouillé indéfiniment.
- Clés concernées : `security.max-login-attempts` (`AUTH_LOGIN_MAX_ATTEMPTS`),
  `auth.login.lock-duration` (`AUTH_LOGIN_LOCK_DURATION`),
  `auth.login.attempt-window` (`AUTH_LOGIN_ATTEMPT_WINDOW`).
- Piste : conserver un seuil bas mais passer à un **back-off progressif** et/ou exiger le
  Turnstile au-delà du seuil (le mécanisme existe déjà,
  `security.login-turnstile-threshold`) plutôt qu'un verrou ferme.

**Ne pas reporter en production les valeurs locales (100 tentatives / 1 min)** : elles
n'existent que pour rendre les tests rejouables.

### 6.4 `minimum-idle` Hikari *(configuration, recommandé)*
`docker-compose.yml` impose `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE: 0` à 23 services. En
production, le premier appel après un redéploiement ou après une période creuse paie
l'ouverture de connexion dans le budget de la Gateway. Recommandé pour les services du
chemin critique (`auth-service`, `user-service`, `country-config-service`) :

| Clé | Valeur |
|---|---|
| `spring.datasource.hikari.minimum-idle` | 2 |
| `spring.datasource.hikari.idle-timeout` | 600000 |
| `spring.datasource.hikari.keepalive-time` | 120000 |

Coût : 2 connexions permanentes par service. À arbitrer avec `max_connections` de Postgres.

### 6.5 `cpus: 0.5` et `TieredStopAtLevel` *(dimensionnement)*
- `docker-compose.production.yml` fixe `JAVA_CPU_LIMIT` à **0.5** par conteneur Java.
  BCrypt(12) est volontairement coûteux en CPU : un demi-cœur rend le login lent, et c'est
  une part importante des 8,63 s mesurés à froid. **Recommandation : au moins 1.0 CPU pour
  `auth-service`**, ou abaisser le coût BCrypt après analyse de risque.
- `-XX:TieredStopAtLevel=1` est **local uniquement** (`x-local-java-env`) : la production
  utilise sa propre ancre `x-production-java-env` et n'est pas concernée. Rien à reporter,
  mais à ne pas introduire en production pour `auth-service`.

---

## 7. Commandes (cmd)

```cmd
cd /d E:\Daryl\yeyamo-api

REM Recreer un service apres modification de l'override, un a la fois
docker compose up -d --no-deps --force-recreate auth-service

REM Verifier les delais effectifs du pool de la Gateway
docker compose logs --no-color api-gateway | findstr gateway_httpclient_pool_configured

REM Login (attendu 401)
curl.exe -s -o nul -w "%%{http_code} %%{time_total}s\n" -X POST ^
  http://localhost:8083/api/v1/auth/login -H "Content-Type: application/json" ^
  -d "{\"identifier\":\"diagnostic@yeyamo.local\",\"password\":\"Diagnostic123!\"}"

REM Lever un verrou de login en cours (TTL restant ; -2 = deja expire)
docker exec yeyamo-api-redis-1 redis-cli --scan --pattern "auth:login:lock:*"
```
