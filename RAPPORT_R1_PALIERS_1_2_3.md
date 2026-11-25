# R1 — Paliers 1, 2 et 3 : correction serveur, mobile, mesure

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché, aucune valeur de secret
écrite nulle part. Aucun `git commit`. Aucune image construite, aucun conteneur démarré :
les commandes sont à la fin. Le script de mesure n'a **pas** été lancé.

| Palier | Objet | État |
|---|---|---|
| **0** | Diagnostic prouvé | **LIVRÉ** ([rapport](RAPPORT_R1_PALIER_0.md)) |
| **1** | Serveur : délais, disjoncteur, vignette, idempotence | **LIVRÉ** |
| **2** | Mobile | **LIVRÉ** |
| **3** | Mesure | **LIVRÉ** (script fourni, non exécuté) |

## Vérifications

| Contrôle | Attendu | Obtenu |
|---|---|---|
| api-gateway | tous verts | **49 tests**, 0 échec |
| media-service | tous verts | **135 tests**, 0 échec (129 avant R1) |
| content-service | tous verts | **75 tests**, 0 échec (69 avant R1) |
| `npx tsc --noEmit` | 17 au plus, les mêmes | **17** |
| `npx eslint src` | 0 erreur | **0 erreur**, 1 avertissement préexistant |
| Nouvelle dépendance mobile | aucune | **aucune** |

---

# Une correction de ma propre conception, trouvée en vérifiant

J'avais d'abord fait sortir une vidéo de l'envoi en **`PROCESSING`**, comme le prompt le
demandait littéralement. En vérifiant la conséquence, j'ai trouvé que
`MediaApplicationService.metadata()` **refuse tout média non `READY`** :

```java
public MediaAsset metadata(UUID id){
 MediaAsset m=required(id);
 if(!m.readable())throw new MediaException("MEDIA_NOT_AVAILABLE","Media is not available");
```
([MediaApplicationService.java:293-295](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java#L293))

Donc une vidéo en `PROCESSING` n'aurait pas été « sans vignette » dans le Feed : elle
aurait été **indisponible**, métadonnées comprises, pendant toute la durée d'ffmpeg. La
carte aurait affiché « Vidéo indisponible », ce qui est pire que le défaut corrigé.

**Ce qui est livré** : une vidéo sort de l'envoi en `status=READY` et
`thumbnailStatus=PENDING`. Les deux états disent deux choses différentes, et c'est
précisément pourquoi ils existent tous les deux :

| Champ | Valeur au retour | Ce qu'il signifie |
|---|---|---|
| `status` | `READY` | la vidéo est lisible : `contentUrl` fonctionne tout de suite |
| `thumbnailStatus` | `PENDING` | la vignette est **en traitement**, elle arrive |

L'« état en traitement » demandé est donc porté par `thumbnailStatus`, que `MediaResponse`
expose déjà ([MediaResponse.java:4](media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/MediaResponse.java#L4)). Nouvelle transition de domaine :
[`MediaAsset.readyWithPendingThumbnail()`](media-service/src/main/java/com/yeyamo_mobile/api/media_service/domain/model/MediaAsset.java).

---

# Palier 1 — Serveur

## 1. Délais : votre point 2, appliqué tel quel

Vous aviez raison et j'avais tort : en portant le TimeLimiter **par défaut** à 20 s,
l'ordre `read-timeout < TimeLimiter` tient pour **toutes** les routes. Mon objection
portait sur un TimeLimiter de 20 s pour `mediaService` **seul**, qui aurait laissé les
autres routes à 5 s sous un `read-timeout` de 18 s — l'inversion exacte qui fait fuiter
les connexions.

| Propriété | Avant | Après | Où |
|---|---|---|---|
| `yeyamo.gateway.httpclient.read-timeout` | 4,5 s (code) / 10 s (local) | **18 s** | [api-gateway.properties](cloud-conf-yeyamo/api-gateway.properties), nouvelle ligne |
| `resilience4j.timelimiter.configs.default.timeout-duration` | 5 s (prod) / 12 s (local) | **20 s** | idem |
| Surcharge `SPRING_APPLICATION_JSON` à 12 s | présente | **supprimée** | [docker-compose.override.yml](docker-compose.override.yml) |
| Instances de TimeLimiter | aucune | **aucune** | vérifié par test |

Les deux valeurs sont désormais dans la **configuration partagée**, donc identiques en
local et en production. Une panne qui ne se reproduit pas en local parce que les plafonds
y sont différents coûte plus cher que le confort d'un local permissif.

Un bloc de commentaire dans `api-gateway.properties` explique l'ordre obligatoire et
*pourquoi* : si le TimeLimiter gagne la course, il annule le fil ouvrier et laisse une
connexion louée que `RestClientProxyExchange.exchange(fn, false)` ne referme jamais ; le
pool s'épuise et la Gateway répond `CONNECTION_POOL_EXHAUSTED` sur toutes les routes.

## 2. Le garde-fou de démarrage

[GatewayTimeoutOrderingValidator](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/GatewayTimeoutOrderingValidator.java) : un `InitializingBean` qui **refuse le démarrage** si
`read-timeout >= ` le plus petit budget de TimeLimiter, en nommant l'offenseur.

Trois choix à signaler :

1. **Les instances sont énumérées depuis l'environnement**, source par source, parce que
   le nom d'une instance est libre : il n'existe aucune liste à interroger.
2. **Un défaut absent vaut une seconde**, pas « pas de contrainte » : c'est le défaut de
   `TimeLimiterConfig` de Resilience4j. Une configuration qui oublie la clé est donc
   refusée, et c'est voulu.
3. **Coupé sur le classpath de test**, par une ligne dans
   [api-gateway/src/test/resources/application.properties](api-gateway/src/test/resources/application.properties) : trois tests existants inversent
   **volontairement** l'ordre pour exercer le chemin du TimeLimiter et du repli
   (`GatewayFallbackIntegrationTest` pose des instances à 100 ms). Les désactiver un par
   un aurait été plus bruyant, et les modifier aurait affaibli ce qu'ils testent.

[GatewayTimeoutOrderingTest](api-gateway/src/test/java/com/yeyamo_mobile/api/api_gateway/GatewayTimeoutOrderingTest.java) le rallume pour lui seul : **7 tests**, dont un qui lit
`cloud-conf-yeyamo/api-gateway.properties` **sur le disque**. C'est celui-là qui garde
réellement quelque chose : un test qui ne lirait que le classpath de test ne verrait
jamais une mauvaise valeur commitée.

## 3. Disjoncteur distinct pour l'envoi

| Route | Chemins | Méthode | `order` | Disjoncteur |
|---|---|---|---|---|
| `media-service-upload` (**nouvelle**, index 73) | `/api/v1/media`, `/api/v1/media/**` | **POST** | **-150** | **`mediaUpload`** |
| `media-service` (index 19, inchangée) | `/api/v1/media`, `/api/v1/media/**` | toutes | 0 | `mediaService` |

`order = -150` place la route d'envoi devant la générale **et** devant les routes à
`-100`. Index 73 : le plus haut utilisé était 72, donc aucune clé en double.

[GatewayRouteDefinitionsTest](api-gateway/src/test/java/com/yeyamo_mobile/api/api_gateway/GatewayRouteDefinitionsTest.java), **5 tests**, lit le fichier livré et vérifie :

| Test | Ce qu'il garde |
|---|---|
| `noKeyIsDeclaredTwice` | une clé en double se résout silencieusement à la dernière valeur : la route déclarée en premier disparaît sans trace |
| `everyRouteIsComplete` | `id`, `uri`, `predicates[0]` sur chacune des 74 routes |
| `mediaUploadHasItsOwnCircuitBreaker` | les deux identifiants sont distincts |
| `theUploadRouteIsEvaluatedFirst` | `Method=POST` présent, et `order` strictement plus bas |
| `noRouteCountsAStatusCodeAsAFailure` | **aucun** `args.statusCodes` |

Le dernier mérite un mot. Votre exigence « les 4xx ne comptent jamais comme des échecs »
était **déjà satisfaite**, et je ne l'ai pas « corrigée » : le filtre `CircuitBreaker` de
spring-cloud-gateway-server-webmvc 5.0.2 ne compte un code de statut que s'il figure dans
l'ensemble `statusCodes`, qui est vide partout. Ce test transforme cette propriété
accidentelle en **décision gardée** : si quelqu'un ajoute un jour `args.statusCodes=500`,
le test le dira. De même, `minimum-number-of-calls` valait déjà 10.

## 4. Vignette vidéo asynchrone

| Pièce | Fichier |
|---|---|
| Drapeau `media.video.async-thumbnail` (défaut **true**) | [media-service.properties](cloud-conf-yeyamo/media-service.properties) |
| Branchement de l'envoi | [MediaApplicationService.java](media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/MediaApplicationService.java), étape 10 |
| Lancement **après validation** de la transaction | `afterCommit(...)`, via `TransactionSynchronization` |
| Fabrication différée | `completeDeferredThumbnail(...)`, qui réutilise le `retryThumbnail` existant |
| Libération en cas d'échec | `releaseWithoutThumbnail(...)` |

Deux points de conception :

**Lancement après la validation, pas avant.** Un fil lancé pendant la transaction
chercherait une ligne qui n'existe pas encore pour lui. Sans transaction active — un
appel direct depuis un test — la tâche part tout de suite.

**Quelle que soit l'issue, le média finit `READY`.** Une vignette irrécupérable ne doit
pas laisser une vidéo inlisable pour toujours : l'échec se lit alors sur
`thumbnailStatus=FAILED`, exactement comme avant R1 quand la fabrication synchrone
échouait. C'est ce qu'un test vérifie nommément
(`failedDeferredThumbnailStillReleasesTheVideo`).

**Comment un client lit l'état** : `GET /api/v1/media/{id}` →
`{ "status": "READY", "thumbnailStatus": "PENDING" | "READY" | "FAILED" }`.
`contentUrl` est servie dès le premier instant ; `thumbnailUrl` reste `null` jusqu'à ce
que la vignette existe.

**Les images ne changent pas** : vignette synchrone, `READY` au retour, vignette comprise.
C'est le contrat dont dépendent les images d'événement (P4cd) et d'offre (P5), et un test
l'affirme (`imageKeepsItsSynchronousThumbnail`, avec un répartiteur qui lève si quoi que
ce soit est différé).

[DeferredVideoThumbnailTest](media-service/src/test/java/com/yeyamo_mobile/api/media_service/application/DeferredVideoThumbnailTest.java), **6 tests**, avec un répartiteur
`INLINE` : la tâche s'exécute sur le fil du test, donc les assertions ne courent pas après
un fil virtuel.

**Un test existant a dû être isolé.** `R2StorageIntegrationTest` envoie un MP4 ; la tâche
différée lisait l'original chez WireMock **après** le `resetAll()` du test suivant, et
faussait son comptage. La classe porte maintenant
`media.video.async-thumbnail=false` : elle teste la livraison, pas les vignettes. C'est
une vraie limite du différé — une tâche de fond survit à son test — et la dire vaut mieux
que la masquer.

## 5. Idempotence de la publication

| Pièce | Fichier |
|---|---|
| Migration | [V13__add_post_create_idempotency.sql](content-service/src/main/resources/db/migration/V13__add_post_create_idempotency.sql) |
| Entité | [PostCreateIdempotencyEntity](content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/persistence/PostCreateIdempotencyEntity.java) |
| Dépôt | [PostCreateIdempotencyRepository](content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/persistence/PostCreateIdempotencyRepository.java) |
| Service | [PostApplicationService](content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/PostApplicationService.java), `createDraft` et `publish` |
| Route | [PostController](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java) |

Même forme que `story_create_idempotency` (V8), `TIMESTAMPTZ` compris : deux tables qui
font le même travail doivent se lire de la même façon. La clé est portée par
`(author_id, idempotency_key)` et non par la seule clé : un identifiant devinÉ par un
tiers ne doit jamais lui rendre la publication de quelqu'un d'autre.

**Durée** : rien ne purge ces lignes, donc la clé tient indéfiniment — bien au-delà des
24 h demandées. Un index sur `created_at` est posé pour qu'une purge ultérieure n'ait pas
à parcourir la table. Je n'ai pas écrit de tâche de purge : elle n'était pas demandée, et
une table qui grandit lentement est un problème plus tard, pas un défaut aujourd'hui.

**`publish` est idempotent** : republier une publication déjà publiée rend la publication
telle quelle, **sans toucher à `publishedAt`** et **sans réémettre**
`content.post.published`. La projection du Feed consomme cet événement, et un second
passage recréerait la carte ; remonter `publishedAt` ferait resauter la publication en
tête du Feed à chaque nouvel essai. Avant R1, `Post.publish()` levait
`IllegalStateException` — une erreur montrée à quelqu'un qui avait simplement réessayé
alors que le résultat voulu était déjà atteint.

Un autre état — archivée, supprimée — reste un refus : ce ne sont pas des nouveaux essais,
ce sont des opérations impossibles.

[PostCreateIdempotencyTests](content-service/src/test/java/com/yeyamo_mobile/api/content_service/application/PostCreateIdempotencyTests.java), **6 tests** :

| Test | Ce qu'il vérifie |
|---|---|
| `sameKeyCreatesOneDraft` | un seul brouillon, **et aucun second événement** |
| `keysAreScopedToTheirAuthor` | deux personnes, même clé, deux publications |
| `differentKeysCreateTwoDrafts` | la déduplication ne mord pas trop large |
| `withoutAKeyNothingIsDeduplicated` | une chaîne blanche n'est pas une clé |
| `publishingTwiceEmitsOneEvent` | 200, même `publishedAt`, aucun événement |
| `replayingTheWholeJourneyLeavesOnePost` | le parcours complet rejoué : **une** publication |

## 6. Mémoire et taille des fichiers

| Réglage | Avant | Après |
|---|---|---|
| `spring.servlet.multipart.max-file-size` | 100 Mo | **50 Mo** |
| `spring.servlet.multipart.max-request-size` | 101 Mo | **51 Mo** |
| `media.upload.max-video-bytes` | 100 Mio | **50 Mio** |
| `-Xmx` de media-service, **local** | 192 Mio | **384 Mio** |
| Limite du conteneur, **local** | 512 Mio | **768 Mio** |
| `-XX:+ExitOnOutOfMemoryError` | présent | **conservé** |

`media.upload.max-video-bytes` a dû suivre : laisser 100 Mio en face d'un multipart à
50 Mo rendait cette règle inatteignable, Tomcat refusant avant que la politique ne soit
consultée. Au-delà de 50 Mo, la réponse est **413 `MEDIA_TOO_LARGE`**
([GlobalExceptionHandler.java:23](media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/GlobalExceptionHandler.java#L23)), déjà traduit côté mobile.

**La limite du conteneur a dû suivre aussi**, et ce n'était pas dans votre liste : 384 Mio
de tas plus le hors-heap borné (metaspace 160 Mio, code cache 64 Mio, direct 64 Mio,
piles) dépasse 512 Mio au pire cas, et Docker aurait tué le conteneur **sans aucune trace
JVM** — un diagnostic bien plus pénible qu'un `OutOfMemoryError`. Surchargeable par
`MEDIA_LOCAL_MEMORY_LIMIT`.

### Les limites de production, comme demandé

| Réglage | Valeur de production | Où |
|---|---|---|
| Tas (`-Xmx`) | **256 Mio** | [docker-compose.production.yml:62](docker-compose.production.yml#L62), ancre `x-production-java-env` |
| Mémoire du conteneur | 512 Mio | [docker-compose.production.yml:11](docker-compose.production.yml#L11), ancre `x-java-limits` |
| CPU | **0,5** | idem |
| `MaxMetaspaceSize`, `ReservedCodeCacheSize` | **non bornés** | absents de l'ancre |
| `ExitOnOutOfMemoryError` | **absent** | absent de l'ancre |

**Oui, c'est inférieur à 512 Mio de tas, et de moitié.** media-service y reçoit le même
traitement que les 33 autres services, par
`<<: *private-service` → `deploy: *java-limits` ([:338](docker-compose.production.yml#L338)), alors
qu'il est le seul à charger un fichier entier en tas. Trois conséquences :

1. **256 Mio de tas contre 50 Mo de fichier** : le `byte[]` du fichier, son empreinte
   SHA-256 et, pour une image, un `BufferedImage` de ~48 Mio pour une photo de 12 Mpx —
   sur un tas de 256 Mio, avec le GC série et **0,5 CPU**. C'est plus serré qu'en local
   après correction.
2. **Aucun `ExitOnOutOfMemoryError`** : un `OutOfMemoryError` y laisse la JVM dans un état
   dégradé au lieu de la faire redémarrer. C'est le pire des deux mondes — le service
   répond encore, mal.
3. **Metaspace et code cache non bornés** : rien n'empêche le hors-heap de pousser le
   conteneur contre sa limite de 512 Mio, et c'est alors Docker qui tue, sans trace.

Je n'ai **rien changé en production** : vous m'avez demandé de rapporter et de signaler.
Ma recommandation, si vous voulez la suite : un bloc `media-service` dans
`docker-compose.production.yml` avec `-Xmx384m`, `MaxMetaspaceSize`,
`ReservedCodeCacheSize`, `ExitOnOutOfMemoryError` et 768 Mio de conteneur — les mêmes
valeurs qu'en local, pour la même raison.

---

# Palier 2 — Mobile

## 1. Délais du client

| Appel | Avant | Après | Où |
|---|---|---|---|
| Envoi de média | 120 s | **90 s** (`MEDIA_UPLOAD_TIMEOUT_MS`) | [media.api.ts](yeyamo-mobile-expo58/src/features/media/media.api.ts) |
| Création et publication | 15 s (défaut) | **20 s** (`POST_REQUEST_TIMEOUT_MS`) | [post.api.ts](yeyamo-mobile-expo58/src/features/post/post.api.ts) |
| Le reste | 15 s | **15 s**, inchangé | [client.ts:177](yeyamo-mobile-expo58/src/services/api/client.ts#L177) |

## 2. Clé d'idempotence et reprise par étape

C'est la partie qui empêche le doublon, et elle a deux moitiés.

**Une clé par appui.** `attemptKey` est une référence, posée au premier appui et
**réutilisée** par tous les nouveaux essais. Elle est renouvelée seulement quand la
personne modifie son contenu — `addAssets`, `removeMedia` appellent `invalidateAttempt()`
— parce que ce n'est alors plus la même publication.

**Le brouillon est conservé.** `draftId` vit dans l'état de l'écran **et** dans
`useCreateStore` (`draft_post_id`), avec les médias déjà envoyés
(`uploaded_media_ids`) et la clé (`idempotency_key`) — trois champs ajoutés à
[PublicationForm](yeyamo-mobile-expo58/src/features/create/types.ts).

`handlePublish` saute toute étape déjà aboutie :

```
1. pour chaque média SANS identifiant connu : réduire, envoyer
2. SI draftId est absent : POST /posts avec la clé  →  draftId
3. POST /posts/{draftId}/publish
```

| Scénario | Avant R1 | Maintenant |
|---|---|---|
| Échec à l'envoi du média 2 sur 3 | le 1 n'était pas renvoyé ✓ | inchangé ✓ |
| `POST /posts` a abouti, la réponse est perdue | **doublon** | la clé rend le brouillon existant |
| `/publish` échoue, le brouillon existe | **doublon** | `draftId` est réutilisé, aucun second brouillon |
| Double `publish` | `IllegalStateException` → erreur affichée | 200, rien n'est republié |

`resetPublicationData()` remet aussi ces trois champs à zéro : après une publication
réussie, réutiliser la clé rendrait la publication précédente au lieu d'en créer une
nouvelle.

**Limite assumée** : quand le contenu change après la création d'un brouillon, ce
brouillon est abandonné côté serveur. Il n'est pas publié et ne se voit nulle part. Le
nettoyer demanderait un `DELETE` dont l'échec serait à gérer, pour un gain nul côté
personne.

## 3. Nouvel essai automatique, une seule fois

```tsx
const RETRYABLE = new Set(['network', 'timeout', 'service_unavailable']);
```

Une seule fois par appui (`autoRetried`), après **2 secondes**, avec la **même** clé, et
seulement sur ces trois classements de
[`normalizeApiError`](yeyamo-mobile-expo58/src/services/api/errors.ts). **Jamais sur un
4xx** (`client`) : la seconde tentative échouerait de la même façon, et la personne
attendrait deux secondes pour rien. Pendant l'attente, la bannière dit « Connexion
instable. Nouvelle tentative… ».

## 4. Photo réduite avant l'envoi

Votre question « si c'est déjà fait, cite la ligne » : **ce n'était pas fait.**
`normalizeImageForUpload` ne convertissait que le HEIC/HEIF, avec un tableau d'actions
**vide** — donc aucun redimensionnement :

```ts
const converted = await manipulateAsync(asset.uri, [], { compress: 0.92, format: SaveFormat.JPEG });
```
([media.utils.ts:116](yeyamo-mobile-expo58/src/features/media/media.utils.ts#L116), avant R1)

Nouvelle fonction `shrinkImageForUpload`, appelée par l'écran de publication avant chaque
envoi d'image : **2048 px** sur le plus grand côté, **JPEG 0,85**. Même forme que les
photos de dossier partenaire ([identity-photo.ts:59-63](yeyamo-mobile-expo58/src/features/partner-dashboard/identity-photo.ts#L59)), qui utilisent 2000 px et la même
qualité.

Trois effets, tous voulus :
- le transfert raccourcit : une photo d'iPhone de 12 Mpx fait 3 à 5 Mo, sa version
  2048 px moins d'un ;
- media-service charge le fichier **intégralement en tas**, donc moins d'octets envoyés
  réduit directement sa pression mémoire ;
- **les métadonnées EXIF sont retirées, position GPS comprise** :
  `expo-image-manipulator` réécrit l'image à partir de ses pixels et ne recopie aucun
  en-tête. Une photo publiée ne doit pas dire où elle a été prise.

En cas d'échec, l'asset d'origine est rendu : perdre la réduction est préférable à perdre
la publication. `fileSize` est effacée, sinon `validateMediaAsset` jugerait l'image
réduite sur la taille de l'originale.

**Les vidéos ne sont pas réduites** : il faudrait un transcodage, impossible sans
dépendance nouvelle.

## 5. Sélection d'une vidéo

| Option | Valeur | Où |
|---|---|---|
| `videoMaxDuration` | **60** | galerie et caméra |
| `videoQuality` | **`ImagePicker.UIImagePickerControllerQualityType.Medium`** | galerie et caméra |

**Pourquoi une vérification en plus** : `videoMaxDuration` n'est honoré que par la caméra
sur iOS. Une vidéo prise dans la galerie doit donc être contrôlée **après coup**, par
`rejectUnusableVideo` :

| Cas | Message |
|---|---|
| Durée > 60 s | « Cette vidéo dure *n* secondes. La limite est de 60 secondes. » |
| Taille > 50 Mo | « Cette vidéo pèse *n* Mo. La limite est de 50 Mo. » |

`MAX_VIDEO_UPLOAD_BYTES` passe de 100 à **50 Mio**, aligné sur le serveur : refuser ici
évite de téléverser 80 Mo sur un réseau mobile pour recevoir un 413 à la fin.

## 6. Progression par média

`onUploadProgress` traverse `uploadMediaFormData` → `postApi.uploadMedia` →
`useUploadMedia`, et l'écran affiche le pourcentage **sur la vignette de chaque média**,
plus une coche verte quand le serveur l'a confirmé. Par média et non globalement : avec
dix photos, une barre unique ne dit pas si l'envoi avance ou s'il est bloqué sur la
troisième. `event.total` est parfois absent — aucun pourcentage n'est alors inventé.

Un média confirmé perd son bouton de retrait : il appartient déjà à la tentative en cours.

## 7. Vidéo en traitement

La publication est créée **tout de suite** : votre palier 0 l'a établi, `createDraft` ne
fait aucun appel à media-service ([PostApplicationService.java:37-38](content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/PostApplicationService.java#L37)). Aucune attente, aucun sondage, aucune mention
« Préparation de la vidéo… » n'est nécessaire.

**La carte du Feed sans vignette : vérifié, le repli existe déjà.**

```tsx
// Poster while the page is off-screen or the post is not active. Without a
// usable thumbnail, a play glyph on a dark tile says "video" rather than
// leaving an unexplained black rectangle.
if (!item.thumbnailUrl || posterFailed) return <VideoPoster width={width} height={height} />;
```
([MediaCarousel.tsx:376](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L376), et `VideoPoster` à la [ligne 292](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L292))

`VideoPoster` est une tuile sombre portant un glyphe **play**. Quand la carte devient
active, la lecture part de `item.url`, qui ne dépend pas de la vignette — et c'est bien
pour cela que la vidéo devait sortir en `READY` et non en `PROCESSING` (voir la correction
en tête de ce rapport). Aucune modification n'a été nécessaire ici.

## 8. Le contenu n'est jamais perdu

`persistDraft` écrit dans `useCreateStore` à chaque étape, l'état de l'écran n'est jamais
réinitialisé sur échec, et le message le dit : « **La publication n'a pas pu être envoyée.
Votre contenu est conservé.** », avec « Réessayer » qui réutilise la même clé.

---

# Palier 3 — Mesure

## Le script

[scripts/measure-publication.ps1](scripts/measure-publication.ps1). Syntaxe validée par
l'analyseur PowerShell ; **non exécuté**.

```powershell
.\scripts\measure-publication.ps1 -Token <jeton> -ImagePath .\photo.jpg -VideoPath .\clip.mp4
```

| # | Mesure | Ce qu'elle isole |
|---|---|---|
| 1 | 20 envois de la même image + 20 créations, clé neuve | le chemin normal, en répétition |
| 2 | 5 envois de la même vidéo | `status=READY` et `thumbnailStatus=PENDING` dès la réponse |
| 3 | **le même envoi par la Gateway puis en direct (8101)** | le coût propre de la Gateway |
| 4 | **un envoi à `--limit-rate 100k`** | que le transfert ne déclenche pas le délai de lecture |
| 5 | rejeu d'une création avec une clé déjà utilisée | aucun doublon |
| 6 | second `publish` du même brouillon | 200, même `publishedAt`, rien de republié |

Pour chaque lot : succès, échecs **par code HTTP**, durée médiane, 95ᵉ centile, maximum.
`X-Gateway-Fallback-Reason` est relevé à chaque échec et affiché avec son code — c'est lui
qui distingue `UPSTREAM_READ_TIMEOUT`, `TIME_LIMITER_TIMEOUT`, `CIRCUIT_OPEN` et
`CONNECTION_POOL_EXHAUSTED`.

**Aucun secret n'apparaît.** Le jeton est passé à `curl.exe` et n'est jamais journalisé.
Le corps JSON part par un fichier temporaire, pas par la ligne de commande.

Deux précisions sur la lecture des résultats, écrites dans le script :

- **Mesure 3** : les deux envois portent les mêmes octets, donc le second retombe sur
  l'idempotence par empreinte et répond **200, non 201**. C'est voulu : la comparaison
  porte alors sur le seul trajet, sans le stockage.
- **Mesure 4** : un succès est le résultat attendu. `read-timeout` borne **l'attente de la
  réponse**, pas la durée du téléversement — si cette mesure échouait, la lecture du
  palier 0 serait fausse.

**Résultat attendu** : 0 échec sur les 25 envois et les 20 créations, aucune publication
en double.

## Les tests sur l'iPhone

### 1. Cinq publications d'affilée, en Wi-Fi

Deux photos légères, deux photos lourdes (12 Mpx), une vidéo de 60 s.
**Attendu** : les cinq aboutissent. Sur chaque vignette, le pourcentage monte puis cède la
place à une coche verte. La vidéo apparaît dans le Feed **immédiatement**, d'abord avec la
tuile « play », puis avec sa vignette quelques secondes plus tard.
**À regarder** : les photos lourdes doivent partir plus vite qu'avant — elles sont réduites
à 2048 px avant l'envoi.

### 2. Les mêmes cinq, en données mobiles

**Attendu** : identique, en plus lent. Aucun « Ce service est momentanément
indisponible ».
**Si un échec survient** : la bannière doit afficher « Connexion instable. Nouvelle
tentative… » **avant** tout message d'erreur — c'est l'unique nouvel essai automatique.

### 3. Wi-Fi coupé au milieu de l'envoi, puis rétabli

Couper le Wi-Fi pendant la montée d'une photo lourde, le rétablir après l'échec.
**Attendu** :
— le texte **et** les médias choisis sont toujours là ;
— le message dit « La publication n'a pas pu être envoyée. Votre contenu est conservé. » ;
— deux secondes après la coupure, une tentative automatique part toute seule ;
— « Réessayer » aboutit ;
— **une seule** publication apparaît dans le Feed.
**Le point décisif** : si la coupure survient **après** la création du brouillon, l'ancien
code créait deux publications. Vérifiez le Feed **et** « Mes publications ».

### 4. Une vidéo trop longue

Choisir dans la galerie une vidéo de plus de 60 secondes.
**Attendu** : refus immédiat, sans téléversement, avec la durée réelle dans le message.

### 5. Une vidéo de plus de 50 Mo

**Attendu** : refus immédiat avec la taille réelle en Mo. Si l'appareil ne renseigne pas
la taille, l'envoi part et le serveur répond 413 — le message est alors « Ce fichier est
trop volumineux. »

### 6. Une photo prise avec la localisation active

Publier, puis récupérer l'image par son `contentUrl` et lire ses métadonnées.
**Attendu** : **aucune donnée EXIF**, aucune coordonnée GPS.

---

# Fichiers

## Créés (8)

| Fichier | Rôle |
|---|---|
| `api-gateway/…/config/GatewayTimeoutOrderingValidator.java` | refuse le démarrage si l'ordre des délais est rompu |
| `api-gateway/…/test/…/GatewayTimeoutOrderingTest.java` | 7 tests, dont la lecture du fichier livré |
| `api-gateway/…/test/…/GatewayRouteDefinitionsTest.java` | 5 tests sur les 74 routes livrées |
| `media-service/…/test/…/DeferredVideoThumbnailTest.java` | 6 tests du chemin différé |
| `content-service/…/db/migration/V13__add_post_create_idempotency.sql` | la table des clés |
| `content-service/…/persistence/PostCreateIdempotencyEntity.java` | l'entité |
| `content-service/…/persistence/PostCreateIdempotencyRepository.java` | le dépôt |
| `content-service/…/test/…/PostCreateIdempotencyTests.java` | 6 tests d'idempotence |
| `scripts/measure-publication.ps1` | les six mesures du palier 3 |

## Modifiés — serveur et configuration (9)

| Fichier | Changement |
|---|---|
| `cloud-conf-yeyamo/api-gateway.properties` | `read-timeout=18s`, TimeLimiter `20s`, commentaire sur l'ordre, route `media-service-upload` |
| `cloud-conf-yeyamo/media-service.properties` | 50 Mo / 51 Mo, `max-video-bytes` 50 Mio, `media.video.async-thumbnail` |
| `docker-compose.override.yml` | surcharge à 12 s **supprimée**, `-Xmx384m` et 768 Mio pour media-service |
| `media-service/…/domain/model/MediaAsset.java` | `readyWithPendingThumbnail()` |
| `media-service/…/application/MediaApplicationService.java` | branchement différé, `afterCommit`, `completeDeferredThumbnail`, `releaseWithoutThumbnail` |
| `media-service/…/test/…/R2StorageIntegrationTest.java` | `async-thumbnail=false` pour l'isolation |
| `content-service/…/application/PostApplicationService.java` | `createDraft` idempotent, `publish` idempotent |
| `content-service/…/interfaces/rest/PostController.java` | en-tête `Idempotency-Key` |
| `api-gateway/src/test/resources/application.properties` | garde-fou coupé sur le classpath de test |

## Modifiés — mobile (9)

| Fichier | Changement |
|---|---|
| `src/features/media/media.utils.ts` | `shrinkImageForUpload`, `MAX_IMAGE_EDGE_PIXELS`, limite vidéo à 50 Mio |
| `src/features/media/media.api.ts` | `onUploadProgress`, `MEDIA_UPLOAD_TIMEOUT_MS = 90 s` |
| `src/features/post/post.api.ts` | `createDraft` / `publishDraft` séparés, `Idempotency-Key`, 20 s |
| `src/features/post/usePost.ts` | `useCreateDraft`, `usePublishDraft`, progression |
| `src/features/post/post.service.ts` | `createPost` exige une clé |
| `src/features/create/types.ts` | `idempotency_key`, `draft_post_id`, `uploaded_media_ids` |
| `src/features/create/create.store.ts` | remise à zéro de ces trois champs |
| `src/app/(create)/publication.tsx` | reprise par étape, nouvel essai unique, progression, garde vidéo |
| `src/app/(create)/story.tsx`, `src/app/(partner)/publication.tsx`, `src/app/(profile)/edit-profile.tsx` | nouvelle forme des hooks ; l'écran partenaire gagne sa propre clé |

## Supprimés

Aucun.

---

# Commandes à exécuter

Rien n'a été lancé.

```powershell
# 1. Configuration : les valeurs de delai et la route d'envoi
cd cloud-conf-yeyamo
git add -A
git commit -m "R1: read-timeout 18s, TimeLimiter 20s, media upload circuit breaker, media sizes 50MB"
cd ..

# 2. Reconstruire les seuls services touches, et la Gateway
docker compose build api-gateway media-service content-service

# 3. Redemarrer, config-server en premier
docker compose up -d config-server
docker compose up -d api-gateway media-service content-service

# 4. Verifier que les plafonds charges sont bien ceux-la
docker compose logs api-gateway | Select-String "gateway_httpclient_pool_configured"
docker compose logs api-gateway | Select-String "gateway_timeout_ordering_verified"

# 5. La migration V13 de content-service
docker compose exec postgres psql -U postgres -d yeyamo_content -c "select version, description, success from flyway_schema_history order by installed_rank desc limit 3;"

# 6. La mesure
.\scripts\measure-publication.ps1 -Token <jeton> -ImagePath .\photo.jpg -VideoPath .\clip.mp4
```

Si `gateway_timeout_ordering_verified` n'apparaît pas et que la Gateway refuse de
démarrer, le message d'erreur nomme la propriété fautive : c'est le garde-fou qui fait son
travail.

---

# Ce qui reste

| Sujet | État |
|---|---|
| **Limites mémoire de production de media-service** | 256 Mio de tas, 0,5 CPU, sans `ExitOnOutOfMemoryError` ni metaspace borné. **Rapporté, non modifié** — vous ne m'avez demandé que de le signaler |
| Purge des clés d'idempotence au-delà de 24 h | l'index est posé, la tâche n'est pas écrite |
| Réduction des vidéos côté mobile | demanderait un transcodage, donc une dépendance nouvelle |
| `R2StorageIntegrationTest` et le différé | la classe désactive le différé ; une tâche de fond qui survit à son test est une vraie limite du procédé |
| Second client HTTP pour la Gateway | plus nécessaire : 18 s suffisent une fois la vignette sortie de la requête |
| Nettoyage du brouillon abandonné quand le contenu change | non fait, pour un gain nul côté personne |
