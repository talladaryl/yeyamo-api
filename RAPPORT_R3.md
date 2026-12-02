# R3 — Vérification du compose de production

Branche `main`. Aucun `.env` du dépôt lu ni affiché, aucun commit, aucun conteneur démarré,
aucune image construite.

**La commande vérifiée est celle de Daryl** : `docker compose -f docker-compose.production.yml`,
donc avec **un seul `-f`**. `docker-compose.yml` arrive par les `extends`, mais
`docker-compose.override.yml` **n'est pas chargé** — c'est tout l'enjeu du point 1.

Méthode : un `.env` factice écrit dans un dossier temporaire hors du dépôt, puis
`docker compose --env-file <factice> -f docker-compose.production.yml config`, et lecture de
la configuration **résolue**. Aucune valeur réelle n'a été lue.

---

## Point 1 — Les variables que seul l'override posait

28 paires (service, variable) de l'override changent un comportement. **25 n'arrivaient pas
en production**, et 15 d'entre elles sont fausses pour une raison précise : le défaut du
code vaut `8080`, ou — pire — le port d'un **autre** service.

### Les trois qui allaient déjà bien

| Variable | Service | Valeur reçue en production | D'où | Verdict |
|---|---|---|---|---|
| `ANALYTICS_SERVICE_URL` | admin-service | `http://analytics-service:8097` | `docker-compose.yml` (corrigé au lot A de R2) | **OK** |
| `CATALOG_SERVICE_URL` | place-service | `http://catalog-service:8088/api/v1/catalog/assets` | `docker-compose.yml` (lot A) | **OK** |
| `YEYAMO_SERVICES_EVENT_URL` | messaging-service | `http://event-service:8085` | défaut du code, **juste** | **OK** |

### Les cinq couvertes par `cloud-conf-yeyamo`

Absentes du compose de production, mais `cloud-conf-yeyamo` leur donne un défaut correct :
la production les reçoit quand même.

| Variable | Service | Valeur reçue | D'où | Verdict |
|---|---|---|---|---|
| `PLACE_SERVICE_URL` | booking-service | `http://place-service:8084` | `booking-service.properties:24` | **OK** |
| `PLACE_SERVICE_URL` | event-service | `http://place-service:8084` | `event-service.properties:54` | **OK** |
| `MEDIA_SERVICE_URL` | booking, content, event, place | `http://media-service:8101` | `*.properties`, 4 fichiers | **OK** |
| `USER_SERVICE_URL` | booking-service | `http://user-service:8086` | `booking-service.properties:27` | **OK** |
| `MEDIA_STORAGE_ROOT` | media-service | **sans objet** | `MEDIA_STORAGE_LOCAL_ENABLED=false` et `R2_ENABLED=true` en production : `media.storage.local.root` n'est jamais lu | **OK, non reprise** |

`MEDIA_STORAGE_ROOT` n'est délibérément **pas** ajoutée : l'ajouter laisserait croire à un
stockage sur disque qui n'existe pas en production.

### Les 15 valeurs fausses, corrigées

Toutes ajoutées au bloc du service dans `docker-compose.production.yml`, sous un commentaire
`R3`, avec le port interne réel relevé dans `SERVICE_PORT` de `docker-compose.yml`.

| Service | Variable | Défaut effectif | Réel | Ce que ça cassait |
|---|---|---|---|---|
| user-service | `YEYAMO_SERVICES_PLACE_URL` | `place-service:8080` | **8084** | port mort |
| partner-service | `YEYAMO_SERVICES_PLACE_SERVICE_URL` | `place-service:8080` | **8084** | port mort |
| partner-service | `YEYAMO_SERVICES_COMMERCE_URL` | `commerce-service:8087` | **8113** | 8087 est le port de **partner-service** |
| partner-service | `YEYAMO_SERVICES_CAMPAIGN_URL` | `campaign-service:8080` | **8110** | port mort |
| ticket-service | `YEYAMO_SERVICES_PARTNER_URL` | `partner-service:8080` | **8087** | statut partenaire invérifiable |
| ticket-service | `YEYAMO_SERVICES_USER_URL` | `user-service:8080` | **8086** | identité du porteur invérifiable |
| commerce-service | `YEYAMO_SERVICES_PARTNER_URL` | `partner-service:8080` | **8087** | port mort |
| interaction-service | `YEYAMO_SERVICES_PLACE_URL` | `place-service:8093` | **8084** | 8093 est **discovery-service** |
| interaction-service | `YEYAMO_SERVICES_BOOKING_URL` | `booking-service:8086` | **8102** | 8086 est **user-service** |
| interaction-service | `YEYAMO_SERVICES_EVENT_URL` | `event-service:8090` | **8085** | 8090 est **content-service** |
| notification-service | `CONTENT_SERVICE_URL` | `content-service:8080` | **8090** | notification sans contenu |
| notification-service | `USER_SERVICE_URL` | `user-service:8080` | **8086** | notification sans destinataire |
| culture-service | `YEYAMO_MEDIA_SERVICE_URL` | `media-service:8080` | **8101** | association de média impossible |
| analytics-service | `YEYAMO_SERVICES_PARTNER_URL` | `partner-service:8080` | **8087** | profil `advanced`, hors V1 |
| feed + discovery | `ADS_DELIVERY_SERVICE_URL` | `ads-delivery-service:8080` | **8111** | **inerte en V1** — voir ci-dessous |

**Trois défauts pointent vers le port d'un autre service**, et c'est le cas le plus
dangereux : l'appel **aboutit**, sur le mauvais service, et répond quelque chose
d'inattendu au lieu d'échouer franchement. `interaction-service` aurait demandé un lieu à
discovery-service, une réservation à user-service et un événement à content-service.

**Le cas des publicités.** `feed-service.properties:48` et `discovery-service.properties:36`
lisent `ADS_DELIVERY_SERVICE_URL` — et **non** le `YEYAMO_ADS_DELIVERY_SERVICE_URL` que pose
l'override, qui n'aurait donc rien corrigé même en production. C'est le bon nom qui est
posé. Mais c'est **inerte en V1** : `yeyamo.ads.enabled` vaut `false`, donc
`NoOpAdsDeliveryClient` est câblé et aucun appel ne part. Corrigé pour que l'adresse soit
juste le jour où le drapeau passera à `true`.

### `BOOKING_QR_SECRET` — le plus grave

| Variable | Service | Reçue en production avant R3 | Verdict |
|---|---|---|---|
| `BOOKING_QR_SECRET` | booking-service | **rien du tout** | **BLOQUANT, corrigé** |

Elle n'est posée **ni** par `docker-compose.yml`, **ni** par `cloud-conf-yeyamo` : seul
`docker-compose.override.yml` la passait. La production ne la recevait donc pas, et le
défaut du code est **vide**.

Conséquence : aucun QR de réservation n'est émis, et le contrôle à l'entrée répond **503**.
Un parcours client entier muet — réserver, recevoir son QR, le faire scanner — sans aucune
erreur au démarrage pour le signaler.

Posée en **`${BOOKING_QR_SECRET:?...}`** et non `:-` : mieux vaut un `docker compose config`
qui refuse de résoudre que des réservations sans QR. Même traitement que `JWT_SECRET`, qui
est déjà obligatoire.

### `YEYAMO_SERVICES_CATALOG_URL`, découverte au passage

| Service | Variable | Défaut | Réel |
|---|---|---|---|
| booking-service | `YEYAMO_SERVICES_CATALOG_URL` | `catalog-service:8091` | **8088** |

8091 est le port d'**interaction-service**. Ajoutée elle aussi.

### `MEDIA_THUMBNAILS_BACKFILL_ON_STARTUP` — rien à faire, comme demandé

Défaut `false` (`media-service/src/main/resources/application.properties:39`), et
`ThumbnailBackfillRunner` porte
`@ConditionalOnProperty(name = "backfill-on-startup", havingValue = "true")` : sans la
variable, le bean **n'existe pas**.

La production ne la pose pas, donc aucun rattrapage de vignettes au démarrage. C'est le bon
réglage pour un premier déploiement — il n'y a rien à rattraper sur une base vide. À poser
une seule fois, plus tard, si des médias d'avant R1 se retrouvaient sans vignette.

---

## Point 2 — Les contrôles de santé

### Ce que la production appliquait

| Portée | `start_period` | Source |
|---|---|---|
| 31 services Java | **60 s** | `HEALTHCHECK --start-period=60s` de l'image, `deploy/service.Dockerfile:89` |
| `config-server` | **90 s** | `docker-compose.yml` |
| `country-config-service` | **90 s** | `docker-compose.yml` |
| `registry-service` | **120 s** | `docker-compose.yml` |

**Les trois sont sous 300 s**, donc le réglage demandé s'applique à tout le monde.

Pourquoi 60 s ne suffit pas : au premier démarrage, plus de vingt JVM attendent le Config
Server pendant que le processeur est saturé. Une JVM qui met plus de 60 s à répondre
`readiness` n'est pas en panne — elle attend son tour. Dokploy, lui, voit `unhealthy`,
redémarre le conteneur, et le pic de charge recommence : la cascade de `Exited (255)` déjà
observée au premier démarrage local.

### Ce que R3 pose

**Deux ancres, et non une.** C'est la décision qui demande le plus d'explication.

```yaml
x-java-healthcheck: &java-healthcheck            # 31 services
  test:
    - CMD-SHELL
    - curl --fail --silent "http://127.0.0.1:$${SERVER_PORT}/actuator/health/readiness" || exit 1
  interval: 15s
  timeout: 5s
  retries: 20
  start_period: 300s

x-java-healthcheck-timings: &java-healthcheck-timings    # les 3 qui ont deja leur commande
  interval: 15s
  timeout: 5s
  retries: 20
  start_period: 300s
```

**Pourquoi la commande est redéclarée au lieu d'être héritée.** 31 services tirent leur
commande du `HEALTHCHECK` de leur **image**. Je ne peux pas vérifier depuis ce poste, sans
construire ni démarrer, si Docker conserve cette commande quand Compose fournit un bloc
`healthcheck` sans `test`. Si elle ne l'était pas, le résultat serait une sonde **vide** sur
31 services — bien pire que 60 s de tolérance. La commande est donc écrite à l'identique :
même endpoint, même forme.

`$${SERVER_PORT}` est échappé pour que Compose laisse passer la variable au shell du
conteneur au lieu de l'interpoler. Elle existe dans chaque image —
`deploy/service.Dockerfile:87`, `ENV SERVER_PORT=${SERVICE_PORT}` — donc **un seul texte
couvre les 31 ports différents**.

`config-server`, `registry-service` et `country-config-service` déclarent déjà leur commande
dans `docker-compose.yml`, et celle de config-server exige en plus `grep -q 'UP'`. Ils ne
reçoivent que les délais, pour que leur commande soit conservée telle quelle.

### Vérifié sur la configuration résolue

| Service | Commande dans la config résolue | `start_period` |
|---|---|---|
| `auth-service` (et les 19 autres du jeu V1) | `curl --fail --silent "http://127.0.0.1:$${SERVER_PORT}/actuator/health/readiness" \|\| exit 1` | **5m0s** |
| `config-server` | `curl --fail --silent http://localhost:8080/actuator/health/readiness \| grep -q 'UP' \|\| exit 1` — **son `grep` est conservé** | **5m0s** |
| `registry-service` | `curl … http://localhost:8761/actuator/health/readiness >/dev/null \|\| exit 1` | **5m0s** |
| `country-config-service` | `curl … http://localhost:8117/actuator/health/readiness >/dev/null \|\| exit 1` | **5m0s** |

**23 services** portent `start_period: 5m0s` avec les profils V1 : ce sont les 23 services
Java de ce jeu. Les 11 autres sont dans `advanced` et reçoivent le même réglage quand ce
profil est activé.

`postgres`, `redis`, `kafka`, `opensearch` et `neo4j` ne sont **pas** touchés : leurs sondes
sont adaptées à leur nature, et `postgres` a déjà `start_period: 10m`.

---

## Point 3 — `CULTURE_MEDIA_SERVICE_JWT_SECRET`

**Réellement lue en production, par les deux services.** Ajoutée à
`deploy/required-env.txt`.

| Côté | Fichier | Défaut |
|---|---|---|
| culture-service | `src/main/resources/application.properties:8` | **vide** |
| media-service | `src/main/resources/application.properties:12` | **vide** |

**Un secret vide ne dégrade pas, il casse** :

- `MediaAssociationClient:30` laisse `encoder = null`, et `validate()` lève `unavailable()`
  dès qu'une contribution porte une référence de média ;
- `CultureServiceTokenFilter:42-43` n'enregistre **aucun** décodeur, donc media-service
  refuserait le jeton de toute façon.

**32 octets au minimum**, vérifiés des deux côtés : en dessous, les deux services lèvent
une exception au démarrage. Et ce doit être la **même valeur** de part et d'autre.

**Aucun compose ne la passait** — ni base, ni override, ni production. Elle est maintenant
posée en `:?` sur culture-service **et** sur media-service.

Trois fichiers suivent :

| Fichier | Changement |
|---|---|
| `deploy/required-env.txt` | la variable, avec la raison et le minimum de 32 octets. **37 noms obligatoires** désormais |
| `.env.example` | la variable, plus `CULTURE_MEDIA_SERVICE_JWT_PREVIOUS_SECRET` pour une rotation (media-service accepte les deux le temps que les jetons en vol expirent, TTL de 2 minutes) |
| `scripts/check-production-env.sh` | contrôle de longueur à 32 |

`BOOKING_QR_SECRET` y était déjà (`required-env.txt:69`), avec son avertissement.

---

## Vérification de fin

| Résolution | Commande | Résultat |
|---|---|---|
| **celle de Daryl**, profils V1 | `docker compose --env-file <factice> -f docker-compose.production.yml config` | **exit 0** |
| production seule, les 5 profils | idem, `COMPOSE_PROFILES=core,discovery,social,experience,advanced` | **exit 0** |
| base + production | `-f docker-compose.yml -f docker-compose.production.yml` | **exit 0** |
| base seule | `-f docker-compose.yml` | **exit 0** |
| **local**, base + override | `docker compose config` | **exit 0** |
| `RequiredEnvTemplateTest` | `mvn -pl config-server test` | **3 tests, 0 échec** |
| `check-production-env.sh` | `bash -n`, puis essai sur un `.env` factice | syntaxe OK ; réclame bien la nouvelle variable ; **37 noms** tous présents dans `.env.example` |

Les 15 variables ajoutées sont toutes présentes dans la configuration résolue, au bon
service et avec le bon port.

**Deux secrets sont désormais obligatoires à l'interpolation** : `BOOKING_QR_SECRET` et
`CULTURE_MEDIA_SERVICE_JWT_SECRET`. Sans eux, `docker compose config` refuse de résoudre et
nomme la variable. C'est voulu : le défaut précédent était un démarrage silencieux suivi
d'un parcours client muet.

### Fichiers modifiés par R3

| Fichier | Changement |
|---|---|
| `docker-compose.production.yml` | 2 ancres de `healthcheck`, 34 services Java raccordés, et **15 variables distinctes** posées sur **12 services** — 20 lignes en tout, certaines variables servant plusieurs services |
| `deploy/required-env.txt` | `CULTURE_MEDIA_SERVICE_JWT_SECRET` |
| `.env.example` | les deux variables du jeton culture ↔ media |
| `scripts/check-production-env.sh` | contrôle de longueur de la nouvelle variable |

Aucune autre partie du dépôt n'est touchée. `docker-compose.yml`,
`docker-compose.override.yml` et `cloud-conf-yeyamo` sont **inchangés** : toutes les
corrections vivent dans le fichier de production, là où la valeur manquait.
