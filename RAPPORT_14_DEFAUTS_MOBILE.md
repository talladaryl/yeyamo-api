# RAPPORT_14 — Défauts observés sur iPhone et faisabilité de la création de contenu

> **Audit en lecture seule.** Aucun fichier, configuration ou dépendance modifié. Seul
> fichier créé : ce rapport. Vérifications limitées à des `GET` (dont avec `Range`),
> `docker compose logs` et `docker compose exec … sh -c` d'inspection. Aucun secret affiché.
>
> **Trois causes racines expliquent neuf des douze symptômes** : media-service ignore
> l'en-tête `Range` HTTP (S6), `ffmpeg` est absent de son image (S11, S5 en partie), et
> trois services appelés par l'application ne sont pas démarrés (S3, S4). S'y ajoutent
> quatre défauts mobiles d'une ou deux lignes chacun (S1, S2, et le plantage du lecteur de
> stories).
>
> **Bonne nouvelle pour les refontes** : `@gorhom/bottom-sheet`, `reanimated` et
> `gesture-handler` sont **déjà installés**, le lecteur `expo-video` **ne s'arrête pas**
> à l'ouverture des commentaires, et la création de sortie est **déjà un parcours en
> 5 étapes**. Les deux refontes demandées sont donc bien moins coûteuses que prévu.

---

## 1. Synthèse

| # | Symptôme | Cause | Côté | Statut | Fichier:ligne | Gravité |
|---|---|---|---|---|---|---|
| **S1** | Nom d'auteur affiché en UUID, photo correcte | `mapAuthor` remplit `username` avec `identity.profileId`, et l'UI affiche `username`. `FeedAuthorIdentityResponse` n'a **pas** de champ pseudo | mobile (+ backend) | **AVÉRÉ** | `feed.api.ts:145` · `CommentItem.tsx:23` · `FeedAuthorIdentityResponse.java:12-17` | **Haute** (visible partout) |
| **S2** | Onglet Abonnements vide → sélecteur disparu, blocage | Deux retours anticipés **avant** le rendu de l'en-tête ; le sélecteur n'existe que dans le `return` final | mobile | **AVÉRÉ** | `(tabs)/index.tsx:41` et `:45` (en-tête à `:64`) | **Haute** (cul-de-sac) |
| **S3** | Explorer « Près de vous » : erreur | `useDiscoveryTrending` → `/discovery/trending` → **discovery-service non démarré** | config | **AVÉRÉ** | `explore.tsx:81` · mesuré **401/503** | Moyenne |
| **S4** | Explorer « Culture et créateurs » : erreur | Mêmes requêtes `/discovery/trending` (CULTURE, ARTWORK, ARTISAN) | config | **AVÉRÉ** | `explore.tsx:78-80` | Moyenne |
| **S5** | Sortie sans aperçu dans Explorer, visible sur le profil | `GET /events/upcoming` renvoie `EventSummaryResponse`, **sans `coverMediaId`** ; `EventResponse` l'a | backend | **AVÉRÉ** | `EventController.java:60-61` · `EventResponse.java:31` | Moyenne |
| **S6** | Vidéo publiée, écran noir à la lecture | `stream()` renvoie **toujours `200`** + `Content-Length` entier, sans `Accept-Ranges` ; `Range` n'est même pas lu | backend | **AVÉRÉ** | `MediaController.java:140-145` et `:82-85` | **Critique** |
| **S7** | Erreur au choix du « type de contenu », message invisible | Erreurs de sélecteur stockées dans `failure` (phase `picker`) ; piste la plus probable : HEIC/format rejeté (cf. S8) remonté sans surface visible | mobile | **PROBABLE** | `publication.tsx:93-96` et `:106-109` | Moyenne |
| **S8** | Média **pris avec l'appareil photo** refusé ; galerie OK | Avec le filtre « original », l'asset passe **inchangé** ; iOS ne fournit ni `mimeType` ni `fileName` en capture → repli `image/jpeg` alors que les octets sont **HEIC** → `imageMagic` échoue | mobile | **PROBABLE** | `YeyamoImageFilterEditor.tsx:123` · `media.utils.ts:60` et `:85-88` · `MediaContentPolicy` (`imageMagic`) | **Critique** |
| **S9** | Story : vidéo déjà publiée refusée (409) | Dédoublonnage par `sha256` **par propriétaire** ; 409 au lieu de réutiliser le média | backend | **AVÉRÉ** | `MediaApplicationService.java:59-61` | Moyenne |
| **S10** | Groupe de sortie : compteur figé à 1, créateur non administrateur | Le créateur **est** bien `OWNER` actif. Le compteur mobile lit `participants.length` **sans invalidation** ; et une inscription arrivant avant le lien de groupe est **abandonnée sans reprise** | backend + mobile | **AVÉRÉ** (code) | `MessagingApplicationService.java:119` · `OutingGroupConsumer.java:85-88` · `(chat)/[id].tsx:102` | **Haute** |
| **S11** | Miniatures de vidéos noires | `ffmpeg` **absent de l'image** media-service → `ProcessBuilder` échoue → `thumbnailStatus=FAILED` | backend/config | **AVÉRÉ** | `VideoThumbnailStrategy.java:10` · `which ffmpeg` → exit 1 | **Haute** |
| **S12** | Google : « Accès bloqué : erreur d'autorisation » | `expo-auth-session` sous Expo Go produit un `redirectUri` `exp://…`, que Google refuse pour un client iOS | limite Expo Go | **AVÉRÉ (par conception)** | `useGoogleIdToken.ts:19-25` | Moyenne |
| **(hors liste)** | Plantage du lecteur de stories | `router.back()` appelé **dans la fonction de mise à jour** de `setIndex` — un updater React doit être pur | mobile | **AVÉRÉ** | `(story)/[id].tsx:136` et `:143` | **Haute** |

---

## 2. D1 — Lecture vidéo (S6)

### 2.1 Contrôleur et type de retour
`media-service/.../interfaces/rest/MediaController.java`

```java
 82  @GetMapping("/{id}/content")
 83  public ResponseEntity<InputStreamResource> content(
 84    @PathVariable UUID id,
 85    @RequestParam(required=false) Long expires,
 86    @RequestParam(required=false) String sig){
...
 94   return stream(service.content(id,false),false);}
...
140  private ResponseEntity<InputStreamResource> stream(ObjectStoragePort.StoredObject o,boolean privateContent){
141   ResponseEntity.BodyBuilder response=ResponseEntity.ok()
142    .contentType(MediaType.parseMediaType(o.contentType()))
143    .contentLength(o.length());
144   response.cacheControl(privateContent?CacheControl.noStore():CacheControl.maxAge(...).cachePublic());
145   return response.body(new InputStreamResource(o.content()));}
```

Quatre défauts cumulés :
1. **`ResponseEntity.ok()` est codé en dur** → le code est **toujours 200**, jamais `206`.
2. **`.contentLength(o.length())`** → la longueur **totale** est annoncée, quelle que soit la plage demandée.
3. **Aucun en-tête `Accept-Ranges`** n'est posé → le client ne sait pas que les plages sont gérées.
4. **La signature de `content()` ne reçoit pas l'en-tête `Range`** (ni `HttpServletRequest`/`Response`) : traiter une plage est donc **impossible** en l'état.

**Pourquoi Spring ne le fait pas tout seul.** La gestion automatique de `Range` vient de
`ResourceRegionHttpMessageConverter`, sélectionné uniquement quand la méthode retourne
`ResourceRegion` / `List<ResourceRegion>`. Un `Resource` nu passe par
`ResourceHttpMessageConverter`, qui écrit **tout le corps**. Le support automatique de
`ResourceHttpRequestHandler` concerne le service de ressources statiques, pas les méthodes
de `@Controller`. De plus, `InputStreamResource` n'est **lisible qu'une fois** et n'est pas
repositionnable — c'est le type le moins adapté à une réponse partielle.

### 2.2 En-têtes obtenus (mesures réelles)

**a) media-service en direct, port 8101**
```
$ curl.exe -s -D - -o NUL -H "Range: bytes=0-1" \
    http://localhost:8101/api/v1/media/d181ee09-fe50-465d-8099-fac42fca6d82/content

HTTP/1.1 200
X-Correlation-Id: b48d336d-e6fd-4722-98dc-ada8373fb189
X-Content-Type-Options: nosniff
X-Frame-Options: DENY
Content-Security-Policy: default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'; object-src 'none'
Referrer-Policy: no-referrer
Permissions-Policy: camera=(), microphone=(), geolocation=(), payment=()
Cross-Origin-Resource-Policy: same-site
X-Permitted-Cross-Domain-Policies: none
Cache-Control: max-age=2592000, public
X-XSS-Protection: 0
Content-Type: video/mp4
Content-Length: 4767052
Date: Thu, 12 Nov 2026 10:00:27 GMT
```

**b) via la Gateway, port 8083** — même requête
```
HTTP/1.1 200
Content-Type: video/mp4
Content-Length: 4767052
```

**Comparaison**

| En-tête | Attendu (RFC 9110) | media-service `:8101` | Gateway `:8083` |
|---|---|---|---|
| Code | **206 Partial Content** | **200** ❌ | **200** ❌ |
| `Content-Range` | `bytes 0-1/4767052` | **absent** ❌ | **absent** ❌ |
| `Accept-Ranges` | `bytes` | **absent** ❌ | **absent** ❌ |
| `Content-Length` | `2` | **4767052** ❌ | **4767052** ❌ |

**Le défaut est donc intégralement dans media-service**, et il correspond exactement à
l'erreur iOS : `CoreMediaErrorDomain -12939 "byte range length mismatch - should be
length 2 is length 4767052"` — AVPlayer demande 2 octets et en reçoit 4 767 052, donc il
abandonne (`AVFoundationErrorDomain -11850`), d'où l'écran noir.

### 2.3 La Gateway transmet-elle correctement ?
**Oui.** Les seuls filtres déclarés sur les 73 routes sont des `CircuitBreaker`
(`args.id`, `args.fallbackPath`) ; **aucun** `RemoveRequestHeader`, `RemoveResponseHeader`
ni `default-filters` n'est configuré dans `cloud-conf-yeyamo/api-gateway.properties`. La
Gateway relaie fidèlement le `200` et la longueur complète qu'elle reçoit. Elle n'ajoute
pas `Accept-Ranges` de sa propre initiative, ce qui est le comportement correct d'un proxy.
**Aucune correction n'est à faire côté Gateway pour ce point.**

### 2.4 `readTimeout` de 10 s et lecture progressive
`yeyamo.gateway.httpclient.read-timeout=10s` (RAPPORT_12) est un **délai d'inactivité de
socket**, pas une durée totale de transfert : tant que les octets arrivent, le compteur est
réarmé. Une lecture progressive n'est donc pas coupée par ce réglage — à condition qu'elle
**progresse**. En revanche, deux risques réels subsistent :
- **sans gestion des plages**, chaque ouverture de vidéo télécharge le fichier **entier**
  (ici 4,7 Mo, mais la limite d'envoi est de **100 Mo**) ; sur Wi-Fi faible, une pause de
  plus de 10 s entre deux paquets couperait le flux ;
- le TimeLimiter Resilience4j est à **12 s** : une vidéo volumineuse dont la **réponse
  complète** dépasse 12 s serait interrompue par le disjoncteur. Avec des plages de
  quelques centaines de kilo-octets, ce risque disparaît.

**Correction recommandée** (ordre de préférence) :
1. Retourner `ResourceRegion` et lire l'en-tête `Range`, avec un `Resource` **repositionnable**
   (`FileSystemResource` / `PathResource` plutôt que `InputStreamResource`), poser
   `Accept-Ranges: bytes` et laisser Spring produire le `206` et le `Content-Range`.
2. À défaut, déléguer au conteneur de servlet via un `ResourceHttpRequestHandler` dédié.
3. Poser `Accept-Ranges: bytes` **sans** gérer les plages serait **pire** que l'état actuel :
   AVPlayer y croirait et échouerait plus tôt.

---

## 3. D2 — Miniatures (S11, S5 en partie)

### 3.1 Comment la miniature est produite
`VideoThumbnailStrategy.java` lance un **binaire externe** via `ProcessBuilder`, de façon
**synchrone** dans la transaction d'envoi :
```java
  7  public VideoThumbnailStrategy(@Value("${media.video.ffmpeg-path:ffmpeg}")String executable,
                                   @Value("${media.video.ffmpeg-timeout-seconds:20}")long seconds)
 10  Process process=new ProcessBuilder(executable,"-hide_banner","-loglevel","error","-y",
        "-ss","00:00:01","-i",input.toString(),"-frames:v","1","-vf","scale=480:-2",output.toString())
 15  catch(Exception e){throw new IllegalStateException("Video thumbnail generation unavailable",e);}
```
Les images passent par `ImageThumbnailStrategy` (Java pur, pas de binaire) → `READY`.
L'audio passe par `AudioWaveformStrategy`, qui produit un PNG sentinelle.

### 3.2 Mesures
```
$ docker compose exec -T media-service sh -c 'which ffmpeg ffprobe; echo "---exit=$?"; ls -la /app/data/media | head -5'
---exit=1
total 12
drwxr-xr-x 3 spring spring 4096 Nov 12 08:39 .
drwxr-xr-x 1 spring spring 4096 Nov 11 12:13 ..
drwxr-xr-x 4 spring spring 4096 Nov 12 08:40 public
```
**Ni `ffmpeg` ni `ffprobe` ne sont installés.** L'image de base est
`eclipse-temurin:21-jre-jammy` et `deploy/service.Dockerfile` n'ajoute que `curl`.

Journal, filtré :
```
WARN c.y.a.m.a.MediaApplicationService - Thumbnail generation failed for media
     aec16bcc-d5aa-4ffb-bf6d-8e03dfb45b99: Video thumbnail generation unavailable
WARN c.y.a.m.a.MediaApplicationService - Thumbnail generation failed for media
     d181ee09-fe50-465d-8099-fac42fca6d82: Video thumbnail generation unavailable
```
Le second identifiant est **exactement** la vidéo signalée par l'utilisateur. À l'inverse,
`GET /api/v1/media/9311ef09-…/thumbnail` répond **200** : c'est une image, dont la
miniature est produite en Java.

### 3.3 Cause exacte et chaînage
`ProcessBuilder.start()` lève `IOException: Cannot run program "ffmpeg"`, captée en
`VideoThumbnailStrategy:15`, convertie en `IllegalStateException`, puis rattrapée par
`MediaApplicationService:103-107` qui appelle `media.readyWithoutThumbnail(reason)` →
`thumbnailStatus = FAILED` **mais** `status = READY`. D'où le **201 avec
`thumbnailStatus: "FAILED"`** observé, et l'événement `media.thumbnail_failed`
(`MediaApplicationService:109`).

### 3.4 Comparaison des options de correction

| Option | Poids image | CPU serveur | Fiabilité | Verdict |
|---|---|---|---|---|
| **A. Installer ffmpeg dans l'image media-service uniquement** | **+70 à 110 Mo** (`ffmpeg` minimal Ubuntu, sans les codecs exotiques) | 1 image 480p à `-ss 1s` : **~0,3 à 1,5 s CPU** par vidéo, en pic à l'envoi | **Élevée** : code déjà écrit et testé, aucun changement d'API | **Recommandé pour la V1** |
| B. Bibliothèque Java pure (JCodec, Humble) | +5 à 15 Mo | comparable, souvent plus lent | **Moyenne** : couverture de codecs limitée (HEVC/H.265 de l'iPhone mal géré) | Non — l'iPhone filme en HEVC |
| C. Miniature produite par le mobile à l'envoi | 0 | **0** | **Élevée** techniquement, mais **non vérifiable** : un client peut envoyer une vignette qui ne correspond pas à la vidéo | Complément utile, pas un remplacement |

**Recommandation** : **A**, en le restreignant au seul service concerné. `deploy/service.Dockerfile`
est **partagé par les 34 services** (`ARG SERVICE_MODULE`) : y ajouter `ffmpeg` alourdirait
**toutes** les images. Il faut donc soit un `Dockerfile` dédié à media-service, soit un
`ARG` conditionnel. **C'est le point de conception à trancher avant d'écrire la correction.**
Passer la génération en **asynchrone** (hors transaction d'envoi) est par ailleurs
souhaitable : aujourd'hui l'envoi attend jusqu'à 20 s (`ffmpeg-timeout-seconds`).

### 3.5 Affichage mobile quand la miniature manque
Le feed et le profil s'appuient sur `media.thumbnailUrl`. Faute de miniature, la vignette
reste vide — d'où les **carrés noirs** de S11. Le lecteur `expo-video` n'expose pas de
poster de repli automatique. Deux atténuations possibles côté mobile : afficher la première
image d'un carrousel mixte, ou un bloc d'attente explicite lorsque
`thumbnailStatus === 'FAILED'` (l'information **est** renvoyée par l'API).

---

## 4. D3 — Doublons de média (S9)

### 4.1 Logique actuelle
```java
 59  String checksum = sha256(bytes);
 60  if(repository.existsByChecksumAndOwnerId(checksum,ownerId))
 61   throw new MediaException("MEDIA_DUPLICATE","This media was already uploaded");
```
Empreinte **SHA-256 du contenu**, portée **par propriétaire** (`checksum` + `ownerId`). Le
contrôle a lieu **avant** tout stockage, ce qui est bien placé. À noter : pour l'audio
transcodé, l'empreinte est **recalculée** sur les octets finaux (ligne 70).

### 4.2 Pourquoi c'est un défaut d'usage
Publier une vidéo dans le feed **puis** la réutiliser en story est un geste **légitime et
fréquent**. Le dédoublonnage protège le stockage, mais il est exposé comme une **erreur**,
alors que le résultat souhaité — « ce média existe déjà, voici son identifiant » — est
exactement ce dont l'appelant a besoin.

### 4.3 Comportement recommandé
**Renvoyer le média existant plutôt qu'un 409.** Deux variantes :
- **Idempotence franche** : répondre **200** avec le `MediaResponse` du média existant.
  Sémantiquement juste (l'envoi est idempotent sur le contenu), ne casse aucun appelant
  qui lit `response.id`, et supprime le cas d'erreur.
- **409 enrichi** : conserver le 409 mais y ajouter l'`existingMediaId`, charge au mobile
  de le réutiliser. Moins intrusif côté serveur, mais impose une correction mobile et
  laisse une erreur dans les journaux pour un cas normal.

La première est préférable : elle corrige le problème pour **tous** les appelants d'un coup.
Réserve à documenter : le `quota.recordUpload` ne doit alors **pas** être recompté.

### 4.4 Traitement du 409 côté mobile
`errors.ts` possède `defaults[409] = 'Cette opération entre en conflit avec les données
existantes.'`, mais `MEDIA_DUPLICATE` **n'est pas** dans `serverMessages`. Le message
affiché est donc celui du backend, en anglais : **« This media was already uploaded »**.
Aucune reprise automatique n'est tentée, aucune réutilisation de l'identifiant existant.

---

## 5. D4 — Caméra, formats, type de contenu (S7, S8, S9)

### 5.1 Composants et options
Sélecteur mutualisé : `src/components/media/useYeyamoMediaPicker.ts`
(`expo-image-picker` ~58.0.10, `expo-camera` ~58.0.12).

| Chemin | Appel | Options |
|---|---|---|
| Galerie | `ImagePicker.launchImageLibraryAsync(options)` `:34` | passées par l'écran |
| Caméra | `ImagePicker.launchCameraAsync({...options, mediaTypes, videoMaxDuration})` `:69-73` | `videoMaxDuration` 60 s par défaut |

Écrans : `publication.tsx:84` (galerie, `allowsMultipleSelection`, `selectionLimit`,
`quality: 0.9`) et `:101` (caméra, `allowsEditing: kind === 'photo'`, `quality: 0.9`) ;
`story.tsx:72` et `:86` ; `event.tsx:33` et `:45` ; `suggest-place-details.tsx:48` et `:76`.

**Aucun écran ne passe `preferredAssetRepresentationMode`**, et aucun ne force un format
d'export. C'est l'origine du problème.

### 5.2 Formats de l'iPhone et normalisation
La normalisation **existe** et est correcte dans son principe :
`media.utils.ts:95-144` (`normalizeImageForUpload`) convertit HEIC/HEIF en JPEG via
`expo-image-manipulator`, et elle **est** appelée depuis `toMediaFormData` (`:173`).
`extensionByMime` (`:28`) et `mimeAliases` (`:40-46`) couvrent `image/heic`, `image/heif`,
`image/x-heic`, `video/quicktime`.

**Mais le déclencheur est le MIME *déclaré*, pas les octets** :
```
85  function isHeicOrHeif(asset) {
86    const mimeType = resolveMediaMimeType(asset);
87    return mimeType === 'image/heic' || mimeType === 'image/heif';
```
et `resolveMediaMimeType` se termine par (`:60`) :
```
60    return asset.type === 'video' ? 'video/mp4' : 'image/jpeg';
```
En **capture caméra**, iOS ne fournit couramment ni `mimeType` ni `fileName` exploitables.
Le repli renvoie alors **`image/jpeg`** pour une photo dont les octets sont **HEIC**, donc
`isHeicOrHeif` est **faux** et la conversion est **sautée**.

S'y ajoute le point décisif de l'éditeur :
```
123  if (filter === 'original') { onConfirm(asset); return; }
130  onConfirm({ ...asset, uri: snapshot.uri, mimeType: 'image/jpeg', fileName: `yeyamo-${filter}.jpg`, ... });
```
**Avec le filtre « original » — le choix par défaut — l'asset repart inchangé.** Seul un
filtre appliqué provoque un ré-encodage JPEG. Le chemin galerie, lui, fonctionne parce
qu'`expo-image-picker` exporte généralement un JPEG converti (ou déclare franchement
`image/heic`, ce qui réarme la conversion).

### 5.3 Liste blanche et limites de media-service
`MediaContentPolicy.java`

| Catégorie | MIME acceptés | Limite |
|---|---|---|
| IMAGE | `image/jpeg`, `image/png`, `image/webp` — **ni HEIC ni HEIF** | **10 Mio** (`media.upload.max-image-bytes`) |
| VIDEO | `video/mp4`, `video/webm`, **`video/quicktime`** ✅ | **100 Mio** |
| AUDIO | `audio/mpeg`, `mp3`, `ogg`, `flac`, `mp4`, `x-m4a`, `wav`, `x-wav` | 50 Mio |
| DOCUMENT / CERTIFICATE | `application/pdf` | 50 Mio / 10 Mio |

Contrôle d'octets (« magic bytes ») :
- `imageMagic` n'accepte que **JPEG (`ff d8`), PNG, WEBP** → un HEIC (boîte `ftyp`, marque
  `heic`) **échoue** ;
- `videoMagic` accepte **toute** boîte `ftyp` à l'offset 4, plus WebM → **un MOV déclaré
  `video/mp4` passe**.

**Croisement avec 5.2 — quel format est refusé, et par quelle couche :**

| Source | Octets réels | MIME déclaré par le mobile | Couche qui refuse | Erreur |
|---|---|---|---|---|
| Galerie, photo | JPEG (converti par iOS) | `image/jpeg` | — | ✅ passe |
| Galerie, photo HEIC déclarée | HEIC | `image/heic` → **converti en JPEG** | — | ✅ passe |
| **Caméra, photo, filtre « original »** | **HEIC** | **`image/jpeg`** (repli `:60`) | **media-service, `imageMagic`** | **`INVALID_MEDIA_CONTENT`** « File signature does not match declared content-type image/jpeg » |
| Caméra, photo, filtre appliqué | JPEG (ré-encodé `:130`) | `image/jpeg` | — | ✅ passe |
| Caméra, vidéo | MOV / HEVC | `video/mp4` (repli `:60`) | — | ✅ passe le MIME **et** les octets |

**Conséquence importante** : pour la **vidéo** caméra, le format n'est pas le blocage. Le
refus de S9 (« story : vidéo refusée, caméra inutilisable ») vient donc d'ailleurs — très
probablement du **409 `MEDIA_DUPLICATE`** (D3) pour une vidéo déjà publiée, et il reste à
établir sur le téléphone ce qui échoue pour une vidéo caméra **neuve** (§13).

**Statut** : photo caméra → **PROBABLE** (chaîne de code complète et cohérente ;
confirmation = le code d'erreur exact dans les traces `MEDIA_UPLOAD_ERROR`).
Vidéo caméra → **À VÉRIFIER**.

**Trois corrections possibles, non exclusives** :
1. **Mobile, la plus sûre** : déterminer le format sur les **octets** (lire l'en-tête du
   fichier) ou, plus simple, **normaliser systématiquement toute image issue de la caméra**
   en JPEG, sans dépendre du MIME déclaré. Corrige la cause à la racine, ~10 lignes.
2. **Mobile** : faire que le filtre « original » passe quand même par `manipulateAsync` avec
   `SaveFormat.JPEG`. Une ligne, mais ré-encode inutilement les JPEG déjà conformes.
3. **Backend** : accepter `image/heic`/`image/heif` dans `IMAGES` **et** ajouter la marque
   HEIC à `imageMagic`, **et** convertir côté serveur. Plus lourd, mais rend le service
   robuste à tout client. À noter : HEIC n'étant pas affichable par tous les navigateurs,
   une conversion serveur serait de toute façon nécessaire.

### 5.4 L'erreur du « choix du type de contenu » (S7)
Le message existe mais **n'est pas garanti visible** :
```
93   } catch (error) {
94     const message = error instanceof YeyamoMediaPickerError ? error.message : 'Le sélecteur de médias ne peut pas être ouvert pour le moment.';
95     setFailure({ phase: 'picker', message });
```
Les quatre codes possibles sont `MEDIA_LIBRARY_PERMISSION_DENIED`,
`CAMERA_PERMISSION_DENIED`, `MICROPHONE_PERMISSION_DENIED`, `MEDIA_PICKER_UNAVAILABLE`
(`useYeyamoMediaPicker.ts:16`). `chooseCameraMode` (`publication.tsx:112`) n'est qu'une
`Alert.alert` à trois boutons et **n'appelle aucune API**. L'erreur rapportée est donc
rendue par le bloc `failure` de l'écran ; si celui-ci est hors du champ visible ou masqué
par le clavier, l'utilisateur voit « une erreur » sans texte. **PROBABLE** — à confirmer
avec la trace `MEDIA_UPLOAD_ERROR` du téléphone (§13).

### 5.5 Permissions
Demandes correctement séquencées :
`ImagePicker.requestMediaLibraryPermissionsAsync()` (`:26`),
`ImagePicker.requestCameraPermissionsAsync()` (`:52`),
`Camera.requestMicrophonePermissionsAsync()` pour la vidéo (`:60`), avec distinction
`canAskAgain` et messages adaptés — **du bon travail**.

**Vérification faite** : `Camera.requestMicrophonePermissionsAsync` **existe bien** en
expo-camera **58.0.12** (export `@hidden` de compatibilité, `build/index.d.ts:62-68`). Ce
n'était donc **pas** une rupture d'API du SDK 58, contrairement à ce qu'on pourrait
supposer. `expo-media-library` **n'est pas installé** — l'application ne sauvegarde pas
dans la pellicule, donc `NSPhotoLibraryAddUsageDescription` n'est pas requis.

Clés `app.json` (`ios.infoPlist:14-20`) : `NSCameraUsageDescription` ✅,
`NSMicrophoneUsageDescription` ✅, `NSPhotoLibraryUsageDescription` ✅,
`NSPhotoLibraryAddUsageDescription` **absente** (non nécessaire aujourd'hui). Les plugins
`expo-image-picker` et `expo-camera` déclarent aussi leurs propres messages
(`app.json:48-67`). **Aucun défaut de permission identifié.**

---

## 6. D5 — Noms des auteurs de commentaires (S1)

### 6.1 DTO backend
`interaction-service/.../CommentResponse.java:3`
```java
public record CommentResponse(UUID id,UUID postId,UUID parentId,String authorId,String body,
                              CommentStatus status,Instant createdAt,Instant updatedAt,
                              long likeCount,boolean liked)
```
**Un seul champ d'auteur : `authorId`.** Ni nom d'affichage, ni pseudo, ni avatar.

### 6.2 Chaîne de résolution mobile
Le mobile **résout bien** les identités, en lot :
`feed.api.ts:299-300` collecte `post.authorId` et tous les `comment.authorId`, puis
`social.api.ts:110-118` appelle `GET /users/social/identities?authUserIds=…` (répété, pas
d'encodage `[]` — bon choix). Le résultat est appliqué par `mapAuthor` :
```
135  function mapAuthor(authUserId: string, identity?: ContentAuthorIdentity) {
136    if (!identity) return { id: authUserId, username: 'profil_indisponible',
                              display_name: 'Profil indisponible', avatar_url: null, ... };
143    return {
144      id: identity.profileId,
145      username: identity.profileId,        // <-- l'UUID affiché
146      display_name: identity.displayName,
147      avatar_url: identity.avatarUrl,
```
et l'UI rend **`username`** :
```
CommentItem.tsx:20  <Avatar uri={comment.user.avatar_url} displayName={comment.user.display_name} size={36} />
CommentItem.tsx:23  <Text …>{comment.user.username}</Text>
```

**Tout s'explique** : la résolution **réussit** (d'où l'avatar correct, pris sur
`avatar_url`), `display_name` est **disponible et juste**, mais la ligne de texte affiche
`username`, rempli avec `identity.profileId`. L'UUID visible **est** le `profileId`.

### 6.3 Endpoint d'identité disponible
`user-service/.../FeedAuthorIdentityResponse.java:12-17`
```java
public record FeedAuthorIdentityResponse(UUID profileId, String authUserId,
                                          String displayName, String avatarUrl, boolean isFollowing)
```
**Il n'existe aucun champ pseudo côté backend.** `mapAuthor` n'avait donc rien d'autre à
mettre dans `username` — le défaut est né d'un champ manquant, pas d'une étourderie.
Variante en lot également disponible : `/users/social/messaging-identities`.

**Correction la plus fiable** : **côté mobile d'abord**, afficher `display_name` à
`CommentItem.tsx:23` (une ligne, zéro risque, données déjà présentes). **Puis, côté
backend**, ajouter un véritable `username` à `FeedAuthorIdentityResponse` si un identifiant
« @pseudo » stable est voulu produit — ce qui suppose d'abord de décider où il est stocké
(`UserProfile` n'expose aujourd'hui que `displayName`). À rapprocher de **M-030**
(RAPPORT_13) : le formulaire d'inscription **collecte** un `username` qui n'est jamais
envoyé ni stocké. **Les deux défauts ont la même origine : le pseudo n'existe pas dans le
modèle de données.**

### 6.4 Le double système d'identité et ses risques
Le code le documente explicitement
(`FeedAuthorIdentityResponse.java:8-11`) : « Content records deliberately use the immutable
auth subject while social actions use the profile UUID, so both identifiers must be
returned together. »

- **`authUserId`** (sujet JWT, ici `"1"` et `"2"`) : porté par les contenus — publications,
  commentaires, membres de conversation, `ownerUserId` d'un événement.
- **`profileId`** (UUID, `a9047024-…`, `779e92e1-…`) : porté par les actions sociales —
  abonnements, blocages, profils.

C'est **un choix défendable** (le sujet d'authentification est immuable, le profil peut
être recréé), mais il impose une discipline : **toute** surface qui affiche un contenu doit
faire la jointure. La trace du téléphone `postAuthorId: "1"` / `resolvedAuthorId:
"a9047024-…"` montre que la jointure **fonctionne**.

**Risques pour les autres écrans** — à vérifier un par un :
- toute route construite avec le **mauvais** identifiant renverra 403/404 sans message clair
  (c'est l'hypothèse à écarter en premier pour S10) ;
- `GET /api/v1/users/{id}` n'est public que pour un **UUID**
  (`SecurityConfig`, motif `^/api/v1/users(?:/[0-9a-fA-F-]{36})?$`) : y passer un
  `authUserId` comme `"1"` donnerait un **401**, pas un 404 ;
- les notifications, mentions et partages doivent choisir le bon identifiant selon qu'ils
  visent un contenu ou une action sociale.

---

## 7. D6 — Feed / Abonnements (S2)

`src/app/(tabs)/index.tsx` — la structure du composant est la cause directe :

```
 41  if (feed.isError && posts.length === 0) {
 42    return <View …><ErrorState … /></View>;        // ← pas d'en-tête
 43  }
 45  if (!feed.isLoading && !feed.isError && posts.length === 0) {
 46    const followsNobody = audience === 'FOLLOWING' && following.data?.length === 0;
 47    const title = followsNobody ? 'Vous ne suivez encore personne.' : …;
 49    return <View …><EmptyState title={title} message={message} /></View>;   // ← pas d'en-tête
 50  }
 52  return <View …>
 53    <VerticalFeedList … />
 64    <SafeAreaView …>            {/* l'en-tête, et donc le sélecteur, vit ICI */}
 69      ['FOR_YOU', 'Pour vous'],
 70      ['FOLLOWING', 'Abonnements'],
```

**Le sélecteur « Pour vous / Abonnements » n'est rendu que dans le `return` final.** Les
deux retours anticipés des lignes 41 et 45 renvoient un écran **sans en-tête**. Dès que
l'onglet Abonnements est vide — exactement la situation d'un compte qui ne suit personne —
l'utilisateur perd le seul moyen de revenir sur « Pour vous ». **Cul-de-sac, AVÉRÉ.**
Le même piège s'applique à l'état d'erreur (ligne 41).

**Le message vide s'appuie bien sur le nombre réel d'abonnements** : `useFollowing(audience === 'FOLLOWING')`
(ligne 31) et `following.data?.length === 0` (ligne 46). La distinction entre « vous ne
suivez personne » et « vos abonnements n'ont rien publié » est donc correcte et utile.

**Correction** : sortir l'en-tête des branches conditionnelles — le rendre une fois, puis
afficher `ErrorState` / `EmptyState` / `VerticalFeedList` **dans** le corps. Effort **S**.

---

## 8. D7 — Explorer (S3, S4, S5)

### 8.1 Endpoints et codes mesurés
`src/app/(tabs)/explore.tsx`

| Rail | Requête (fichier:ligne) | Endpoint | Service | Démarré | Code mesuré |
|---|---|---|---|---|---|
| Pour vous | `useRecommendations` | `/api/v1/recommendations` | recommendation | ❌ | **401** sans jeton · **503** authentifié (7× dans les logs) |
| **Près de vous** | `trendNearby` `:81` | `/api/v1/discovery/trending?type=PLACE&countryCode=CM&size=6` | **discovery** | ❌ | **401** |
| **Culture et créateurs** | `trendCulture` `:78`, `trendArtworks` `:79`, `trendArtisans` `:80` | `/api/v1/discovery/trending?type=CULTURE\|ARTWORK\|ARTISAN` | **discovery** | ❌ | **401** |
| Près de vous (repli) | `trendingPlacesQuery` `:70` | voie place-service | place | ✅ | `/places/nearby` → **200** `[]` |
| Événements | `upcomingEvents` | `/api/v1/events/upcoming` | event | ✅ | **200** (données présentes) |

Les quatre rails en défaut dépendent **tous** de `/discovery/trending`, c'est-à-dire de
**discovery-service, non démarré** dans l'ensemble `mobile` (cf. RAPPORT_13 M-003a).

### 8.2 Gestion de l'erreur à l'écran
Le code est **plus soigné que le symptôme ne le suggère** : `TrendRail` reçoit
`isError={trendNearby.isError && trendingPlacesQuery.isError}` (`:259`) et
`isError={trendCulture.isError && trendArtworks.isError && trendArtisans.isError}` (`:284`)
— des `&&`, donc l'erreur ne s'affiche que si **toutes** les sources échouent, avec un
`onRetry` fourni. Le repli `trendingPlaces` existe bel et bien.

Reste que le message est **générique** (« impossible de charger cette section ») là où la
cause est « service non démarré en local ». C'est le même manque que **M-011** de
RAPPORT_13 : l'en-tête `X-Gateway-Fallback-Reason` n'est jamais lu. Distinguer
« indisponible » de « en panne » demande cette lecture.

### 8.3 Aperçu des sorties (S5)
Le champ existe — mais pas sur l'endpoint utilisé par Explorer.

- `EventResponse.java:31` : **`UUID coverMediaId`** ✅
- `EventController.java:60-61` : `@GetMapping("/upcoming") public List<EventSummaryResponse> upcoming()`
- Charge utile réelle de `GET /api/v1/events/upcoming`, clés observées :
  `capacity, endAt, id, locationName, placeId, registeredCount, startAt, status, title, visibility`
  → **aucun champ média**.

**Explorer ne peut donc pas afficher d'aperçu** : la donnée n'est pas dans la réponse. Le
profil y parvient parce qu'il passe par une réponse de type `EventResponse`, qui porte
`coverMediaId`. **AVÉRÉ.**

**Correction** : ajouter `coverMediaId` à `EventSummaryResponse` (backend, effort **S**,
sans rupture : ajout de champ). Le mobile sait déjà résoudre un `mediaId` en vignette.

---

## 9. D8 — Groupes de sortie (S10)

### 9.1 Qui crée le groupe, avec quels membres et rôles
**event-service via Kafka**, consommé par
`messaging-service/.../OutingGroupConsumer.java` :
```
 39  @KafkaListener(topics = "${yeyamo.kafka.topics.event-events:event.events}", …)
 44  if (!"event-service".equals(text(event, "producer"))) return;
 54  if (!"event.published".equals(eventType)) return;
 56  if (!"PUBLIC".equals(text(payload, "visibility"))) return;
 59  String ownerId = required(payload, "organizerUserId");
 63  OutingGroupLinkEntity existing = links.findById(outingId).orElse(null);   // idempotent
 70  var group = conversations.create(ownerId, new CreateConversation(ConversationType.GROUP, groupTitle(title), Set.of()), correlationId);
```
L'endpoint `GET /messaging/outings/{outingId}/group`
(`MessagingController.java:11`) ne fait que **résoudre** le lien ; il ne crée rien
(`OutingGroupAccessService.resolveForMember`, `:29-35`).

### 9.2 Le créateur est-il membre et administrateur ?
**Oui — contrairement à l'hypothèse de départ.** `conversations.create(actor, …)` ajoute
explicitement l'acteur :
```
MessagingApplicationService.java:117  ConversationEntity conversation = conversations.save(ConversationEntity.create(type, …, actor));
                                :119  saved.add(members.save(ConversationMemberEntity.active(conversation.getId(), actor, MemberRole.OWNER)));
```
→ membre **ACTIVE**, rôle **OWNER**. Et `ConversationView` expose `ownerId`
(`MessagingDtos.java:15`).

**Donc le défaut n'est pas « le créateur n'est pas membre ».** Deux explications
subsistent, à départager sur le téléphone (§13) :
- **(a)** le groupe n'existe pas encore : `event.published` n'a pas été consommé (sortie non
  `PUBLIC`, ou message non traité) → `resolveForMember` lève **404** « Le groupe de cette
  sortie n'est pas encore disponible », et le bouton « Accéder » du mobile est simplement
  l'action qui déclenche la récupération ;
- **(b)** le rôle OWNER est bien présent mais **le mobile ne l'affiche pas** : il n'exploite
  pas `ownerId` / `MemberView.role` pour marquer l'administrateur.

Le **403** « User is not an active conversation member » observé pour le **compte 2** est,
lui, **le comportement correct** : `conversations.get` appelle `activeMember(id, actor)`
(`:134`) et le compte 2 n'est membre qu'après inscription.

### 9.3 Calcul du nombre de membres
- **Backend** : `ConversationView` n'a **aucun champ compteur**. Il expose
  `members: List<MemberView>`, **filtré sur ACTIVE** (`MessagingDtos.java:17`).
  `ConversationSummary` expose `memberIds` (`:25`).
- **Mobile** : `(chat)/[id].tsx:102` affiche
  `` `${conversation?.participants.length ?? 0} membres · Actif` ``, où `participants` est
  construit en `chat.api.ts:123` à partir des membres actifs.

**Deux causes possibles au « compteur figé à 1 »** :
1. **Le compte 2 n'a jamais été ajouté.** `addRegisteredParticipant`
   (`OutingGroupConsumer.java:79-92`) n'agit que sur `event.registration.created`, **et** :
   ```
   84   OutingGroupLinkEntity link = links.findById(outingId).orElse(null);
   85   if (link == null) {
   86     log.info("event=OUTING_GROUP_PARTICIPANT_DEFERRED …");
   87     return;        // ← abandonné, JAMAIS repris
   88   }
   ```
   Une inscription arrivant **avant** la création du lien de groupe est **perdue
   définitivement** : le nom `DEFERRED` annonce un report qui n'existe pas. **C'est un
   défaut réel et indépendant du mobile.** Il suffit que les deux messages Kafka soient
   traités dans le mauvais ordre.
2. **Le mobile n'invalide pas son cache** après « Accéder » : aucune invalidation de requête
   ni abonnement temps réel sur l'arrivée d'un membre n'a été trouvée pour cet écran.

### 9.4 Correction proposée
1. **Rattrapage à la création du groupe** : lorsque `event.published` crée le groupe,
   interroger event-service pour les inscriptions **déjà existantes** et les ajouter. Rend
   l'ordre des messages Kafka indifférent et corrige les groupes déjà créés sans migration
   de schéma.
2. **Ou** persister les inscriptions orphelines dans une table d'attente, rejouée à la
   création du lien — plus robuste, plus coûteux.
3. **Idempotence** : `links.findById` (ligne 63) et `participantId.equals(link.getOwnerUserId())`
   (ligne 89) protègent déjà des rejeux. `addMember` doit l'être aussi pour un membre déjà
   actif.
4. **Compteur exact** : ajouter un `memberCount` calculé côté serveur (`COUNT(*) WHERE
   status = ACTIVE`) plutôt que de laisser le mobile compter un tableau éventuellement
   tronqué ; et invalider la requête du groupe côté mobile après « Accéder ».
5. **Administrateur** : afficher le rôle — `ownerId` et `MemberView.role` **sont déjà
   renvoyés**, c'est une correction purement mobile.

---

## 10. D9 — Connexion Google (S12)

**C'est bien une limite d'Expo Go. AVÉRÉ, par conception.**

`src/features/auth/useGoogleIdToken.ts`
```
 2  import * as Google from 'expo-auth-session/providers/google';
 9  const platformClientId = Platform.select({ android: …, ios: ENV.GOOGLE_IOS_CLIENT_ID, default: ENV.GOOGLE_WEB_CLIENT_ID });
19  const [request, , promptAsync] = Google.useIdTokenAuthRequest({
20    webClientId: ENV.GOOGLE_WEB_CLIENT_ID || undefined,
21    iosClientId: ENV.GOOGLE_IOS_CLIENT_ID || undefined,
22    androidClientId: ENV.GOOGLE_ANDROID_CLIENT_ID || undefined,
24    selectAccount: true,
```
Bibliothèque : **`expo-auth-session`** (flux OIDC, `useIdTokenAuthRequest`), pas
`@react-native-google-signin`. Le backend échange ensuite l'`id_token`
(`auth.service.ts:203 googleLogin(idToken)` → `POST /api/v1/auth/oauth/google`, qui est bien
dans `PUBLIC_AUTH_PATHS`).

**Pourquoi Google bloque.** Sous Expo Go, l'application ne possède pas son propre schéma
d'URL : le `redirectUri` produit est de la forme **`exp://<IP-LAN>:8081/--/…`** (ou un
proxy `auth.expo.io` selon la configuration). Un client **OAuth iOS** de Google n'accepte
comme redirection que le **schéma inversé du client**
(`com.googleusercontent.apps.<id>:/oauth2redirect`), déclaré dans l'`Info.plist` de
l'application. `exp://` n'y figure pas et ne peut pas y figurer → Google répond
**« Accès bloqué : erreur d'autorisation »** (famille `invalid_request` /
`redirect_uri_mismatch`). Les identifiants ne sont pas en cause.

À noter : `app.json:9` déclare `"scheme": "yeyamo"`, mais **aucun schéma inversé Google**
n'est déclaré — ce qui est normal aujourd'hui puisque le schéma n'est pas exploitable sous
Expo Go.

**Ce qu'il faudra pour un build de développement ou de production**
1. Un **build de développement** (`expo-dev-client`) ou de production : l'application a
   alors son propre `bundleIdentifier` (`com.yeyamo.mobile`) et ses schémas d'URL.
2. Déclarer dans `app.json` le schéma inversé du client iOS Google
   (`ios.infoPlist.CFBundleURLTypes`), en complément de `"scheme": "yeyamo"`.
3. Dans la console Google Cloud, l'**ID client iOS** doit porter le bundle
   `com.yeyamo.mobile`, et l'**ID client Web** reste celui que le backend utilise pour
   valider l'`aud` de l'`id_token`.
4. Facultatif mais plus robuste en production : passer à
   `@react-native-google-signin/google-signin`, qui utilise le flux natif — **impossible
   sous Expo Go** (module natif), donc à réserver au build.

**Conséquence pratique** : S12 **ne peut pas être corrigé** dans la configuration de test
actuelle. Apple et Microsoft méritent la même vérification (`useAppleIdToken`,
`useMicrosoftIdToken`) — et rappelons que `/auth/oauth/microsoft` est **absent** de
`PUBLIC_AUTH_PATHS` côté Gateway (M-015 de RAPPORT_13).

---

## 11. D10 / D11 / D12 — Faisabilité

### 11.0 Bibliothèques déjà présentes (`package.json`)

| Bibliothèque | Version | Expo Go 58 |
|---|---|---|
| `react-native-reanimated` | **4.7.1** | ✅ inclus |
| `react-native-gesture-handler` | **~3.3.0** | ✅ inclus |
| `@gorhom/bottom-sheet` | **^5.2.14** | ✅ (JS pur sur reanimated + gesture-handler) |
| `expo-video` | ~58.0.12 | ✅ |
| `expo-image-manipulator` | ~58.0.15 | ✅ |
| `expo-image` | ~58.0.17 | ✅ |
| `react-native-svg` | 15.16.0 | ✅ |
| `expo-linear-gradient`, `expo-haptics` | ~58.x | ✅ |
| `expo-av`, `expo-audio` | **absents** | — |
| `expo-file-system` | **absent** | — |
| `react-native-view-shot` | **absent** | ✅ si ajouté |
| `@shopify/react-native-skia` | **absent** | ✅ si ajouté (JSI, inclus dans Expo Go) |
| `expo-media-library` | **absent** | ✅ si ajouté |

**Point important** : `@gorhom/bottom-sheet` est **déjà installé et inutilisé**. Les trois
briques de la refonte des commentaires sont donc là, sans nouvelle dépendance.

### 11.1 D11 — Panneau de commentaires façon TikTok

**Implémentation actuelle**
- Panneau : **`<Modal>` React Native natif**, `VerticalFeedList.tsx:303-309`
  (`transparent`, `animationType="slide"`), hauteur
  `Math.max(300, Math.round((itemHeight - tabBarHeight) * 0.54))` → **≈ 54 %**, soit déjà
  proche de la cible 60–70 %.
- Contenu : `CommentsThread` avec `presentation="sheet"`
  (`CommentsThread.tsx:31`, trace `COMMENT_OPEN` `:43`).
- Clavier : `KeyboardAvoidingView` `behavior={Platform.OS === 'ios' ? 'padding' : 'height'}`
  (`:304`).
- Variante plein écran : `src/app/(post)/[id]/comments.tsx:18`, `presentation="screen"`.

**La vidéo s'arrête-t-elle ? Non.** `VideoCard.tsx` ne met en pause que sur changement
d'`isActive` :
```
32  if (isActive && !prevActive.current) { player.play(); }
35  else if (!isActive && prevActive.current) { player.pause(); }
```
Ouvrir les commentaires **ne change pas `isActive`** et **ne démonte pas** la liste. La
lecture **continue** — mais la publication **reste en plein écran derrière** le panneau,
car rien ne redimensionne ni ne fait remonter l'élément courant. **C'est précisément le
seul écart avec le comportement souhaité**, et c'est une excellente nouvelle : il n'y a
aucun problème de lecture à résoudre.

**Le lecteur peut-il être redimensionné sans être démonté ?** **Oui.** `useVideoPlayer`
détient l'instance du lecteur (`VideoCard.tsx:24`) indépendamment de la taille de
`VideoView` (`:69`). Animer la **hauteur / l'échelle / la translation** du conteneur avec
reanimated n'affecte pas le lecteur, **à condition de ne pas changer la `key`** du
composant ni de le déplacer dans l'arbre React (ce qui le remonterait et perdrait la
position de lecture).

**Approche recommandée**
1. **Remplacer le `<Modal>` par `@gorhom/bottom-sheet`** (déjà installé) : on obtient
   gratuitement le glissement vers le bas, les points d'ancrage (60–70 %), et
   `BottomSheetTextInput`, qui règle le problème de clavier iOS bien mieux que
   `KeyboardAvoidingView` dans un `Modal`.
2. **Animer l'élément de feed** avec reanimated : `scale` + `translateY` pilotés par la
   position du panneau, **sans toucher à l'arbre** du `VideoCard`.
3. Conserver `CommentsThread` tel quel — seule son enveloppe change.

**Fichiers à modifier** : `src/components/feed/VerticalFeedList.tsx` (enveloppe + animation),
`src/components/feed/VideoCard.tsx` (accepter une taille animée), `src/app/_layout.tsx`
(fournir `GestureHandlerRootView` / `BottomSheetModalProvider` s'ils ne le sont pas déjà),
marginalement `src/components/comments/CommentsThread.tsx`.

**Risques** : le clavier iOS dans un panneau (atténué par `BottomSheetTextInput`) ; la
performance de l'animation si elle n'est pas sur le thread UI (utiliser des
`useAnimatedStyle` en worklet) ; l'imbrication de listes (`FlatList` des commentaires dans
le panneau au-dessus de la liste verticale du feed) — c'est le vrai point de vigilance.

**Effort : M.**

### 11.2 D10 — Nouvelle expérience de création

| # | Fonction | Ce qui existe déjà | Bibliothèque | Expo Go 58 | Côté | Effort | Risque |
|---|---|---|---|---|---|---|---|
| 1a | Ouvrir **directement la galerie** | `pickFromLibrary` (`useYeyamoMediaPicker.ts:25`) ; `publication.tsx:84` avec `allowsMultipleSelection` et `selectionLimit` | `expo-image-picker` (présent) | ✅ | mobile | **S** | Faible |
| 1b | Galerie **intégrée** à l'écran (grille maison, vignettes) | **rien** | **`expo-media-library`** (à ajouter) | ✅ | mobile | **L** | Permissions, performance de la grille |
| 1c | Bouton **Caméra** en haut | `captureFromCamera` (`:51`), `chooseCameraMode` (`publication.tsx:112`) | `expo-image-picker` | ✅ | mobile | **S** | **Corriger S8 d'abord** |
| 1d | **Carrousel** (sélection multiple) | déjà en place, `MAX_MEDIA` | — | ✅ | mobile | **S** | Faible |
| 2a | **Deuxième écran** description | `publication.tsx` porte déjà `caption` | — | ✅ | mobile | **S** | Faible |
| 2b | **Recadrage** | `allowsEditing` (recadrage **natif iOS**, une image à la fois) | recadrage maison : `expo-image-manipulator` (présent) + gestes | ✅ | mobile | **M** | Fidélité du rendu |
| 2c | **Filtres** | **`YeyamoImageFilterEditor` existe déjà** (`:51`, export JPEG `:130`) | présent | ✅ | mobile | **S** à **M** | Filtres actuels limités ; Skia pour aller plus loin |
| 3a | **Musique** depuis une bibliothèque YeYamo | **rien côté mobile**. Backend : media-service **accepte l'audio** (`AUDIOS`, 50 Mio, `max-audio-duration-seconds: 3600`), **transcode** l'audio (`AudioTranscodingService`) et a une `AudioWaveformStrategy` | **`expo-audio`** (à ajouter) pour l'écoute | ✅ | mobile + backend | **L** | **Droits (cf. ci-dessous)** |
| 3b | **Volume du son d'origine** | `expo-video` expose `player.volume` | présent | ✅ pour la **prévisualisation** | mobile pour l'aperçu, **serveur pour le rendu final** | **L** | Mixage réel = ffmpeg |
| 4 | **Texte sur images et vidéos** | **rien** | superposition en `react-native-svg`/RN (aperçu) ; **gravure** = `view-shot` (image) ou **ffmpeg** (vidéo) | ✅ pour l'aperçu | mobile + serveur | **M** (image) / **L** (vidéo) | Gravure vidéo = CPU |
| 5 | **Sous-titres synchronisés aux paroles** | **rien** | — | ✅ (rendu en superposition) | surtout **données** | **XL** | **Paroles = droits distincts** |

**Traitement mobile ou serveur, et coût CPU.** Le serveur dispose d'environ **10 Go de RAM
libres** — mais la contrainte réelle est le **CPU** : `JAVA_CPU_LIMIT=0.5` par conteneur
(RAPPORT_11/12), soit **un demi-cœur** pour media-service.
- Gravure d'un **texte sur une image** : négligeable, et faisable côté mobile
  (`react-native-view-shot`) → **à faire côté mobile**.
- **Mixage audio** ou **gravure de texte/sous-titres sur une vidéo** : ré-encodage complet.
  Pour 60 s en 1080p, comptez **plusieurs minutes de CPU** sur un demi-cœur, par vidéo.
  **Ce n'est pas viable en synchrone** : il faudrait une file d'attente, un état
  `PROCESSING` et une notification de fin — c'est une brique d'infrastructure à part
  entière, pas une fonctionnalité d'écran.
- **Conséquence** : tout ce qui touche au **rendu vidéo définitif** (musique, volume, texte
  gravé, sous-titres) est **hors de portée de la V1**.

**Changements de modèle et d'API.** Rien de tout cela n'existe aujourd'hui dans le modèle de
publication. Il faudrait, au minimum :
- `audioTrackId` (UUID du morceau), `originalVolume` (0–1), `musicVolume` (0–1),
  `musicStartMs` ;
- `overlays[]` : `{ type: 'TEXT', text, x, y, rotation, scale, color, fontKey, startMs, endMs }` ;
- `filter` (clé du filtre) et `crop` (`{ x, y, width, height }`) ;
- `subtitles[]` ou un renvoi vers une piste de paroles `{ timeMs, text }` ;
- une **bibliothèque musicale** : nouvelle entité (titre, artiste, durée, `mediaId`,
  licence, pays autorisés), un endpoint de parcours et de recherche, et des droits d'accès.
Décision de conception importante : stocker ces attributs **en tant que métadonnées**
(rendu à la lecture, réversible, pas de ré-encodage) est **très préférable** à une gravure
définitive pour la V1 — c'est d'ailleurs ce que fait TikTok pour le texte et la musique.

**Contraintes de droits — signalement, pas conseil juridique.** Le risque est **réel et
structurant**, pas annexe :
- diffuser des morceaux nécessite des **licences de synchronisation et d'enregistrement**,
  distinctes et territoriales ;
- les **paroles** relèvent d'un droit **séparé** de celui de l'enregistrement : une licence
  musicale ne couvre pas les paroles, donc la fonction 5 porte un risque **supplémentaire** ;
- une bibliothèque **100 % libre de droits** (catalogue sous licence explicite, ou créations
  commandées) élimine presque tout le risque et constitue le chemin recommandé pour une
  première version ;
- l'audio **téléversé par les utilisateurs** déplace le risque sans le supprimer : il faut
  alors un dispositif de signalement et de retrait.
**À faire valider par un conseil spécialisé avant tout développement de la fonction 3 ou 5.**

### 11.3 Découpage V1 (18 jours) / V1.1

**V1 — à livrer sous 18 jours**

| Contenu | Justification |
|---|---|
| **Les 12 corrections de §12 lots A à C** | Une vidéo qui ne se lit pas (S6) et un média caméra refusé (S8) sont **bloquants pour la mise en vente** : aucune fonctionnalité de création nouvelle n'a de sens avant |
| 1a + 1c + 1d : galerie système à l'ouverture, bouton Caméra, carrousel | Déjà presque tout en place, effort **S** |
| 2a + 2c : deuxième écran avec description et **filtres existants** | `YeyamoImageFilterEditor` est déjà écrit |
| 2b : **recadrage natif** via `allowsEditing` | Gratuit, immédiat ; le recadrage maison attendra |
| D11 : **panneau de commentaires** en `@gorhom/bottom-sheet` | Effort **M**, zéro nouvelle dépendance, gain d'usage très visible |

**Explicitement hors V1** : la galerie intégrée (1b), la musique (3a, 3b), le texte sur
média (4), les sous-titres (5).

**Pourquoi ce découpage.** Trois raisons concrètes :
1. **Les droits musicaux ne se règlent pas en 18 jours.** Négocier un catalogue, ou même en
   sélectionner un libre de droits, est un travail contractuel, pas technique. Mettre 3a en
   V1 exposerait la publication sur les stores à un risque de retrait.
2. **Le rendu vidéo serveur n'existe pas.** Musique, volume, texte gravé et sous-titres
   requièrent tous un ré-encodage ffmpeg **asynchrone** — et `ffmpeg` n'est aujourd'hui
   **même pas installé** (S11). Il faut d'abord l'installer, puis construire une file de
   traitement : deux chantiers successifs.
3. **L'écart entre l'existant et la cible est faible sur 1, 2 et D11, et énorme sur 3, 4, 5.**
   Livrer le premier groupe donne une expérience de création nettement meilleure à coût
   réduit ; le second groupe est un produit en soi.

**V1.1 — ensuite, dans cet ordre**
1. `ffmpeg` dans media-service + **file de traitement asynchrone** avec état `PROCESSING`
   (prérequis de tout le reste, et corrige S11 durablement).
2. **Texte sur les images** (gravure mobile, effort **M**) — la fonction 4 la moins chère.
3. **Galerie intégrée** (1b) + recadrage maison (2b complet).
4. **Musique** (3a, 3b) **une fois les droits réglés**, avec les attributs en métadonnées et
   un mixage au rendu.
5. **Sous-titres** (5) en dernier : dépend de la musique **et** d'un droit distinct sur les
   paroles.

### 11.4 D12 — Formulaire de création de sortie

**Correction de prémisse : le parcours est déjà en 5 étapes.** Ce n'est pas un formulaire
unique.

| Étape | Fichier | Contenu |
|---|---|---|
| 1 | `(create)/event.tsx:75` | Image de couverture (galerie **ou caméra**, avec éditeur de filtres), **Titre \*** (`maxLength 100`), Description (`maxLength 500`, multiligne) |
| 2 | `(create)/event-location.tsx:82` | Lieu |
| 3 | `(create)/event-organization.tsx:41` | Organisation |
| 4 | `(create)/event-settings.tsx:40` | Réglages |
| 5 | `(create)/event-review.tsx:122` | Récapitulatif |

L'indicateur `YeyamoFormProgress currentStep={n} totalSteps={5}` est présent sur les cinq
écrans, et l'état est conservé dans `useCreateStore` (`eventForm`), avec une confirmation
avant abandon (`event.tsx:68-71`). **Le découpage demandé existe donc déjà**, et il
correspond presque exactement à la proposition de l'énoncé (1. image et titre → 2. lieu →
3-4. détails et participants → 5. récapitulatif).

**Contraintes backend — `EventRequest.java`**

| Champ | Contrainte | Présent à l'étape |
|---|---|---|
| `title` | **`@NotBlank`**, `@Size(max 255)` | 1 (mobile limite à 100) |
| `startAt` | **`@NotNull` `@Future`** | 2 ou 3 |
| `endAt` | **`@NotNull`** | 2 ou 3 |
| `capacity` | **`@NotNull` `@Min(1)`** | 4 |
| `description` | libre | 1 (mobile limite à 500) |
| `coverMediaId` | `UUID`, facultatif | 1 |
| `placeId` / `locationName` / `locationAddress` | `@Size(max 255 / 500)` | 2 |
| `locationLatitude` / `Longitude` | `@DecimalMin/Max` ±90 / ±180 | 2 |
| `countryCode`, `accessibleCountries` | `@Pattern([A-Z]{2})` | 4 |
| `visibility` | défaut **`PUBLIC`** | 4 |
| `allowUninvitedParticipants`, `showParticipants`, `sharingEnabled` | défauts `true` | 4 |
| `commentsParticipantsOnly` | défaut `false` | 4 |

**Points de friction réellement identifiables dans le code**
1. **Trois champs obligatoires ne sont pas sur l'écran 1** : `startAt`, `endAt` et
   `capacity`. Un refus de validation en fin de parcours renvoie un **400** dont le `detail`
   est technique (cf. M-016 de RAPPORT_13) — l'utilisateur a saisi cinq écrans avant de le
   découvrir.
2. **`@Future` sur `startAt`** : une sortie préparée puis soumise tardivement est rejetée,
   sans message spécifique.
3. **Aucune validation croisée `endAt > startAt`** visible côté backend — seule l'absence est
   contrôlée.
4. **`visibility` par défaut `PUBLIC`** : or seules les sorties `PUBLIC` déclenchent la
   création du groupe (`OutingGroupConsumer:56`). Un utilisateur qui restreint la visibilité
   à l'étape 4 n'aura **aucun groupe**, sans en être averti. **Lien direct avec S10.**
5. L'image de couverture est à l'étape 1 et c'est le bon choix, mais elle **dépend de la
   correction de S8** pour la caméra.

**Proposition** : conserver les 5 étapes et **n'ajuster que la validation**, dans le respect
des règles de design du projet (couleurs unies, aucun dégradé, aucun emoji, icônes Lucide,
coins ≥ 12 px) :
- valider **par étape** et interdire le passage à la suivante tant que les champs
  obligatoires de cette étape sont incomplets (le mécanisme existe déjà dans
  `register.tsx:89` avec `trigger([...])`) ;
- afficher à l'étape 5 un **récapitulatif des manques** avec un lien direct vers l'étape
  concernée ;
- **avertir à l'étape 4** que choisir une visibilité non publique supprime le groupe de
  discussion ;
- ajouter la validation `endAt > startAt` **des deux côtés**.

**Effort : S à M** (ajustement de validation, pas de refonte). **Risques : faibles.**

---

## 12. Plan de correction

Aucune correction n'a été commencée. Découpage en **prompts indépendants**, parce que les
périmètres (image Docker, mobile, Kafka, refontes) ont des risques et des procédures de
validation sans rapport entre eux.

### A. media-service — le plus urgent

**Prompt A1 — Gestion de l'en-tête `Range` sur la diffusion des médias**
- **Couvre** : S6 (critique)
- **Périmètre** : backend — `MediaController.java` (`content`, `thumbnail`, `stream`),
  éventuellement `ObjectStoragePort`
- **Contenu** : retourner `ResourceRegion`, lire `Range`, poser `Accept-Ranges: bytes`,
  remplacer `InputStreamResource` par un `Resource` repositionnable, produire `206` +
  `Content-Range`
- **Validation** : rejouer les `curl -H "Range: bytes=0-1"` de §2.2 et attendre **206**,
  `Content-Range: bytes 0-1/4767052`, `Content-Length: 2`, en direct **et** via la Gateway
- **Risque** : **moyen** — touche la diffusion de tous les médias ; vérifier la non-régression
  d'une requête **sans** `Range` (doit rester 200 + corps complet)
- **Dépendances** : aucune. **À faire en premier.**

**Prompt A2 — `ffmpeg` dans la seule image media-service, et miniatures asynchrones**
- **Couvre** : S11, et S5 en partie
- **Périmètre** : backend/config — `deploy/service.Dockerfile` (ou un Dockerfile dédié),
  `MediaApplicationService`, `VideoThumbnailStrategy`
- **Point de conception à trancher en entrée du prompt** : `deploy/service.Dockerfile` est
  **partagé par les 34 services** ; ajouter `ffmpeg` sans condition alourdirait toutes les
  images de 70 à 110 Mo. Choisir entre un Dockerfile dédié et un `ARG` conditionnel.
- **Risque** : **moyen** — poids des images, temps de construction ; la bascule en
  asynchrone change le contrat (`thumbnailStatus: PENDING` doit être géré par le mobile)
- **Dépendances** : indépendant d'A1, mais **prérequis de toute la V1.1** (§11.3)

**Prompt A3 — Envoi de média idempotent**
- **Couvre** : S9
- **Périmètre** : backend — `MediaApplicationService:59-61`, `MediaController`
- **Contenu** : renvoyer **200** + le `MediaResponse` existant au lieu du 409, sans
  recompter le quota
- **Risque** : **faible**, mais c'est un **changement de contrat d'API** : vérifier les
  appelants qui traitent 409
- **Dépendances** : aucune

### B. Corrections mobile — fort rapport valeur / effort

**Prompt B1 — Quatre défauts d'affichage et de navigation**
- **Couvre** : S1, S2, et le plantage du lecteur de stories
- **Périmètre** : mobile uniquement
  - `CommentItem.tsx:23` : afficher `display_name` au lieu de `username`
  - `(tabs)/index.tsx:41,45` : sortir l'en-tête des retours anticipés
  - `(story)/[id].tsx:136,143` : sortir `router.back()` des updaters `setIndex`
    (le déplacer dans un `useEffect` ou après le `setIndex`)
- **Risque** : **très faible** — trois corrections localisées, indépendantes
- **Dépendances** : aucune. **Meilleur rapport valeur / effort de tout le plan.**

**Prompt B2 — Normalisation fiable des médias de la caméra**
- **Couvre** : S8 (critique), S7 en partie
- **Périmètre** : mobile — `media.utils.ts` (`isHeicOrHeif`, `resolveMediaMimeType`),
  `YeyamoImageFilterEditor.tsx:123`, éventuellement `useYeyamoMediaPicker.ts`
- **Contenu** : ne plus faire dépendre la conversion du MIME **déclaré** ; normaliser toute
  image issue de la caméra ; rendre le message d'erreur visible
- **Risque** : **faible à moyen** — chemin d'envoi commun à tous les écrans de création ;
  exige un test sur un **iPhone réel** (non reproductible sur simulateur)
- **Dépendances** : **confirmer d'abord le code d'erreur exact sur le téléphone** (§13.2)

**Prompt B3 — Messages d'erreur des services non démarrés**
- **Couvre** : S3, S4, et M-010/M-011 de RAPPORT_13
- **Périmètre** : mobile — `services/api/errors.ts` (lire `X-Gateway-Fallback-Reason`,
  restaurer les messages 502/503/504 du SDK 57), `TrendRail`
- **Risque** : faible
- **Dépendances** : aucune, mais à faire **avant** tout diagnostic en local, sinon
  « service éteint » et « panne » restent indiscernables

**Prompt B4 — `coverMediaId` dans le résumé d'événement**
- **Couvre** : S5
- **Périmètre** : **backend** — `EventSummaryResponse` + `EventController:60-61` ; vérifier
  ensuite le rendu de la carte Explorer côté mobile
- **Risque** : **faible** (ajout de champ, pas de rupture)
- **Dépendances** : aucune

### C. Groupes de sortie

**Prompt C1 — Rattrapage des inscriptions et compteur exact**
- **Couvre** : S10
- **Périmètre** : backend — `OutingGroupConsumer.java:79-92` (le `return` de la ligne 87
  perd définitivement l'inscription), `MessagingDtos.ConversationView` (ajouter
  `memberCount`), puis mobile (`(chat)/[id].tsx:102`, invalidation après « Accéder »,
  affichage du rôle `OWNER`)
- **Contenu** : à la création du groupe, intégrer les inscriptions déjà existantes ;
  idempotence sur `addMember` ; compteur calculé côté serveur
- **Risque** : **moyen** — touche la consommation Kafka ; prévoir le rejeu de messages et
  les groupes déjà créés (rattrapage, sans migration de schéma si possible)
- **Dépendances** : **établir d'abord sur le téléphone** si le groupe existe (404) ou si le
  créateur est bien membre (§13.4) — les deux scénarios n'ont pas la même correction

### D. Refontes

**Prompt D1 — Panneau de commentaires façon TikTok**
- **Couvre** : D11
- **Périmètre** : mobile — `VerticalFeedList.tsx` (remplacer `<Modal>` par
  `@gorhom/bottom-sheet`, animer l'élément courant), `VideoCard.tsx`, `_layout.tsx`
- **Effort M**, **aucune nouvelle dépendance**
- **Risque** : imbrication de listes, clavier iOS, performance de l'animation
- **Dépendances** : à faire **après** B1 (même zone de code)

**Prompt D2 — Expérience de création, V1**
- **Couvre** : D10, points 1a, 1c, 1d, 2a, 2b, 2c
- **Périmètre** : mobile — `(create)/publication.tsx`, `useYeyamoMediaPicker.ts`,
  `YeyamoImageFilterEditor.tsx`
- **Risque** : moyen (surface d'écran importante)
- **Dépendances** : **B2 obligatoirement d'abord** — inutile d'ouvrir la caméra plus
  facilement si la publication est refusée

**Prompt D3 — Validation par étape du formulaire de sortie**
- **Couvre** : D12
- **Périmètre** : mobile — les cinq écrans `(create)/event*.tsx` ; backend : validation
  `endAt > startAt`
- **Effort S à M**, risque faible
- **Dépendances** : aucune

### Ordre conseillé
**A1 → B1 → B3 → (vérifications téléphone §13) → B2 → A2 → A3 → B4 → C1 → D1 → D3 → D2**

A1 et B1 d'abord : fort impact, risque minimal. B3 ensuite, parce qu'il rend tous les
diagnostics suivants lisibles. Puis les vérifications sur le téléphone, qui conditionnent
B2 et C1.

---

## 13. Points à vérifier sur le téléphone

Ce que l'audit **n'a pas pu établir** par lecture du code ni par les sondes locales.

1. **Après correction d'A1 : la vidéo se lit-elle vraiment ?** AVPlayer doit recevoir un
   `206`. À confirmer avec une vidéo **neuve** (pour éviter S9) et un `thumbnailStatus`
   quelconque.
2. **Code d'erreur exact d'un envoi depuis la caméra (S8).** Relever la trace
   `MEDIA_UPLOAD_ERROR` et le corps de la réponse pour : (a) photo caméra, filtre
   « original » ; (b) photo caméra **avec** un filtre appliqué ; (c) vidéo caméra neuve.
   **C'est le point le plus important** : il départage l'hypothèse HEIC (§5.2) d'une autre
   cause, et conditionne B2. Relever aussi `declaredMime` et `normalizedMime` dans la trace
   `MEDIA_PICKED`.
3. **Réglage « Format » de l'appareil photo de l'iPhone** : « Haute efficacité » (HEIC) ou
   « Grande compatibilité » (JPEG) ? Si l'utilisateur est en « Grande compatibilité »,
   l'hypothèse HEIC tombe et il faut chercher ailleurs.
4. **Groupe de sortie (S10)** : le créateur reçoit-il **404** (« pas encore disponible »,
   donc le groupe n'existe pas) ou bien le groupe se résout-il avec `members.length === 1` ?
   Relever la réponse complète de `GET /api/v1/messaging/outings/{id}/group` **avec** son
   jeton, et chercher dans les journaux `OUTING_GROUP_CREATE_START`,
   `OUTING_GROUP_PARTICIPANT_DEFERRED` et `OUTING_GROUP_PARTICIPANT_ADDED`. Les deux
   scénarios appellent des corrections différentes.
5. **Visibilité de la sortie testée** : était-elle bien `PUBLIC` ? Sinon le groupe n'a
   jamais été créé, et S10 n'est pas un défaut mais une conséquence de la règle
   `OutingGroupConsumer:56`.
6. **S7, message d'erreur du « type de contenu »** : capturer le texte réel (capture d'écran
   ou trace) — l'audit a identifié quatre codes possibles sans pouvoir dire lequel survient.
7. **Expo Go et Google (S12)** : relever le `redirectUri` réellement produit (visible dans
   l'URL de la page d'erreur Google) pour confirmer la forme `exp://`. Confirme le
   diagnostic sans l'infirmer.
8. **Apple et Microsoft** : la connexion Apple fonctionne-t-elle sous Expo Go
   (`usesAppleSignIn: true` est déclaré) ? Microsoft est de toute façon bloqué côté Gateway
   (M-015 de RAPPORT_13).
9. **Lecture pendant les commentaires** : la vidéo **continue-t-elle** réellement de jouer
   quand le panneau est ouvert ? Le code dit oui (§11.1) ; une confirmation visuelle valide
   l'approche de D1 avant de l'engager.
10. **Taille réelle d'une vidéo de 60 s** filmée par l'iPhone, en regard de la limite de
    **100 Mio** : en HEVC 1080p/30, 60 s pèsent environ 90 à 170 Mo selon la scène. **La
    limite peut être franchie**, et le message d'erreur serait alors `INVALID_MEDIA_SIZE`
    — une cause **différente** de S8, à ne pas confondre.
11. **Stabilité de l'hôte** : RAPPORT_11 a établi que la machine redémarre sous charge
    soutenue. Une session de test longue peut être interrompue **sans rapport** avec le
    mobile.
