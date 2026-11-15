# RAPPORT 15 — Audit Feed, création et sorties

**Date :** 2026-11-13
**Branche :** `fix/local-stack-bootstrap`
**Portée :** lecture seule. Aucun fichier du produit modifié, aucune dépendance ajoutée, aucune image construite, aucun conteneur démarré ni redémarré. Seul fichier créé : celui-ci.

## Limite majeure de cet audit

**La pile Docker est à l'arrêt depuis 13:35:31Z** (cf. D0). Au moment de l'audit, un seul conteneur tourne (`auth-service`, en boucle de redémarrage). En conséquence :

- les trois mesures `curl` demandées en D2 renvoient `000` (exit 7, connexion refusée) ;
- `curl` sur `/events/upcoming` et `/events/{id}` (D3) est impossible ;
- `docker compose exec postgres psql` est impossible (`service "postgres" is not running`), donc **aucune ligne de base n'a pu être lue** ;
- les journaux conservés s'arrêtent le **12** novembre (cf. D0), donc l'appel 503 de 13:24:03Z sur `/countries/CM/configuration` **n'est pas retrouvable**.

Tout ce qui dépendait de ces preuves est marqué **À VÉRIFIER** avec la commande exacte à lancer une fois la pile relevée. Le reste de l'audit (analyse de code, états Docker) est complet.

---

## 1. Synthèse

| N° | Symptôme | Cause | Côté | Statut | Fichier:ligne | Gravité |
|---|---|---|---|---|---|---|
| 1 | La vidéo continue de jouer quand on quitte l'onglet Feed | `isActive` ne dépend que de l'index de défilement ; ni focus d'onglet, ni `AppState`. Les onglets restent montés. | Mobile | **AVÉRÉ** | [VerticalFeedList.tsx:191,201](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L191) | Haute |
| 2 | « Créer » n'affiche aucune option | Toutes les options sont filtrées par des drapeaux lus dans le store pays ; `markConfigurationUnavailable()` met `countryConfiguration: null` → tous les drapeaux à `false` → liste vide. | Mobile | **AVÉRÉ** | [choice.tsx:28-36](yeyamo-mobile-expo58/src/app/(create)/choice.tsx#L28), [country.hooks.ts:19-21](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L19), [country.store.ts:69-73](yeyamo-mobile-expo58/src/features/country/country.store.ts#L69) | **Critique** |
| 3 | Aucune nouvelle `COUNTRY_CONFIGURATION_REQUEST` à la reconnexion | L'effet de configuration exige `resolutionStatus === 'COUNTRY_LOADING'`. Après `PROFILE_COUNTRY_ERROR`, le statut est `COUNTRY_ERROR`, terminal : plus aucune tentative jusqu'au prochain démarrage à froid. | Mobile | **AVÉRÉ** | [_layout.tsx:288-291,302](yeyamo-mobile-expo58/src/app/_layout.tsx#L288) | **Critique** |
| 4 | `GET /countries/CM/configuration` → 503 `SERVICE_UNAVAILABLE` | Repli de la Gateway (`FallbackController`). La cause exacte est portée par `X-Gateway-Fallback-Reason`, non journalisée côté mobile et perdue côté serveur. | Backend | **À VÉRIFIER** | [FallbackController.java:108-118](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/controller/FallbackController.java#L108) | Haute |
| 5 | Sortie absente d'Explorer | `/events/upcoming` filtre `status=PUBLISHED AND visibility=PUBLIC AND startAt > now()`. Une visibilité « Sur invitation » (→ `PRIVATE` → `status=PENDING`) ou une date de début passée l'exclut. | Backend / donnée | **À VÉRIFIER** | [EventService.java:116-122](event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java#L116), [EventRepository.java:35](event-service/src/main/java/com/yeyamo_mobile/api/event_service/repository/EventRepository.java#L35) | Haute |
| 6 | Sortie affichée « indisponible » | `GET /events/{id}` renvoie 403 `EVENT_PRIVATE` si `visibility=PRIVATE` et que le lecteur n'est ni propriétaire ni inscrit. L'écran affiche le même message pour 403, 404 et 503. | Backend + mobile | **PROBABLE** | [EventService.java:99-105](event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java#L99), [(events)/[id].tsx:45-46](yeyamo-mobile-expo58/src/app/(events)/[id].tsx#L45) | Haute |
| 7 | Seules les 8 premières sorties sont visibles dans le rail Explorer | `upcomingEvents.slice(0, 8)` après un tri `startAt` croissant, sans filtre ville/pays. | Mobile | **AVÉRÉ** | [explore.tsx:278](yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx#L278) | Moyenne |
| 8 | `FEED_ITEM_RESOLVED` réémis pour **toutes** les publications après un « J'aime » | `onSuccess` invalide tout `['feed']` avec `refetchType: 'active'` → refetch complet, alors que la mise à jour optimiste ciblée a déjà été appliquée. | Mobile | **AVÉRÉ** | [useFeed.ts:136](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L136) | Haute |
| 9 | Défilement saccadé | `VerticalFeedItem` et `MediaCarousel` ne sont pas mémoïsés ; `renderItem` dépend de 11 valeurs et recrée 8 fonctions par élément à chaque rendu. | Mobile | **AVÉRÉ** | [VerticalFeedList.tsx:189-222](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L189) | Haute |
| 10 | Images du Feed en taille originale, sans cache déclaré | `url: mediaContentUrl(id)` et `thumbnail_url: null` en dur ; `cachePolicy` et `recyclingKey` absents de tout le dépôt. | Mobile | **AVÉRÉ** | [feed.api.ts:167-168](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L167), [MediaCarousel.tsx:235-243](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L235) | Moyenne |
| 11 | Bouton « Enregistrer » du Feed sans effet durable | `toggleSaved` ne fait qu'un `setState` local. L'endpoint `PUT /interactions/posts/{id}/favorite` et le client mobile existent et ne sont pas appelés. | Mobile | **AVÉRÉ** | [VerticalFeedList.tsx:160-167](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L160), [feed.api.ts:281](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L281) | Haute |
| 12 | « Signaler » n'envoie rien | Simple `Alert.alert` de confirmation. `POST /moderation/reports` existe côté serveur **et** côté client mobile. | Mobile | **AVÉRÉ** | [FeedShareSheet.tsx:148](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L148), [moderation.api.ts:14](yeyamo-mobile-expo58/src/features/interactions/moderation.api.ts#L14) | Haute |
| 13 | « Pas intéressé » oublié au rechargement | `hiddenPostIds` est un `useState` local, jamais persisté. Aucun endpoint serveur correspondant. | Mobile + backend | **AVÉRÉ** | [VerticalFeedList.tsx:46,295-300](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L46) | Moyenne |
| 14 | Toutes les requêtes en `ERR_NETWORK` vers 13:35:28Z | Les 14 conteneurs actifs sont sortis en code 255 dans un intervalle de **43 ms** (13:35:31.345 → 13:35:31.387Z) : arrêt du moteur Docker / de la VM WSL2, pas une panne de service. | Infra | **AVÉRÉ** | `docker inspect` (D0) | **Critique** |
| 15 | `auth-service` en boucle de redémarrage | Seul conteneur avec `restart: unless-stopped`. Il est revenu seul, sans `config-server` : `UnknownHostException: config-server`. 69 redémarrages. | Infra | **AVÉRÉ** | logs `auth-service` (D0) | Haute |
| 16 | Journaux serveur perdus sur une journée entière | Pilote `local`, écritures non synchronisées perdues à la mort brutale de la VM. Dernière ligne de la Gateway : 2026-11-12T13:46Z, alors que le conteneur a tourné jusqu'au 13 à 13:35Z. | Infra | **AVÉRÉ** | D0 | Moyenne (perte de capacité de diagnostic) |
| 17 | Modifier la légende d'une publication publiée : impossible | `PUT /posts/{id}` appelle `updateDraft`, qui exige `requireStatus(DRAFT)`. | Backend | **AVÉRÉ** | [Post.java:12-13](content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java#L12) | Moyenne |
| 18 | Reposter : rien n'existe | Aucune occurrence de `repost`/`reshare` dans content-service, interaction-service, feed-service ni social-service. | Backend | **AVÉRÉ** | — | Moyenne (fonction neuve) |
| 19 | Vitesse de lecture incomplète et mal placée | Seules les vitesses `[1, 1.5, 2]` existent, dans la feuille de partage. Pas de ×0,5, et aucun appui long. | Mobile | **AVÉRÉ** | [FeedShareSheet.tsx:133-134](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L133) | Basse |
| 20 | URL de partage incohérente | `yeyamo.app/posts/{id}` dans le Feed, `yeyamo.com/posts/{id}` dans le détail. Le schéma `yeyamo://` est déclaré mais non utilisé pour les publications. | Mobile | **AVÉRÉ** | [FeedShareSheet.tsx:58](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L58), [(post)/[id].tsx:118](yeyamo-mobile-expo58/src/app/(post)/[id].tsx#L118) | Basse |

---

## D0 — État du serveur et coupure de 13:35Z

### État actuel des conteneurs

`docker compose ps -a` au moment de l'audit (14:14Z) :

| État | Nombre |
|---|---|
| `Up` (en boucle de redémarrage) | 1 — `auth-service` |
| `Exited (255)` il y a 38 min | 14 |
| `Exited (255)` il y a 2–3 jours | 20 |
| `Exited (137)` il y a 2 jours | 2 — `booking-service`, `payment-service` |
| `Exited (0)` (tâches d'init) | 2 — `kafka-init`, `postgres-init` |
| `Created` (jamais démarré) | 1 — `analytics-service` |

**La pile est donc à l'arrêt.** Les 14 services qui tournaient encore à 13:35Z sont : `api-gateway`, `auth-service`, `postgres`, `redis`, `kafka`, `config-server`, `registry-service`, `country-config-service`, `user-service`, `content-service`, `feed-service`, `media-service`, `messaging-service`, `event-service`, `place-service`, `catalog-service`, `culture-service`, `interaction-service`, `notification-service`.

### La coupure : arrêt du moteur, pas panne d'un service — **AVÉRÉ**

`docker inspect` donne les horodatages exacts de sortie :

```
api-gateway              exit=255  finished=2026-11-13T13:35:31.3782122Z
user-service             exit=255  finished=2026-11-13T13:35:31.3782799Z
feed-service             exit=255  finished=2026-11-13T13:35:31.3870457Z
content-service          exit=255  finished=2026-11-13T13:35:31.3684796Z
postgres                 exit=255  finished=2026-11-13T13:35:31.3683452Z
redis                    exit=255  finished=2026-11-13T13:35:31.3456565Z
country-config-service   exit=255  finished=2026-11-13T13:35:31.3454829Z
event-service            exit=255  finished=2026-11-13T13:35:31.3443351Z
media-service            exit=255  finished=2026-11-13T13:35:31.3580643Z
messaging-service        exit=255  finished=2026-11-13T13:35:31.3567560Z
kafka                    exit=255  finished=2026-11-13T13:35:31.3573278Z
config-server            exit=255  finished=2026-11-13T13:35:31.3456145Z
registry-service         exit=255  finished=2026-11-13T13:35:31.3597309Z
```

**Tous les conteneurs sont morts entre 13:35:31.344 et 13:35:31.387Z, soit un intervalle de 43 millisecondes, avec le même code 255 et `RestartCount=0`.**

Interprétation : le code 255 signifie que le démon Docker n'a pas pu récupérer de code de sortie réel du processus. Une simultanéité de 43 ms sur 14 conteneurs indépendants exclut toute panne applicative, tout `OutOfMemoryError` et tout arrêt en cascade. Il s'agit de la **terminaison du moteur Docker ou de la VM WSL2** : arrêt de Docker Desktop, `wsl --shutdown`, redémarrage ou perte d'alimentation de l'hôte.

Cela explique entièrement le point 5 du contexte : les `ERR_NETWORK` en moins de 10 ms (`LIKE_ROLLBACK`, `FOLLOW_ERROR`, `HTTP_MEDIA_ERROR`, `OUTING_GROUP_NAVIGATION_ERROR`) vers 13:35:28Z sont des refus de connexion TCP immédiats, pas des délais d'attente. L'écart de ~3 s entre l'observation côté mobile et l'horodatage Docker correspond au port-forward Windows qui cesse d'accepter avant que le démon ne consigne les sorties.

### `auth-service` en boucle — **AVÉRÉ**

```
auth-service  exit=1  started=2026-11-13T14:14:01.473Z  finished=2026-11-13T14:14:44.122Z
              restarts=69  policy=unless-stopped
```

C'est le **seul** conteneur avec une politique de redémarrage (`unless-stopped` ; tous les autres sont en `no`). Il est donc revenu seul après la coupure, sans ses dépendances, et échoue en boucle :

```
Caused by: org.springframework.web.client.ResourceAccessException: I/O error on GET request for
  "http://config-server:8080/auth-service/default": config-server
Caused by: java.net.UnknownHostException: config-server
```

69 redémarrages, ~43 s par cycle. Il consomme du CPU et de la mémoire pour rien et pollue les journaux. À noter : l'incohérence de politique de redémarrage entre `auth-service` et les 18 autres services est elle-même à corriger — soit tous, soit aucun.

### Les journaux de la coupure sont perdus — **AVÉRÉ**

La commande demandée ne renvoie rien :

```
$ docker logs --timestamps yeyamo-api-api-gateway-1 | grep -E "2026-11-13T13:(2[0-9]|3[0-9])"
(aucune ligne)
```

Le journal existe (4 498 lignes) mais sa distribution horaire s'arrête la veille :

```
    283 2026-11-11T14
   1242 2026-11-11T15
    120 2026-11-12T07
    927 2026-11-12T08
   1130 2026-11-12T09
    462 2026-11-12T10
    169 2026-11-12T11
    165 2026-11-12T13   ← dernière ligne : 2026-11-12T13:46:08Z
```

Or `StartedAt` de la Gateway est `2026-11-13T09:33:23Z` : le conteneur a été redémarré le 13 et a tourné plus de quatre heures, sans qu'aucune ligne du 13 ne subsiste — pas même la ligne `Picked up JAVA_TOOL_OPTIONS` du démarrage. Même constat sur `country-config-service` (dernière ligne 2026-11-12T20:32:14Z).

Le pilote est `local` avec sa configuration par défaut (`{}` → 20 Mo × 5 fichiers), très loin d'être saturé par 4 498 lignes. La rotation n'est donc pas en cause : **ce sont les écritures non synchronisées sur disque qui ont été perdues à la mort brutale de la VM**. C'est une confirmation supplémentaire du caractère non gracieux de l'arrêt, et c'est la raison pour laquelle le 503 de 13:24:03Z (D2) est définitivement inaccessible.

**Conséquence opérationnelle :** en l'état, aucun incident local n'est analysable *a posteriori*. Voir le Lot 0 du plan.

### Contexte de charge

`docker-compose.override.yml:121` : `memory: "${JAVA_LOCAL_MEMORY_LIMIT:-512M}"`, appliqué à 19 services Java (`deploy: *java-limits-local-override`). Chaque JVM tourne avec :

```
-Xms64m -Xmx192m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m
-XX:MaxDirectMemorySize=64m -Xss512k -XX:+UseSerialGC -XX:ActiveProcessorCount=1
-XX:+ExitOnOutOfMemoryError
```

Soit ~9,7 Go de plafond mémoire cumulé, un seul processeur logique par JVM et un ramasse-miettes série. C'est le contexte qui rend les dépassements de délai de D2 plausibles, et qui expose la VM WSL2 à la pression mémoire de l'hôte.

---

## D1 — Vidéo qui continue de jouer hors du Feed

### Chaîne de propagation de `isActive`

1. **[VerticalFeedList.tsx:38](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L38)** — `const [activeIndex, setActiveIndex] = useState(0);`
2. **[VerticalFeedList.tsx:72-74](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L72)** — seul point de mise à jour :
   ```tsx
   const onViewableItemsChanged = useCallback(
     ({ viewableItems }: { viewableItems: ViewToken[] }) => {
       if (viewableItems.length > 0 && viewableItems[0].index !== null) setActiveIndex(viewableItems[0].index);
   ```
3. **[VerticalFeedList.tsx:191 et 201](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L191)** — calcul de la prop :
   ```tsx
   <SponsoredFeedCard ... isActive={index === activeIndex} ... />
   <VerticalFeedItem ... isActive={index === activeIndex} ... />
   ```
4. **[VerticalFeedItem.tsx:83](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L83)** — transmis tel quel à `MediaCarousel`.
5. **[MediaCarousel.tsx:118 et 138](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L118)** — devient `shouldPlay` :
   ```tsx
   shouldPlay={isActive}                          // media unique
   shouldPlay={isActive && pageIndex === index}   // carrousel
   ```
6. **[MediaCarousel.tsx:257 et 280-283](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L257)** — pilote le lecteur :
   ```tsx
   const player = useVideoPlayer(shouldPlay ? item.url : null, (instance) => { ... });
   useEffect(() => {
     if (shouldPlay) player.play();
     else player.pause();
   }, [player, shouldPlay]);
   ```

### Cause — **AVÉRÉ**

`isActive` est **strictement** une comparaison d'index de défilement. Aucune des trois conditions requises n'est prise en compte :

| Condition | Présente ? | Preuve |
|---|---|---|
| Focus de l'onglet (`useIsFocused` / `useFocusEffect`) | **Non** | `grep "useIsFocused\|useFocusEffect"` ne remonte rien dans `VerticalFeedList.tsx`, `VerticalFeedItem.tsx`, `MediaCarousel.tsx` ni `(tabs)/index.tsx` |
| État de l'app (`AppState`, passage en arrière-plan) | **Non** | aucun `AppState` dans ces quatre fichiers |
| Navigation vers un autre écran (détail, profil) | **Non** | `router.push` est appelé ([VerticalFeedList.tsx:108-109](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L108), [176](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L176)) sans toucher à `activeIndex` |

### Les onglets restent montés — **AVÉRÉ**

`src/app/(tabs)/_layout.tsx` déclare `<Tabs>` avec cinq `<Tabs.Screen>` et **ne passe ni `unmountOnBlur`, ni `freezeOnBlur`, ni `lazy`** (`grep` sur ces trois options : aucune occurrence). C'est le comportement par défaut d'expo-router / React Navigation : un onglet visité reste monté.

**C'est bien la raison du symptôme.** En quittant le Feed pour Explorer :
- l'écran Feed n'est pas démonté, `VerticalFeedList` conserve son état ;
- `onViewableItemsChanged` n'est pas rappelé (la liste ne défile pas) ;
- `activeIndex` ne change pas, donc `shouldPlay` reste `true` ;
- l'effet de [MediaCarousel.tsx:280-283](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L280) ne se réexécute pas ;
- `useVideoPlayer` garde sa source attachée et le lecteur continue, son compris.

### L'écran de détail, lui, est correct — **AVÉRÉ**

[(post)/[id].tsx:35-41](yeyamo-mobile-expo58/src/app/(post)/[id].tsx#L35) fait exactement ce qui manque au Feed :

```tsx
// Videos of the carousel play only while this screen is the focused one, so
// navigating to the comments or back to the Feed stops the sound.
const [isScreenFocused, setIsScreenFocused] = useState(true);
useFocusEffect(useCallback(() => {
  setIsScreenFocused(true);
  return () => setIsScreenFocused(false);
}, []));
```

Il reste cependant sans garde `AppState` : passer l'app en arrière-plan depuis le détail d'une publication laisse probablement la vidéo tourner (**PROBABLE**, non reproduit).

### Conclusion : un seul point de branchement

La pause doit être branchée **dans `VerticalFeedList`, sur le calcul de `isActive` aux lignes 191 et 201**, et nulle part ailleurs. `MediaCarousel` honore déjà correctement `shouldPlay` ; il n'y a rien à y changer. La forme attendue :

```tsx
const isFocused = useIsFocused();                 // @react-navigation/native
const appActive = /* AppState === 'active' */;
const feedActive = isFocused && appActive;
// ...
isActive={feedActive && index === activeIndex}
```

Un seul endroit couvre alors les trois cas : changement d'onglet, mise en arrière-plan et navigation vers un écran empilé (le Feed perd le focus dans les trois cas).

---

## D2 — Options de « Créer » absentes

### L'écran et la source de la liste

L'écran est **[src/app/(create)/choice.tsx](yeyamo-mobile-expo58/src/app/(create)/choice.tsx)**. L'avertissement cité (« Route "choice" uses presentation "modal" but is the first screen in its native stack ») vient de [choice.tsx:43](yeyamo-mobile-expo58/src/app/(create)/choice.tsx#L43), où `presentation: 'modal'` est déclaré en `Stack.Screen` local alors que `choice` est le premier écran du groupe `(create)` : c'est un défaut cosmétique indépendant du symptôme.

La liste est construite en deux temps. Base statique, [choice.tsx:10-17](yeyamo-mobile-expo58/src/app/(create)/choice.tsx#L10) : cinq options (`publication`, `story`, `event`, `place`, `culture`) plus `artwork`. Puis filtrage, [choice.tsx:28-36](yeyamo-mobile-expo58/src/app/(create)/choice.tsx#L28) :

```tsx
const cultureEnabled = useCountryFeature('cultureModuleEnabled');
const commerceEnabled = useCountryFeature('artisanCommerceEnabled');
const contentPublishingEnabled = useCountryFeature('contentPublishingEnabled');
const placePublishingEnabled = useCountryFeature('placePublishingEnabled');
const eventFeatureEnabled = useCountryFeature('eventFeatureEnabled');
const options = [
  ...commonOptions.filter((option) => {
    if (option.id === 'publication' || option.id === 'story') return contentPublishingEnabled;
    if (option.id === 'event') return contentPublishingEnabled && eventFeatureEnabled;
    if (option.id === 'place') return contentPublishingEnabled || placePublishingEnabled;
    return cultureEnabled && contentPublishingEnabled;
  }),
  ...(userType === 'partner' && commerceEnabled ? [artworkOption] : []),
];
```

Les options dépendent donc de **la configuration du pays** (`/countries/{code}/configuration` + `/countries/{code}/features`) et, pour `artwork` seulement, du **rôle** (`user_type === 'partner'`). Ni `/users/me` directement, ni rien d'autre.

### Pourquoi la liste est vide — **AVÉRÉ**

`useCountryFeature` ne lit **pas** React Query : il lit le store Zustand, [country.hooks.ts:19-21](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L19) :

```tsx
export function useCountryFeature(featureCode: CountryFeatureCode): boolean {
  return useCountryStore((state) => state.countryConfiguration?.features[featureCode] ?? false);
}
```

Et en cas d'échec, [country.store.ts:69-73](yeyamo-mobile-expo58/src/features/country/country.store.ts#L69) :

```tsx
markConfigurationUnavailable: () => set({
  countryConfiguration: null,
  configurationError: 'unavailable',
  resolutionStatus: 'COUNTRY_ERROR',
}),
```

`countryConfiguration` à `null` ⇒ `?.features[...] ?? false` ⇒ **les cinq drapeaux valent `false`** ⇒ le filtre rejette tout ⇒ `options.length === 0` ⇒ le message de [choice.tsx:44](yeyamo-mobile-expo58/src/app/(create)/choice.tsx#L44) :

> « La publication n'est pas activée pour votre pays ou sa configuration est indisponible. »

C'est précisément le symptôme décrit. Le compte 52 fonctionne parce que sa configuration a répondu correctement, le compte 2 non parce que la sienne a reçu un 503 — **la différence est l'instant de la requête, pas le compte**.

À noter : le message confond deux situations très différentes — « votre pays n'autorise pas la publication » (état normal) et « la configuration n'a pas pu être chargée » (panne). L'information est disponible dans le store (`configurationError === 'unavailable'`) mais n'est pas utilisée pour distinguer les deux cas, ni pour proposer une nouvelle tentative.

### Comportement à l'échec et configuration de React Query

Deux chemins coexistent pour charger la configuration.

**1. `useCountryConfiguration`** ([country.hooks.ts:46-72](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L46)) — utilisé seulement par `(auth)/register.tsx:36` et `(profile)/edit-profile.tsx:44`, **pas** par l'écran « Créer » :

| Réglage | Valeur | Source |
|---|---|---|
| `retry` | `1` (soit 2 tentatives au total) | [country.hooks.ts:50](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L50) |
| `staleTime` | non défini → **0** | — |
| `gcTime` | non défini → 5 min | — |
| `enabled` | `Boolean(countryCode)` | [country.hooks.ts:50](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L50) |

Son repli ([country.hooks.ts:57-69](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L57)) ne traite que les erreurs héritées :

```tsx
function isLegacyCountryEndpointError(error: unknown): boolean {
  return ... ((error as { status?: unknown }).status === 400 || (error as { status?: unknown }).status === 404);
}
```

**Un 503 n'est pas couvert** : on tombe directement sur `markUnavailable(); throw error;`. Et même quand le repli s'applique, `legacyCountryConfiguration` ([country.hooks.ts:209-229](yeyamo-mobile-expo58/src/features/country/country.hooks.ts#L209)) met `contentPublishingEnabled: false` — donc **aucune valeur par défaut permissive n'existe nulle part** : il n'y a pas de dégradation possible vers un menu de création partiel.

**2. Le vrai chemin de l'écran « Créer »** : l'effet d'amorçage de [_layout.tsx:295-340](yeyamo-mobile-expo58/src/app/_layout.tsx#L295), qui n'utilise pas React Query du tout mais `countryApi` en direct, avec **une** nouvelle tentative après 750 ms ([_layout.tsx:310-320](yeyamo-mobile-expo58/src/app/_layout.tsx#L310)) :

```tsx
.catch(async (firstError: AppApiError) => {
  if (!active || useNetworkStore.getState().isConnected === false) throw firstError;
  await new Promise((resolve) => setTimeout(resolve, 750));
  if (!active) throw firstError;
  traceCountryRuntime('COUNTRY_CONFIGURATION_RETRY', { ..., attempt: 2 });
  return loadConfiguration();
})
```

Puis, à l'échec de la seconde tentative : `markCountryConfigurationUnavailable()` ([_layout.tsx:337](yeyamo-mobile-expo58/src/app/_layout.tsx#L337)). Deux tentatives espacées de 750 ms ne survivent pas à un démarrage à froid de service ni à un disjoncteur ouvert pour 15 s.

**Réinitialisation du cache à la déconnexion :** oui pour le store pays — `reset()` ([country.store.ts:41-44](yeyamo-mobile-expo58/src/features/country/country.store.ts#L41)) supprime l'entrée SecureStore et repasse en `PROFILE_LOADING`. Et `hydrate()` ([country.store.ts:32-39](yeyamo-mobile-expo58/src/features/country/country.store.ts#L32)) force `countryConfiguration: null` au démarrage avec le commentaire « Never treat a device-cached country as a backend profile result ». **La configuration n'est donc jamais persistée** : chaque démarrage à froid dépend entièrement du succès de deux appels réseau.

### Pourquoi aucune `COUNTRY_CONFIGURATION_REQUEST` à la reconnexion — **AVÉRÉ**

C'est le point le plus important de D2. L'effet de configuration commence par trois gardes, [_layout.tsx:296-302](yeyamo-mobile-expo58/src/app/_layout.tsx#L296) :

```tsx
if (!selectedCountryCode) return;
// Do not issue Create reference/configuration requests from a stale
// SecureStore country while the authoritative backend profile is loading.
if (useAuthStore.getState().sessionMode === 'backend' && countryResolutionStatus === 'PROFILE_LOADING') return;
// COUNTRY_ERROR is terminal for this bootstrap attempt. Without this guard,
// marking the request unavailable retriggers this effect indefinitely.
if (countryResolutionStatus !== 'COUNTRY_LOADING') return;
```

La trace `COUNTRY_CONFIGURATION_REQUEST` est émise **après** ces gardes, à la ligne 304. Le seul moyen d'atteindre `COUNTRY_LOADING` est `applyProfilePreferences` ([country.store.ts:60-68](yeyamo-mobile-expo58/src/features/country/country.store.ts#L60)), appelé uniquement lorsque `/users/me` **réussit**.

Or, à la reconnexion du compte 2, `/users/me` a échoué, [_layout.tsx:288-291](yeyamo-mobile-expo58/src/app/_layout.tsx#L288) :

```tsx
.catch(() => {
  traceCountryRuntime('PROFILE_COUNTRY_ERROR', { queryKey: ['countries', 'profile', 'backend'], url: '/users/me' });
  if (active) markCountryConfigurationUnavailable();
});
```

`markCountryConfigurationUnavailable()` met `resolutionStatus: 'COUNTRY_ERROR'`. L'effet de configuration s'arrête donc à la ligne 302 **sans émettre sa trace**. C'est exactement l'observation : `PROFILE_COUNTRY_ERROR` puis aucune `COUNTRY_CONFIGURATION_REQUEST`.

**Réponse à la question posée :** la requête de profil n'est pas une dépendance `enabled` de la configuration au sens de React Query ; c'est une dépendance **par machine à états**, via `resolutionStatus`, et l'échec du profil place cette machine dans un état terminal qu'aucun chemin de code ne peut quitter.

Le second verrou, [_layout.tsx:264-274](yeyamo-mobile-expo58/src/app/_layout.tsx#L264) :

```tsx
if (!authenticatedUserId || countryProfileBootstrapUserId.current === authenticatedUserId) return;
// Resolve the profile country once per authenticated identity. Country
// configuration state changes must never restart /users/me indefinitely.
countryProfileBootstrapUserId.current = authenticatedUserId;
```

La référence est posée **avant** l'appel et n'est remise à `null` qu'à la déconnexion ([_layout.tsx:265-268](yeyamo-mobile-expo58/src/app/_layout.tsx#L265)). Donc `/users/me` n'est tenté qu'**une seule fois par session authentifiée**, échec compris.

**Synthèse de l'état bloqué.** Après un échec, pour une même session :
- aucune nouvelle tentative sur `/users/me` ;
- aucune nouvelle tentative sur la configuration ;
- aucun effet déclenché par le retour du réseau (`useNetworkStore` est *lu* en ligne 311 mais aucun effet ne l'*observe* pour relancer l'amorçage) ;
- rien dans l'interface pour réessayer.

**Le menu « Créer » reste donc vide jusqu'à un redémarrage complet de l'application** — et encore, seulement si `/users/me` répond cette fois. Les deux commentaires du code (« COUNTRY_ERROR is terminal for this bootstrap attempt », « must never restart /users/me indefinitely ») montrent que ces gardes ont été ajoutées délibérément pour casser une boucle infinie ; le problème est qu'aucun chemin de reprise contrôlé n'a été ajouté à la place.

### Pourquoi un 503 à 13:24:03Z — **À VÉRIFIER**

Le 503 est produit par le repli de la Gateway, [FallbackController.java:108-118](api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/controller/FallbackController.java#L108) :

```java
Map<String, Object> body = new LinkedHashMap<>();
body.put("code", "SERVICE_UNAVAILABLE");
body.put("reason", reason.name());
...
return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header(FALLBACK_REASON_HEADER, reason.name())
        .body(body);
```

Le `code: "SERVICE_UNAVAILABLE"` reçu côté mobile correspond donc bien à un repli de Gateway et non à une erreur de country-config-service. La route concernée est `routes[39]` ([api-gateway.properties:333-339](cloud-conf-yeyamo/api-gateway.properties#L333)), avec `fallbackPath=/fallback/country-config-service`.

**La cause précise n'est pas déterminable** : le champ `reason` et l'en-tête `X-Gateway-Fallback-Reason` ne sont pas journalisés par la trace mobile ([_layout.tsx:326-336](yeyamo-mobile-expo58/src/app/_layout.tsx#L326) consigne `httpStatus`, `axiosCode`, `backendErrorCode`, `message` — mais pas les en-têtes de réponse), et les journaux Gateway du 13 novembre sont perdus (D0).

Ce qu'on peut établir :

- **Le service n'était pas arrêté.** `country-config-service` a tourné de 09:31:48Z à 13:35:31Z. Il ne s'agit donc ni d'un démarrage à froid à 13:24, ni d'un conteneur absent.
- **Le mécanisme est actif dans cet environnement.** Les journaux du 12 novembre montrent la Gateway basculant réellement en repli, avec un disjoncteur qui s'ouvre :
  ```
  2026-11-12T10:31:24Z WARN FallbackController - Gateway fallback service=discovery-service
    route=discovery-service path=/api/v1/discovery/trending reason=UPSTREAM_ERROR
    exceptionType=HttpServerErrorException elapsedMs=16 circuitState=EXECUTION_FAILURE
  2026-11-12T10:31:26Z WARN FallbackController - Gateway fallback service=discovery-service
    ... reason=CIRCUIT_OPEN exceptionType=CallNotPermittedException elapsedMs=5 circuitState=OPEN
  ```
- **La découverte Eureka est instable.** 44 occurrences de `task supervisor timed out` / `TimeoutException` / erreurs de transport dans le journal Gateway conservé, 46 dans celui de country-config-service. Exemple :
  ```
  2026-11-12T13:45:11Z WARN c.n.discovery.TimedSupervisorTask - task supervisor timed out
  java.util.concurrent.TimeoutException
  ```
  La route utilise `uri=lb://country-config-service` : si l'instance disparaît momentanément du registre, la Gateway n'a plus de cible et bascule en repli.
- **Les budgets de temps sont serrés** ([api-gateway.properties:665-669](cloud-conf-yeyamo/api-gateway.properties#L665)) :
  ```
  resilience4j.circuitbreaker.configs.default.sliding-window-size=20
  resilience4j.circuitbreaker.configs.default.minimum-number-of-calls=10
  resilience4j.circuitbreaker.configs.default.failure-rate-threshold=50
  resilience4j.circuitbreaker.configs.default.wait-duration-in-open-state=15s
  resilience4j.timelimiter.configs.default.timeout-duration=5s
  ```
  Avec `-Xmx192m`, `-XX:+UseSerialGC` et `ActiveProcessorCount=1`, une pause de ramasse-miettes ou une contention processeur dépassant 5 s suffit à déclencher `TIME_LIMITER_TIMEOUT`.

**Hypothèse la plus probable :** `CIRCUIT_OPEN` consécutif à une poignée de `TIME_LIMITER_TIMEOUT` ou `CONNECT_FAILURE` dus à l'instabilité Eureka et à la pression mémoire. Le disjoncteur restant ouvert 15 s, un seul épisode suffit à faire échouer les deux tentatives espacées de 750 ms de [_layout.tsx:312](yeyamo-mobile-expo58/src/app/_layout.tsx#L312) — et donc à bloquer définitivement le menu « Créer » du compte 2.

**Pour trancher**, une fois la pile relevée :

```powershell
curl.exe -s -D - -o NUL http://localhost:8083/api/v1/countries/CM/configuration
# lire l'en-tête X-Gateway-Fallback-Reason si le statut est 503

docker compose logs api-gateway --since 10m | Select-String "Gateway fallback.*country-config"
```

### Mesure demandée — non réalisable

```
$ for i in 1 2 3; do curl.exe -s -o NUL -w "%{http_code} %{time_total}s\n" http://localhost:8083/api/v1/countries/CM/configuration; done
000 2.543262s
000 2.560338s
000 2.808002s      (exit code 7 — connexion refusée)
```

La pile est à l'arrêt ; ces trois lignes mesurent l'échec de connexion, pas le service. À relancer telle quelle après remontée de la pile.

### Écrans de création existants et condition d'affichage

| Option | Route (`choice.tsx:39`) | Écran | Condition (`choice.tsx:30-35`) |
|---|---|---|---|
| Créer une publication | `/(create)/publication` | [publication.tsx](yeyamo-mobile-expo58/src/app/(create)/publication.tsx) | `contentPublishingEnabled` |
| Créer une story | `/(create)/story` | [story.tsx](yeyamo-mobile-expo58/src/app/(create)/story.tsx) | `contentPublishingEnabled` |
| Créer une sortie | `/(create)/event` | [event.tsx](yeyamo-mobile-expo58/src/app/(create)/event.tsx) + `event-location`, `event-organization`, `event-settings`, `event-review` | `contentPublishingEnabled && eventFeatureEnabled` |
| Suggérer un lieu | `/(create)/suggest-place-step1` | `suggest-place-step1/step2/details/review` | `contentPublishingEnabled \|\| placePublishingEnabled` |
| Transmettre un savoir | `/(create)/culture-contribution` | [culture-contribution.tsx](yeyamo-mobile-expo58/src/app/(create)/culture-contribution.tsx) | `cultureEnabled && contentPublishingEnabled` |
| Ajouter une œuvre | `/(create)/artwork/basic-information` | dossier [artwork/](yeyamo-mobile-expo58/src/app/(create)/artwork/) | `userType === 'partner' && artisanCommerceEnabled` |

**Toutes** les conditions, sauf celle de `artwork`, exigent `contentPublishingEnabled`. Ce drapeau unique est donc un point de défaillance unique pour l'intégralité du menu de création : `place` lui-même, malgré son `||`, reste bloqué si la configuration est absente puisque `placePublishingEnabled` vaut alors aussi `false`.

---

## D3 — Sortie `d6a090bc-…` indisponible et absente d'Explorer

### Base de données — non consultable

La base d'event-service est **`yeyamo_event`** ([event-service.properties:6](cloud-conf-yeyamo/event-service.properties#L6)) :

```
spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:postgresql://postgres:5432/yeyamo_event}
```

Mais :

```
$ docker compose exec -T postgres psql -U postgres -c "\l"
service "postgres" is not running
```

**Aucune ligne n'a donc pu être lue.** Les requêtes à lancer dès la pile remontée (SELECT uniquement, sans donnée personnelle) :

```sql
-- la sortie en cause
SELECT id, status, visibility, owner_user_id, start_at, end_at,
       country_code, city_id, location_name, place_id, cover_media_id,
       created_at, feed_distribution_status, story_distribution_status
FROM events
WHERE id = 'd6a090bc-7dd2-422b-bf95-2395f47c1643';

-- les 10 plus récentes, mêmes colonnes
SELECT id, status, visibility, owner_user_id, start_at, end_at,
       country_code, city_id, location_name, place_id, cover_media_id, created_at
FROM events
ORDER BY created_at DESC
LIMIT 10;
```

```powershell
docker compose exec -T postgres psql -U postgres -d yeyamo_event -c "<requête>"
```

### Les filtres de `/events/upcoming` — **AVÉRÉ**

[EventController.java:60-63](event-service/src/main/java/com/yeyamo_mobile/api/event_service/controller/EventController.java#L60) :

```java
@GetMapping("/upcoming")
public List<EventSummaryResponse> upcoming() {
    return eventService.findUpcoming();
}
```

[EventService.java:115-122](event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java#L115) :

```java
@Transactional(readOnly = true)
public List<EventSummaryResponse> findUpcoming() {
    return eventRepository
            .findByStatusAndVisibilityAndStartAtAfterOrderByStartAtAsc(EventStatus.PUBLISHED, EventVisibility.PUBLIC, Instant.now())
            .stream()
            .map(EventSummaryResponse::from)
            .toList();
}
```

[EventRepository.java:35](event-service/src/main/java/com/yeyamo_mobile/api/event_service/repository/EventRepository.java#L35) — méthode dérivée, donc les filtres sont exactement ceux du nom :

```java
List<Event> findByStatusAndVisibilityAndStartAtAfterOrderByStartAtAsc(EventStatus status, EventVisibility visibility, Instant after);
```

| Filtre | Valeur | Conséquence |
|---|---|---|
| `status` | `= PUBLISHED` | tout autre statut exclut la sortie |
| `visibility` | `= PUBLIC` | `PRIVATE` exclut la sortie |
| `startAt` | `> Instant.now()` | **une date de début passée exclut la sortie** |
| `endAt` | aucun filtre | — |
| ville / pays | **aucun filtre** | — |
| pagination | **aucune** — liste complète | — |
| tri | `startAt` croissant | — |

Trois filtres seulement, dont un dépendant du temps.

### Ce que la création produit — **AVÉRÉ**

Contrairement à ce que laisse craindre le défaut du modèle ([Event.java:114](event-service/src/main/java/com/yeyamo_mobile/api/event_service/models/Event.java#L114) : `private EventStatus status = EventStatus.PENDING;`), le chemin de création publique **publie immédiatement** une sortie publique, [EventService.java:169-179](event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java#L169) :

```java
// The public user-facing endpoint creates a grand-public outing. It is
// published immediately; the separate admin flow keeps its own
// moderation semantics. ...
boolean immediatePublicOuting = event.getVisibility() == EventVisibility.PUBLIC;
if (immediatePublicOuting) {
    applySocialDistributionIntent(event, new SocialDistributionRequest(true, true));
    markSocialDistributionProcessing(event);
}
event.setStatus(immediatePublicOuting ? EventStatus.PUBLISHED : EventStatus.PENDING);
```

Et la visibilité par défaut est `PUBLIC`, [EventService.java:159](event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java#L159) :

```java
event.setVisibility(request.getVisibility() == null ? EventVisibility.PUBLIC : request.getVisibility());
```

Côté mobile, le choix est binaire — [event-settings.tsx:44-45](yeyamo-mobile-expo58/src/app/(create)/event-settings.tsx#L44) :

```tsx
<VisibilityCard active={visibility === 'public'} title="Public" description="Toute personne sur Yeyamo peut découvrir cette sortie." ... />
<VisibilityCard active={visibility === 'friends'} title="Sur invitation" description="La sortie est privée. Les personnes non invitées ne la verront pas." ... />
```

envoyé en [event-review.tsx:88](yeyamo-mobile-expo58/src/app/(create)/event-review.tsx#L88) :

```tsx
visibility: eventSettings.visibility === 'public' ? 'PUBLIC' : 'PRIVATE',
```

Le défaut est `'public'` ([event-settings.tsx:21](yeyamo-mobile-expo58/src/app/(create)/event-settings.tsx#L21) : tout ce qui n'est pas `'friends'` devient `'public'`).

**Conclusion sur l'exclusion.** Une sortie créée avec les réglages par défaut est `PUBLISHED` + `PUBLIC`. Il reste **deux** causes possibles, qui demandent la ligne de base pour être départagées :

1. **`startAt` est dans le passé.** Cause la plus probable pour une sortie de test créée il y a plusieurs jours avec une date proche. Elle satisfait `status` et `visibility`, mais échoue sur `startAt > now()`. **C'est une donnée de test, pas un défaut de code.** Elle expliquerait l'absence d'Explorer — mais **pas** le « indisponible » du groupe, puisque `GET /events/{id}` ne filtre pas sur la date.
2. **Daryl a choisi « Sur invitation ».** Alors `visibility=PRIVATE` ⇒ `status=PENDING` ⇒ la sortie échoue sur **deux** filtres de `upcoming`, **et** `GET /events/{id}` renvoie 403 pour un tiers (voir ci-dessous). **Cette seule cause explique les deux symptômes à la fois**, ce qui en fait l'hypothèse la plus économique.

La colonne `visibility` de la requête ci-dessus tranche immédiatement.

### Règles d'accès de `GET /events/{id}` — **AVÉRÉ**

[EventController.java:83-86](event-service/src/main/java/com/yeyamo_mobile/api/event_service/controller/EventController.java#L83) → [EventService.java:98-105](event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java#L98) :

```java
@Transactional(readOnly = true)
public EventResponse getById(UUID id, String actor, boolean privileged) {
    Event event = findEventOrThrow(id);
    if (event.getVisibility() == EventVisibility.PRIVATE && !canAccess(event, actor, privileged)) {
        throw new ApiException("EVENT_PRIVATE", "Cet evenement est prive", HttpStatus.FORBIDDEN);
    }
    return EventResponse.from(event);
}
```

Une seule règle : **`PRIVATE` + non autorisé → 403 `EVENT_PRIVATE`**. Il n'y a **aucun** filtre sur le statut ni sur l'inscription. Donc :

- une sortie `PUBLIC` / `PENDING` → **200**, lisible par tous ;
- une sortie `PUBLIC` dont la date est passée → **200** ;
- une sortie `PRIVATE` vue par un tiers → **403**.

Le `curl` demandé sans jeton n'est pas réalisable (pile à l'arrêt). À lancer ensuite :

```powershell
curl.exe -s -D - -o NUL http://localhost:8083/api/v1/events/d6a090bc-7dd2-422b-bf95-2395f47c1643
curl.exe -s http://localhost:8083/api/v1/events/upcoming
```

Attendu si la sortie est `PUBLIC` : `200`. Si elle est `PRIVATE` : `403` avec `EVENT_PRIVATE`. (Sans jeton, selon la configuration de sécurité de la Gateway, un `401` est aussi possible avant d'atteindre event-service ; le test concluant doit porter un jeton du compte 2.)

### L'écran qui affiche « indisponible » — **AVÉRÉ**

C'est **[src/app/(events)/[id].tsx:45-46](yeyamo-mobile-expo58/src/app/(events)/[id].tsx#L45)** :

```tsx
if (!event) {
  return <View ...><ErrorState title="Sortie indisponible" message="Les informations de cette sortie n’ont pas pu être récupérées." retry={() => void eventQuery.refetch()} /></View>;
}
```

L'écran du groupe de discussion lui-même (`src/app/(chat)/[id].tsx`, `src/app/(chat)/info/[id].tsx`) **ne contient aucune référence à une sortie** (`grep "outing\|event\|Sortie"` : aucune occurrence pertinente). Le message vient donc de l'écran de détail de sortie, atteint depuis le groupe ou depuis la publication.

L'endpoint appelé est `GET /api/v1/events/{id}`, via [useEventDetail](yeyamo-mobile-expo58/src/features/events/useEvents.ts#L25) → [events.api.ts:126-134](yeyamo-mobile-expo58/src/features/events/events.api.ts#L126) :

```ts
detail: async (eventId: EntityId): Promise<Event> => {
  const [detail, mine] = await Promise.all([
    apiGet<BackendEvent>(`/events/${eventId}`),
    apiGet<BackendEvent[]>('/events/me?limit=100').catch(() => []),
  ]);
```

Le second appel est protégé par `.catch(() => [])` : il ne peut pas faire échouer le détail. **L'échec vient donc nécessairement de `/events/{id}`.**

**Défaut d'interface à corriger quoi qu'il arrive :** `(events)/[id].tsx:45` déclenche sur `!event`, c'est-à-dire indifféremment pour un 403 (sortie privée — message correct : « cette sortie est sur invitation »), un 404 (sortie supprimée) et un 503 (service indisponible — « réessayez »). Le message unique masque la cause et empêche l'utilisateur comme le développeur de diagnostiquer. `useEventDetail` ne configure par ailleurs aucun `retry`, donc hérite des 3 tentatives par défaut de React Query, y compris sur un 403 où elles sont inutiles.

### Explorer côté mobile — **AVÉRÉ**

[explore.tsx:79](yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx#L79) puis [explore.tsx:278](yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx#L278) :

```tsx
const { data: upcomingEvents = [] } = useUpcomingEvents();
// ...
events={upcomingEvents.slice(0, 8)}
```

[useEvents.ts:7-13](yeyamo-mobile-expo58/src/features/events/useEvents.ts#L7) :

```ts
export function useUpcomingEvents() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ['events', isDemo ? 'demo' : 'backend', 'upcoming'],
    queryFn: () => isDemo ? Promise.resolve(mockEvents) : eventsApi.upcoming(),
  });
}
```

**Aucun filtre supplémentaire** de ville, de pays ni de date côté mobile. En revanche, `.slice(0, 8)` est bien un filtre de fait : le serveur trie par `startAt` **croissant** sans pagination, donc le rail ne montre que les 8 sorties **les plus proches dans le temps**. Une sortie plus lointaine est absente du rail tout en étant bien présente dans la réponse et dans « Voir tout » (`/(explore)/events`). À écarter explicitement en comparant la sortie de `curl .../events/upcoming` avec ce qu'affiche le rail.

À noter : le paramètre `region` est passé à l'écran « Voir tout » ([explore.tsx:281](yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx#L281)) alors que `/events/upcoming` ignore toute notion de région — un filtrage par région est donc soit absent, soit appliqué localement en aval.

### Conclusion D3

| Symptôme | Cause retenue | Statut | Correction |
|---|---|---|---|
| Absente d'Explorer | `startAt` passé **ou** `visibility=PRIVATE` | **À VÉRIFIER** (requête SQL ci-dessus) | donnée de test si date passée ; produit si `PRIVATE` est le choix voulu |
| « Sortie indisponible » | 403 `EVENT_PRIVATE` sur `GET /events/{id}` | **PROBABLE** | mobile : distinguer 403 / 404 / 503 ; produit : décider si un invité au groupe doit pouvoir lire la sortie |
| Rail limité à 8 | `.slice(0, 8)` sur un tri temporel | **AVÉRÉ** | mobile, si le comportement n'est pas voulu |

**Si `visibility = PRIVATE`** : ce n'est pas un défaut de code mais une **incohérence fonctionnelle** à arbitrer. Le groupe de discussion d'une sortie privée est créé et accessible, alors que la sortie elle-même renvoie 403 aux mêmes personnes. `canAccess` devrait vraisemblablement accepter les participants du groupe, ou le groupe ne devrait pas exposer un lien vers une ressource interdite. Question ouverte n° 2 en fin de rapport.

**Si `startAt` est passé** : corriger la donnée de test suffit, mais le produit mérite une décision — une sortie passée disparaît aujourd'hui totalement d'Explorer sans trace, et son groupe reste actif.

---

## D4 — Fluidité du Feed (analyse statique)

### Configuration de la liste

[VerticalFeedList.tsx:227-255](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L227) — c'est une **`FlatList`** de React Native (pas `FlashList`, absent du `package.json`) :

| Prop | Valeur | Appréciation |
|---|---|---|
| `pagingEnabled` | `true` | ✓ |
| `snapToInterval` | `itemHeight` | ✓ redondant avec `pagingEnabled`, inoffensif |
| `snapToAlignment` | `"start"` | ✓ |
| `disableIntervalMomentum` | `true` | ✓ |
| `decelerationRate` | `"fast"` | ✓ |
| `getItemLayout` | `(_data, index) => ({ length: itemHeight, offset: itemHeight * index, index })` | ✓ **mais fonction recréée à chaque rendu** (littéral en ligne) |
| `keyExtractor` | `(item) => String(item.id)` | ✓ stable en valeur, recréé à chaque rendu |
| `initialNumToRender` | `2` | ✓ |
| `maxToRenderPerBatch` | `3` | ✓ |
| `windowSize` | `3` | ✓ |
| `removeClippedSubviews` | **`false`** | discutable : avec des éléments plein écran, `true` réduirait la charge, mais casse connue avec les vidéos sur iOS — garder `false` est défendable |
| `viewabilityConfig` | `useRef({ itemVisiblePercentThreshold: 50, minimumViewTime: 1_000 }).current` | ✓ **référence stable** ([ligne 89](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L89)) |
| `onViewableItemsChanged` | `useCallback(..., [trackImpression])` | ⚠ dépend de l'objet mutation `trackImpression`, dont la stabilité n'est pas garantie ; React Native **avertit** si cette prop change en cours de route |
| `renderItem` | `useCallback(..., [11 dépendances])` | ✗ **voir ci-dessous** |

L'essentiel est correct. Le problème n'est pas la configuration de la liste, c'est la stabilité des rendus.

### `renderItem` : la cause principale — **AVÉRÉ**

[VerticalFeedList.tsx:189-222](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L189). Le tableau de dépendances (ligne 222) :

```tsx
}, [activeIndex, bottomOverlayInset, followedAuthorIds, handleAuthorPress, handleFollow,
    handleOpenOutingGroup, itemHeight, playbackRates, savedPostIds, toggleLike, toggleSaved, viewer]);
```

**Onze dépendances**, dont cinq changent au moindre geste de l'utilisateur : `activeIndex` (chaque défilement), `followedAuthorIds` (chaque suivi — et c'est un **nouveau `Set`** à chaque fois), `savedPostIds` (chaque enregistrement, nouveau `Set`), `playbackRates` (nouvel objet), `handleFollow` (dépend lui-même de `followedAuthorIds`).

Chaque changement recrée `renderItem`, ce qui réexécute le rendu de **tous** les éléments montés. Et à chaque appel, huit nouvelles fonctions sont créées par élément ([lignes 206-220](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L206)) :

```tsx
onFollow={() => void handleFollow(item)}
onAuthorPress={() => handleAuthorPress(item)}
onLike={() => { ... }}
onComment={() => setCommentsPostId(String(item.id))}
onShare={() => setSharePost(item)}
onSave={() => toggleSaved(item.id)}
onOpenOutingGroup={item.reference_type === 'EVENT' && item.reference_id ? () => void handleOpenOutingGroup(item) : undefined}
```

### Aucune mémoïsation — **AVÉRÉ**

- **`VerticalFeedItem`** : `export function VerticalFeedItem({...})` ([ligne 33](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L33)) — **pas de `React.memo`**.
- **`MediaCarousel`** : `export function MediaCarousel({...})` ([ligne 61](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L61)) — **pas de `React.memo`**.
- **`CarouselPage`**, **`CarouselVideoPage`**, **`CarouselImagePage`** : aucune.

Il n'y a donc **aucune barrière de rendu** entre la liste et le lecteur vidéo. Même si `React.memo` était ajouté, les huit fonctions en ligne le rendraient inopérant sans comparateur personnalisé : il faut `React.memo` **et** des gestionnaires stables (identifiant passé en prop plutôt que capturé en fermeture).

Note : `MediaCarousel` a conscience du problème et le contourne localement ([lignes 76-84](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L76)) :

```tsx
// Identity of the media set, not of the array: the Feed rebuilds the array on
// every render, and resetting on the array reference would scroll the
// carousel back to its first page on every unrelated state change.
const signature = useMemo(() => items.map((item) => item.id).join('|'), [items]);
```

Le commentaire confirme explicitement que « the Feed rebuilds the array on every render ».

### Pourquoi `FEED_ITEM_RESOLVED` pour toutes les publications — **AVÉRÉ**

La trace est émise dans la **couche réseau**, pas au rendu — [feed.api.ts:247-260](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L247) :

```ts
const mappedItems = await Promise.all(backendItems.map(async (item): Promise<FeedItem | null> => {
  ...
  const post = await mapFeedItem(item, identityByAuthUserId.get(item.authorId), interaction, mediaById);
  traceFeedRuntime('FEED_ITEM_RESOLVED', { flow: 'feed', postId: item.postId, ... });
  return post;
}));
```

Elle est donc émise une fois par élément **par récupération réseau du Feed**. L'observer pour toutes les publications après un seul « J'aime » **prouve un refetch complet du Feed**.

La cause est [useFeed.ts:133-139](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L133) :

```ts
onSuccess: async (_result, variables) => {
  traceInteractionRuntime('LIKE_RESPONSE', { ... });
  traceInteractionRuntime('LIKE_QUERY_INVALIDATE', { ... });
  await queryClient.invalidateQueries({ queryKey: FEED_QUERY_KEY, refetchType: 'active' });
  ...
}
```

**L'invalidation est entièrement redondante** : `onMutate` ([useFeed.ts:101-122](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L101)) a déjà appliqué la mise à jour ciblée sur toutes les pages et toutes les variantes de clé :

```ts
queryClient.setQueriesData<InfiniteData<PaginatedResponse<FeedItem>>>(
  { queryKey: FEED_QUERY_KEY },
  (old) => { ... pages: old.pages.map((page) => ({ ...page, data: page.data.map((item) => { ...
        return item.id === postId ? { ...item, is_liked: !isLiked, likes_count: item.likes_count + (isLiked ? -1 : 1) } : item;
```

Le refetch annule ce travail, remplace **tous** les objets `FeedItem` par de nouvelles instances, et provoque un rendu complet de la liste. Enchaîner les « J'aime » déclenche autant de refetchs complets du Feed : **c'est la cause la plus directe des saccades**.

Le dépôt dispose déjà du bon modèle pour les commentaires — [useFeed.ts:13-31](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L13) :

```ts
/** Updates a single rendered post across For You and Following pages without
 * invalidating/refetching the active feed. */
export function incrementFeedCommentCount(...)
```

Il suffit d'appliquer la même approche au « J'aime » : supprimer l'`invalidateQueries` de `onSuccess`.

**Défaut adjacent (PROBABLE).** [useFeed.ts:111](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L111) compare `item.id === postId` en égalité stricte, alors que tout le reste du fichier compare via `String(...)` ([lignes 24](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L24), [96](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L96)). `EntityId` couvrant `string | number`, un écart de type ferait échouer silencieusement la mise à jour optimiste — ce que le refetch masque aujourd'hui. **Supprimer l'invalidation sans corriger cette ligne pourrait faire apparaître un « J'aime » qui ne s'affiche plus.** Les deux corrections vont ensemble.

### Nombre de lecteurs `expo-video` simultanés — **AVÉRÉ**

Il faut distinguer deux comptages.

**Instances de lecteur :** une par page vidéo montée. `useVideoPlayer` est appelé inconditionnellement dans `CarouselVideoPage` ([MediaCarousel.tsx:257](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L257)) — les hooks ne peuvent pas être conditionnels. Avec `windowSize={3}` et `initialNumToRender={2}`, cela représente **3 à 5 instances** de lecteur selon la position de défilement.

**Décodeurs réellement ouverts : un seul.** La source n'est attachée que pour la page active :

```tsx
const player = useVideoPlayer(shouldPlay ? item.url : null, (instance) => { ... });
```

Le commentaire de [MediaCarousel.tsx:247-253](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L247) le dit explicitement :

> « The source is attached only while the page is the one being shown on an active post. Giving a source to every mounted page would hold several decoders open at once on an iPhone, for pages the viewer may never reach. »

**C'est correct et ce n'est pas une cause de saccade.** Effet de bord à connaître : comme la source est détachée hors écran, revenir sur une publication relance le chargement depuis zéro — aucun pré-chargement de la vidéo suivante n'existe, ce qui se traduit par une latence au démarrage plutôt que par une saccade.

### Images : taille originale, sans cache déclaré — **AVÉRÉ**

[feed.api.ts:165-169](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L165) :

```ts
    url: mediaContentUrl(id),
    thumbnail_url: null,
```

**`thumbnail_url` est codé en dur à `null`** pour tout média du Feed. Deux conséquences :

1. **Les images du Feed sont demandées en taille originale.** [MediaCarousel.tsx:235-243](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L235) utilise `item.url` :
   ```tsx
   <Image
     source={{ uri: item.url }}
     style={{ width, height }}
     contentFit="cover"
     onError={...}
   />
   ```
2. **Les posters vidéo n'existent jamais.** [MediaCarousel.tsx:293-305](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L293) teste `if (!item.thumbnailUrl || posterFailed) return <VideoPoster .../>` — comme `thumbnailUrl` est toujours `null`, **toute** vidéo inactive affiche le glyphe « lecture » sur fond sombre, jamais sa vignette.

Un assistant `mediaThumbnailUrl` existe pourtant et est utilisé ailleurs, par exemple [explore.tsx:556](yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx#L556) :

```tsx
? (coverStep === 'thumbnail' ? mediaThumbnailUrl(event.cover_media_id)
  : coverStep === 'full' ? mediaContentUrl(event.cover_media_id) : null)
```

**`cachePolicy` et `recyclingKey` : absents de tout le dépôt.**

```
$ grep -rn "cachePolicy\|recyclingKey" src/
(aucune occurrence)
```

Le défaut d'`expo-image` pour `cachePolicy` est `'disk'`, donc le cache fonctionne ; mais l'absence de `recyclingKey` sur une liste qui recycle ses vues est un vrai problème : lors du recyclage, l'ancienne image reste affichée jusqu'au chargement de la nouvelle, ce qui produit des images fantômes et des clignotements souvent perçus comme des saccades.

### Classement des causes par impact

| # | Cause | Impact estimé | Correction | Fichier:ligne |
|---|---|---|---|---|
| 1 | Refetch complet du Feed à chaque « J'aime » | **Très fort** — toute la liste est remplacée, pendant une interaction | Supprimer l'`invalidateQueries` de `onSuccess` ; corriger la comparaison d'identifiants de `onMutate` | [useFeed.ts:136](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L136), [useFeed.ts:111](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L111) |
| 2 | Aucune mémoïsation de `VerticalFeedItem` / `MediaCarousel` | **Fort** — chaque rendu de la liste réexécute tous les éléments montés | `React.memo` sur les deux composants | [VerticalFeedItem.tsx:33](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L33), [MediaCarousel.tsx:61](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L61) |
| 3 | `renderItem` instable (11 dépendances) + 8 fonctions en ligne par élément | **Fort** — annule tout bénéfice de `React.memo` | Sortir l'état par publication vers des `Map`/réducteur ; passer `postId` en prop et stabiliser les gestionnaires | [VerticalFeedList.tsx:189-222](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L189) |
| 4 | Images en taille originale | **Moyen** — décodage et mémoire inutiles, surtout à 3-5 éléments montés | Alimenter `thumbnail_url` via `mediaThumbnailUrl`, charger la vignette puis l'original | [feed.api.ts:167-168](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L167) |
| 5 | `recyclingKey` absent sur `expo-image` | **Moyen** — images fantômes au recyclage, perçues comme des accrocs | `recyclingKey={item.id}` et `cachePolicy="memory-disk"` | [MediaCarousel.tsx:235-243](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L235) |
| 6 | `getItemLayout` et `keyExtractor` recréés à chaque rendu | **Faible** | `useCallback` | [VerticalFeedList.tsx:230,242](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L230) |
| 7 | `onViewableItemsChanged` dépend de `trackImpression` | **Faible** — avertissement React Native possible | Passer la mutation par `useRef` | [VerticalFeedList.tsx:86](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L86) |
| 8 | Pas de pré-chargement de la vidéo suivante | **Faible** (latence, pas saccade) | optionnel : pré-charger n+1 | [MediaCarousel.tsx:257](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L257) |

Les causes 1 à 3 sont de loin les plus rentables et peuvent être corrigées ensemble.

---

## D5 — Gestes et contrôles existants

### Inventaire des gestes — **AVÉRÉ**

`grep "onLongPress\|doubleTap\|numberOfTaps\|Gesture\.\|TapGestureHandler"` sur `VerticalFeedItem.tsx` et `MediaCarousel.tsx` : **aucune occurrence**.

| Geste / contrôle | Existe ? | Détail |
|---|---|---|
| Tape = pause / lecture | **Non** | la zone média n'a aucun gestionnaire de toucher ; `MediaCarousel` expose une prop `children` « contenu superposé commun (double-tap, etc.) » ([MediaCarousel.tsx:24-25](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L24)) mais `VerticalFeedItem` ne lui passe **aucun** enfant ([lignes 79-87](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L79)) — le point d'extension est prévu mais inutilisé |
| Double tape = J'aime | **Non** | le « J'aime » n'est accessible que par le bouton de la colonne d'actions ([VerticalFeedItem.tsx:94](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L94)) |
| Appui long = menu | **Non** | aucun `onLongPress` dans le Feed |
| Réglage de vitesse | **Partiel** | [FeedShareSheet.tsx:133-134](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L133) : `{[1, 1.5, 2].map((rate) => ...)}` — **pas de ×0,5**, et c'est dans la feuille de partage, pas un appui long |
| Barre de progression | **Non** | `VideoView` est rendu avec `nativeControls={false}` ([MediaCarousel.tsx:312](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L312)) et aucun contrôle personnalisé n'est superposé |

La plomberie de la vitesse est en revanche complète et fonctionnelle : état dans `playbackRates` ([VerticalFeedList.tsx:48](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L48)), transmission jusqu'au lecteur ([MediaCarousel.tsx:285-287](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L285)). Ajouter ×0,5 et déplacer la commande vers un appui long est un travail d'interface, pas de plomberie.

### Bouton d'actualisation et tirer-pour-actualiser

**Le bouton** est dans l'en-tête du Feed, [(tabs)/index.tsx:92](yeyamo-mobile-expo58/src/app/(tabs)/index.tsx#L92) :

```tsx
<TouchableOpacity onPress={() => void feed.refetch()} className="h-11 w-11 items-center justify-center" activeOpacity={0.75} accessibilityLabel="Actualiser le feed"><Icon name="refresh" size={24} color="#FFFFFF" /></TouchableOpacity>
```

Il appelle `feed.refetch()` de `useInfiniteQuery`, ce qui récupère **toutes les pages déjà chargées**.

**Le `RefreshControl` existe déjà** — [VerticalFeedList.tsx:247](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L247) :

```tsx
refreshControl={onRefresh ? <RefreshControl refreshing={refreshing} onRefresh={onRefresh} tintColor={colors.primary} /> : undefined}
```

alimenté depuis [(tabs)/index.tsx:60-61](yeyamo-mobile-expo58/src/app/(tabs)/index.tsx#L60) :

```tsx
onRefresh={() => void feed.refetch()}
refreshing={feed.isRefetching && !feed.isFetchingNextPage}
```

**Les deux mécanismes coexistent et appellent exactement la même fonction.** Le travail demandé consiste donc uniquement à **retirer le bouton** (ligne 92) — effort S, aucun risque fonctionnel.

**Compatibilité iOS avec la liste paginée (PROBABLE).** `RefreshControl` dans une `FlatList` verticale `pagingEnabled` est une combinaison connue pour être fragile sur iOS :

- le geste de tirage n'est reconnu que sur le **premier** élément, en haut de course — attendu et acceptable ;
- `pagingEnabled` + `snapToInterval={itemHeight}` + `disableIntervalMomentum` peuvent entrer en concurrence avec le rebond du `RefreshControl`, le point d'ancrage pouvant se décaler de la hauteur du contrôle pendant l'animation ;
- aucun `contentInset` ni `contentInsetAdjustmentBehavior` n'est fixé, donc l'ajustement automatique d'iOS s'applique — avec des éléments plein écran sous une `SafeAreaView` en superposition, cela peut décaler la position d'ancrage.

**Approche recommandée :** retirer le bouton et conserver le `RefreshControl` existant, puis vérifier sur iPhone que le retour à la position d'ancrage après rafraîchissement est exact. Si un décalage apparaît, fixer `contentInsetAdjustmentBehavior="never"` sur la `FlatList` plutôt que de remplacer le mécanisme. Un geste de tirage maison en `react-native-gesture-handler` n'est à envisager qu'en dernier recours : il entrerait en concurrence directe avec la pagination verticale.

### Panneau de commentaires — RAPPORT_14 §11.1 confirmé — **AVÉRÉ**

[VerticalFeedList.tsx:303-309](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L303) :

```tsx
<Modal visible={Boolean(commentsPostId)} transparent animationType="slide" onRequestClose={() => setCommentsPostId(null)}>
  <KeyboardAvoidingView className="flex-1 justify-end" behavior={Platform.OS === 'ios' ? 'padding' : 'height'} keyboardVerticalOffset={0}>
    <View className="overflow-hidden rounded-t-[28px] border-t" style={{ height: Math.max(300, Math.round((itemHeight - tabBarHeight) * 0.54)), ... }}>
      {commentsPostId ? <CommentsThread postId={commentsPostId} onClose={() => setCommentsPostId(null)} presentation="sheet" /> : null}
```

Confirmé sur les deux points : c'est bien un **`<Modal>` de React Native** dans `VerticalFeedList.tsx`, et la hauteur est bien **54 %** (`* 0.54`, avec un plancher de 300 px) — calculée sur `itemHeight - tabBarHeight`, pas sur la hauteur de l'écran.

**Prérequis pour `@gorhom/bottom-sheet` :**

| Élément | État |
|---|---|
| `@gorhom/bottom-sheet` dans `package.json` | ✓ `^5.2.14` |
| Présent dans `node_modules` | ✓ |
| `react-native-gesture-handler` | ✓ `~3.3.0` |
| `react-native-reanimated` | ✓ `4.7.1` |
| `GestureHandlerRootView` dans `_layout.tsx` | ✓ importé ligne 11, monté **ligne 63**, englobant l'app (`style={{ flex: 1 }}`) |
| `BottomSheetModalProvider` dans `_layout.tsx` | ✗ **absent** |

Le passage à `@gorhom/bottom-sheet` à ~70 % ne demande donc **aucune installation** : il faut ajouter `BottomSheetModalProvider` dans `_layout.tsx` (à l'intérieur de `GestureHandlerRootView`) et remplacer le `<Modal>` par un `BottomSheetModal` avec `snapPoints={['70%']}`. La gestion du clavier passera de `KeyboardAvoidingView` à `keyboardBehavior` / `android_keyboardInputMode` de la bibliothèque.

### `expo-video` 58 : API pour la barre de progression — **AVÉRÉ**

Version installée : **58.0.12** (`node_modules/expo-video/package.json`). Vérifié dans les fichiers `.d.ts`, pas de mémoire.

**Lecture de la position et de la durée** — `node_modules/expo-video/build/VideoPlayer.types.d.ts` :

| API | Ligne | Signature | Note |
|---|---|---|---|
| `player.currentTime` | 44-47 | `currentTime: number` | lecture **et** écriture ; « Setting `currentTime` to a new value seeks the player to the given time » |
| `player.duration` | 69-71 | `readonly duration: number` | « Float value indicating the duration of the current video in seconds » |
| `player.timeUpdateEventInterval` | 85-90 | `timeUpdateEventInterval: number` | intervalle en secondes d'émission de `timeUpdate` ; **à régler explicitement**, l'événement n'est pas émis utilement par défaut |

**Événement de progression** — `VideoPlayerEvents.types.d.ts` :

```ts
// ligne 33
timeUpdate(payload: TimeUpdateEventPayload): void;

// lignes 155-159
export type TimeUpdateEventPayload = {
    /**
     * Float value indicating the current playback time in seconds. Same as the currentTime property.
     */
    currentTime: number;
    ...
};
```

Autres événements utiles présents : `statusChange` (ligne 9, déjà utilisé en [MediaCarousel.tsx:266](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L266)), `playingChange` (ligne 13, pour l'état pause/lecture du tape), `playToEnd` (ligne 29), `sourceChange` (ligne 37).

**Déplacement dans la vidéo :**

| API | Ligne | Signature |
|---|---|---|
| `player.currentTime = x` | 44-47 | déplacement précis à l'image |
| `player.seekBy(seconds)` | 276 | déplacement relatif ; « in which case, the actual time usually does not have to be precise. For frame accurate seeking, use the `currentTime` property » |

La précision des deux dépend d'une propriété documentée aux lignes 225 et 649 (tolérance de recherche), à régler si le pointeur de la barre paraît imprécis.

**Recette pour la barre de progression :** régler `player.timeUpdateEventInterval` (0,2–0,5 s suffit pour une barre fluide sans saturer le pont), s'abonner à `timeUpdate` pour `currentTime`, lire `player.duration` à `statusChange === 'readyToPlay'`, et écrire `player.currentTime` sur le geste de glissement. Tout est disponible : **aucune dépendance supplémentaire n'est nécessaire.**

---

## D6 — Ce qui existe côté serveur pour le menu de l'appui long

| Fonction | Endpoint existant | Modèle de données | Client mobile | Effort |
|---|---|---|---|---|
| **Reposter** | **Aucun** | — | — | **L** |
| **Pas intéressé** | **Aucun** | — | état local seulement | **M** |
| **Enregistrer** | ✓ `PUT` / `DELETE /api/v1/interactions/posts/{postId}/favorite` — [InteractionController.java:12,14](interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/interfaces/rest/InteractionController.java#L12) ; liste : `GET /api/v1/saves` — [SavedPostController.java:6-7](interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/interfaces/rest/SavedPostController.java#L6) | `GenericInteractionEntity` ; `favoriteByViewer` exposé dans le résumé d'interaction | ✓ **existe et n'est pas appelé depuis le Feed** — [feed.api.ts:281,286](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L281), `feedService.toggleSave` ([feed.service.ts:13](yeyamo-mobile-expo58/src/features/feed/feed.service.ts#L13)) | **S** |
| **Signaler** | ✓ `POST /api/v1/moderation/reports` — [ModerationController.java:19,26](moderation-trust-service/src/main/java/com/yeyamo_mobile/api/moderation_trust_service/interfaces/rest/ModerationController.java#L19) ; consultation : `GET /me`, `GET /{id}` | `Report` (moderation-trust-service) | ✓ **existe et n'est pas appelé** — [moderation.api.ts:14](yeyamo-mobile-expo58/src/features/interactions/moderation.api.ts#L14) : `createReport: (request) => apiPost('/moderation/reports', request)` | **S** |
| **Modifier la légende** | ⚠ `PUT /api/v1/posts/{id}` existe mais **refuse une publication publiée** | `Post` | — | **M** |
| **Supprimer** | ✓ `DELETE /api/v1/posts/{id}` → 204 — [PostController.java:21-22](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java#L21) | `Post.delete()` → `status = DELETED`, `deletedAt` ; événement `content.post.deleted` | — | **S** |
| **Copier le lien** | s/o (client) | — | `https://yeyamo.app/posts/{id}` — [FeedShareSheet.tsx:58](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L58) | **S** |

### Détails

**Enregistrer — l'endpoint existe, le Feed ne l'appelle pas (AVÉRÉ).** C'est un vrai défaut, pas une fonction à construire. [VerticalFeedList.tsx:160-167](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L160) :

```tsx
const toggleSaved = useCallback((postId: EntityId) => {
  setSavedPostIds((current) => {
    const next = new Set(current);
    if (next.has(postId)) next.delete(postId);
    else next.add(postId);
    return next;
  });
}, []);
```

Aucun appel réseau. L'état initial est pourtant lu depuis le serveur ([VerticalFeedList.tsx:42-44](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L42), via `post.is_saved`), ce qui donne un comportement incohérent : l'enregistrement est perdu au rechargement du Feed. L'écran de détail, lui, persiste correctement ([(post)/[id].tsx:93](yeyamo-mobile-expo58/src/app/(post)/[id].tsx#L93) : `await feedService.toggleSave(id, previous)`). **Correction : appeler `feedService.toggleSave` dans `toggleSaved`.** Effort S.

**Signaler — endpoint et client existent, l'interface ment (AVÉRÉ).** [FeedShareSheet.tsx:148](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L148) :

```tsx
<SheetAction label="Signaler" icon="flag-outline" onPress={() => Alert.alert('Signalement', 'Merci. Nous allons examiner cette publication.')} />
```

L'application affirme à l'utilisateur qu'un signalement a été pris en compte alors que **rien n'est envoyé**. La route Gateway est en place — [api-gateway.properties:156-158](cloud-conf-yeyamo/api-gateway.properties#L156) :

```
spring.cloud.gateway.server.webmvc.routes[18].id=moderation-trust-service
spring.cloud.gateway.server.webmvc.routes[18].uri=lb://moderation-trust-service
spring.cloud.gateway.server.webmvc.routes[18].predicates[0]=Path=/api/v1/trust/**,/api/v1/moderation/**,/api/v1/trust
```

Il reste à vérifier le contrat de `CreateReportRequest` (type de cible, motif) et à construire un sélecteur de motif. **Au-delà du défaut technique, c'est un engagement non tenu envers l'utilisateur : à traiter en priorité.**

**Modifier la légende — bloqué par une règle de domaine (AVÉRÉ).** [PostController.java:11-13](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java#L11) appelle `service.updateDraft(...)`, et [Post.java:12-13](content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java#L12) impose :

```java
public void updateDraft(String caption,PostVisibility visibility,UUID catalogAssetId,Collection<UUID> mediaIds,Collection<String> hashtags){
  requireStatus(PostStatus.DRAFT,"Only a draft can be edited");apply(caption,visibility,catalogAssetId,mediaIds,hashtags);}
```

Modifier la légende d'une publication **publiée** est donc impossible aujourd'hui. À comparer avec `changeVisibility`, qui accepte `DRAFT` **et** `PUBLISHED` ([Post.java:16-17](content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java#L16)) — le précédent existe donc dans le même agrégat. **Service porteur : content-service.** Proposition : une méthode de domaine `editCaption(String)` acceptant `PUBLISHED`, exposée par `PATCH /api/v1/posts/{id}/caption`, avec son propre événement d'« outbox » (`content.post.caption_edited`) pour que feed-service puisse rafraîchir sa projection. Effort **M** (domaine + endpoint + propagation au Feed).

**Supprimer — complet côté serveur (AVÉRÉ).** `DELETE /api/v1/posts/{id}` → `Post.delete()` ([Post.java:19](content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java#L19)) : suppression douce, `status = DELETED`, `deletedAt` renseigné, événement `content.post.deleted` émis ([PostApplicationService.java:21](content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/PostApplicationService.java#L21)). L'autorisation est vérifiée par `owned(...)` ([PostApplicationService.java:30](content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/PostApplicationService.java#L30)) : auteur ou modérateur, sinon `POST_FORBIDDEN`.

**Effet sur le Feed et le profil (À VÉRIFIER).** `publiclyVisible()` exige `status == PUBLISHED` ([Post.java:20](content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java#L20)), donc une publication supprimée disparaît des lectures publiques de content-service. En revanche, la propagation vers la **projection** de feed-service dépend de la consommation effective de `content.post.deleted` : à confirmer en lisant les consommateurs de feed-service. Côté mobile, il faudra retirer l'élément du cache React Query sans refetch complet (même approche que `incrementFeedCommentCount`). Prévoir une confirmation destructive.

**Pas intéressé — rien côté serveur (AVÉRÉ).** `grep "NotInterested\|not_interested\|NOT_INTERESTED\|hidePost"` sur content-service, interaction-service et feed-service : aucune occurrence en code de production (seul un test de content-service mentionne `hidden`, dans un autre sens ; `CommentStatus` concerne la modération de commentaires). Côté mobile, l'action existe mais reste en mémoire — [VerticalFeedList.tsx:295-300](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L295) :

```tsx
onNotInterested={() => {
  if (!sharePost) return;
  const postId = sharePost.id;
  setSharePost(null);
  setHiddenPostIds((current) => new Set(current).add(postId));
}}
```

appliqué par le filtre de [VerticalFeedList.tsx:59-62](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L59). Masquage perdu au rechargement, et le Feed peut donc reproposer la même publication.

**Service porteur proposé : interaction-service**, qui porte déjà `GenericInteractionEntity` et les interactions par (utilisateur, publication) — ajouter un type d'interaction `NOT_INTERESTED` demanderait peu de structure nouvelle. L'alternative, feed-service, serait plus juste conceptuellement (c'est lui qui doit exclure l'élément à la génération) mais plus coûteuse. Prévoir : `PUT /api/v1/interactions/posts/{postId}/not-interested`, l'exclusion dans la requête de feed-service, et idéalement un signal de personnalisation. Effort **M**.

**Reposter — rien nulle part (AVÉRÉ).** `grep -rl "repost\|Repost\|reshare\|Reshare"` sur content-service, interaction-service, feed-service et social-service : **une seule correspondance, et c'est un faux positif** — la sous-chaîne « repost » dans `org.springframework.security.access.prepost` d'une ligne d'import d'`AdminContentController.java`. **Aucune notion de republication n'existe dans le dépôt.**

À noter : `POST /api/v1/interactions/posts/{postId}/shares` existe ([InteractionController.java:26](interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/interfaces/rest/InteractionController.java#L26)) mais c'est un **compteur de partages**, pas une republication : il ne crée aucune entité redistribuable et n'alimente pas le Feed.

**Le Feed sait-il afficher une publication republiée ? Non.** Les éléments organiques sont construits par `mapFeedItem` à partir d'un `postId` et d'un `authorId` ([feed.api.ts:247-260](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L247)) ; le modèle n'a pas de notion d'acteur de republication distinct de l'auteur. Les modifications nécessaires, par couche :

1. **interaction-service ou content-service** : entité `Repost` (acteur, `postId` source, horodatage, légende optionnelle), endpoints `PUT`/`DELETE`, unicité par (acteur, publication), compteur.
2. **feed-service** : inclure dans le Feed d'un abonné les republications des comptes suivis, en déduplicant la publication source si elle est déjà présente, et en portant l'identité du reposteur dans l'élément de Feed.
3. **Contrat de l'élément de Feed** : ajouter `reposted_by` (identité) et `reposted_at`, puis les traiter dans `mapFeedItem`.
4. **Mobile** : bandeau « X a reposté » au-dessus de la carte, et onglet « Republications » sur le profil (nouvel endpoint de liste par acteur).
5. **Profil** : un onglet supplémentaire, à brancher sur l'endpoint du point 1.

**Effort L**, et c'est la seule fonction du menu qui touche les trois services plus le contrat. Elle devrait être traitée séparément du reste du lot 3.

**Copier le lien (AVÉRÉ).** Le format existe mais est incohérent entre les écrans :

| Lieu | Format |
|---|---|
| [FeedShareSheet.tsx:58](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L58) | `https://yeyamo.app/posts/${post.id}` |
| [VerticalFeedList.tsx:269](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L269) | `https://yeyamo.app/posts/${sharePost.id}` |
| [VideoCard.tsx:46-47](yeyamo-mobile-expo58/src/components/feed/VideoCard.tsx#L46) | `https://yeyamo.app/posts/${post.id}` |
| [(post)/[id].tsx:118](yeyamo-mobile-expo58/src/app/(post)/[id].tsx#L118) | `https://yeyamo.com/posts/${id}` ⚠ **domaine différent** |

Le schéma `yeyamo` est déclaré dans `app.json:9` (`"scheme": "yeyamo"`) mais `yeyamo://` n'est utilisé pour aucune publication. Pour « Copier le lien » il faut : un assistant unique de construction d'URL, un domaine arbitré, et `expo-clipboard` (à vérifier dans les dépendances). Effort **S**, à condition que la question du domaine soit tranchée (question ouverte n° 4).

---

## 3. Plan de correction proposé

Les efforts sont exprimés en **S** (moins d'une demi-journée), **M** (1 à 3 jours), **L** (plus de 3 jours).

### Lot 0 — Remettre l'environnement en état (préalable à toute vérification)

Non demandé explicitement, mais **aucune vérification de D0, D2 ou D3 n'est possible sans lui**.

| Action | Fichier | Effort |
|---|---|---|
| Relever la pile par paliers, puis relancer les `curl` et les `SELECT` laissés en suspens dans D2 et D3 | — | S |
| Harmoniser les politiques de redémarrage : `auth-service` est le seul en `unless-stopped`, d'où sa boucle de 69 redémarrages sans `config-server` | `docker-compose.override.yml` | S |
| Fixer `logging` avec `max-size` / `max-file` explicites, ou passer au pilote `json-file` | `docker-compose.override.yml` | S |
| Journaliser `X-Gateway-Fallback-Reason` dans la trace mobile des erreurs de configuration pays — sans quoi le prochain 503 sera tout aussi opaque | [_layout.tsx:326-336](yeyamo-mobile-expo58/src/app/_layout.tsx#L326) | S |

**Risques :** aucun sur le produit. **Dépendances :** bloque la validation des lots 1 et 3.

### Lot 1 — Les défauts (D1, D2, D3, tirer-pour-actualiser)

| # | Action | Fichiers | Effort | Risque |
|---|---|---|---|---|
| 1.1 | **D1 — pause vidéo.** Composer `isActive` avec `useIsFocused()` et l'état `AppState`, au seul endroit où la prop est calculée. Ajouter la garde `AppState` à `(post)/[id].tsx`, qui a déjà le focus mais pas l'arrière-plan. | [VerticalFeedList.tsx:191,201](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L191) ; [(post)/[id].tsx:37-41](yeyamo-mobile-expo58/src/app/(post)/[id].tsx#L37) | **S** | Faible. À vérifier : au retour sur l'onglet, la lecture doit reprendre sur le bon élément. |
| 1.2 | **D2 — sortir de l'état terminal.** Permettre une reprise après `COUNTRY_ERROR` : réinitialiser `countryProfileBootstrapUserId` à l'échec pour autoriser une nouvelle tentative de `/users/me`, et déclencher un retour en `COUNTRY_LOADING` au retour du réseau (`useNetworkStore`) ou sur action de l'utilisateur. **Conserver une garde anti-boucle** (compteur borné ou retrait exponentiel) : les deux commentaires du code montrent qu'une boucle infinie a déjà été rencontrée ici. | [_layout.tsx:264-293](yeyamo-mobile-expo58/src/app/_layout.tsx#L264), [295-340](yeyamo-mobile-expo58/src/app/_layout.tsx#L295) | **M** | **Moyen à élevé** — c'est la zone la plus délicate du lot. Tester : échec puis succès, échec permanent, bascule de compte, perte puis retour du réseau. |
| 1.3 | **D2 — l'écran ne doit plus être un cul-de-sac.** Distinguer « non activé pour votre pays » de « configuration indisponible » grâce à `configurationError`, et offrir un bouton « Réessayer ». | [choice.tsx:44](yeyamo-mobile-expo58/src/app/(create)/choice.tsx#L44) | **S** | Faible. Dépend de 1.2 pour que « Réessayer » ait un effet. |
| 1.4 | **D2 — robustesse réseau.** Porter la reprise à 3 tentatives avec retrait exponentiel, au lieu de 2 espacées de 750 ms, afin de passer un disjoncteur ouvert 15 s. | [_layout.tsx:310-320](yeyamo-mobile-expo58/src/app/_layout.tsx#L310) | **S** | Faible. Allonge le pire cas de démarrage : garder un plafond. |
| 1.5 | **D3 — identifier la cause réelle.** Lancer les `SELECT` de D3. Si `visibility=PRIVATE`, arbitrer la question ouverte n° 2 ; si `startAt` est passé, corriger la donnée de test et trancher la question n° 3. | — | **S** | Aucun (lecture seule). **Bloque 1.6.** |
| 1.6 | **D3 — messages d'erreur distincts.** Remplacer le « Sortie indisponible » unique par trois cas (403 / 404 / autre) et désactiver les reprises sur 403. | [(events)/[id].tsx:45-46](yeyamo-mobile-expo58/src/app/(events)/[id].tsx#L45), [useEvents.ts:25-34](yeyamo-mobile-expo58/src/features/events/useEvents.ts#L25) | **S** | Faible. Dépend de 1.5. |
| 1.7 | **Tirer-pour-actualiser.** Retirer le bouton d'actualisation ; le `RefreshControl` est déjà en place et appelle la même fonction. Vérifier sur iPhone le retour à la position d'ancrage ; si décalage, `contentInsetAdjustmentBehavior="never"`. | [(tabs)/index.tsx:92](yeyamo-mobile-expo58/src/app/(tabs)/index.tsx#L92) | **S** | Faible, mais **à valider sur appareil** : c'est la seule interaction du lot que l'analyse statique ne peut pas garantir. |

**Effort du lot : M.** **Dépendances :** 1.3 → 1.2 ; 1.6 → 1.5 ; 1.5 → Lot 0.

### Lot 2 — Les gestes du Feed et les commentaires

À faire **après** le lot 4 : les gestes multiplient les rendus, et les greffer sur la structure actuelle rendrait la régression de fluidité difficile à attribuer. Voir les dépendances.

| # | Action | Fichiers | Effort | Risque |
|---|---|---|---|---|
| 2.1 | **Couche de gestes.** Composer `Gesture.Tap()` (pause/lecture), `Gesture.Tap().numberOfTaps(2)` (J'aime + cœur animé) et `Gesture.LongPress()` via `Gesture.Exclusive`, en utilisant la prop `children` **déjà prévue** par `MediaCarousel`. | nouveau `FeedGestureOverlay`, [VerticalFeedItem.tsx:79-87](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L79), [MediaCarousel.tsx:24-25](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L24) | **M** | **Élevé** — c'est le point le plus délicat du projet. Trois gestes doivent coexister avec la pagination verticale **et** le pager horizontal du carrousel (déjà en `directionalLockEnabled`). Le double tape introduit une latence sur le tape simple : à régler finement. |
| 2.2 | **Barre de progression.** `player.timeUpdateEventInterval` + abonnement `timeUpdate`, `player.duration`, écriture de `player.currentTime` au glissement. API toutes vérifiées en D5. | nouveau composant, [MediaCarousel.tsx:312](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L312) | **M** | Moyen. `timeUpdate` à 0,2–0,5 s : un intervalle trop court sature le pont et **annule les gains du lot 4**. |
| 2.3 | **Menu d'appui long.** Feuille avec vitesse ×0,5/×1/×1,5/×2 (ajouter ×0,5, absent), Intéressé / Pas intéressé, Enregistrer, Copier le lien, Signaler, et pour l'auteur Modifier la légende et Supprimer. Les actions serveur arrivent au lot 3 ; d'ici là, n'afficher que ce qui agit réellement. | nouveau composant, [FeedShareSheet.tsx:133-134](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L133) | **M** | Moyen. **Ne pas reproduire le faux « Signaler »** : une entrée sans effet réel ne doit pas être affichée. |
| 2.4 | **Commentaires à 70 % en `@gorhom/bottom-sheet`.** Ajouter `BottomSheetModalProvider` dans `_layout.tsx` (dans `GestureHandlerRootView`, déjà présent ligne 63) ; remplacer le `<Modal>` par `BottomSheetModal` avec `snapPoints={['70%']}`. Aucune installation nécessaire. | [_layout.tsx:63](yeyamo-mobile-expo58/src/app/_layout.tsx#L63), [VerticalFeedList.tsx:303-309](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L303) | **M** | Moyen. Le clavier passe de `KeyboardAvoidingView` à la gestion de la bibliothèque : à tester sur iPhone avec un champ de saisie focalisé. |
| 2.5 | **« Pas intéressé » masque la publication.** Comportement déjà présent ([VerticalFeedList.tsx:59-62](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L59)) : le brancher sur le menu. Persistance au lot 3. | [VerticalFeedList.tsx:295-300](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L295) | **S** | Faible. |

**Effort du lot : L.** **Dépendances :** 2.1 → 1.1 (la pause par geste et la pause par focus doivent partager le même état, sinon elles se contrediront) ; 2.1 et 2.2 **après le lot 4** ; 2.3 → lot 3 pour les actions serveur.

### Lot 3 — Ce qui demande le serveur

| # | Action | Côté | Fichiers | Effort | Risque |
|---|---|---|---|---|---|
| 3.1 | **Enregistrer : brancher l'existant.** Appeler `feedService.toggleSave` dans `toggleSaved`, avec mise à jour optimiste et retour arrière. **Aucun travail serveur.** | Mobile | [VerticalFeedList.tsx:160-167](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L160) | **S** | Faible. **À faire en premier : plus fort rapport valeur/effort du lot.** |
| 3.2 | **Signaler : brancher l'existant.** Remplacer l'`Alert` par `moderationApi.createReport`, avec un sélecteur de motif. Vérifier le contrat de `CreateReportRequest`. **Aucun travail serveur.** | Mobile | [FeedShareSheet.tsx:148](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L148), [moderation.api.ts:14](yeyamo-mobile-expo58/src/features/interactions/moderation.api.ts#L14) | **S** | Faible. **Priorité : l'interface affirme aujourd'hui un signalement qui n'existe pas.** |
| 3.3 | **Supprimer.** Brancher `DELETE /api/v1/posts/{id}` (existant) avec confirmation ; retirer l'élément du cache sans refetch. Vérifier la consommation de `content.post.deleted` par feed-service. | Mobile (+ vérif. backend) | [PostController.java:21](content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java#L21), `feed.api.ts` | **S** (mobile) / **M** si la projection ne se met pas à jour | Moyen — action destructive : confirmation obligatoire. |
| 3.4 | **Modifier la légende.** Nouvelle méthode de domaine `editCaption` acceptant `PUBLISHED` (précédent : `changeVisibility`), endpoint `PATCH /api/v1/posts/{id}/caption`, événement d'« outbox », puis écran mobile. | **Backend** + mobile | [Post.java:12-13](content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java#L12), `PostApplicationService`, `PostController` | **M** | Moyen — modifie une règle de domaine. Décider si l'historique des modifications doit être conservé. |
| 3.5 | **Pas intéressé : persistance.** Type d'interaction `NOT_INTERESTED` dans interaction-service, `PUT /api/v1/interactions/posts/{postId}/not-interested`, exclusion dans la requête de feed-service. | **Backend** + mobile | interaction-service, feed-service | **M** | Moyen — touche la génération du Feed. Prévoir une annulation. |
| 3.6 | **Reposter.** Entité `Repost`, endpoints, prise en charge par feed-service, champs `reposted_by` / `reposted_at` au contrat, bandeau mobile, onglet « Republications » du profil. | **Backend** (3 services) + contrat + mobile | content-service ou interaction-service, feed-service, `feed.api.ts`, profil | **L** | **Élevé** — seule fonction touchant trois services et le contrat de Feed. **À traiter comme un chantier séparé, pas dans ce lot.** |
| 3.7 | **Copier le lien.** Assistant unique de construction d'URL, domaine arbitré, `expo-clipboard`. | Mobile | [FeedShareSheet.tsx:58](yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx#L58), [(post)/[id].tsx:118](yeyamo-mobile-expo58/src/app/(post)/[id].tsx#L118) | **S** | Faible. Dépend de la question n° 4. |

**Effort du lot : L** (ou **M** si 3.6 est sorti du périmètre, ce qui est recommandé). **Dépendances :** 2.3 a besoin de 3.1 à 3.5 pour que les entrées du menu agissent ; 3.6 est indépendant et devrait être planifié à part.

### Lot 4 — La fluidité

**À faire avant le lot 2**, pour deux raisons : les causes 1 à 3 de D4 sont peu risquées et très rentables, et greffer des gestes sur la structure actuelle rendrait toute régression de fluidité difficile à attribuer.

| # | Action | Fichiers | Effort | Risque |
|---|---|---|---|---|
| 4.1 | **Supprimer le refetch complet du Feed après un « J'aime »** (`invalidateQueries` de `onSuccess`) : la mise à jour optimiste de `onMutate` est déjà complète. **Correction la plus rentable de tout l'audit.** | [useFeed.ts:133-139](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L136) | **S** | **Moyen** — voir 4.2 : à faire ensemble. |
| 4.2 | **Corriger la comparaison d'identifiants** de `onMutate` : `item.id === postId` → comparaison par `String(...)`, comme partout ailleurs. Sans cela, 4.1 peut faire apparaître un « J'aime » qui ne s'affiche plus — le refetch masque aujourd'hui ce défaut latent. | [useFeed.ts:111](yeyamo-mobile-expo58/src/features/feed/useFeed.ts#L111) | **S** | Faible. **Indissociable de 4.1.** |
| 4.3 | `React.memo` sur `VerticalFeedItem` et `MediaCarousel`. | [VerticalFeedItem.tsx:33](yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx#L33), [MediaCarousel.tsx:61](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L61) | **S** | Faible, mais **sans effet sans 4.4**. |
| 4.4 | **Stabiliser `renderItem`** : passer `postId` en prop au lieu de capturer `item` dans huit fermetures, déplacer l'état par publication vers des `Map`/réducteur, et retirer `activeIndex` du tableau de dépendances (par exemple via un contexte ou une comparaison interne à l'élément). | [VerticalFeedList.tsx:189-222](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L189) | **M** | **Moyen** — remaniement du composant le plus sollicité du Feed. À faire en une passe, pas par retouches. |
| 4.5 | **Alimenter `thumbnail_url`** via `mediaThumbnailUrl` au lieu de `null` en dur : allège les images **et** fait enfin apparaître les posters vidéo (aujourd'hui toujours remplacés par un glyphe). | [feed.api.ts:167-168](yeyamo-mobile-expo58/src/features/feed/feed.api.ts#L167) | **S** | Faible. Vérifier que media-service sert bien une vignette pour chaque média du Feed. |
| 4.6 | `recyclingKey={item.id}` et `cachePolicy="memory-disk"` sur les `Image` du carrousel. | [MediaCarousel.tsx:235-243](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L235), [299-304](yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx#L299) | **S** | Faible. Supprime les images fantômes au recyclage. |
| 4.7 | `useCallback` sur `getItemLayout` et `keyExtractor` ; stabiliser `onViewableItemsChanged` par `useRef` sur la mutation. | [VerticalFeedList.tsx:86,230,242](yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx#L86) | **S** | Faible. |

**Effort du lot : M.** **Dépendances :** 4.1 + 4.2 ensemble ; 4.3 sans effet avant 4.4.

### Ordonnancement recommandé

```
Lot 0  ──►  Lot 1  ──►  Lot 4  ──►  Lot 2
             │
             └──►  Lot 3 (3.1, 3.2 d'abord — S et immédiatement utiles)
                        └──►  3.6 Reposter : chantier séparé
```

Ordre différent de la numérotation demandée, sur un seul point : **le lot 4 passe avant le lot 2**. Raison : les corrections 4.1 à 4.4 sont peu risquées et très rentables, alors que les gestes du lot 2 multiplient les rendus — les ajouter d'abord rendrait toute régression de fluidité bien plus difficile à diagnostiquer. Si l'ordre initial est préféré, il reste tenable, mais il faudra mesurer la fluidité avant et après le lot 2.

Dans le lot 3, **3.1 et 3.2 devraient être traités dès le lot 1** : ce sont deux corrections de taille S qui ne demandent aucun travail serveur, et 3.2 corrige une interface qui affirme aujourd'hui une action inexistante.

---

## 4. Questions qui bloquent une décision

1. **Comment la pile s'est-elle arrêtée à 13:35:31Z ?** L'audit établit un arrêt au niveau du moteur ou de la VM (14 sorties en 43 ms, code 255), mais pas sa cause : arrêt volontaire de Docker Desktop, `wsl --shutdown`, redémarrage de Windows, coupure d'alimentation, ou arbitrage mémoire de l'hôte ? La réponse décide s'il faut traiter un simple incident d'environnement ou revoir les 9,7 Go de plafonds mémoire cumulés du lot 0.

2. **Un invité au groupe d'une sortie privée doit-il pouvoir lire la sortie ?** Aujourd'hui `canAccess` ne couvre pas ce cas, et le groupe de discussion expose un lien vers une ressource qui renvoie 403 aux mêmes personnes. Trois arbitrages possibles : (a) élargir `canAccess` aux participants du groupe, (b) ne pas proposer le lien, (c) afficher une version réduite de la sortie. Bloque l'action 1.6 si la ligne de base confirme `visibility=PRIVATE`.

3. **Que doit devenir une sortie dont la date est passée ?** `/events/upcoming` la fait disparaître totalement d'Explorer alors que son groupe reste actif et que `GET /events/{id}` continue de répondre 200. Faut-il un onglet « passées », une transition de statut vers `COMPLETED`, ou le comportement actuel est-il voulu ? Bloque la décision sur 1.5 si c'est bien `startAt` qui exclut la sortie.

4. **Quel domaine canonique pour les liens de publication ?** `yeyamo.app` dans le Feed, `yeyamo.com` dans le détail, et le schéma `yeyamo://` déclaré mais inutilisé. Bloque l'action 3.7, et conditionne l'existence de liens profonds fonctionnels.

5. **Le rail des sorties doit-il montrer les 8 plus proches dans le temps ?** C'est le comportement actuel (`slice(0, 8)` sur un tri `startAt` croissant, sans filtre géographique) et il peut suffire. Mais le paramètre `region` est transmis à l'écran « Voir tout » alors que `/events/upcoming` ignore toute notion de région : un filtrage géographique est-il attendu côté serveur ?

6. **Modifier la légende : faut-il conserver un historique ?** L'action 3.4 lève la contrainte `DRAFT` sur une publication déjà distribuée dans les Feeds. Si la traçabilité des modifications est requise (modération, litiges), cela change le modèle de données et fait passer 3.4 de M à L.

7. **« Pas intéressé » : simple masquage ou signal de personnalisation ?** Un masquage par publication est de taille M dans interaction-service. S'il doit nourrir la personnalisation du Feed (moins de contenus similaires), cela touche recommendation-service et devient un chantier de taille L.
