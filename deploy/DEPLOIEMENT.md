# Déploiement YeYamo — les huit étapes, dans l'ordre

Ce document se lit de haut en bas. **L'ordre n'est pas une préférence** : chaque étape
dépend de la précédente, et deux d'entre elles échouent silencieusement si on les prend à
l'envers (les étapes 2 et 4).

Trois choses sont déployées, et elles sont séparées :

| Quoi | Où | Dépôt |
|---|---|---|
| le backend, 29 conteneurs | Dokploy, VPS 24 Go | `yeyamo-api` |
| la configuration des services | dépôt Git lu par le Config Server | `cloud-conf-yeyamo` (sous-module) |
| le site et la console `yeyamo.com` | Dokploy, application Next.js | `yeyamo-admin` (**dépôt séparé**) |

---

## Étape 1 — Préparer les variables d'environnement

Les variables vont dans Dokploy, pas dans un fichier commité.

1. Partez de `.env.example` : il nomme **toutes** les variables que les fichiers compose
   lisent, chacune avec un commentaire d'une ligne.
2. La liste de ce qui est **obligatoire** est `deploy/required-env.txt` — 36 noms, avec la
   raison de chacun.
3. Vérifiez :

```bash
./scripts/check-production-env.sh
```

Le script sort en **1** et nomme chaque problème. Il ne lit jamais une valeur à voix
haute : il dit si une variable est posée, pas ce qu'elle contient.

**Les trois pièges qu'il attrape et qu'on ne voit pas autrement :**

- **`COMPOSE_PROFILES` vide → aucun conteneur ne démarre.**
  `docker-compose.production.yml` donne un profil à chacun des 41 services. Un
  `docker compose up -d` sans profil ne démarre **rien**, sans erreur.
  Jeu recommandé pour la V1 : `core,discovery,social,experience`.
- **`NEO4J_PASSWORD` est obligatoire même sans neo4j.** L'interpolation de Compose a lieu
  **avant** la sélection des profils. Toutes les variables en `${VAR:?}` doivent être
  posées, y compris celles de services qui ne démarreront jamais.
- **`MAIL_DELIVERY_ENABLED=false` casse deux parcours en silence.** Vérification d'adresse
  et réinitialisation de mot de passe ne fonctionnent pas : les courriels sont seulement
  journalisés, destinataire masqué.

**Ne changez jamais `BOOKING_QR_SECRET` après le lancement.** Chaque QR déjà remis à un
client est signé avec cette clé ; la changer invalide d'un coup **tous** les QR en
circulation, et il n'y a pas de rattrapage — la signature est recalculée, pas stockée.

---

## Étape 2 — Pousser `cloud-conf-yeyamo` AVANT tout le reste

Le Config Server ne lit pas des fichiers locaux : il lit un **dépôt Git**, celui désigné
par `CONFIG_GIT_URI`. Une modification restée dans votre copie de travail n'existe pas
pour les services déployés.

```bash
cd cloud-conf-yeyamo
git status                    # verifiez qu'il ne reste rien
git push origin <branche>
cd ..
```

C'est l'étape qu'on oublie, et son symptôme trompe : les services démarrent, se déclarent
sains, et appliquent l'**ancienne** configuration. On cherche alors la panne dans le code.

---

## Étape 3 — Construire les images

```bash
docker compose -f docker-compose.yml -f docker-compose.production.yml build
```

Les 25 services Java partagent `deploy/service.Dockerfile`, paramétré par
`SERVICE_MODULE` et `SERVICE_PORT`. Le premier build est long ; les suivants réutilisent
les couches Maven.

---

## Étape 4 — Démarrer l'infrastructure, et elle seule

```bash
docker compose -f docker-compose.yml -f docker-compose.production.yml \
  up -d postgres postgres-init redis kafka kafka-init config-server registry-service
```

Puis **attendez** que les quatre sondes soient vertes avant de passer à l'étape 5 :

```bash
docker compose -f docker-compose.yml -f docker-compose.production.yml ps
```

Pourquoi séparer : un `up -d` global lance plus de vingt JVM d'un coup. Le Config Server
répond alors lentement pendant le pic, et les services échouent en
`ConfigClientFailFastException` — une cascade de `Exited (255)` qui ressemble à une panne
de configuration alors que c'est une panne de rythme.

Vérifiez au passage que `kafka-init` a abouti : il crée les **35 sujets**.

```bash
docker compose -f docker-compose.yml -f docker-compose.production.yml logs kafka-init
```

---

## Étape 5 — Démarrer les services applicatifs

```bash
COMPOSE_PROFILES=core,discovery,social,experience \
docker compose -f docker-compose.yml -f docker-compose.production.yml up -d
```

**29 conteneurs, 15 232 Mio — 14,88 Gio** de limites, sur un VPS de 24 Go. Il reste 9 Gio
pour l'hôte, le démon Docker, Dokploy et Traefik.

`admin-service` fait partie du profil `experience`, et ce n'est pas un détail : la
validation d'un partenaire n'a qu'une route, servie par lui. Sans lui, la console affiche
tout normalement et **aucun partenaire ne peut être approuvé**.

**Ce que ces quatre profils ne démarrent pas**, volontairement : 12 services facultatifs
plus neo4j, soit 6 400 Mio de plus. Ajouter `advanced` porte le total à **21,1 Gio**, ce
qui ne laisse presque rien à l'hôte. Le détail service par service, avec la preuve que le
parcours V1 n'en dépend pas, est dans `RAPPORT_R2.md`.

Les migrations Flyway s'appliquent au démarrage de chaque service. Si l'une échoue, le
service s'arrête — c'est voulu : mieux vaut un conteneur rouge qu'un schéma à moitié
appliqué.

---

## Étape 6 — Créer le premier administrateur

À ce stade, `yeyamo_auth` est vide : **aucun compte n'existe**. `/admin/login` s'affiche et
refuse toutes les combinaisons, parce qu'il n'y a rien à refuser d'autre.

Marche à suivre complète, avec la vérification du journal et l'étape de fermeture :
**`deploy/ADMIN_BOOTSTRAP.md`**.

En résumé : poser `YEYAMO_BOOTSTRAP_ADMIN_ENABLED=true` avec une adresse et un mot de passe
de 12 caractères au moins, redémarrer `auth-service`, se connecter, puis **repasser le
drapeau à `false` et retirer la valeur du mot de passe**. Tant qu'il vaut `true`, chaque
démarrage réécrit le mot de passe du compte.

---

## Étape 7 — Test de fumée

```bash
./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com
```

Lecture seule, sans exception : `GET` en HTTP, `SELECT` en SQL, `rpk group describe` pour
Kafka — qui ne consomme rien et ne déplace aucun décalage. Aucun compte créé, aucun
courriel envoyé, aucun agrégateur de paiement appelé.

Ce qu'il vérifie, et pourquoi chaque point est là :

| # | Contrôle | Ce qu'il attrape |
|---|---|---|
| 1 | conteneurs | `admin-service` absent → aucune validation possible |
| 2 | passerelle | `/actuator/metrics` accessible à un **anonyme** → la correction de sécurité du lot A n'est pas déployée |
| 3 | routage | un `503` au lieu d'un `401` → le service manque au registre Eureka |
| 4 | `flyway_schema_history` de chaque base | une migration en échec, **nommée** (version et description) |
| 5 | les **8** groupes de consommateurs | un groupe sans membre actif → la validation d'un partenaire s'arrêterait **en silence**, après que la console a annoncé le succès |
| 6 | sujets Kafka | `kafka-init` n'a pas abouti |
| 7 | pages publiques | `/confidentialite` absente → **motif de rejet Google Play** |

Le point 5 est le risque principal de ce parcours en production. La décision d'approbation
répond `200` dès qu'`admin-service` a émis son événement ; l'application effective traverse
huit consommateurs. Si l'un dort, personne ne le voit.

Sortie `1` = ne pas annoncer le déploiement comme réussi.

---

## Étape 8 — Déployer `yeyamo-admin`

`yeyamo-admin` est un **dépôt Git séparé**, déployé comme sa propre application Dokploy. Il
sert **tout** `yeyamo.com` : la page d'accueil, `/confidentialite`, la console `/admin`, et
demain `/partenaire`.

Variables à saisir : **`deploy/YEYAMO_ADMIN_ENV.md`**.

`API_BASE_URL` est **obligatoire**. Sans elle — ou avec une valeur en `localhost` — le
conteneur **refuse de démarrer**, et c'est voulu : le comportement précédent était de
démarrer, d'afficher la page de connexion, et de faire partir chaque appel vers un
`localhost:8083` qui n'existe pas dans le conteneur. L'administrateur lisait « identifiants
invalides » et cherchait la panne du côté de son mot de passe.

Vérifiez ensuite les trois pages à la main :

- `https://yeyamo.com/` — la page d'accueil
- `https://yeyamo.com/confidentialite` — **exigée par Google Play**
- `https://yeyamo.com/admin/login` — puis connectez-vous avec le compte de l'étape 6

---

## Répétition générale, avant de toucher à la production

```powershell
./scripts/fresh-stack-rehearsal.ps1
```

Il monte une pile **entièrement neuve** sous le nom de projet `yeyamo-fresh`, donc avec ses
propres volumes : vos données locales ne sont ni lues ni écrites. Il **refuse de démarrer**
si votre pile habituelle tourne, et ne l'arrête jamais lui-même.

C'est lui — et non les tests H2 — qui prouve que les migrations s'appliquent sur une base
vide, parce qu'il le fait sur un **PostgreSQL réel**. Les six
`FlywaySchemaValidationTest` sont `@Disabled`, chacun avec la syntaxe PostgreSQL qu'H2 ne
sait pas lire nommée dans sa javadoc ; **aucune migration n'a été modifiée** pour faire
plaisir à H2.

---

## En cas de retour arrière

```bash
# Arreter sans perdre les donnees
docker compose -f docker-compose.yml -f docker-compose.production.yml stop

# Repartir sur l'image precedente : remettre le tag, puis
docker compose -f docker-compose.yml -f docker-compose.production.yml up -d
```

## Redémarrage du serveur, et remise en route après coupure (F0.3)

Un `docker compose up -d` global au redémarrage de la machine lance plus de vingt JVM
d'un coup sur huit cœurs. C'est la même cascade qu'à l'étape 4, en pire : au démarrage
de l'hôte, le démon Docker, Dokploy et Traefik se battent pour les mêmes cœurs.

**L'ordre à tenir, identique à celui des étapes 4 et 5 :**

```bash
cd <dossier-du-depot>

# 1. L'infrastructure, et elle seule.
docker compose -f docker-compose.yml -f docker-compose.production.yml \
  up -d postgres postgres-init redis kafka kafka-init

# 2. Attendre que postgres, redis et kafka soient `healthy`.
docker compose -f docker-compose.yml -f docker-compose.production.yml ps

# 3. Le socle Spring, qui doit être vert AVANT toute autre JVM.
docker compose -f docker-compose.yml -f docker-compose.production.yml \
  up -d config-server registry-service

# 4. Attendre que les deux soient `healthy` -- compter deux à trois minutes.
docker compose -f docker-compose.yml -f docker-compose.production.yml ps

# 5. Le reste, par les profils.
COMPOSE_PROFILES=core,discovery,social,experience \
docker compose -f docker-compose.yml -f docker-compose.production.yml up -d
```

**Pourquoi `restart: unless-stopped` ne suffit pas.** Cette politique relance bien les
conteneurs au démarrage de l'hôte, mais **toutes en même temps** : Docker n'honore pas
`depends_on` à la reprise après redémarrage de la machine — cette condition ne vaut que
pour un `up`. Les services partent donc avant `config-server` et meurent en
`ConfigClientFailFastException`. Ils redémarrent en boucle, et la machine passe plusieurs
minutes à compiler vingt JVM à la fois. Dérouler les cinq étapes ci-dessus à la main
après chaque redémarrage reste la façon la plus sûre.

**Vérification, une fois tout vert :**

```bash
# Aucun conteneur ne doit etre en Restarting
docker compose -f docker-compose.yml -f docker-compose.production.yml ps

# Plus aucun zombie (F0.3) : la colonne doit rester a zero partout
for c in $(docker ps --format '{{.Names}}'); do \
  echo -n "$c "; docker exec "$c" sh -c "ps -eo stat 2>/dev/null | grep -c '^Z'" 2>/dev/null || echo "-"; \
done
```

---

## Ce que F0.3 change dans les limites

| Élément | Avant | Après | Pourquoi |
|---|---|---|---|
| `JAVA_MEMORY_LIMIT` (défaut) | 512 Mio | **640 Mio** | La somme bornée de la JVM valait 256 + 160 = 416 Mio, le cache de code et la mémoire directe n'étant pas bornés ; ils pouvaient atteindre 240 et 256 Mio. Le conteneur pouvait donc dépasser 512 Mio sans qu'aucun garde-fou JVM ne se déclenche, et c'est Docker qui tue — sans trace. |
| `JAVA_TOOL_OPTIONS` (défaut) | sans borne hors-tas | `-XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m` | Somme bornée : 256 + 160 + 64 + 64 = 544 Mio, soit 96 Mio de marge sous 640 pour les piles de fils. |
| `MEDIA_CPU_LIMIT` | 1,0 | **2,0** | media-service est le seul service dont le travail est lié au processeur. |
| media-service, `-XX:TieredStopAtLevel=1` | présent | **retiré** | Seul service au travail réellement lié au processeur : le code produit par C1 seul y est plusieurs fois plus lent. Reste en place partout ailleurs. |
| `opensearch`, profils | `discovery`, `advanced` | **`advanced`** seulement | Son unique consommateur est analytics-service, lui aussi dans `advanced`. **Ne rend rien à la machine** : `advanced` est actif en production. OpenSearch est REQUIS — toutes les données d'analytics y vivent (`PartnerAnalyticsRepository.java:11` étend `ElasticsearchRepository`) et le tableau de bord partenaire du mobile les lit. |
| `OPENSEARCH_JAVA_OPTS` | tas 384 Mio | **256 Mio** | Mesuré à 761/768 Mio. Le tas passe de la moitié au tiers de la limite : Lucene dispose de 512 Mio au lieu de 384 pour ses projections. Aucune mémoire supplémentaire demandée. |
| sonde `opensearch` | 30 s | **60 s** | Sur le chemin critique d'analytics seulement. 2 880 → 1 440 `curl` par jour. |
| `support-service`, profils | `advanced` | **`later`** | Aucun appelant : sa seule route est `/api/v1/admin/support/**` et la console n'a pas de page support. Rend 3,8 % de processeur et 363 Mio. |
| `init: true` | services Java seulement | **+ postgres, postgres-init, redis, opensearch, neo4j, kafka, kafka-init** | Leur PID 1 est la base ou le courtier, qui ne récolte pas les orphelins des sondes de santé. |

**`JAVA_MEMORY_LIMIT` est posée dans votre environnement.** Le défaut du fichier est passé
à 640 Mio, mais une valeur déjà présente dans l'environnement l'emporte : il faut la
corriger là aussi, sinon le plafond reste à 512 Mio. Idem pour `MEDIA_CPU_LIMIT` et
`JAVA_TOOL_OPTIONS`.

Effet sur les plafonds, à profils constants : **+128 Mio par service au profil
standard**, moins **363 Mio** rendus par support-service. OpenSearch ne rend rien — il
reste démarré. Rappel : un plafond Docker n'est pas une réservation, l'usage réel ne
change pas ; ce qui disparaît, c'est la mort silencieuse du conteneur.

**`referral-service` est un conteneur résiduel.** Son profil est `later`, absent des
profils actifs, donc Compose ne le gère plus — mais `restart: unless-stopped` le maintient
en vie depuis un déploiement antérieur. Mesuré le 28/12 : 13,1 % de processeur et
451 Mio pour personne. Il s'arrête et se supprime à la main, une seule fois :

```bash
sudo docker stop <projet>-referral-service-1
sudo docker rm <projet>-referral-service-1
```

---

## Rotation de `JWT_SECRET` : planifiée ou après fuite, ce n'est pas la même chose

Le chevauchement de secrets existe de bout en bout : auth-service signe avec
`jwt.secret` et accepte `jwt.previous-secrets`
([JwtService.java:38-39](../auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/security/JwtService.java#L38-L39)),
et **tous** les services valident avec les deux, par
[HardeningAutoConfiguration.java:33-34](../security-hardening-starter/src/main/java/com/yeyamo/security/hardening/HardeningAutoConfiguration.java#L33-L34).
La variable `JWT_PREVIOUS_SECRETS` est transmise aux conteneurs par
`docker-compose.production.yml`, **vide par défaut**.

| | Rotation **planifiée** | Rotation **après fuite** |
|---|---|---|
| `JWT_PREVIOUS_SECRETS` | l'ancien secret, puis vidée plus tard | **reste VIDE, toujours** |
| Jetons d'accès déjà émis | restent valides jusqu'à expiration | **tous invalides immédiatement** |
| Effet pour la personne | aucun | un rafraîchissement, transparent |

**Après une fuite, ne jamais mettre l'ancien secret dans `JWT_PREVIOUS_SECRETS`.**
Il resterait accepté, donc utilisable par qui l'a obtenu pour fabriquer des jetons
valides — ce qui annule exactement ce que la rotation cherche à obtenir. La
rotation est alors **franche**, et c'est le comportement voulu.

**Ce qu'une rotation franche fait réellement à une session mobile ouverte** — pas
une déconnexion, un rafraîchissement :

1. Le jeton d'accès, signé avec l'ancien secret, est refusé par tous les services → `401`.
2. Le client rejoue **un** rafraîchissement, en vol unique
   ([client.ts:339-370](../yeyamo-mobile-expo58/src/services/api/client.ts#L339-L370)),
   avec son jeton de rafraîchissement.
3. Ce jeton est **opaque**, pas un JWT : des octets de `SecureRandom` stockés sous
   forme de condensat dans `refresh_tokens.token_hash`
   ([RefreshToken.java:33](../auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/models/RefreshToken.java#L33),
   [RefreshTokenService.java:42](../auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/service/RefreshTokenService.java#L42)).
   **Il ne dépend pas de `JWT_SECRET` et survit donc à la rotation.**
4. auth-service rend un jeton d'accès signé avec le **nouveau** secret, la requête
   est rejouée une fois, et la session continue.

La reconnexion n'est demandée qu'à qui n'a plus de jeton de rafraîchissement
valide — session de plus de sa durée de vie, ou jeton révoqué. Il n'y a **pas**
de boucle d'erreurs : une requête déjà rejouée qui reçoit encore `401` échoue
seule, sans relancer de rafraîchissement
([client.ts:331-337](../yeyamo-mobile-expo58/src/services/api/client.ts#L331-L337)).

**Ce que la rotation de `JWT_SECRET` ne touche PAS** :

- **Les QR de réservation.** `BookingQrTokenService.java:48` lit
  `${yeyamo.bookings.qr.secret:${BOOKING_QR_SECRET:}}` — aucun lien avec
  `jwt.secret`. `BOOKING_QR_SECRET`, elle, ne doit **jamais** changer après le
  lancement : la signature est recalculée, pas stockée.
- **Les QR de billets.** Ils sont signés en **RS256**, avec une paire de clés, pas
  avec un secret partagé.

---

## Contrôle de l'affichage des médias

Après tout déploiement qui touche à `media-service` ou à la configuration R2 :

```bash
API_BASE_URL=https://yeyamo.com scripts/check-media.sh <id-photo> <id-photo> <id-video>
```

Le script teste `/content` **et** `/thumbnail` de chaque média, puis **suit la
redirection** et vérifie le code et le type de contenu de l'adresse finale. Il rend
un code de sortie non nul dès qu'une ligne est en ÉCHEC.

Il existe parce qu'un contrôle naïf ne voyait pas la panne de décembre : l'API
répondait bien `302`, donc « tout va bien », vers une adresse R2 qui rendait
`400 application/xml`. Aucune image ne s'affichait, et aucun journal ne le disait.
Toute redirection vers `r2.cloudflarestorage.com` — l'API S3 privée — est désormais
signalée en ÉCHEC, puisqu'elle ne peut servir aucune image.

Un `404` sur `/thumbnail` est compté **OK** : la miniature n'est pas encore
fabriquée, ce que le code `THUMBNAIL_NOT_READY` dit explicitement.

Ne l'utilisez que sur des médias **publics** : une pièce d'identité est servie par
adresse signée et n'a pas à passer ici.

---

**N'employez jamais `down -v` sur la production** : `-v` supprime les volumes, donc les 25
bases de données et les médias stockés localement. `stop` suffit, et conserve tout.

Un retour arrière du schéma n'est pas prévu : Flyway avance, il ne recule pas. Si une
migration pose problème, la réponse est une migration suivante, pas une annulation.

---

## Lié

- `deploy/required-env.txt` — les 36 variables obligatoires
- `deploy/ADMIN_BOOTSTRAP.md` — le premier administrateur
- `deploy/YEYAMO_ADMIN_ENV.md` — les variables de `yeyamo-admin`
- `scripts/check-production-env.sh` — avant l'étape 3
- `scripts/check-media.sh` — après chaque déploiement qui touche aux médias
- `scripts/smoke-test.sh` / `.ps1` — l'étape 7
- `scripts/fresh-stack-rehearsal.ps1` — la répétition générale
- `RAPPORT_R2.md` — ce qui a été corrigé, et ce qui reste REPORTABLE
