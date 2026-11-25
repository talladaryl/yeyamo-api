# R1 — Palier 0 : diagnostic de la stabilité de la publication

Branche `fix/local-stack-bootstrap`. **Aucune modification** : ce palier ne lit que du code et de la
configuration. Aucun `.env` lu ni affiché. Aucun `git commit`, aucune image construite, aucun
conteneur démarré.

| Palier | Objet | État |
|---|---|---|
| **0** | Diagnostic prouvé | **LIVRÉ** |
| 1 | Serveur : délais, disjoncteur, vignette, idempotence | NON COMMENCÉ |
| 2 | Mobile | NON COMMENCÉ |
| 3 | Mesure | NON COMMENCÉ |

## Résumé en une page

L'hypothèse est **partiellement fausse** sur son premier point et **juste** sur les deux autres.

1. **« La Gateway coupe au-delà de 5 secondes »** — faux en local. Le plafond réel y est de
   **10 secondes**, et il ne vient pas du TimeLimiter mais du client HTTP de la Gateway.
   Les 5 secondes sont la valeur de production.
2. **« L'envoi d'un média dépasse parfois ce plafond »** — **établi pour la vidéo** : ffmpeg tourne
   **dans la requête**, avec un budget de 20 s **par tentative** et **deux tentatives**, soit
   jusqu'à 40 s contre un plafond de 10 s. **Probable pour la photo**, pour une raison de JVM.
3. **« Le disjoncteur s'ouvre ensuite et fait échouer les requêtes légères »** — **établi comme
   mécanisme** : un seul disjoncteur `mediaService` couvre l'envoi **et** toutes les lectures de
   média. Deux nuances importantes : les 4xx et les 5xx ne comptent **déjà jamais** comme des
   échecs, et le minimum de 10 appels demandé au palier 1 est **déjà configuré**.

Et un **quatrième défaut, indépendant du symptôme mais plus grave** : la publication se fait en
**deux appels** (`POST /posts` puis `POST /posts/{id}/publish`), **sans clé d'idempotence**, et
« Réessayer » rejoue les deux depuis le début. Un échec survenu **après** la création du brouillon
produit donc **deux publications** pour un seul appui sur « Publier ». C'est exactement ce que la
règle 4 interdit, et c'est vrai dès aujourd'hui, avant toute correction.

---

# 1. Gateway

## 1.1 TimeLimiter

| Où | Valeur | Portée |
|---|---|---|
| [api-gateway.properties:668](cloud-conf-yeyamo/api-gateway.properties#L668) | `resilience4j.timelimiter.configs.default.timeout-duration=5s` | **en dur**, sans placeholder |
| [docker-compose.override.yml:182](docker-compose.override.yml#L182) | `SPRING_APPLICATION_JSON` → `configs.default` **12s**, `instances.authService` **12s** | local uniquement |

Aucune clé `resilience4j.timelimiter.instances.*` n'existe dans
`cloud-conf-yeyamo/` — vérifié sur l'ensemble des 33 fichiers. Il n'y a donc **aucune surcharge par
route** : chaque route hérite de `configs.default`.

`SPRING_APPLICATION_JSON` est prioritaire sur les propriétés importées du Config Server, donc en
**local** le TimeLimiter vaut **12 s**, et en **production** **5 s**.

Le TimeLimiter s'applique bien, malgré la Gateway servlet : `Resilience4JCircuitBreaker`
(spring-cloud-circuitbreaker-resilience4j 5.0.2) porte un `TimeLimiterRegistry` et un
`ExecutorService`, et décore l'appel avec les deux. Vérifié au bytecode.

## 1.2 Le vrai plafond : le client HTTP, pas le TimeLimiter

C'est le point que l'hypothèse manquait.

| Réglage | Défaut du code | Local |
|---|---|---|
| `connection-request-timeout` | 1 s ([GatewayHttpClientProperties.java:36](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientProperties.java#L36)) | **500 ms** ([override:166](docker-compose.override.yml#L166)) |
| `connect-timeout` | 2 s ([:39](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientProperties.java#L39)) | **1,5 s** ([override:167](docker-compose.override.yml#L167)) |
| `read-timeout` | **4,5 s** ([:49](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientProperties.java#L49)) | **10 s** ([override:168](docker-compose.override.yml#L168)) |

`read-timeout` est posé **deux fois** : en `socketTimeout` sur la connexion
([GatewayHttpClientConfig.java:60](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientConfig.java#L60)) **et** en `responseTimeout` sur la requête
([:94](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientConfig.java#L94)).

Et c'est **délibérément** sous le TimeLimiter — le commentaire de classe l'explique
([GatewayHttpClientConfig.java:44-48](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientConfig.java#L44)) : si le TimeLimiter gagnait la course, il annulerait le
thread ouvrier et laisserait une connexion fuitée que `RestClientProxyExchange` ne referme pas.

**Conséquence, et elle commande tout le palier 1** : ce `read-timeout` est **unique pour toute la
Gateway**. Il n'est pas réglable par route. Un TimeLimiter à 90 s sur la route d'envoi de média
**ne servirait à rien** : HttpClient5 couperait toujours à 10 s (4,5 s en production). Voir
§7.2.

## 1.3 Disjoncteurs

Un seul jeu de valeurs, `configs.default`, pour **tous** les disjoncteurs
([api-gateway.properties:664-667](cloud-conf-yeyamo/api-gateway.properties#L664)) :

| Paramètre | Valeur |
|---|---|
| `sliding-window-size` | 20 |
| `minimum-number-of-calls` | **10** |
| `failure-rate-threshold` | 50 % |
| `wait-duration-in-open-state` | **15 s** |

Aucune clé `resilience4j.circuitbreaker.instances.*`. Les trois routes concernées :

| Route | Lignes | Chemins couverts | Disjoncteur |
|---|---|---|---|
| `media-service` | [163-168](cloud-conf-yeyamo/api-gateway.properties#L163) | `/api/v1/media/**`, `/api/v1/media` | `mediaService` |
| `content-service` | [97-102](cloud-conf-yeyamo/api-gateway.properties#L97) | `/api/v1/posts/**`, `/api/v1/stories/**` | `contentService` |
| `feed-service` | [112-117](cloud-conf-yeyamo/api-gateway.properties#L112) | `/api/v1/feed/**`, `/api/v1/public/feed/**` | `feedService` |

**Un seul disjoncteur par service, pour l'écriture comme pour la lecture.** `mediaService` couvre
donc `POST /api/v1/media` (lourd, lent) et `GET /api/v1/media/{id}/content` (léger, chaud). Trois
envois lents suffisent, sur une fenêtre de 20 appels dont la moitié échoue, à **couper l'affichage
de toutes les images du Feed pendant 15 secondes**.

## 1.4 Ce qui compte comme un échec

**Réponse : les exceptions seulement, jamais un code de statut.**

Le filtre `CircuitBreaker` de spring-cloud-gateway-server-webmvc 5.0.2 ne lève
`CircuitBreakerStatusCodeException` que si le statut de la réponse appartient à l'ensemble
`statusCodes` de la configuration du filtre (vérifié au bytecode,
`CircuitBreakerFilterFunctions.lambda$circuitBreaker$5` : `Set.contains(statusCode)` puis `athrow`).
Les trois routes ne déclarent **que** `args.id` et `args.fallbackPath` — aucun `args.statusCodes`.
Cet ensemble est donc **vide**.

| Résultat en aval | Compté comme échec ? |
|---|---|
| 4xx | **non** |
| 5xx | **non** |
| `SocketTimeoutException` (read-timeout dépassé) | **oui** |
| `TimeoutException` (TimeLimiter) | **oui** |
| `ConnectTimeoutException`, `HttpHostConnectException` | **oui** |
| `ConnectionRequestTimeoutException` (pool saturé) | **oui** |

**Deux exigences du palier 1 sont donc déjà satisfaites** : « les 4xx ne comptent jamais comme des
échecs » et « un minimum d'appels avant ouverture (au moins 10) ». Je le signale pour ne pas
« corriger » ce qui fonctionne. En revanche, un envoi qui dépasse le plafond **est** une exception,
donc **il compte** — c'est bien ce mécanisme qui ouvre `mediaService`.

## 1.5 Limite de taille de corps

**Aucune, sur la Gateway.**

- La route `media-service` n'a qu'un filtre, `CircuitBreaker` ([:166](cloud-conf-yeyamo/api-gateway.properties#L166)) — pas de `RequestSize`.
- [application.properties:43](cloud-conf-yeyamo/application.properties#L43) : `server.max-http-request-header-size=16KB` — **en-têtes seulement**.
- Aucune propriété `spring.servlet.multipart.*` côté Gateway : elle ne décode pas le multipart, elle relaie le flux.
- La seule limite est côté media-service : [media-service.properties:46-47](cloud-conf-yeyamo/media-service.properties#L46) — `max-file-size` **100 Mo**, `max-request-size` **101 Mo**.

---

# 2. Chemin complet d'une publication sur le mobile

## 2.1 Écran

[src/app/(create)/publication.tsx](yeyamo-mobile-expo58/src/app/(create)/publication.tsx).
`src/app/(tabs)/create.tsx` n'est qu'une redirection.

`handlePublish` ([:143-191](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L143)) :

```
1. pour chaque média non encore envoyé :  POST /api/v1/media        (séquentiel)
2. POST /api/v1/posts                     → brouillon
3. POST /api/v1/posts/{id}/publish        → publication
4. (facultatif) POST challenge
```

## 2.2 Envoi des médias

| Point | Valeur |
|---|---|
| Route | `POST /api/v1/media` ([media.api.ts:78](yeyamo-mobile-expo58/src/features/media/media.api.ts#L78)) |
| Transport | `apiClient.post(endpoint, form, { timeout: 120_000 })` ([:102](yeyamo-mobile-expo58/src/features/media/media.api.ts#L102)) |
| `Content-Type` | **non posé** — React Native fabrique la frontière multipart |
| Nouvel essai | **aucun**, ni automatique ni manuel par média |
| Progression | **aucune** — pas de `onUploadProgress` |
| Médias déjà envoyés | **sautés** au nouvel essai ([publication.tsx:156](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L156) : `if (resolvedIds[asset.uri]) continue`) |

Les 120 s du client sont donc très au-dessus du plafond de la Gateway : **c'est toujours la Gateway
qui coupe**, jamais le mobile.

## 2.3 Création de la publication

| Point | Valeur |
|---|---|
| Routes | `POST /posts` ([post.api.ts:47](yeyamo-mobile-expo58/src/features/post/post.api.ts#L47)) puis `POST /posts/{id}/publish` ([:61](yeyamo-mobile-expo58/src/features/post/post.api.ts#L61)) |
| Corps | `{caption, visibility:'PUBLIC', catalogAssetId, mediaIds, hashtags, targetType?, targetId?}` |
| `Idempotency-Key` | **ABSENTE** |
| Délai | 15 s, le défaut du client ([client.ts:177](yeyamo-mobile-expo58/src/services/api/client.ts#L177)) |

## 2.4 Ce que la personne voit

| Échec | Code | Phrase affichée |
|---|---|---|
| Plafond Gateway dépassé, ou disjoncteur ouvert | 503 `SERVICE_UNAVAILABLE` | « Envoi du média impossible. Média 1 : Ce service est momentanément indisponible. Réessayez dans quelques instants. » ([errors.ts:136](yeyamo-mobile-expo58/src/services/api/errors.ts#L136)) |
| Coupure réseau | pas de statut | message de transport générique, même forme |
| Fichier trop gros | 413 `MEDIA_TOO_LARGE` | « Ce fichier est trop volumineux. » ([:219](yeyamo-mobile-expo58/src/services/api/errors.ts#L219)) |
| Format refusé | 415 `INVALID_MEDIA_CONTENT` | « Ce fichier n'est pas dans un format accepté… » ([:215](yeyamo-mobile-expo58/src/services/api/errors.ts#L215)) |
| Échec après le brouillon | 503 ou transport | « Publication finale impossible. … » ([publication.tsx:31](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L31)) |

La bannière porte « Réessayer » ([:197](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L197)), et
le contenu saisi **est** conservé : `persistDraft` écrit dans `useCreateStore`
([:78-80](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L78)) et l'état de l'écran n'est pas réinitialisé.

Le mobile lit bien `X-Gateway-Fallback-Reason`
([errors.ts:708](yeyamo-mobile-expo58/src/services/api/errors.ts#L708)) et le classe en
`service_unavailable` ([:695](yeyamo-mobile-expo58/src/services/api/errors.ts#L695)) — mais la **raison
précise n'est jamais montrée**, d'où « sans motif apparent ».

Côté Gateway, le repli répond **503** avec `code: SERVICE_UNAVAILABLE`
([FallbackController.java:109,116](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/controller/FallbackController.java#L109))
et l'en-tête `X-Gateway-Fallback-Reason` ([:36](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/controller/FallbackController.java#L36)), dont les valeurs utiles ici sont
`UPSTREAM_READ_TIMEOUT`, `TIME_LIMITER_TIMEOUT` et `CIRCUIT_OPEN` ([:44-67](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/controller/FallbackController.java#L44)).

---

# 3. media-service : ce qui se passe pendant `POST /api/v1/media`

Point d'entrée : [MediaController.java:36-47](media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/MediaController.java#L36).
**Tout le fichier est chargé en mémoire** : `file.getBytes()`
([:46](media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/MediaController.java#L46)).

`MediaApplicationService.uploadWithOutcome` ([:58-161](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L58)), **toutes les étapes synchrones, dans une seule `@Transactional`** :

| # | Étape | Ligne | Ordre de grandeur (local, 1 CPU) |
|---|---|---|---|
| 1 | MIME + octets magiques | [:66](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L66) | < 10 ms |
| 4 | **SHA-256 de tout le fichier** | [:82](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L82) | ~30 ms / Mo sans C2 |
| 4 | Idempotence : réutilisation du média identique | [:84-85](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L84) | 1 requête |
| 5 | Quota | [:88](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L88) | quelques ms |
| 6 | Transcodage audio | [:93-107](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L93) | sans objet ici |
| 7 | Écriture de l'original | [:115](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L115) | disque local |
| 10 | **Vignette** | [:131-142](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L131) | **voir ci-dessous** |
| 10 | Écriture de la vignette | [:136](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L136) | disque local |
| 11 | Quota consommé | [:149](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L149) | quelques ms |

**Rien n'est asynchrone.** La réponse ne part qu'une fois la vignette faite — ou échouée.

## 3.1 Vidéo : la cause établie

[VideoThumbnailStrategy.java](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java) :

| Fait | Ligne |
|---|---|
| Budget ffmpeg : `media.video.ffmpeg-timeout-seconds`, défaut **20 s** | [:21](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java#L21) |
| La vidéo entière est **réécrite sur disque** avant ffmpeg | [:30](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java#L30) |
| **Deux** tentatives : seek `00:00:01`, puis seek `0` | [:34](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java#L34), [:38](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java#L38) |
| `process.waitFor(timeout)` par tentative | [:58](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java#L58) |

Budget configuré : [media-service.properties:44-45](cloud-conf-yeyamo/media-service.properties#L44).
ffmpeg **est présent** dans l'image : installé et vérifié au build
([media-service/Dockerfile:9-11](media-service/Dockerfile#L9)) et par `INSTALL_FFMPEG: "true"`
([docker-compose.yml:875](docker-compose.yml#L875)).

**Pire cas : 40 secondes d'ffmpeg, dans la requête, contre un plafond de 10 s.** Même le cas normal
— une seule tentative sur une vidéo de 60 s filmée au téléphone, décodée sur **un** cœur — dépasse
très plausiblement 10 s.

Détail qui explique l'intermittence : quand la Gateway abandonne, **media-service continue** et
finit par enregistrer le média. L'envoi suivant du **même** fichier retombe sur l'idempotence
([:84](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L84)) et répond immédiatement. D'où « ça marche parfois, et pas d'autres fois » :
**le second essai réussit parce que le premier a fait le travail.**

## 3.2 Photo : cause probable

[ImageThumbnailStrategy](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/ImageThumbnailStrategy.java) est du Java pur — `ImageIO.read`, mise à l'échelle bicubique, `ImageIO.write`. Rapide **en principe**. Mais media-service tourne en local avec :

```
-Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m
-XX:MaxDirectMemorySize=64m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1
-XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError
```
([docker-compose.override.yml:67](docker-compose.override.yml#L67), appliqué à media-service par
[:394-397](docker-compose.override.yml#L394)), dans **512 Mo et 1,0 CPU**
([:117-121](docker-compose.override.yml#L117)).

Trois conséquences, cumulatives :

1. **`-XX:TieredStopAtLevel=1`** : pas de compilation C2. SHA-256 et la mise à l'échelle bicubique
   tournent en C1 seul, plusieurs fois plus lentement.
2. **`-Xmx192m` avec GC série sur 1 cœur** : une photo iPhone de 12 Mpx décodée en
   `TYPE_INT_RGB` fait ~48 Mo de tas, en plus du `byte[]` du fichier. Sur 192 Mo, cela provoque
   des pauses de collecte, variables d'un envoi à l'autre — **exactement la forme d'une panne
   intermittente sur un fichier identique.**
3. **`-XX:+ExitOnOutOfMemoryError`** : un fichier assez gros (la limite acceptée est de **100 Mo**,
   chargés intégralement en tas par `file.getBytes()`) **tue le conteneur**. Le disjoncteur
   `mediaService` s'ouvre alors pour 15 s, et **l'affichage de toutes les images échoue aussi** —
   le troisième point de l'hypothèse, dans sa version la plus brutale.

Je classe ce point **probable** et non **établi** : il demande la mesure du palier 3 pour être
chiffré. La vidéo, elle, est établie par la seule lecture du code.

## 3.3 Stockage

| Environnement | Adaptateur | Effet sur la durée |
|---|---|---|
| **Local** | `LocalObjectStorageAdapter` — `R2_ENABLED=false`, `MEDIA_STORAGE_LOCAL_ENABLED=true` ([docker-compose.yml:900-901](docker-compose.yml#L900)) | disque, négligeable |
| **Production** | `RoutedObjectStorageAdapter` → R2 ([media-service.properties:33](cloud-conf-yeyamo/media-service.properties#L33), `r2.enabled` défaut `true`) | **deux PUT distants** par envoi (original + vignette) |

Le stockage **n'est pas** la cause du symptôme local. En production il s'ajoutera au budget, contre
un plafond de **4,5 s** : à signaler pour le palier 1, pas à corriger ici.

---

# 4. content-service

## 4.1 Aucun appel à media-service

`createDraft` ([PostApplicationService.java:37-38](content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/PostApplicationService.java#L37)) et `publish`
([:41](content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/PostApplicationService.java#L41)) ne font que valider la cible, la référence et la géographie, enregistrer, et
écrire dans l'outbox. **Aucun client HTTP, aucune vérification de média, aucune attente de `READY`,
aucun délai.** Ces deux appels durent quelques dizaines de millisecondes.

**Le flux de publication n'est donc pas concerné par l'attente `READY` de P4cd** : les 6 tentatives
de 800 ms vivent dans
[partner-shared/media-photos.ts:45-46](yeyamo-mobile-expo58/src/features/partner-shared/media-photos.ts#L45) et ne servent
que les **événements** et les **offres**, dont le serveur refuse une image non `READY`. Écarté.

## 4.2 Idempotence : elle existe pour les stories, pas pour les publications

| | Story | Publication |
|---|---|---|
| En-tête accepté | `Idempotency-Key` ([StoryController.java:95](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/StoryController.java#L95)) | **aucun** ([PostController.java:8-10](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java#L8)) |
| Table | `story_create_idempotency` ([V8__add_story_create_idempotency.sql](content-service/src/main/resources/db/migration/V8__add_story_create_idempotency.sql)) | **aucune** |
| Entité / dépôt | `StoryCreateIdempotencyEntity`, `StoryCreateIdempotencyRepository` | **aucun** |

## 4.3 Le défaut de doublon, aujourd'hui

C'est le point le plus important de ce palier, et il n'était pas dans l'hypothèse.

```
POST /api/v1/posts            → brouillon créé, id renvoyé     [post.api.ts:47]
POST /api/v1/posts/{id}/publish → publication                   [post.api.ts:61]
```

L'identifiant du brouillon **n'est conservé nulle part** côté écran. « Réessayer »
([publication.tsx:197](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L197)) rappelle
`handlePublish()` depuis le début, qui rappelle `createPost.mutateAsync`
([:166](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L166)).

| Scénario | Résultat aujourd'hui |
|---|---|
| Échec à l'envoi d'un média | sain : les médias déjà envoyés sont sautés, rien n'est dupliqué |
| **Échec à `POST /posts` alors que le serveur l'a créé** (réponse perdue) | **doublon** au nouvel essai |
| **Échec à `/publish`** (brouillon créé, publication échouée) | **doublon** : un brouillon orphelin + une seconde publication |

La bannière dit alors « Publication finale impossible », ce qui invite précisément à réessayer.

---

# 5. Journaux

**Impossible : le démon Docker n'est pas démarré.**

```
failed to connect to the docker API at npipe:////./pipe/dockerDesktopLinuxEngine;
check if the path is correct and if the daemon is running
```

Aucun conteneur ne tourne, donc aucune ligne `TimeLimiter`, `TIME_LIMITER`, `CircuitBreaker`,
`fallback`, `Timeout` ni aucune réponse 5xx n'a pu être relevée, pour aucun des quatre services.
Le décompte par route et l'extrait demandés ne peuvent pas être fournis.

C'est précisément ce que le script du palier 3 doit produire. Les commandes de relevé, à lancer
**après** le démarrage de la pile, sont au §8.

*Observation au passage* : `docker compose` a averti que `BOOKING_QR_SECRET` n'est pas défini
(« Defaulting to a blank string »). C'est le secret de P5 ; il reste donc à générer. Je n'ai pas lu
`.env`, c'est `docker compose` lui-même qui l'a signalé.

---

# 6. Journaux fournis par l'utilisateur

**Aucun.** La section correspondante du prompt est vide. Rien à rapprocher.

---

# 7. Conclusion

## 7.1 Tableau des causes

| Cause | Preuve | Probabilité |
|---|---|---|
| **Vignette vidéo synchrone** : ffmpeg dans la requête, 20 s par tentative, **deux** tentatives, contre un plafond de 10 s | [VideoThumbnailStrategy:21,34,38,58](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java#L21) · [MediaApplicationService:131-146](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L131) · [override:168](docker-compose.override.yml#L168) | **ÉTABLIE** |
| **Un seul disjoncteur `mediaService`** pour l'envoi et les lectures : 15 s de panne de toutes les images après des envois lents | [api-gateway.properties:163-168](cloud-conf-yeyamo/api-gateway.properties#L163) · [:664-667](cloud-conf-yeyamo/api-gateway.properties#L664) | **ÉTABLIE** |
| **Aucune idempotence sur `POST /posts`**, flux en deux appels, « Réessayer » rejoue tout → **doublon** | [PostController:8,14](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java#L8) · [post.api.ts:47,61](yeyamo-mobile-expo58/src/features/post/post.api.ts#L47) · [publication.tsx:166,197](yeyamo-mobile-expo58/src/app/(create)/publication.tsx#L166) | **ÉTABLIE** (défaut distinct du symptôme) |
| **Le plafond réel est le `read-timeout` du client HTTP, non réglable par route** — 10 s en local, **4,5 s** en production | [GatewayHttpClientProperties:49](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientProperties.java#L49) · [GatewayHttpClientConfig:60,94](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientConfig.java#L60) · [override:168](docker-compose.override.yml#L168) | **ÉTABLIE** |
| **Contrainte JVM de media-service** : 192 Mo, GC série, C1 seul, 1 CPU, fichier entier en tas jusqu'à 100 Mo → lenteur variable sur photo | [override:67,394-397](docker-compose.override.yml#L67) · [MediaController:46](media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/MediaController.java#L46) · [media-service.properties:46-47](cloud-conf-yeyamo/media-service.properties#L46) | **PROBABLE** |
| **`-XX:+ExitOnOutOfMemoryError`** : une grosse vidéo tue le conteneur, le disjoncteur s'ouvre | [override:67](docker-compose.override.yml#L67) | **PROBABLE** |
| **Deux PUT R2 distants par envoi**, en production, contre 4,5 s | [media-service.properties:33](cloud-conf-yeyamo/media-service.properties#L33) · [RoutedObjectStorageAdapter:18](media-service/src/main/java/com/yeyamo_mobile/api/media_service/infrastructure/storage/RoutedObjectStorageAdapter.java#L18) | **PROBABLE (production seulement)** |
| « TimeLimiter global à 5 s » comme plafond local | [override:182](docker-compose.override.yml#L182) le porte à **12 s** | **ÉCARTÉE en local**, vraie en production |
| Les 4xx ouvrent le disjoncteur | ensemble `statusCodes` **vide** sur les trois routes ; seules les exceptions comptent | **ÉCARTÉE** |
| Minimum d'appels trop bas | `minimum-number-of-calls=10`, déjà la valeur demandée | **ÉCARTÉE** |
| Limites de débit | 1200 req/min, rafale 200 en local ([override:186-197](docker-compose.override.yml#L186)) ; `/api/v1/media` tombe dans le seau `api` ([RedisRateLimitFilter:155](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/filter/RedisRateLimitFilter.java#L155)) | **ÉCARTÉE** |
| Limite de taille de corps sur la Gateway | aucune ; seul media-service borne, à 100 Mo | **ÉCARTÉE** |
| content-service appelle media-service / attend `READY` | aucun client HTTP dans `createDraft` ni `publish` | **ÉCARTÉE** |
| L'attente `READY` 6×800 ms de P4cd | vit dans `partner-shared/media-photos.ts`, flux **événements et offres** seulement | **ÉCARTÉE pour les publications** |

## 7.2 L'obstacle que le palier 1 doit trancher

Le palier 1 demande « un délai propre aux routes d'envoi de média (90 secondes) », « le TimeLimiter
global reste à 5 secondes pour tout le reste ». **Tel quel, ce réglage ne produira aucun effet**, et
il faut le savoir avant d'écrire une ligne :

- un TimeLimiter par route est possible (`resilience4j.timelimiter.instances.mediaService.timeout-duration=90s`) ;
- mais `yeyamo.gateway.httpclient.read-timeout` est **un seul réglage pour tout le client HTTP de
  la Gateway**, posé en `socketTimeout` et en `responseTimeout`. Il n'existe pas de variante par
  route ;
- donc à 90 s de TimeLimiter et 10 s de `read-timeout`, HttpClient5 coupe **toujours** le premier,
  et le repli répond `UPSTREAM_READ_TIMEOUT` exactement comme aujourd'hui ;
- et le monter à 90 s globalement **inverserait l'ordre voulu** par
  [GatewayHttpClientProperties:44-48](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayHttpClientProperties.java#L44) pour toutes les autres routes : le
  TimeLimiter à 5 s gagnerait la course, annulerait le thread ouvrier et **fuiterait des
  connexions** — le défaut que ce réglage a été écrit pour empêcher.

**Ma recommandation** : ne pas chercher à allonger le plafond, mais à **rendre l'envoi rapide**.

1. **Vignette vidéo asynchrone** (point 3 du palier 1) : la requête rend `PROCESSING` en moins
   d'une seconde, et la vignette est fabriquée ensuite. Le plafond de 10 s cesse alors d'être un
   problème, sans toucher au client HTTP. Les images gardent leur vignette synchrone, comme exigé,
   parce que les événements et les offres en dépendent. Le mobile sait déjà lire cet état :
   `processingStatus` et `thumbnailStatus` sont tracés
   ([media.api.ts:106-113](yeyamo-mobile-expo58/src/features/media/media.api.ts#L106)).
2. **Un TimeLimiter de 20 s pour `mediaService` seulement**, avec `read-timeout` porté à 18 s :
   une marge honnête pour le téléversement d'un fichier lourd, qui laisse l'ordre
   `read-timeout < TimeLimiter` intact. 90 s n'est atteignable qu'en changeant le client HTTP de la
   Gateway, ce qui est une autre affaire que R1.
3. **Un disjoncteur distinct pour l'envoi** : scinder la route `media-service` en deux
   (`POST /api/v1/media*` → `mediaUpload`, le reste → `mediaService`), pour qu'un envoi lent ne
   coupe plus l'affichage des images.
4. **Idempotence de `POST /posts`** sur le modèle exact des stories, **et** conservation de
   l'identifiant du brouillon côté mobile : sans ce second point, l'idempotence seule ne suffit pas,
   parce que l'échec le plus probable est à `/publish`, où le brouillon existe déjà.
5. **Relever le tas de media-service en local** (`LOCAL_JAVA_TOOL_OPTIONS`) ou **abaisser
   `MEDIA_MULTIPART_MAX_FILE_SIZE`** : accepter 100 Mo dans un tas de 192 Mo avec
   `ExitOnOutOfMemoryError` est intenable. À décider, les deux sont défendables.

Les points 2 et 5 s'écartent de la lettre du palier 1. **Je ne les applique pas sans votre accord** —
le reste du palier 1 (points 1, 3 et 4 ci-dessus) est prêt à être écrit dès maintenant.

---

# 8. La mesure qui chiffrerait le reste

Trois relevés, à lancer après le démarrage de la pile. Je ne les ai pas lancés.

```powershell
# 1. La pile
docker compose up -d
docker compose ps

# 2. Les plafonds réellement chargés par la Gateway
curl.exe -s http://localhost:8083/actuator/configprops | findstr /i "timelimiter read-timeout"
docker compose logs api-gateway | Select-String "gateway_httpclient_pool_configured"

# 3. Les 24 dernières heures, par service
docker compose logs --since 24h api-gateway    | Select-String "TIME_LIMITER|UPSTREAM_READ_TIMEOUT|CIRCUIT_OPEN|fallback"
docker compose logs --since 24h media-service  | Select-String "Thumbnail|ffmpeg|OutOfMemory|Exit"
docker compose logs --since 24h content-service | Select-String "ERROR|5[0-9][0-9]"
docker compose logs --since 24h feed-service    | Select-String "ERROR|5[0-9][0-9]"

# 4. La durée réelle d'un envoi, vue de la Gateway et vue de media-service
#    (jeton et fichiers à vous ; aucune valeur n'apparaît dans ce rapport)
curl.exe -s -o NUL -w "gateway  %{http_code} %{time_total}s\n" -X POST ^
  -H "Authorization: Bearer <jeton>" -F "file=@photo.jpg" http://localhost:8083/api/v1/media
curl.exe -s -o NUL -w "direct   %{http_code} %{time_total}s\n" -X POST ^
  -H "Authorization: Bearer <jeton>" -F "file=@photo.jpg" http://localhost:8101/api/v1/media
```

L'écart entre les deux dernières lignes isole la Gateway du service. Et en appelant media-service
**directement sur 8101**, sans plafond de Gateway, on obtient la **vraie** durée de la vignette —
c'est le chiffre qui manque pour faire passer la photo de « probable » à « établie » ou
« écartée ».
