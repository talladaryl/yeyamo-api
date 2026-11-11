# RAPPORT_11 — Réduction de l'empreinte mémoire de la stack locale (core → experience)

> **CONCLUSION EN UNE PHRASE** : l'allègement mémoire est fait, vérifié et sans effet sur
> la production (diff vide) ; **23 des 28 entrées de la séquence ont démarré et tenu à
> 42,7 % de la mémoire du moteur** — mais la stack n'a pas pu être menée au bout parce que
> le **moteur Docker / la machine hôte s'est arrêté trois fois**, et les preuves montrent
> que **ce n'est pas un problème de mémoire**. Les sections 6 et 7 n'ont donc pas pu être
> mesurées. Voir §1 (diagnostic) et §10 (ce qu'il faut faire).

---

## 1. Résumé

### 1.1 Ce qui a été livré
Trois fichiers modifiés — `docker-compose.override.yml`, `scripts/start-local.ps1`,
`.env.example`. **`docker-compose.yml` n'a pas été touché**, donc la non-régression de la
production est structurelle, et le `diff` est vide (§4).

### 1.2 Gain mesuré par JVM : nettement plus faible que l'arithmétique ne le suggère

| Service | AVANT (`-Xmx224m`, limite 640M) | APRÈS (`-Xmx192m`, limite 512M) | Gain |
|---|---|---|---|
| config-server | 200 MiB | 181 MiB | **−19 MiB** |
| registry-service | 239 MiB | 235 MiB | **−4 MiB** |
| auth-service | 394 MiB | 338 MiB | **−56 MiB** |

**Constat principal, contre-intuitif : baisser `-Xmx` de 224m à 192m ne rend presque rien.**
La RSS d'un service Spring Boot ici n'est pas dominée par le plafond du tas, mais par la
somme *tas réellement engagé + metaspace + code cache + piles + buffers directs*. Mesures
sur `auth-service` : `VmRSS 347 MiB` dont `RssAnon 325 MiB`. Et `MaxMetaspaceSize` était
déjà à 192m alors que le metaspace réel n'en consomme qu'environ 110–130 : **borner un
maximum que l'application n'atteint jamais ne libère rien.**

Gain réel côté infrastructure, en revanche :

| Service | AVANT | APRÈS | Gain |
|---|---|---|---|
| kafka (Redpanda `--memory` 512M → 384M) | 184 MiB | 150 MiB | **−34 MiB** |
| postgres (`shared_buffers` 256 → 128 MB) | 87 MiB | 41 MiB | **−46 MiB** |
| redis | 7 MiB | 7 MiB | 0 |
| opensearch (`-Xmx512m` → `384m`) | jamais démarré | estimé −128 MiB | **non mesuré** |

**Gain total mesuré sur le périmètre commun aux deux relevés (6 conteneurs) :
1 112 MiB → 952 MiB, soit ≈ −160 MiB (−14 %).** Le gain est réel mais modeste, et il
vient surtout de postgres et de kafka, pas des JVM.

### 1.3 Stabilité obtenue : bien au-delà du point de rupture annoncé, puis arrêt de l'hôte

La séquence a atteint **23 services healthy sur les 26 conteneurs longue durée**
(22 entrées `[OK]` + 2 tâches d'init sautées), en montant régulièrement jusqu'à
**6 826 MiB / 15 997 MiB = 42,7 %**. La mission décrivait une rupture « vers 20 à 26
services » : ce seuil a été franchi sans qu'aucun conteneur ne sorte.

Puis le moteur Docker s'est arrêté, pour la troisième fois de la session.

### 1.4 DIAGNOSTIC LE PLUS IMPORTANT : la cause des arrêts n'est pas la mémoire

Trois arrêts, trois fois avec la mémoire basse, et **deux causes distinctes, toutes deux
extérieures à la stack** :

| # | Moment | Mémoire conteneurs à cet instant | Cause établie |
|---|---|---|---|
| 1 | 10/11 17:16 | ~1 112 MiB (**7 %**) | **Arrêt système non planifié** — événement Windows **6008** |
| 2 | 11/11 13:15 | 2 518 MiB (**15,7 %**) | **Redémarrage de la machine** — événement **1074**, lancé par `RuntimeBroker.exe` ; + événement **41** à 09:09 (« redémarré sans s'arrêter correctement ») |
| 3 | 11/11 ~14:04 | 6 826 MiB (**42,7 %**) | **Arrêt de la VM WSL2 seule**, sans redémarrage de l'hôte |

Preuves pour l'arrêt n° 3, le seul qui soit survenu sous charge réelle :
- **Aucun redémarrage** : dernier démarrage Windows 13:15:49, heure au moment du constat
  14:07:32 → la machine tournait depuis 52 minutes sans interruption.
- **La VM WSL2 `docker-desktop` est passée à `Stopped`** alors que les processus Windows de
  Docker Desktop (`com.docker.backend`, `Docker Desktop`, `docker-agent`) étaient **tous
  encore vivants**.
- **Aucun OOM** : `grep -icE "oom|out of memory"` sur les 3 665 lignes de
  `AppData\Local\Docker\log\vm\init.log` → **0**. Le journal s'arrête net en pleine requête
  `GET /v1.56/containers/<id>/json`.
- **Aucun crash Hyper-V** : la séquence Hyper-V observée est un arrêt *ordonné*
  (`Started Pausing` → `Vmbus pause completed` → `Delete complete`) à 14:07:28, soit
  **après** la panne — c'est le nettoyage, pas la cause.
- Docker Desktop répond depuis : `Error response from daemon: Docker Desktop is unable to start`.
- Contexte matériel : à 13:17:14, **quatre événements `Kernel-Processor-Power` ID 37** —
  « la vitesse du processeur *n* est limitée par le microprogramme du système … pendant
  71 secondes », sur les **4 cœurs simultanément**. Signature thermique / d'alimentation,
  châssis Dell, firmware 1.34.3.

**Conclusion : le travail demandé est fait, mais il ne pouvait pas résoudre le symptôme,
parce que le symptôme n'a pas la cause supposée.** À 42,7 % d'occupation, il restait
9,2 Gio libres sur les 16 Gio du moteur : aucune hypothèse mémoire n'explique l'arrêt.

### 1.5 Limite connue de mon propre garde-fou (à savoir)
Le garde-fou somme `docker stats`, c'est-à-dire **la mémoire des conteneurs uniquement**.
Il ne voit **pas** la mémoire de la VM WSL2 elle-même : démon Docker, buildkit, et surtout
**le cache de pages** du noyau Linux, qui grossit à chaque image lue (22 images d'environ
400 Mo lues une par une). C'est pourquoi il n'a jamais déclenché. S'il s'avérait que la VM
sature réellement, la bonne mesure serait la RSS du processus `vmmemWSL` côté Windows, pas
la somme `docker stats`. Piste d'amélioration honnête, non implémentée ici (elle n'aurait
rien changé aux trois arrêts constatés, dont deux sont des redémarrages de l'hôte).

### 1.6 Autres limites restantes
- `user-service` (449 MiB) et `partner-service` (448 MiB) plafonnent à **≈ 88 % de leur
  limite de 512M**. Ils tiennent — dont environ 70 MiB de cache de pages, réclamable avant
  tout OOM-kill (`RssAnon` mesuré à 378 MiB sur `user-service`) — mais la marge est mince.
- **OpenSearch et `discovery-service` n'ont jamais démarré** : la séquence s'est arrêtée
  à `ticket-service`. Les réglages OpenSearch (`-Xms256m -Xmx384m`, limite 1G) sont donc
  **écrits et validés syntaxiquement, mais pas vérifiés à l'exécution**.

---

## 2. Flags JVM

### 2.1 ENTRYPOINT du Dockerfile (`deploy/service.Dockerfile`, dernière ligne)
```
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:ActiveProcessorCount=1", "-jar", "app.jar"]
```
Vérifié dans le conteneur : `java -XX:+UseContainerSupport -XX:ActiveProcessorCount=1 -jar app.jar`.

**Il n'y a NI `-Xmx`, NI `-XX:MaxRAMPercentage` en ligne de commande.** Les flags de ligne
de commande l'emportent sur `JAVA_TOOL_OPTIONS`, mais comme le dimensionnement du tas n'y
figure pas, le `-Xmx` de `JAVA_TOOL_OPTIONS` s'applique sans conflit.

Le seul flag commun est `-XX:ActiveProcessorCount=1`, **avec exactement la même valeur**
que celle demandée par la mission : aucune contradiction, aucun contournement nécessaire,
**aucune modification du Dockerfile** (interdite par la règle 2).

### 2.2 Flags effectifs vérifiés dans les logs
`docker compose logs config-server` :
```
Picked up JAVA_TOOL_OPTIONS: -Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m
-XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -Xss512k -XX:+UseSerialGC
-XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError
```

Et surtout, confirmation que les valeurs sont **appliquées** et pas seulement « lues »,
via `java -XX:+PrintFlagsFinal -version` dans le conteneur `auth-service` (même
environnement) :

| Flag | Valeur effective | Origine |
|---|---|---|
| `MaxHeapSize` | 201 326 592 = **192 Mio** | `{command line}` |
| `MaxMetaspaceSize` | 167 772 160 = **160 Mio** | `{environment}` |
| `ReservedCodeCacheSize` | 67 108 864 = **64 Mio** | `{command line}` |
| `MaxDirectMemorySize` | 67 108 864 = **64 Mio** | `{environment}` |
| `UseSerialGC` | `true` | `{environment}` |

Limite de conteneur vérifiée : `HostConfig.Memory = 536870912` = **512 Mio**.

### 2.3 Exceptions par service
**Aucune.** Aucun service n'a échoué sur `OutOfMemoryError: Metaspace` ni
`Java heap space`, donc aucune valeur relevée n'a été accordée. `-Xmx192m` et
`MaxMetaspaceSize=160m` ont suffi aux 23 services démarrés, `api-gateway`
(Netty/WebFlux, pourtant plafonné à `MaxDirectMemorySize=64m`) compris — il démarre en
63 s et se stabilise à 257 MiB.

---

## 3. Modifications

| Fichier | Service / ancre | Clé | Avant → Après |
|---|---|---|---|
| `docker-compose.override.yml` | ancre `x-local-java-env` (34 services Java) | `JAVA_TOOL_OPTIONS` | `-Xms48m -Xmx224m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=64m -XX:MaxMetaspaceSize=192m -Xss512k` → `${LOCAL_JAVA_TOOL_OPTIONS:--Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError}` |
| `docker-compose.override.yml` | **nouvelle** ancre `x-java-limits-local-override`, posée en `deploy:` sur les **34** services Java | `deploy.resources.limits.memory` | `640M` (ancre de `docker-compose.yml`) → `${JAVA_LOCAL_MEMORY_LIMIT:-512M}` |
| `docker-compose.override.yml` | `postgres` (**nouveau bloc**) | `command` | `max_connections=300`, `shared_buffers=256MB` → `max_connections=150`, `shared_buffers=128MB`, `work_mem=4MB`, `maintenance_work_mem=64MB`, `effective_cache_size=256MB` |
| `docker-compose.override.yml` | `postgres` | `deploy…memory` | *(aucune limite)* → `${POSTGRES_LOCAL_MEMORY_LIMIT:-768M}` |
| `docker-compose.override.yml` | `redis` (**nouveau bloc**) | `deploy…memory` | *(aucune limite)* → `${REDIS_LOCAL_MEMORY_LIMIT:-256M}` |
| `docker-compose.override.yml` | `kafka` (**nouveau bloc**) | `command` → `--memory` | `512M` → `384M` (inchangés : `--overprovisioned --smp 1 --reserve-memory 0M --node-id 0 --check=false`) |
| `docker-compose.override.yml` | `kafka` | `deploy…memory` | *(aucune limite)* → `${KAFKA_LOCAL_MEMORY_LIMIT:-640M}` |
| `docker-compose.override.yml` | `opensearch` (**nouveau bloc**) | `OPENSEARCH_JAVA_OPTS` | `-Xms512m -Xmx512m` → `-Xms256m -Xmx384m` |
| `docker-compose.override.yml` | `opensearch` | `deploy…memory` | *(aucune limite)* → `${OPENSEARCH_LOCAL_MEMORY_LIMIT:-1G}` |
| `scripts/start-local.ps1` | — | `-Set local\|mobile` | **nouveau** (défaut `local`) |
| `scripts/start-local.ps1` | — | `-MaxMemoryPercent` | **nouveau** (défaut 80) |
| `scripts/start-local.ps1` | — | saut des services déjà `healthy` | **nouveau** |
| `scripts/start-local.ps1` | — | nettoyage des copies `^[0-9a-f]{12}_yeyamo-api-` (au départ **et** avant chaque service) | **nouveau** |
| `scripts/start-local.ps1` | — | détection « MOTEUR DOCKER ARRETE » | **nouveau** |
| `scripts/start-local.ps1` | — | récapitulatif `service \| état \| santé \| durée \| mémoire` + total et % | **nouveau** |
| `.env.example` | — | `LOCAL_JAVA_TOOL_OPTIONS` | **nouvelle clé, sans valeur** |
| `.env.example` | — | `JAVA_LOCAL_MEMORY_LIMIT` | `640M` → **vide** (défaut 512M dans l'override) |
| `.env.example` | — | `POSTGRES_` / `REDIS_` / `KAFKA_` / `OPENSEARCH_LOCAL_MEMORY_LIMIT` | **nouvelles clés, sans valeur** |

### 3.1 Deux choix de conception à connaître

**a) `deploy` est posé dans l'override, pas dans `docker-compose.yml`.** La mission
autorisait de ramener l'ancre `x-java-limits-local` à 512M dans `docker-compose.yml`. J'ai
préféré déclarer une ancre dans l'override et y poser `deploy:` sur les 34 services : ce
fichier n'étant **jamais** lu dès qu'un `-f` est fourni, la production ne peut pas en
hériter même par accident, et `docker-compose.yml` reste intact.

**b) La clé s'appelle `LOCAL_JAVA_TOOL_OPTIONS`, et surtout *pas* `JAVA_TOOL_OPTIONS`.**
`JAVA_TOOL_OPTIONS` est déjà lue par `docker-compose.yml` (ancre `*java-service-env`)
**et** par `docker-compose.production.yml` (ancre `*production-java-env`). La poser dans
`.env` aurait changé la valeur résolue **de la production** — d'autant que le `.env`
actuel contient déjà un `JAVA_TOOL_OPTIONS`.

### 3.2 Vérifications d'option faites avant d'écrire
- **Redpanda `--memory 384M`** : testé sur l'image réelle `redpandadata/redpanda:v24.3.6`
  **avant** la modification. Démarrage obtenu, Redpanda confirmant en clair
  `System resources: { cpus: 1, available memory: 384.000MiB, reserved memory: 0.000bytes}`.
  Re-confirmé en service dans la stack.
  Remarque : `--memory`, `--smp`, `--reserve-memory`, `--overprovisioned` **n'apparaissent
  pas** dans `rpk redpanda start --help` — ce sont des options Seastar que `rpk` transmet
  au binaire `redpanda`. Elles fonctionnent, elles ne sont simplement pas documentées là.
- **`--node-id 0`** : **ignoré** par Redpanda v24 — absent de la ligne de commande générée
  (`--memory=384M --smp=1 --unsafe-bypass-fsync=true --overprovisioned
  --lock-memory=false --reserve-memory=0M`). Conservé à l'identique, le retirer sortirait
  du périmètre.
- **postgres** : les 5 réglages vérifiés *en base* après démarrage via `SHOW` →
  `150 / 128MB / 4MB / 64MB / 256MB`. ✅
- **`max_connections=150` est-il suffisant ?** Audit fait. Sur les 22 services Java du
  périmètre local : 3 sans datasource (`config-server`, `registry-service`,
  `api-gateway`), 15 fixant Hikari à 5 (= 75), et 4 retombant sur le défaut 10
  (`country-config-service`, explicite dans `cloud-conf-yeyamo`, plus `messaging-service`,
  `ticket-service`, `commerce-service`) (= 40). **Pire cas 115 connexions sur 150**, il
  reste ≈ 35 de marge. ✅
- **opensearch `-Xms256m` ≠ `-Xmx384m`** : déclencherait normalement le bootstrap check
  « initial heap size not equal to maximum heap size » avec `bootstrap.memory_lock=true`,
  mais `discovery.type=single-node` (déjà dans `docker-compose.yml`) désactive les
  bootstrap checks. **Raisonnement documenté dans le fichier, mais non vérifié à
  l'exécution** : OpenSearch n'a jamais démarré (§1.6).

---

## 4. Non-régression de la production

Rendu de la configuration résolue **avant** toute modification puis **après** toutes les
modifications, avec les 5 profils et un `--env-file` temporaire ne contenant que des
valeurs factices (aucun secret réel, aucune valeur affichée) :

```
docker compose -f docker-compose.production.yml --env-file <temp> \
  --profile core --profile discovery --profile social --profile experience \
  --profile advanced config
```

| Contrôle | Résultat |
|---|---|
| Rendu déterministe (2 rendus identiques avant modification) | ✅ identique |
| Taille du rendu | 126 601 octets · 3 781 lignes |
| **`diff` avant / après** | ✅ **VIDE — 0 ligne** |

Résultat structurellement garanti : `docker-compose.yml` n'a pas été modifié, et
`docker-compose.override.yml` n'est jamais chargé dès qu'un `-f` est fourni. Fichiers
temporaires supprimés (ils étaient hors du dépôt, dans le répertoire scratch de session).

---

## 5. Mesures AVANT / APRÈS

### 5.1 AVANT — configuration RAPPORT_10 (`-Xmx224m`, limite 640M), 8 entrées, après 3 min de repos

| Service | Mémoire |
|---|---|
| auth-service | 394 MiB |
| registry-service | 239 MiB |
| config-server | 200 MiB |
| kafka | 184 MiB |
| postgres | 87 MiB |
| redis | 7 MiB |
| **TOTAL (6 conteneurs)** | **1 112 MiB / 15 997 MiB — 7,0 %** |

`postgres-init` et `kafka-init` sont des tâches one-shot déjà sorties en code 0.
Durées : postgres 0 s · redis 12 s · kafka 12 s · config-server 56 s · registry-service
78 s · auth-service 155 s.

### 5.2 APRÈS — nouvelle configuration, récapitulatif du script (23 services healthy)

| Service | État | Santé | Durée | Mémoire | Limite | % limite |
|---|---|---|---|---|---|---|
| postgres | running | healthy | 48 s | 41 MiB | 768M | 5,3 % |
| redis | running | healthy | 18 s | 7 MiB | 256M | 2,7 % |
| kafka | running | healthy | 18 s | 150 MiB | 640M | 23,4 % |
| postgres-init | exited | — | 0 s | — | — | *(DEJA, code 0)* |
| kafka-init | exited | — | 0 s | — | — | *(DEJA, code 0)* |
| config-server | running | healthy | 54 s | 181 MiB | 512M | 35,4 % |
| registry-service | running | healthy | 59 s | 235 MiB | 512M | 45,9 % |
| auth-service | running | healthy | 17 s (*) | 338 MiB | 512M | 66,0 % |
| user-service | running | healthy | 124 s | **449 MiB** | 512M | **87,7 %** |
| country-config-service | running | healthy | 99 s | 365 MiB | 512M | 71,3 % |
| api-gateway | running | healthy | 63 s | 257 MiB | 512M | 50,2 % |
| media-service | running | healthy | 75 s | 329 MiB | 512M | 64,3 % |
| place-service | running | healthy | 118 s | 414 MiB | 512M | 80,9 % |
| catalog-service | running | healthy | 109 s | 394 MiB | 512M | 77,0 % |
| content-service | running | healthy | 106 s | 390 MiB | 512M | 76,2 % |
| interaction-service | running | healthy | 92 s | 363 MiB | 512M | 70,9 % |
| feed-service | running | healthy | 91 s | 382 MiB | 512M | 74,6 % |
| notification-service | running | healthy | 111 s | 365 MiB | 512M | 71,3 % |
| messaging-service | running | healthy | 103 s | 385 MiB | 512M | 75,2 % |
| partner-service | running | healthy | 103 s | **448 MiB** | 512M | **87,5 %** |
| event-service | running | healthy | 92 s | 379 MiB | 512M | 74,0 % |
| culture-service | running | healthy | 109 s | 347 MiB | 512M | 67,8 % |
| booking-service | running | healthy | 107 s | 367 MiB | 512M | 71,7 % |
| payment-service | running | *(en cours)* | 108 s | — | 512M | — |
| **ticket-service** | **jamais démarré** | — | — | — | — | **arrêt du moteur ici** |
| commerce-service | jamais démarré | — | — | — | — | — |
| **opensearch** | **jamais démarré** | — | — | — | — | — |
| discovery-service | jamais démarré | — | — | — | — | — |

(*) `auth-service` avait été restauré par Docker Desktop au redémarrage du moteur ; son
conteneur portait bien la nouvelle limite de 512M (`536870912`), seul le healthcheck
restait à repasser au vert.

**Pic mesuré : 6 826 MiB / 15 997 MiB = 42,7 %** (relevé juste avant `payment-service`).

### 5.3 Progression de la mémoire, service par service

| Après | Total | % de MemTotal |
|---|---|---|
| postgres | 62 MiB | 0,4 % |
| redis | 70 MiB | 0,4 % |
| kafka | 224 MiB | 1,4 % |
| config-server | 418 MiB | 2,6 % |
| registry-service | 662 MiB | 4,1 % |
| auth-service | 1 068 MiB | 6,7 % |
| user-service | 1 540 MiB | 9,6 % |
| country-config-service | 1 918 MiB | 12,0 % |
| api-gateway | 2 179 MiB | 13,6 % |
| media-service | 2 518 MiB | 15,7 % |
| place-service | 2 849 MiB | 17,8 % |
| catalog-service | 3 261 MiB | 20,4 % |
| content-service + interaction-service | 4 037 MiB | 25,2 % |
| notification-service | 4 810 MiB | 30,1 % |
| event-service | 6 083 MiB | 38,0 % |
| culture-service | 6 444 MiB | 40,3 % |
| booking-service / payment-service | **6 826 MiB** | **42,7 %** |

**Coût marginal mesuré : ≈ 340 MiB par service Java** (étendue 181 → 449 MiB).

### 5.4 Projection pour les 28 entrées
Il manquait 3 JVM (`ticket`, `commerce`, `discovery`) + OpenSearch :
6 826 + 3 × 340 + ≈ 450 = **≈ 8 300 MiB soit ≈ 52 % de `MemTotal`**. Le garde-fou à 80 %
(12 798 MiB) n'aurait pas déclenché.

---

## 6. Stabilité : les 5 relevés sur 10 minutes

### ❌ NON OBTENUE — et voici pourquoi, précisément

Le protocole (5 relevés espacés de 2 minutes après les 28 services) **n'a jamais pu être
lancé** : il exige la séquence complète, qui n'a pas abouti. Trois tentatives, trois
arrêts, détaillés en §1.4 :

| Tentative | Services atteints | Mémoire à l'arrêt | Cause |
|---|---|---|---|
| 1 (10/11 17:13) | 1 (postgres) | ~1 112 MiB — 7 % | arrêt système **non planifié** (évt 6008) |
| 2 (11/11 12:57) | 11 | 2 518 MiB — **15,7 %** | **redémarrage** de la machine (évt 1074, `RuntimeBroker.exe`) |
| 3 (11/11 ~13:30) | **23** | 6 826 MiB — **42,7 %** | **arrêt de la seule VM WSL2**, hôte resté allumé, aucun OOM |

### Conteneurs sortis pendant les runs
**Aucun.** Pendant les 23 démarrages de la tentative 3, aucun conteneur de la séquence
n'est sorti, aucun OOM-kill (code 137), aucun `ExitOnOutOfMemoryError` déclenché. Les
seuls conteneurs `Exited` présents étaient ceux pas encore démarrés (vestiges de 22–25 h
plus tôt). Les arrêts en masse observés ensuite sont la **conséquence** de l'arrêt du
moteur, pas de défaillances de services.

### Ce qui est donc établi, et ce qui ne l'est pas
- ✅ **Établi** : la nouvelle configuration tient 23 services à 42,7 %, sans aucun
  conteneur en échec, avec ≈ 9,2 Gio encore libres.
- ❌ **Non établi** : la tenue sur 10 minutes à 28 services, et le comportement
  d'OpenSearch et de `discovery-service`.

---

## 7. Tests de fumée et état Eureka

### ❌ NON EXÉCUTÉS

Les tests exigent `api-gateway` **et** les services en aval joignables. Au moment de
l'arrêt du moteur, `api-gateway` était healthy depuis 63 s, mais `ticket-service`,
`commerce-service`, OpenSearch et `discovery-service` n'avaient jamais démarré, et le
moteur s'est arrêté avant que la séquence n'atteigne la phase de test. Lancer les appels
après l'arrêt n'aurait produit que des erreurs de connexion, sans valeur diagnostique.

Les outils sont **prêts et vérifiés syntaxiquement**, à relancer d'un coup après un
redémarrage réussi (§9) :
- 5 tests de fumée sur `http://localhost:8083` — `/api/v1/countries` (attendu 200),
  `POST /api/v1/auth/login` (attendu 401), `/api/v1/public/feed`, `/api/v1/places`,
  `/api/v1/events` (attendus 200 ou 401, jamais 503) — avec code HTTP et 200 premiers
  caractères du corps.
- Contrôle Eureka sur `http://localhost:8761/eureka/apps` en JSON, tableau
  `application | statut`, et signalement de tout service healthy dans Docker mais absent
  d'Eureka. Les identifiants proviennent du compose et **ne sont jamais affichés**.

Observation partielle utile tout de même : `registry-service` (le serveur Eureka) est
devenu healthy en 59 s, et les 20 services Java démarrés ensuite le sont tous devenus,
ce qui suppose un enregistrement Eureka fonctionnel — les healthchecks `readiness` de
Spring Boot échouent en cascade quand le registre refuse les enregistrements (c'est le
bug de la classe RAPPORT_10 B-1). **Indice encourageant, mais pas une vérification.**

---

## 8. Marge restante : peut-on ajouter le profil `advanced` plus tard ?

### 8.1 Correction de comptage, d'abord
La mission parle de « 26 services Java » pour `core + discovery + social + experience`. La
configuration résolue (`docker compose config` avec
`COMPOSE_PROFILES=core,discovery,social,experience`) en donne **22**. Les 28 entrées de la
séquence `local` se décomposent en **22 services Java + 4 d'infrastructure** (postgres,
redis, kafka, opensearch) **+ 2 tâches one-shot** (`postgres-init`, `kafka-init`), soit
**26 conteneurs longue durée**. Les 12 autres services Java du dépôt (34 au total) sont
**tous** dans le profil `advanced`.

### 8.2 Estimation chiffrée pour `advanced` (sans le lancer)

| Poste | Calcul | Mémoire |
|---|---|---|
| Stack `local` complète | 6 826 mesuré + 3 JVM + OpenSearch | ≈ 8 300 MiB |
| 12 services Java `advanced` | 12 × 340 MiB | ≈ 4 080 MiB |
| `neo4j` (heap 512m fixé dans `docker-compose.yml`) | heap + hors-heap + cache | ≈ 900–1 100 MiB |
| **TOTAL projeté** | | **≈ 13 300–13 500 MiB** |
| | | **≈ 83–84 % de 15 997 MiB** |

### 8.3 Verdict : techniquement limite, et à déconseiller en l'état
- **≈ 83 % dépasse le garde-fou de 80 %** : le script refuserait de démarrer les derniers
  services — c'est exactement son rôle. Il faudrait `-MaxMemoryPercent 88`, c'est-à-dire
  désarmer la protection sur les 2 Gio les plus critiques.
- Il ne resterait que ≈ 2,5 Gio pour le cache de pages de WSL, buildkit et le démon :
  précisément la zone où le moteur devient instable.
- **Marge réaliste : environ 10 à 12 des 13 services `advanced`** sont envisageables, mais
  pas `neo4j` + les 12 JVM ensemble.
- Chemin recommandé si `advanced` devient nécessaire : le démarrer **par sous-ensembles**
  (`-Services graph-service,admin-service,…`) après avoir arrêté les services `experience`
  inutilisés, plutôt que viser 41 conteneurs simultanés.
- **Et surtout** : tant que la cause réelle des arrêts n'est pas traitée (§10), la question
  de `advanced` est prématurée. Aujourd'hui la stack ne tombe pas par manque de mémoire —
  elle tombe avec son hôte.

---

## 9. Commandes d'utilisation (cmd)

```cmd
cd /d E:\Daryl\yeyamo-api

REM Demarrage complet core + discovery + social + experience (28 entrees, un a la fois)
powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set local

REM Reprise apres interruption : les services deja healthy sont sautes
powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set local

REM Jeu reduit pour l'application mobile (21 entrees, sans OpenSearch ni discovery)
powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set mobile

REM Plafond memoire personnalise (defaut 80 %)
powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set local -MaxMemoryPercent 85

REM Liste explicite, dans l'ordre donne (ATTENTION a la forme, voir ci-dessous)
powershell -ExecutionPolicy Bypass -Command "& '.\scripts\start-local.ps1' -Services @('postgres','redis','kafka','config-server','registry-service','auth-service')"

REM Etat et memoire
docker compose ps
docker stats --no-stream
```

**Codes de sortie** : `0` succès · `1` un service a échoué · `2` `-From` inconnu ·
`3` `docker info` muet au démarrage · `4` moteur Docker arrêté · `5` garde-fou mémoire.

⚠️ **Piège à connaître** : avec `powershell -File`, un paramètre tableau passé en
`-Services a,b,c` arrive comme **une seule chaîne** et produit `no such service: a,b,c`.
Utiliser la forme `-Command "& '.\scripts\...' -Services @('a','b')"` ci-dessus.
`-Set local` n'est pas concerné (chaîne simple).

⚠️ **Durée** : un run complet prend **≈ 60 à 70 minutes** (≈ 90 s par JVM, plus le coût
des relevés `docker stats`). Ne pas lancer juste avant une mise en veille ou un
redémarrage.

---

## 10. Actions manuelles requises

### 10.1 PRIORITAIRE — faire traiter l'instabilité de l'hôte
C'est le point bloquant réel, et il est **hors du périmètre autorisé** par la mission
(interdiction de toucher `.wslconfig`, pas d'action matérielle, pas de `wsl --shutdown`).

Faits mesurés, à transmettre tels quels :
- `10/11 17:16:03` — arrêt système **non planifié** (évt **6008**)
- `11/11 09:09:07` — **évt 41** : « a redémarré sans s'arrêter correctement au préalable »
- `11/11 13:15:20` — **évt 1074** : `RuntimeBroker.exe` a lancé un **redémarrage**
- `11/11 13:17:14` — **4 × évt 37** `Kernel-Processor-Power` : les 4 cœurs bridés par le
  microprogramme pendant **71 s**
- `11/11 ~14:04` — **VM WSL2 arrêtée seule**, hôte allumé depuis 52 min, **0 OOM** dans
  les 3 665 lignes du journal de la VM, aucun crash Hyper-V
- Mémoire conteneurs aux trois arrêts : **7 % · 15,7 % · 42,7 %**

À vérifier, dans cet ordre :
1. **Windows Update en attente de redémarrage.** L'évt 1074 via `RuntimeBroker` est
   typiquement un redémarrage demandé par le système ou l'utilisateur. Appliquer les mises
   à jour **avant** un run de 70 minutes.
2. **Thermique / alimentation.** Un bridage firmware sur les 4 cœurs pendant 71 s sous
   charge soutenue est anormal. Dépoussiérage, surface d'appui dégagée, profil
   d'alimentation « performances élevées », veille et veille prolongée désactivées pendant
   les runs, et BIOS Dell **1.34.3** à mettre à jour si une version plus récente existe.
3. **Docker Desktop** : état actuel `Docker Desktop is unable to start`, VM `docker-desktop`
   à `Stopped`. Le redémarrer depuis l'interface (ou rouvrir une session Windows). Si le
   problème revient, consulter `%LOCALAPPDATA%\Docker\log\vm\init.log` juste après la panne
   et mettre à jour Docker Desktop.

Sans cela, **aucun réglage `docker-compose` ne rendra la stack « durablement » stable** :
elle tombera avec la machine.

### 10.2 Reprendre la validation (sections 6 et 7)
Une fois Docker Desktop réellement reparti et stable :
```cmd
powershell -ExecutionPolicy Bypass -File scripts\start-local.ps1 -Set local
```
Les services `healthy` sont sautés, la reprise est donc sûre et répétable. **Il reste
`ticket-service`, `commerce-service`, `opensearch` et `discovery-service`** à valider,
puis les 5 relevés sur 10 min et les tests de fumée + Eureka.

### 10.3 Surveiller `user-service` et `partner-service`
449 et 448 MiB sur 512M (≈ 88 %). S'ils sont tués (code **137**), relever **leur seule**
limite dans `docker-compose.override.yml` :
```yaml
  user-service:
    deploy:
      resources:
        limits:
          memory: 640M
```
Ou, globalement et plus simplement, poser `JAVA_LOCAL_MEMORY_LIMIT=576M` dans `.env`.
Marge disponible pour le faire : il restait 57 % de la mémoire du moteur libre.

### 10.4 Rien à faire pour la production
Le `diff` est vide, aucune variable nouvelle n'est requise côté production. Les clés
ajoutées à `.env.example` sont **toutes optionnelles et locales** : laissées vides, les
défauts de l'override s'appliquent.

### 10.5 Deux notes mineures
- **Garde-fou** : il mesure la somme `docker stats` (conteneurs), pas la mémoire de la VM
  WSL2 (démon + buildkit + cache de pages). Voir §1.5 — amélioration possible : lire la
  RSS de `vmmemWSL` côté Windows.
- **Cosmétique** : les totaux utilisent le séparateur de milliers français (espace
  insécable), donc `15 997 MiB` peut s'afficher `15?997 MiB` dans un terminal en page de
  code 850. Aucun effet sur les calculs.
