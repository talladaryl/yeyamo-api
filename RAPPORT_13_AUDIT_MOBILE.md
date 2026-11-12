# RAPPORT_13 — Audit de la communication mobile ↔ backend (local)

> **Audit en lecture seule.** Aucun fichier modifié, créé (hors ce rapport), supprimé ni
> renommé. Aucune dépendance installée, aucun Expo lancé, aucun `git` en écriture. Les
> vérifications à l'exécution se limitent à des `GET` sur `http://localhost:8083`.
> Aucun secret n'est reproduit : pour les variables, seuls le nom, l'état et la *forme* de
> la valeur sont indiqués.
>
> **Verdict en une ligne** : l'architecture réseau du mobile est saine et bien conçue
> (auto-détection de l'hôte, rafraîchissement de jeton robuste, SecureStore), mais
> **deux valeurs du `.env` local la mettent hors service** — l'URL WebSocket pointe vers la
> **production** et l'URL d'API est une **IP figée** — et **13 services backend appelés par
> l'application ne sont pas démarrés** dans l'ensemble `mobile`.

---

## 1. État général de l'architecture

### 1.1 Les trois projets

| Projet | Rôle | Expo | React Native | React | Routeur | État réseau |
|---|---|---|---|---|---|---|
| `yeyamo-mobile-expo58/` | **cible de l'audit**, testé sur iPhone | `^58.0.19` | `0.88.0` | `19.3.0` | `expo-router ~58.0.26` | axios `^1.18.0`, TanStack Query `^5.101.0`, zustand `^5.0.14` |
| `yeyamo-mobile/` | comparaison | `~57.0.22` | `0.86.3` | `19.2.3` | `expo-router ~57.0.21` | identique en nature |
| `yeyamo-api/` | backend | — | — | — | — | Spring Cloud Gateway Server **MVC** (servlet) |

Stockage des jetons : `expo-secure-store` (Keychain iOS / Keystore Android) dans les deux
projets. Pas d'`AsyncStorage` pour les jetons.

### 1.2 Couche réseau du mobile (expo58)
- **Un seul client axios**, `src/services/api/client.ts:164-190`, `baseURL` =
  `ENV.API_BASE_URL + '/api/v1'` (ligne 29), timeout **15 000 ms** (ligne 166).
- En-têtes par défaut : `Accept: application/json`, `X-Requested-With: XMLHttpRequest`
  (lignes 167-170). `X-Correlation-ID` généré par requête (lignes 207-209).
  **Aucun en-tête de langue ni de pays** (cf. M-033).
- **263 appels d'API distincts** relevés dans 39 fichiers `*.api.ts`.
- Un seul client WebSocket, `src/services/socket/reverb.client.ts` : **STOMP sur WebSocket
  brut**, sous-protocoles `['v12.stomp','v11.stomp']`, `Authorization: Bearer` porté par la
  frame `CONNECT` (ligne 80), reconnexion exponentielle plafonnée à 8 tentatives
  (lignes 150-154).

### 1.3 Backend, tel qu'il tourne au moment de l'audit
- Gateway publiée sur l'hôte : `docker port` →
  **`8083/tcp -> 0.0.0.0:8083`** (et `[::]:8083`). Confirmé dans la configuration résolue.
- **73 routes** déclarées dans `cloud-conf-yeyamo/api-gateway.properties`
  (`routes[0]`…`routes[72]`), dont 31 routes `/docs/...` et une route WebSocket.
- **19 conteneurs longue durée** en marche, conformes à l'ensemble `mobile`.

---

## 2. Fonctionnement actuel de la communication

```
┌──────────────────────────┐
│  iPhone physique         │
│  Expo Go SDK 58          │
│                          │
│  src/config/env.ts       │
│   API_BASE_URL  ─────────┼──┐   http://<IP-LAN-du-PC>:8083        (M-002 : IP figée)
│   MESSAGING_WS_URL ──────┼──┼─► wss://api.yeyamo.com/ws/messaging (M-001 : PRODUCTION !)
│                          │  │
│  client.ts               │  │
│   baseURL = <above>/api/v1  │
│   timeout 15 s              │
└──────────────────────────┘  │
             │ Wi-Fi (même réseau)
             ▼                │
┌─────────────────────────────┴───────────────────────────────────────────┐
│  PC Windows — Docker Desktop (WSL2)                                     │
│                                                                         │
│   0.0.0.0:8083  ──►  api-gateway  (Spring Cloud Gateway Server MVC)     │
│                      ├─ CorrelationIdFilter      @Order HIGHEST         │
│                      ├─ RedisRateLimitFilter     @Order HIGHEST+10      │
│                      │    seau `auth` 300/min · seau `api` 1200/min     │
│                      ├─ SecurityHardeningFilter  (starter)              │
│                      ├─ SecurityConfig  (OAuth2 resource server, JWT)   │
│                      │    isPublicMobileRequest(...) → permitAll        │
│                      │    anyRequest() → authenticated                  │
│                      └─ routes[0..72] → lb://<service>  (Eureka)        │
│                                                                         │
│   Eureka : registry-service:8761                                        │
│   Config : config-server:8080  (spring.config.import=configserver:)     │
│                                                                         │
│   SERVICES DÉMARRÉS (19) : postgres · redis · kafka · config-server ·   │
│     registry · auth · user · country-config · api-gateway · media ·     │
│     place · catalog · content · interaction · feed · notification ·     │
│     messaging · event · culture                                         │
│                                                                         │
│   SERVICES ARRÊTÉS mais APPELÉS par le mobile (M-003) :                 │
│     discovery · booking · ticket · partner · campaign · commerce ·      │
│     ads-delivery · analytics · graph · recommendation ·                 │
│     moderation-trust · gamification · support                           │
└─────────────────────────────────────────────────────────────────────────┘
```

**Deux chemins distincts, et c'est le point clé :**
1. **HTTP** → toujours via la Gateway `:8083`, préfixe `/api/v1` ajouté par le client.
2. **WebSocket** → `ENV.MESSAGING_WS_URL`. Le défaut du code
   (`env.ts:16-21`) cible **`ws://<hôte>:8104/ws/messaging`**, c'est-à-dire
   `messaging-service` **en direct, sans passer par la Gateway** (le port 8104 est bien
   publié sur l'hôte). Mais le `.env` local **écrase** ce défaut par une URL de production.

---

## 3. Configuration du frontend (`yeyamo-mobile-expo58`)

### 3.1 Résolution de l'URL d'API — `src/config/env.ts`
```ts
 4  const metroHost = Constants.expoConfig?.hostUri?.replace(/^.*?:\/\//, '').split(':')[0];
 5  const localHost = metroHost || (Platform.OS === 'android' ? '10.0.2.2' : '127.0.0.1');
 7  function localUrl(configured, protocol, port, path = '') {
 8    if (configured && configured !== 'auto') return configured.replace(/\/$/, '');
11    return `${protocol}://${localHost}:${port}${path}`;
12  }
15  API_BASE_URL: localUrl(process.env.EXPO_PUBLIC_API_BASE_URL, 'http', 8083),
```
**Mécanisme remarquable et sous-utilisé** : si la variable vaut `auto` (ou est absente),
l'URL est reconstruite depuis `Constants.expoConfig.hostUri`, c'est-à-dire **l'adresse du
serveur Metro**, qui est précisément l'IP LAN du PC vue par l'iPhone. C'est exactement la
valeur qu'il faut, et elle suit automatiquement les changements de DHCP.
Repli si `hostUri` est indisponible : `127.0.0.1` (iOS) ou `10.0.2.2` (émulateur Android).

### 3.2 Variables d'environnement
Les 11 variables de `.env` sont **toutes définies** (aucune vide, aucune absente). Formes
constatées, sans divulguer les valeurs :

| Variable | État | Forme constatée | Lue dans |
|---|---|---|---|
| `EXPO_PUBLIC_API_BASE_URL` | définie | `http://` + **adresse IPv4 littérale** (1ᵉʳ octet 192) + `:8083`, sans chemin | `env.ts:15` |
| `EXPO_PUBLIC_MESSAGING_WS_URL` | définie | **`wss://api.yeyamo.com/ws/messaging`** — hôte de **production** | `env.ts:16-21` |
| `EXPO_PUBLIC_APP_ENV` | définie | `local` — **hors de l'union déclarée** (`development\|staging\|production`) | `env.ts:22-25` |
| `EXPO_PUBLIC_TURNSTILE_ENABLED` | définie | `false` (cohérent avec le backend local) | `env.ts:33` |
| `EXPO_PUBLIC_DEV_FORCE_CLEAN_SESSION` | définie | `false` | `env.ts:37` |
| `EXPO_PUBLIC_TURNSTILE_SITE_KEY` | définie | — | `env.ts:34` |
| `EXPO_PUBLIC_GOOGLE_MAPS_{ANDROID,IOS}_API_KEY` | définies | — | `env.ts:26-27`, `app.config.ts:33,41` |
| `EXPO_PUBLIC_GOOGLE_{WEB,IOS,ANDROID}_CLIENT_ID` | définies | — | `env.ts:28-30` |

`EXPO_PUBLIC_MICROSOFT_CLIENT_ID` / `_TENANT_ID` sont présentes dans les deux `.env*.example`
mais **absentes du `.env`** → `MICROSOFT_TENANT_ID` retombe sur `'common'` (`env.ts:32`).

Garde-fou de production, `env.ts:40-59` : si `APP_ENV === 'production'`, les deux URL
doivent être `https://api.yeyamo.com` et `wss://api.yeyamo.com/ws/messaging`, sinon
`throw`. Comme `APP_ENV` vaut `local`, **ce garde-fou ne s'exécute pas** — c'est pourquoi
l'URL WS de production passe inaperçue.

**Le préfixe `/api/v1` est ajouté par le client** (`client.ts:29`). La variable doit donc
contenir **l'origine seule**. La valeur actuelle est correcte sur ce point (aucun chemin) ;
y ajouter `/api/v1` provoquerait un double préfixe `/api/v1/api/v1/...`.

### 3.3 Client HTTP — `src/services/api/client.ts`
- Instance unique, `baseURL` `…/api/v1`, `timeout` 15 s (ligne 166). **15 s couvre les
  8,6 s du premier login à froid** mesurés dans RAPPORT_12 — marge réelle mais étroite.
- `transformRequest` personnalisé (lignes 176-189) qui préserve les `FormData` pour que
  React Native pose lui-même la frontière multipart.
- Jeton injecté seulement si la requête **n'est pas publique** (lignes 204-206). La liste
  `isPublicRequest` (lignes 119-134) évite qu'un jeton expiré fasse échouer en 401 un
  point d'entrée pourtant `permitAll` — raisonnement correct et documenté dans le code.

### 3.4 Intercepteurs
**401 → rafraîchissement** (lignes 233-268), avec quatre garde-fous :
1. `request._retry` : une seule tentative par requête.
2. `getRefreshPromise()` (lignes 302-312) : **une seule requête de refresh** partagée par
   toutes les requêtes concurrentes.
3. `refreshGeneration` (lignes 31-36, 280, 292) : invalide un refresh devenu obsolète.
4. `bearerFrom` + comparaison (lignes 245-250) : si une autre requête a déjà rafraîchi, on
   rejoue simplement avec le jeton frais.
Le refresh utilise `axios.post` **nu** (lignes 284-290), pas `apiClient` : pas de récursion
d'intercepteur. **Aucun risque de boucle infinie identifié.**

**Déconnexion** seulement si le refresh répond **401/403** (lignes 263-266) : une coupure
réseau pendant le refresh ne déconnecte plus l'utilisateur. Bon comportement.

**403 / 429 / 503 / erreurs réseau** : aucun traitement spécifique dans l'intercepteur ;
tout passe par `normalizeApiError` (lignes 274-277).

### 3.5 Lecture des 5 formats d'erreur — `src/services/api/errors.ts`

| Format backend | Champs lus par le mobile | Verdict |
|---|---|---|
| `FallbackController` `{code, reason, message, service, timestamp, correlationId}` | `code`, `message`, `correlationId` | ⚠️ **`reason` ignoré** (M-011) |
| `RedisRateLimitFilter` `{code, message}` | `code`, `message` | ✅ |
| `SecurityHardeningFilter` `{timestamp, status, code, message, correlationId, errors}` | tous ; `errors` via `fields()` **mais seulement si status 400/422** (ligne 54) | ⚠️ partiel |
| `InternalServiceTokenFilter` | selon sa forme ; `code`/`message` couverts | ✅ probable |
| `ProblemDetail` RFC 7807 | `title` → `code` (ligne 38), `detail` → `message` (ligne 40) | ✅ |

- **429 `LOGIN_TEMPORARILY_LOCKED`** : `code` est bien capté, et le message affiché est
  celui du backend (« Trop de tentatives. Reessayez plus tard. »), donc compréhensible.
  L'en-tête `Retry-After` posé par `RedisRateLimitFilter` n'est **pas** lu.
- **503 + `X-Gateway-Fallback-Reason`** : **l'en-tête n'est jamais lu** — `errors.ts:39` ne
  lit que `x-correlation-id`. Toutes les causes de repli (`UPSTREAM_ERROR`,
  `UPSTREAM_READ_TIMEOUT`, `TIME_LIMITER_TIMEOUT`, circuit ouvert…) sont donc
  indiscernables côté application (M-011).
- **Régression par rapport au SDK 57** : expo58 a supprimé les messages par défaut 502,
  503, 504 et les codes `SERVICE_UNAVAILABLE` / `TIME_LIMITER_TIMEOUT` (M-010).

### 3.6 Stockage des jetons — `src/services/storage/secure-store.ts`
`SecureStore.setItemAsync` / `getItemAsync` / `deleteItemAsync`. Clés : `AUTH_TOKEN`,
`REFRESH_TOKEN`, `USER_ID`, `AUTH_USER`, `SESSION_MODE`, `EXPO_PUSH_TOKEN`
(+ `PARTNER_REGISTRATION_DRAFT`, propre à expo58). `clearAuthSession()` purge les six clés
de session. ✅ Pas de jeton en clair dans `AsyncStorage`.

### 3.7 Contraintes iOS / Android — `app.json`
`ios.infoPlist` (lignes 14-20) contient uniquement les descriptions de localisation,
caméra, micro, photos et `ITSAppUsesNonExemptEncryption`.
**Absents : `NSAppTransportSecurity`, `NSAllowsLocalNetworking`,
`NSLocalNetworkUsageDescription`.** `android` (lignes 22-39) : aucun
`usesCleartextTraffic`, pas de `expo-build-properties`.

Conséquences :
- **Expo Go SDK 58 (situation actuelle)** : c'est l'`Info.plist` **d'Expo Go** qui
  s'applique, pas celui du projet. Expo Go embarque les exceptions ATS de développement et
  déclare l'usage du réseau local ; `http://<IP-LAN>:8083` **devrait** donc fonctionner,
  après acceptation de l'invite iOS « autoriser l'accès au réseau local ». **À VÉRIFIER**
  sur l'appareil (§10).
- **Futur build de développement ou de production** : l'`Info.plist` du projet s'applique.
  Sans exception ATS, **tout `http://` vers une IP LAN sera bloqué**, et sans
  `NSLocalNetworkUsageDescription` l'accès au réseau local est refusé sans invite. **C'est
  une impasse connue dès maintenant** (M-004).
- **Android** : Expo Go autorise le trafic en clair. Pour un build, le défaut dépend du
  profil ; `usesCleartextTraffic` n'étant pas déclaré, à traiter explicitement (PROBABLE).

### 3.8 Appels non HTTP et tiers
- **WebSocket/STOMP** : `reverb.client.ts` (cf. 1.2). Jeton sur la frame `CONNECT`, ce qui
  correspond au commentaire de `SecurityConfig` (« JWT authentication is enforced by
  messaging-service on the STOMP CONNECT frame »).
- **Push Expo** : `push.service.ts:77` `getExpoPushTokenAsync({projectId})` puis
  `notifications.api.ts:156` `POST /notifications/devices/push-token`,
  désinscription `DELETE /notifications/devices/push-token/{deviceId}`.
- **Tiers appelés directement** : Google Maps (clés par plateforme), Cloudflare Turnstile
  (`challenges.cloudflare.com`, désactivé en local), Google Calendar (lien de partage),
  Facebook sharer, et des images de démonstration `images.unsplash.com`, `i.pravatar.cc`,
  `via.placeholder.com` (M-034). **Aucun accès direct à Cloudflare R2, aucun Supabase.**
- **Aucune URL d'API codée en dur** dans `src/` : la recherche de `localhost`,
  `127.0.0.1`, `10.0.2.2`, `192.168.`, `172.*`, `:8083`, `:8104`, `api.yeyamo.com` ne
  remonte que `env.ts:5` (replis documentés) et `env.ts:57-58` (garde-fou de production).
  **C'est un point fort du projet.**

### 3.9 Parcours d'inscription
`src/app/(auth)/` : `account-type` → `register` → `verify-code` → `login`
(+ `register-partner`, `register-partner-multistep`, `forgot-password`, `reset-password`).

Ordre des appels, `register.tsx` :
1. `GET /countries/available` (`country.api.ts:16`), avec **repli** sur `GET /countries`
   filtré sur `LIVE|BETA` si l'endpoint `/available` est interprété comme un code pays par
   une version ancienne (`country.hooks.ts:31-41`) — robustesse appréciable.
2. `GET /countries/{code}/configuration` **et** `GET /countries/{code}/features` en
   parallèle (`country.hooks.ts:53`), avec repli sur `GET /countries/{code}`.
3. Filtrage : un pays est désactivé si `status === 'DISABLED' || !registrationEnabled`
   (`register.tsx:172`), et la soumission est bloquée si
   `!features.registrationEnabled || status === 'DISABLED'` (`register.tsx:95`).
   → **À l'exécution, seul `CM` est `LIVE` avec `registrationEnabled: true`**, et
   `GET /countries/available` ne renvoie effectivement que `CM`. Cohérent.
4. Téléphone : `callingCode + phone` en retirant les zéros de tête (`register.tsx:99`).
   `callingCode` vient de `phoneCountryCode` (`country.mappers.ts:67`), qui vaut
   **`'+237'`** pour CM — le `+` est donc présent et le format **E.164 attendu par le
   backend est respecté**. ✅
5. `POST /auth/register` (`auth.api.ts:21-33`) puis redirection vers `verify-code`.

Mot de passe : `registerSchema` impose `min(12)` (`src/utils/validation.ts:21`), le backend
`@Size(min = 12)` → **aligné** ✅. Login : `min(8)` des deux côtés ✅.

---

## 4. Configuration du backend utile au mobile

### 4.1 Port et exposition
`api-gateway` → **`0.0.0.0:8083`**. Tous les services ont aussi un port hôte publié
(auth 8082, user 8086, country-config 8117, place 8084, event 8085, catalog 8088,
content 8090, interaction 8091, feed 8092, media 8101, **messaging 8104**,
notification 8094, culture 8115, registry 8761, config 8080). Le mobile n'utilise en direct
que **8104** (WebSocket).

### 4.2 Routes de la Gateway utiles au mobile

| Route | `routes[n]` | `order` | Service | Démarré ? |
|---|---|---|---|---|
| `/api/v1/auth/**` | 0 | — | auth-service | ✅ |
| `/api/v1/places/*/events` | 1 | — | event-service | ✅ (mais masquée, P-040) |
| `/api/v1/events/**`, `/api/v1/events` | 2 | −100 | event-service | ✅ |
| `/api/v1/places/**`, `/regions`, `/cities/**`, `/categories`, `/place-suggestions` | 3 | −100 | place-service | ✅ |
| `/api/v1/analytics/**` | 5 | — | analytics-service | ❌ |
| `/api/v1/users/**` | 6 | — | user-service | ✅ |
| `/api/v1/partners/**` | 7 | −100 | partner-service | ❌ |
| `/api/v1/catalog/**`, `/api/v1/collections/**` | 8 | — | catalog-service | ✅ |
| `/api/v1/posts/**`, `/api/v1/stories/**` | 10 | — | content-service | ✅ |
| `/api/v1/interactions/**`, `/reviews/**`, `/saves/**` | 11 | −100 | interaction-service | ✅ |
| `/api/v1/feed/**`, `/api/v1/public/feed` | 12 | — | feed-service | ✅ |
| `/api/v1/discovery/**`, `/api/v1/maps/**` | 13 | −100 | discovery-service | ❌ |
| `/api/v1/recommendations/**`, `/api/v1/explore/**` | 14 | — | recommendation-service | ❌ |
| `/api/v1/me/xp\|badges\|passport\|streaks\|rewards/**` | 15 | −100 | gamification-service | ❌ |
| `/api/v1/moderation/**`, `/trust/**` | 18 | — | moderation-trust-service | ❌ |
| `/api/v1/media/**` | 19 | — | media-service | ✅ |
| `/api/v1/notifications/**` | 20 | −100 | notification-service | ✅ |
| `/api/v1/bookings/**`, `/api/v1/activities/**` | 21 | — | booking-service | ❌ |
| `/api/v1/messaging/**` | 23 | — | messaging-service | ✅ |
| `/api/v1/tickets/**`, `/partners/*/tickets/**` | 24 | −200 | ticket-service | ❌ |
| `/api/v1/campaigns/**` | 25 | −100 | campaign-service | ❌ |
| `/api/v1/ads/**` | 26 | — | ads-delivery-service | ❌ |
| `/api/v1/culture/**` | 30 | −120 | culture-service | ✅ |
| `/api/v1/culture-graph/**` | 31 | −120 | graph-service | ❌ (profil `advanced`) |
| `/api/v1/artworks/**` | 32 | −130 | catalog-service | ✅ |
| `/api/v1/artisans/*/artworks` | 33 | −140 | catalog-service | ✅ |
| `/api/v1/artisans/**`, `/artisan-specialties/**`, `/partners/me/artisan-profile` | 34 | −130 | partner-service | ❌ |
| `/api/v1/artwork-orders/**`, `/artisan/orders/**` | 35 | −130 | commerce-service | ❌ |
| `/api/v1/artwork-offers/**` | 36 | −130 | commerce-service | ❌ |
| `/api/v1/languages/**` | 37 | −130 | culture-service | ✅ (sans contrôleur, P-030) |
| `/api/v1/traditions/**` | 38 | −130 | culture-service | ✅ (sans contrôleur, P-031) |
| `/api/v1/countries/**` | 39 | −150 | country-config-service | ✅ |
| `/api/v1/cities/*/localities` | 40 | −160 | country-config-service | ✅ |
| **`/ws/messaging`** | **72** | — | **`lb:ws://messaging-service`** | ✅ (mais 401, M-012) |

### 4.3 Sécurité à la Gateway — `api-gateway/.../config/SecurityConfig.java`
Ordre des règles (lignes 52-64) : `/actuator/health/**`, `/actuator/info`, `/fallback/**`
permitAll → `/openapi|mobile-api|docs|v3/api-docs|swagger-ui` réservés
ADMIN/SUPER_ADMIN/SUPPORT → **`isPublicMobileRequest` permitAll** →
`/api/v1/admin/campaigns/**` **simplement `.authenticated()`** (P-064) →
`/api/v1/analytics/artisans/me` `hasRole('PARTNER')` → `/api/v1/admin/platform-users/**`
ADMIN/SUPER_ADMIN/SUPPORT → `/api/v1/admin/**` + `/api/v1/analytics/**`
ADMIN/SUPER_ADMIN/MODERATOR → **`anyRequest().authenticated()`**.

`PUBLIC_AUTH_PATHS` (lignes 34-43) : `register`, `login`, `refresh`, `oauth/google`,
`oauth/apple`, `email/verification/request`, `email/verification/confirm`,
`password/forgot`, `password/reset`.
**`oauth/microsoft` en est absent** alors que le mobile le déclare public (M-015).

`isPublicMobileRequest` (lignes 71-...) ouvre en **GET seulement** :
`/api/v1/(places|regions|cities|districts|categories|events|media)(/.*)?`,
`/api/v1/reviews(/.*)?`, `/api/v1/countries(/.*)?`,
`/api/v1/(administrative-areas|localities)(/.*)?`,
`/api/v1/catalog/(assets|regions|cities|categories)(/.*)?`,
`/api/v1/posts/(hashtags|catalog)/.*`, `/api/v1/interactions/posts/.*`,
`/api/v1/posts/<uuid>`, `/api/v1/users(/<uuid>)?`, `/api/v1/partners(/<uuid>)?`,
`/api/v1/culture(/.*)?`, `/api/v1/culture-graph(/.*)?`, `/api/v1/artworks(/.*)?`,
`/api/v1/artisans(/.*)?`, `/api/v1/artisan-specialties(/.*)?`,
`/api/v1/artwork-offers/.+`, `/api/v1/public/feed`, `/api/v1/public/search`,
`/api/v1/users/social/<uuid>/stats`, et `GET /ws/messaging`.
**`/api/v1/events/me` est explicitement exclu** (retourne `false`) → authentifié.
`/api/v1/users/me` n'est pas couvert (« me » n'est pas un UUID) → authentifié. ✅

### 4.4 Limites de débit en vigueur (RAPPORT_12)
Deux limiteurs sur la Gateway : `RedisRateLimitFilter` (seau `auth` **300/min**, seau `api`
**1200/min**) et `SecurityHardeningFilter` (auth **300/min**, rafale **50**). Plus le
verrou métier `LoginAttemptService` côté auth-service (**100 tentatives, verrou 1 min** en
local). Les en-têtes `X-RateLimit-Limit` / `X-RateLimit-Remaining` sont émis mais **non
lus** par le mobile.

### 4.5 URL absolues renvoyées par le backend
- **En-tête `Link` déprécié** : `GET /api/v1/places` renvoie `Deprecation: true` et un
  `Link: <http://catalog-service:8088/...>`. **`catalog-service` est un nom DNS interne au
  réseau Docker, injoignable depuis l'iPhone.** Le mobile ne suit pas cet en-tête (aucune
  lecture de `Link` dans `src/`), donc sans conséquence **aujourd'hui** — mais tout code
  futur qui le suivrait échouerait (M-021).
- **Médias** : stockage local actif (`MEDIA_STORAGE_LOCAL_ENABLED=true`, `R2_ENABLED=false`,
  valeurs R2 factices `local-dev-*`). Si une réponse média contient une URL absolue
  construite sur `R2_PUBLIC_BASE_URL` factice, elle sera injoignable depuis le téléphone.
  **À VÉRIFIER** avec un média réellement téléversé (§10) : aucun média n'existe dans la
  base locale (`/media/batch?ids=...` → `404 MEDIA_NOT_FOUND`), l'audit n'a donc pas pu
  observer la forme produite.
- `WWW-Authenticate` révèle aussi des adresses internes :
  `resource_metadata="http://172.18.0.13:8088/..."` sur un 401 de catalog-service.
  Informatif seulement, non exploité par le mobile.

### 4.6 CORS
`SecurityConfig:50` active CORS via `corsConfigurationSource`, et
`security.cors.allowed-origins=${CORS_ALLOWED_ORIGINS:}`. **Sans objet pour une application
native** : axios sous React Native n'envoie pas d'en-tête `Origin` et aucun navigateur
n'applique la politique. Aucun appel du mobile ne positionne `Origin` (vérifié : aucune
occurrence dans `src/`). Le seul composant qui s'exécute dans un contexte web est
`TurnstileWidget` / `TurnstileChallenge` (WebView vers `challenges.cloudflare.com`), hors
périmètre de la Gateway. À noter tout de même : `SecurityHardeningFilter` rejette en **403
`ORIGIN_NOT_ALLOWED`** un `Origin` non autorisé ; un futur client web devra donc
renseigner `CORS_ALLOWED_ORIGINS`.

---

## 5. Matrice de correspondance des API

**263 appels distincts** ont été relevés dans 39 fichiers `*.api.ts`. La matrice ci-dessous
couvre **le chemin critique mobile et tous les cas problématiques**. Codes relevés à
l'exécution le 11/11 via `http://localhost:8083`, **sans jeton** (sauf mention).
`401*` = refus par la **Gateway** ; `401†` = refus par le **service cible** (distingué via
l'hôte de `WWW-Authenticate: resource_metadata`).

| Écran / service mobile | Méth. | URL appelée (fichier:ligne) | Route | Service | Public/auth | Démarré | Code obtenu | Statut | Anomalie |
|---|---|---|---|---|---|---|---|---|---|
| Pays — liste | GET | `/countries` `country.api.ts:15` | 39 | country-config | public | ✅ | **200** (30 pays) | OK | — |
| Pays — disponibles | GET | `/countries/available` `country.api.ts:16` | 39 | country-config | public | ✅ | **200** (CM seul) | OK | — |
| Pays — détail | GET | `/countries/{code}` `:17` | 39 | country-config | public | ✅ | **200** | OK | — |
| Pays — configuration | GET | `/countries/{code}/configuration` `:18` | 39 | country-config | public | ✅ | **200** | OK | — |
| Pays — features | GET | `/countries/{code}/features` `:19` | 39 | country-config | public | ✅ | **200** `registrationEnabled:true` | OK | — |
| Pays — langues/devises/fuseaux | GET | `/countries/{code}/{languages,currencies,timezones}` `:20-22` | 39 | country-config | public | ✅ | **200** | OK | — |
| Pays — zones/villes | GET | `/countries/{code}/{administrative-areas,cities}` `:23-24` | 39 | country-config | public | ✅ | **200** | OK | — |
| Pays — localités | GET | `/cities/{id}/localities` `:25` | 40 | country-config | public | ✅ | non sondé | À VÉRIFIER | — |
| Inscription | POST | `/auth/register` `auth.api.ts:21` | 0 | auth | public | ✅ | non testé (règle 2) | À VÉRIFIER | — |
| Connexion | POST | `/auth/login` `auth.api.ts:14` | 0 | auth | public | ✅ | **401** (compte inexistant) | OK | — |
| Rafraîchissement | POST | `/auth/refresh` `auth.api.ts:39` | 0 | auth | public | ✅ | non testé | À VÉRIFIER | — |
| OAuth Google | POST | `/auth/oauth/google` `auth.api.ts:68` | 0 | auth | public | ✅ | non testé | OK | — |
| OAuth générique | POST | `/auth/oauth/{provider}` `auth.api.ts:62` | 0 | auth | public **sauf microsoft** | ✅ | non testé | **ÉCART** | **M-015** |
| Profil courant | GET | `/auth/me` `auth.api.ts:37` | 0 | auth | auth | ✅ | **401\*** | OK | — |
| Utilisateur courant | GET | `/users/me` `country.api.ts:26` | 6 | user | auth | ✅ | **401\*** | OK | — |
| Feed privé | GET | `/feed` `feed.api.ts:221` | 12 | feed | auth | ✅ | **401\*** | OK | — |
| Feed public | GET | `/public/feed` | 12 | feed | public | ✅ | **200** `{page,size,hasNext,items}` | OK | **M-019** (forme) |
| Feed sponsorisé | GET | `/feed/sponsored` `sponsored-feed.api.ts:4` | 12 | feed | auth | ✅ | **401\*** | OK | — |
| Résumés d'interactions | GET | `/interactions/posts/{id}/summary` `feed.api.ts:243` | 11 | interaction | public | ✅ | **200** | OK | — |
| Lieux — liste dépréciée | GET | `/places` | 3 | place | public | ✅ | **200** + `Deprecation: true`, forme Spring `{content,…}` | OK | **M-019**, **M-021** |
| **Lieux — parcours sans GPS** | GET | `/discovery/search` `places.api.ts:198` | 13 | **discovery** | **auth** | **❌** | **401\*** | **CASSÉ** | **M-003a** |
| Lieux — proximité | GET | `/places/nearby?lat&lng` `places.api.ts:190` | 3 | place | public | ✅ | **200** `[]` | OK | — |
| Lieux — détail | GET | `/places/{id}` `places.api.ts:219` | 3 | place | public | ✅ | non sondé | OK | — |
| Lieux — mes lieux | GET | `/places/me` `places.api.ts:154` | 3 | place | auth | ✅ | **401\*** | OK | — |
| Lieux — régions | GET | `/regions` `places.api.ts:152` | 3 | place | public | ✅ | **200** `[]` **vide** | ÉCART | **M-032** |
| Lieux — catégories | GET | `/categories` `places.api.ts:151` | 3 | place | public | ✅ | **200** (données) | OK | — |
| Lieux — villes par région | GET | `/cities/region/{id}` `places.api.ts:153` | 3 | place | public | ✅ | **200** `[]` | OK | — |
| Suggestions de lieu | GET | `/place-suggestions/me` `places.api.ts:179` | 3 | place | auth | ✅ | **401\*** | OK | — |
| Événements — à venir | GET | `/events/upcoming` `events.api.ts:118` | 2 | event | public | ✅ | **200** `[]` | OK | — |
| Événements — liste brute | GET | `/events` *(non appelé par le mobile)* | 2 | event | public | ✅ | **400** `placeId` requis | — | P-?? |
| Événements — par lieu | GET | `/events?placeId={id}` | 2 | event | public | ✅ | **200** `[]` | OK | — |
| Événements — les miens | GET | `/events/me` `events.api.ts:128` | 2 | event | **auth (exclu explicitement)** | ✅ | **401\*** | OK | — |
| Messagerie — conversations | GET | `/messaging/conversations` `chat.api.ts:186` | 23 | messaging | auth | ✅ | **401\*** | OK | ✅ chemin correct (P-053 évité) |
| Messagerie — messages | GET | `/messaging/conversations/{id}/messages` `chat.api.ts:207` | 23 | messaging | auth | ✅ | **401\*** | OK | — |
| **Messagerie — WebSocket** | WS | `ENV.MESSAGING_WS_URL` `reverb.client.ts:71` | 72 | messaging | public (code) | ✅ | **401\*** sur `/ws/messaging` | **CASSÉ** | **M-001**, **M-012** |
| Notifications | GET | `/notifications` `notifications.api.ts:107` | 20 | notification | auth | ✅ | **401\*** | OK | — |
| Jeton push | POST | `/notifications/devices/push-token` `notifications.api.ts:156` | 20 | notification | auth | ✅ | non testé | À VÉRIFIER | — |
| Médias — lot | GET | `/media/batch?ids=` `media.api.ts:56` | 19 | media | public | ✅ | **404 MEDIA_NOT_FOUND** (base vide) | OK | — |
| Médias — détail | GET | `/media/{id}` `media.api.ts:47` | 19 | media | public | ✅ | non sondé | OK | **M-022** (URL absolue) |
| Culture — contenus | GET | `/culture/contents` `culture.api.ts:11` | 30 | culture | public | ✅ | **200** | OK | — |
| Culture — mot du jour | GET | `/culture/daily-word` `culture.api.ts:16` | 30 | culture | public | ✅ | **400** sans `countryCode` ; **404 DAILY_WORD_NOT_CONFIGURED** avec | ÉCART | **M-017** |
| Culture — catégories/langues | GET | `/culture/{categories,languages}` `:19-20` | 30 | culture | public | ✅ | **200** | OK | — |
| **Culture — graphe** | GET | `/culture-graph/discover` `culture.api.ts:63` | 31 | **graph** | public | **❌** | **503** `UPSTREAM_ERROR` | **CASSÉ** | **M-003b** |
| Œuvres | GET | `/artworks` `artworks.api.ts:9` | 32 | catalog | public | ✅ | **200** | OK | — |
| **Artisans** | GET | `/artisans` `artisans.api.ts:10` | 34 | **partner** | public | **❌** | **503** `UPSTREAM_ERROR` | **CASSÉ** | **M-003c** |
| **Spécialités d'artisan** | GET | `/artisan-specialties` `artisans.api.ts:12` | 34 | **partner** | public | **❌** | **503** `UPSTREAM_ERROR` | **CASSÉ** | **M-003c** |
| **Profil artisan partenaire** | GET | `/partners/me/artisan-profile` `artisans.api.ts:13` | 34 | **partner** | auth | **❌** | **401\*** | **CASSÉ** | **M-003c** |
| Catalogue — collections | GET | `/collections` `collections.api.ts` | 8 | catalog | auth | ✅ | **401\*** | OK | — |
| Catalogue — assets | GET | `/catalog/assets` | 8 | catalog | **public à la Gateway** | ✅ | **401†** *(refus par catalog-service)* | **ÉCART** | **M-014** |
| Catalogue — catégories | GET | `/catalog/categories` | 8 | catalog | public | ✅ | **200** | OK | — |
| Publications | GET | `/posts/{uuid}` `feed.api.ts:293` | 10 | content | public | ✅ | non sondé | OK | — |
| Publications — liste | GET | `/posts` | 10 | content | auth | ✅ | **401\*** | OK | — |
| Stories | GET | `/stories` `story.api.ts:93` | 10 | content | auth | ✅ | **401\*** | OK | — |
| Avis | GET | `/reviews/{type}/{id}` `reviews.api.ts:32` | 11 | interaction | public | ✅ | non sondé | OK | — |
| Avis — éligibilité | GET | `/reviews/eligibility` `reviews.api.ts:36` | 11 | interaction | public | ✅ | **400** `targetType` requis | OK (param) | — |
| Sauvegardes | GET | `/saves` `profile.api.ts:158` | 11 | interaction | auth | ✅ | **401\*** | OK | — |
| Social | GET | `/users/social/*` `social.api.ts:105-216` | 6 | user | auth (sauf `/stats`) | ✅ | **401\*** ; `/stats` → **404** | OK | — |
| **Réservations** | GET | `/bookings/me` `profile.api.ts:233` | 21 | **booking** | auth | **❌** | **401\*** | **CASSÉ** | **M-003d** |
| **Activités** | GET | `/activities` `places.api.ts:238` | 21 | **booking** | **auth** | **❌** | **401\*** | **CASSÉ** | **M-003d** |
| **Billets** | GET | `/tickets/my-tickets` `ticketing.api.ts:205` | 24 | **ticket** | auth | **❌** | **401\*** | **CASSÉ** | **M-003e** |
| **Campagnes** | GET | `/campaigns` `campaigns.api.ts:145` | 25 | **campaign** | auth | **❌** | **401\*** | **CASSÉ** | **M-003f** |
| **Commandes d'œuvres** | GET | `/artwork-orders/me` `artwork-orders.api.ts:5` | 35 | **commerce** | auth | **❌** | **401\*** | **CASSÉ** | **M-003g** |
| **Publicités** | POST | `/ads/impressions` `ads.api.ts:10` | 26 | **ads-delivery** | auth | **❌** | non testé | **CASSÉ** | **M-003h** |
| **Analytique** | GET | `/analytics/partners/{id}/campaigns/{id}` `campaigns.api.ts:235` | 5 | **analytics** | ADMIN/MOD | **❌** | **401\*** | **CASSÉ** | **M-003i** |
| **Modération** | GET | `/moderation` `moderation.api.ts` | 18 | **moderation-trust** | auth | **❌** | **401\*** | **CASSÉ** | **M-003j** |
| **Recommandations** | GET | `/recommendations` `recommendations.api.ts` | 14 | **recommendation** | auth | **❌** | **401\*** | **CASSÉ** | **M-003k** |
| **Explorer** | GET | `/explore` *(cf. P-032)* | 14 | **recommendation** | auth | **❌** | **401\*** | **CASSÉ** | **M-003k** |
| **Passeport / badges** | GET | `/me/passport`, `/me/badges` `passport.api.ts`, `badges.api.ts` | 15 | **gamification** | auth | **❌** | **401\*** | **CASSÉ** | **M-003l** |
| **Cartes** | GET | `/maps/*` `maps.api.ts` | 13 | **discovery** | auth | **❌** | **401\*** | **CASSÉ** | **M-003a** |
| Découverte — tendances | GET | `/discovery/trending` `discovery.api.ts:5` | 13 | **discovery** | auth | **❌** | **401\*** | **CASSÉ** | **M-003a** |
| Langues (hors culture) | GET | `/languages` *(non appelé)* | 37 | culture | auth | ✅ | **401\*** | — | P-030 |
| Traditions | GET | `/traditions` *(non appelé)* | 38 | culture | auth | ✅ | **401\*** | — | P-031 |
| Recherche publique | GET | `/public/search` *(non appelé)* | — | — | public | — | **404** | — | P-050 |

---

## 6. Anomalies

### 6.1 Critiques

**M-001 — L'URL WebSocket locale pointe vers la PRODUCTION.** · **AVÉRÉ**
`yeyamo-mobile-expo58/.env` → `EXPO_PUBLIC_MESSAGING_WS_URL` = `wss://api.yeyamo.com/ws/messaging`.
Lue en `src/config/env.ts:16-21`, consommée en `src/services/socket/reverb.client.ts:71`.
*Cause* : la valeur de production a été laissée dans le `.env` local. Le défaut du code
(`ws://<hôte Metro>:8104/ws/messaging`) ne s'applique que si la variable vaut `auto` ou est
absente ; et le garde-fou `env.ts:40-43` qui aurait détecté l'incohérence ne s'exécute que
si `APP_ENV === 'production'` — or il vaut `local` (M-013).
*Conséquence utilisateur* : la messagerie temps réel **ne fonctionne jamais** en local ; la
connexion part vers Internet au lieu du PC. Et une application de développement **contacte
la production** : si l'hôte répond, des jetons locaux y sont présentés, et un
développeur peut croire tester en local tout en lisant/écrivant ailleurs.
*Gravité* : fonctionnelle **et** de sécurité.

**M-002 — L'URL d'API est une adresse IP figée.** · **AVÉRÉ**
`.env` → `EXPO_PUBLIC_API_BASE_URL` = `http://<IPv4 littérale 192.x.x.x>:8083`.
*Cause* : valeur saisie à la main alors que `env.ts:4-12` sait reconstruire l'URL depuis
`Constants.expoConfig.hostUri` quand la variable vaut `auto`.
*Conséquence utilisateur* : à chaque changement d'IP du PC (bail DHCP, changement de
réseau, VPN, partage de connexion), **toute l'application tombe en erreur réseau** sans
message explicite, et il faut éditer le `.env` puis relancer Metro. C'est la panne la plus
probable au quotidien.
*Correctif recommandé* : `EXPO_PUBLIC_API_BASE_URL=auto` (§7).

**M-003 — Treize services appelés par l'application ne sont pas démarrés.** · **AVÉRÉ**
L'ensemble `mobile` démarre 19 conteneurs ; le mobile appelle en plus :

| Sous-ID | Service arrêté | Routes | Écrans mobiles touchés | Code mesuré |
|---|---|---|---|---|
| M-003a | **discovery** | 13 | **Lieux (parcours sans GPS)**, Cartes, Tendances, Explorer | 401\* |
| M-003b | **graph** (`advanced`) | 31 | Culture — exploration du graphe | **503** |
| M-003c | **partner** | 7, 34 | Artisans, Spécialités, Profil partenaire, Tableau de bord | **503** / 401\* |
| M-003d | **booking** | 21 | Réservations, Activités, Expériences | 401\* |
| M-003e | **ticket** | 24 | Billetterie, Mes billets, Scan | 401\* |
| M-003f | **campaign** | 25 | Campagnes partenaire | 401\* |
| M-003g | **commerce** | 35, 36 | Commandes et offres d'œuvres | 401\* |
| M-003h | **ads-delivery** | 26 | Impressions / clics publicitaires | — |
| M-003i | **analytics** | 5 | Statistiques partenaire | 401\* |
| M-003j | **moderation-trust** | 18 | Signalements | 401\* |
| M-003k | **recommendation** | 14 | Recommandations, Explorer | 401\* |
| M-003l | **gamification** | 15 | Passeport, Badges, XP, Séries | 401\* |
| M-003m | support | 29 | (non appelé par le mobile) | — |

*Le cas le plus grave est M-003a* : `places.api.ts:198` utilise `/discovery/search` comme
**chemin par défaut de la liste des lieux dès que l'utilisateur ne fournit pas de
coordonnées**. L'écran Lieux, central dans l'application, est donc inutilisable sans GPS,
et le code obtenu est **401** (la Gateway exige un jeton) et non 503 — donc même avec
`discovery-service` démarré, un visiteur non connecté serait refusé.
*Conséquence utilisateur* : écrans vides ou en erreur, sans indication qu'il s'agit d'un
service non démarré (M-011 aggrave le diagnostic).

**M-004 — Aucune exception ATS / réseau local déclarée pour iOS.** · **AVÉRÉ (absence)**, impact **À VÉRIFIER**
`yeyamo-mobile-expo58/app.json:14-20` : `ios.infoPlist` ne contient ni
`NSAppTransportSecurity`, ni `NSAllowsLocalNetworking`, ni `NSLocalNetworkUsageDescription`.
`app.json:22-39` : Android sans `usesCleartextTraffic`.
*Cause* : configuration jamais préparée pour un accès HTTP en clair vers une IP privée.
*Conséquence* : **avec Expo Go SDK 58, aucune conséquence attendue** (c'est l'`Info.plist`
d'Expo Go qui s'applique, et il autorise le développement), mais il faut accepter l'invite
iOS « réseau local ». **Dès le premier build de développement ou de production,
`http://<IP-LAN>:8083` sera bloqué par ATS** et l'accès au réseau local refusé sans invite.
Il faut donc traiter ce point avant tout build (§7).

### 6.2 Importantes

**M-010 — Régression de la gestion des 5xx par rapport au SDK 57.** · **AVÉRÉ**
`yeyamo-mobile-expo58/src/services/api/errors.ts` ne contient **plus** :
`defaults[502]`, `defaults[503]`, `defaults[504]` ; `serverMessages.SERVICE_UNAVAILABLE`,
`serverMessages.TIME_LIMITER_TIMEOUT` ; le repli `?? defaults[status]` sur la branche ≥ 500
(ligne 48 contre `yeyamo-mobile/.../errors.ts:53`) ; et l'inférence
`code ?? (status === 503 ? 'SERVICE_UNAVAILABLE' : undefined)` (ligne 52 contre 57).
*Conséquence* : un 503 dont le corps est absent ou illisible affiche « Une erreur serveur
est survenue », alors que le SDK 57 affichait « Le service est temporairement
indisponible ». Et l'application ne peut plus reconnaître `SERVICE_UNAVAILABLE` par code.
Avec les 13 services arrêtés (M-003), c'est **le cas le plus fréquent en local**.

**M-011 — `X-Gateway-Fallback-Reason` et le champ `reason` ne sont jamais lus.** · **AVÉRÉ**
`errors.ts:39` ne lit que l'en-tête `x-correlation-id`. Le champ `reason` du corps de
`FallbackController` n'est lu nulle part (`grep` sans résultat dans `src/`).
*Conséquence* : la Gateway renvoie **503 pour toutes** les causes de repli, et la cause
précise (`UPSTREAM_ERROR`, `UPSTREAM_READ_TIMEOUT`, `TIME_LIMITER_TIMEOUT`, circuit
ouvert…) est disponible mais ignorée. Diagnostic impossible depuis l'application, et aucun
message différencié (« service éteint » contre « serveur trop lent »).

**M-012 — `GET /ws/messaging` renvoie 401 alors que le code l'autorise.** · 401 **AVÉRÉ**, cause **À VÉRIFIER**
`SecurityConfig.isPublicMobileRequest` contient explicitement
`if ("GET".equals(method) && "/ws/messaging".equals(path)) return true;`.
Mesure : `GET http://localhost:8083/ws/messaging` → **401**, avec
`WWW-Authenticate: Bearer resource_metadata="http://localhost:8083/..."` → le refus vient
bien de **la Gateway**. Reproduit **avec** les en-têtes `Connection: Upgrade`,
`Upgrade: websocket`, `Sec-WebSocket-Version`, `Sec-WebSocket-Key`.
Le prédicat fonctionne par ailleurs (`/api/v1/public/feed` → 200 ;
`/api/v1/users/social/<uuid>/stats` → 404, donc autorisé puis traité par user-service), et
la source est antérieure (12/09) à la construction de l'image (10/11), donc compilée.
*Cause non établie* — nécessite d'activer les traces de `AuthorizationFilter`.
*Conséquence* : cumulée à P-035 (`lb:ws://` sur une Gateway servlet), **la messagerie
temps réel via la Gateway est inutilisable**. Le mobile l'évite en visant 8104 en direct —
mais seulement si M-001 est corrigé.

**M-013 — `APP_ENV=local` sort du contrat de types.** · **AVÉRÉ**
`.env` → `EXPO_PUBLIC_APP_ENV=local`, alors que `env.ts:22-25` type la valeur
`'development' | 'staging' | 'production'`.
*Conséquences* : (a) le garde-fou de production `env.ts:40-43` ne s'exécute pas — c'est ce
qui laisse passer M-001 ; (b) **`env.ts:46`** : `if (!platformMapsKey && ENV.APP_ENV !== 'development') throw` —
avec `local`, la condition est vraie, donc **l'absence de clé Google Maps ferait planter
l'application au chargement du module**, alors que l'intention était clairement de ne lever
l'erreur qu'en dehors du développement. Les clés étant définies, le piège est latent.

**M-014 — `/catalog/assets` est public à la Gateway mais refusé par catalog-service.** · **AVÉRÉ**
`SecurityConfig` ouvre `GET /api/v1/catalog/(assets|regions|cities|categories)(/.*)?`.
Mesure : `/api/v1/catalog/categories` → **200**, mais `/api/v1/catalog/assets` → **401**
avec `WWW-Authenticate: ... resource_metadata="http://172.18.0.13:8088/..."`, soit
l'adresse interne de **catalog-service** : c'est donc le **service cible** qui exige le
jeton, pas la Gateway.
*Conséquence* : incohérence de contrat entre les deux couches. Tout écran visiteur
s'appuyant sur les assets du catalogue échouera en 401 malgré une Gateway qui l'autorise.

**M-015 — OAuth Microsoft : désaccord mobile / Gateway.** · **AVÉRÉ**
Le mobile considère `/auth/oauth/microsoft` comme public (`client.ts:132`, donc **aucun
jeton n'est envoyé**) et `auth.api.ts:62` expose `POST /auth/oauth/{provider}`. Or
`SecurityConfig.PUBLIC_AUTH_PATHS` (lignes 34-43) liste `oauth/google` et `oauth/apple`
**mais pas `oauth/microsoft`** → `anyRequest().authenticated()` → **401**.
*Conséquence* : la connexion Microsoft est structurellement impossible. Variables
`EXPO_PUBLIC_MICROSOFT_*` par ailleurs absentes du `.env`, la fonction est donc inactive.

**M-016 — Paramètres obligatoires non documentés côté mobile.** · **AVÉRÉ**
Plusieurs endpoints publics exigent des paramètres, sous peine de **400** :
`/places/nearby` → `lat` (le mobile les fournit bien, `places.api.ts:185-187` ✅) ;
`/culture/daily-word` → `countryCode` (**M-017**) ; `/reviews/eligibility` → `targetType` ;
`/media/batch` → `ids` ; `/events` → `placeId`.
*Conséquence* : un appel sans paramètre renvoie un `ProblemDetail` 400 dont le `detail`
(« Required parameter 'x' is not present ») est affiché tel quel à l'utilisateur, en
anglais et en langage technique.

**M-017 — `/culture/daily-word` : 400 puis 404 fonctionnel.** · **AVÉRÉ**
Sans `countryCode` → **400**. Avec `?countryCode=CM` → **404** `DAILY_WORD_NOT_CONFIGURED`.
`culture.api.ts:16` appelle `/culture/daily-word`. **À VÉRIFIER** que l'appelant passe bien
`countryCode` ; dans tous les cas l'écran « mot du jour » restera vide en local faute de
donnée configurée.

**M-018 — `GET /api/v1/cities` renvoie 405.** · **AVÉRÉ**
Mesure : **405** « Method 'GET' is not supported ». Le mobile n'appelle pas ce chemin nu
(il utilise `/cities/region/{id}` → **200**, et `/countries/{code}/cities` → **200**), donc
**sans impact aujourd'hui**, mais le chemin est déclaré dans `routes[3]` et piégeux.

**M-019 — Deux formes de pagination incompatibles.** · **AVÉRÉ**
- `GET /public/feed` → `{page, size, hasNext, items, generatedAt}` (forme maison)
- `GET /places`, `/artworks`, `/culture/contents` → **forme Spring `Page`**
  `{content, empty, first, last, number, numberOfElements, pageable, totalElements, …}`
*Conséquence* : le mobile doit gérer deux formats. Il le fait via un adaptateur
(`toPaginatedResponse`, `places.api.ts:191`), donc **maîtrisé** — mais toute nouvelle
ressource exige de savoir laquelle des deux formes s'applique, sans règle énoncée.

**M-020 — Les 401 de la Gateway ont un corps vide.** · **AVÉRÉ**
Tous les 401 mesurés renvoient un corps **vide** (seuls les en-têtes, dont
`WWW-Authenticate`). `errors.ts` n'obtient donc ni `code` ni `message` et retombe sur
`defaults[401]` = « Votre session doit être renouvelée. »
*Conséquence* : un refus pour **absence de droits** et un refus pour **session expirée**
sont indiscernables ; un visiteur non connecté se voit proposer de « renouveler sa
session » alors qu'il n'en a jamais eu. Contribue aussi à M-003 (un service arrêté derrière
une route authentifiée ressemble à une session expirée).

**M-021 — L'en-tête `Link` des réponses dépréciées cite un nom DNS interne.** · **AVÉRÉ**
`GET /api/v1/places` → `Deprecation: true` et `Link: <http://catalog-service:8088/...>`.
`catalog-service` n'est résoluble que dans le réseau Docker. Le mobile **ne lit pas** cet
en-tête (aucune occurrence de `Link` dans `src/`), donc sans effet **aujourd'hui** ; tout
code futur qui le suivrait échouerait depuis le téléphone.

### 6.3 Mineures

**M-030 — `username` est saisi puis jeté.** · **AVÉRÉ**
`src/utils/validation.ts:17-19` valide un `username` (min 3, `^[a-z0-9_]+$`) et
`register.tsx:46` l'inclut dans le formulaire, mais `auth.api.ts:22-33` **ne l'envoie pas**
et le `RegisterRequest` backend n'a pas ce champ. L'utilisateur choisit un identifiant qui
n'est jamais enregistré.

**M-031 — `/api/v1/public/search` renvoie 404 (P-050).** · **AVÉRÉ**
Confirmé à l'exécution (`ProblemDetail` « No static resource api/v1/public/search »).
`isPublicMobileRequest` l'autorise pourtant. **Non appelé par le mobile**, qui utilise
`/discovery/search` — donc sans impact immédiat, mais la recherche publique annoncée côté
Gateway n'existe pas.

**M-032 — `GET /api/v1/regions` renvoie une liste vide.** · **AVÉRÉ**
**200** `[]`. `places.api.ts:152` et `explore.api.ts:50` l'utilisent pour peupler les
filtres géographiques → listes de régions vides dans Explorer et Lieux. Donnée manquante en
base locale, pas un défaut de code.

**M-033 — Aucun en-tête de langue ni de pays.** · **AVÉRÉ**
`client.ts:167-170` ne pose que `Accept` et `X-Requested-With`. Pas d'`Accept-Language`,
pas d'en-tête pays, alors que le backend est explicitement multi-pays/multi-langue
(`/countries/{code}/languages`, `preferredLanguageCode`, `culture/languages`). La
préférence passe uniquement par le profil utilisateur
(`PATCH /users/me/language`, `country.api.ts:30`) : un **visiteur non connecté** n'a aucun
moyen d'indiquer sa langue.

**M-034 — URL de démonstration dans des écrans de production.** · **AVÉRÉ**
`images.unsplash.com` (onboarding `step1/2/3`, `transmission.tsx`, `artisans.demo.ts`,
`add-to-collection.tsx`, `partner-dashboard/settings.tsx`), `i.pravatar.cc`
(`onboarding/step2.tsx`), `via.placeholder.com`
(`components/profile/EventParticipantItem.tsx`).
*Conséquence* : dépendance réseau externe pour afficher des écrans, et images factices
visibles si elles ne sont pas remplacées.

**M-035 — Correctif de reconnexion WebSocket absent du SDK 57.** · **AVÉRÉ**
`reverb.client.ts` d'expo58 ajoute `this.manuallyClosed = true; this.clearReconnectTimer();`
(≈ ligne 135) que `yeyamo-mobile` n'a pas → le SDK 57 peut boucler en reconnexion sur une
erreur terminale. Argument supplémentaire en faveur d'expo58.

### 6.10 Divergences `yeyamo-mobile-expo58` ↔ `yeyamo-mobile`

Comparaison faite **après neutralisation des fins de ligne** (CRLF contre LF), qui faisaient
apparaître à tort 100 % des lignes comme modifiées.

| Fichier | État réel | Nature de l'écart | Le plus correct |
|---|---|---|---|
| `src/config/env.ts` | **identique** | — | égalité |
| `app.json` | **identique** | — | égalité (tous deux sans ATS, M-004) |
| `app.config.ts` | **identique** | — | égalité |
| `src/services/api/client.ts` | **76 lignes** | expo58 ajoute : `refreshGeneration` + `invalidatePendingRefresh()`, `bearerFrom()` + rejeu avec jeton frais, `isAccessTokenExpired()` (401 sur jeton valide = échec terminal), `getRefreshPromise()`, et **déconnexion limitée aux 401/403 du refresh** au lieu de tout `catch` | **expo58**, nettement |
| `src/services/api/errors.ts` | **9 lignes** | **SDK 57 est meilleur** : il a `defaults[502/503/504]`, `serverMessages.SERVICE_UNAVAILABLE`, `serverMessages.TIME_LIMITER_TIMEOUT`, le repli `?? defaults[status]` en ≥ 500 et l'inférence du code 503. expo58 a tout retiré | **SDK 57** (M-010) |
| `src/services/socket/reverb.client.ts` | **2 lignes** | expo58 ajoute `manuallyClosed = true` + `clearReconnectTimer()` | **expo58** (M-035) |
| `src/services/storage/secure-store.ts` | **1 ligne** | expo58 ajoute la clé `PARTNER_REGISTRATION_DRAFT` | expo58 (neutre) |
| `package.json` | **84 lignes** | Expo 58.0.19 / RN 0.88.0 / React 19.3.0 contre Expo 57.0.22 / RN 0.86.3 / React 19.2.3 | **expo58** (seul lançable sur l'iPhone) |
| `.env` | — | non comparé (règle 3) ; `yeyamo-mobile` possède aussi un `.env` | — |

**Fichiers réseau présents dans un seul projet** : aucun. Les cinq fichiers de la couche
réseau (`config/env.ts`, `services/api/client.ts`, `services/api/errors.ts`,
`services/socket/reverb.client.ts`, `services/storage/secure-store.ts`) existent **dans les
deux**. Les deux projets ont donc la même architecture réseau ; seules les implémentations
divergent.

#### Recommandation argumentée (aucune action appliquée)

**Garder `yeyamo-mobile-expo58` comme référence**, pour trois raisons :
1. **Contrainte matérielle décisive** : Expo Go du téléphone est en SDK 58 et ne peut pas
   ouvrir un projet SDK 57. `yeyamo-mobile` n'est **pas testable** sur l'appareil cible.
2. **Supériorité de la couche d'authentification** : `client.ts` d'expo58 corrige quatre
   comportements réels — refresh concurrent dédupliqué et versionné, rejeu avec un jeton
   déjà rafraîchi, distinction entre jeton expiré et 401 légitime, et surtout **absence de
   déconnexion sur erreur réseau pendant le refresh**. Sur un réseau Wi-Fi local instable,
   c'est la différence entre une session qui tient et une déconnexion intempestive.
3. Le correctif de boucle de reconnexion WebSocket (M-035) n'existe que dans expo58.

**Avec une réserve explicite** : `errors.ts` d'expo58 est une **régression**. Il faut y
reporter les cinq éléments du SDK 57 (trois `defaults` 502/503/504, deux `serverMessages`,
le repli `?? defaults[status]` et l'inférence du code 503). Sans cela, et avec 13 services
arrêtés en local, l'application affiche un message générique là où le SDK 57 était précis.

`yeyamo-mobile/` conserve donc une valeur : **source de référence pour `errors.ts`**. À ne
pas supprimer avant d'avoir fait ce report.

---

## 7. Configuration locale cible recommandée

### 7.1 `.env` mobile — `yeyamo-mobile-expo58/.env`
Noms et **formes** de valeurs ; **aucune IP en dur**.

```dotenv
# L'application reconstruit l'URL depuis l'hote du serveur Metro (hostUri),
# c'est-a-dire l'IP LAN du PC vue par l'iPhone. Supprime toute edition manuelle
# a chaque changement de bail DHCP. Mecanisme deja present : src/config/env.ts:4-12.
EXPO_PUBLIC_API_BASE_URL=auto

# MEME MECANISME pour le WebSocket : donne ws://<hote-Metro>:8104/ws/messaging,
# soit messaging-service en direct (port 8104 publie sur l'hote).
# NE JAMAIS laisser ici une URL wss://api.yeyamo.com (cf. M-001).
EXPO_PUBLIC_MESSAGING_WS_URL=auto

# 'development' et non 'local' : c'est la seule valeur de l'union declaree
# (src/config/env.ts:22-25) qui neutralise le piege de env.ts:46 (cf. M-013).
EXPO_PUBLIC_APP_ENV=development

# Doit rester false : le backend local a TURNSTILE_ENABLED=false.
EXPO_PUBLIC_TURNSTILE_ENABLED=false
EXPO_PUBLIC_TURNSTILE_SITE_KEY=

EXPO_PUBLIC_DEV_FORCE_CLEAN_SESSION=false

# Cles Google Maps : requises par plateforme, sinon env.ts:46 leve une erreur
# des que APP_ENV n'est pas 'development'.
EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY=
EXPO_PUBLIC_GOOGLE_MAPS_IOS_API_KEY=
EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID=
EXPO_PUBLIC_GOOGLE_IOS_CLIENT_ID=
EXPO_PUBLIC_GOOGLE_ANDROID_CLIENT_ID=

# Facultatif ; absentes du .env actuel. Sans objet tant que la Gateway
# n'autorise pas /api/v1/auth/oauth/microsoft (cf. M-015).
EXPO_PUBLIC_MICROSOFT_CLIENT_ID=
EXPO_PUBLIC_MICROSOFT_TENANT_ID=common
```

> **Ne pas suffixer `EXPO_PUBLIC_API_BASE_URL` par `/api/v1`** : le client l'ajoute
> (`client.ts:29`). Ce serait `/api/v1/api/v1/...`.
>
> Après toute modification d'une variable `EXPO_PUBLIC_*`, **relancer Metro** : ces
> variables sont figées à la compilation du bundle.

### 7.2 Réglages backend locaux éventuels (`docker-compose.override.yml`)
**Aucune modification n'est nécessaire pour que le mobile fonctionne** : la Gateway écoute
déjà sur `0.0.0.0:8083` et `messaging-service` sur `0.0.0.0:8104`, donc les deux sont
joignables depuis le LAN.

Deux ajustements facultatifs, **à décider** (non appliqués) :
- **Démarrer `discovery-service`** pour débloquer l'écran Lieux sans GPS (M-003a). Coût
  mémoire mesuré dans RAPPORT_11 : environ 340 Mio, plus OpenSearch (environ 450 Mio) dont
  il dépend. À arbitrer avec la marge disponible.
- `CORS_ALLOWED_ORIGINS` : inutile pour l'application native (§4.6), à renseigner seulement
  si un client web est testé.

### 7.3 Pare-feu Windows et réseau
1. **Récupérer l'IP du PC** : `ipconfig`, section de l'adaptateur Wi-Fi actif, champ
   « Adresse IPv4 ». Avec `EXPO_PUBLIC_API_BASE_URL=auto`, cette IP n'a **pas** à être
   recopiée dans le `.env` — seulement à être connue pour les tests Safari (§9).
2. **Autoriser les ports entrants** `8083` (Gateway), `8104` (WebSocket) et `8081` (Metro).
   Docker Desktop crée généralement ses règles, mais le profil réseau **doit être
   « Privé »** : sur un profil « Public », Windows bloque les connexions entrantes du LAN.
   À vérifier dans Paramètres → Réseau → propriétés du Wi-Fi.
3. **Même sous-réseau** : l'iPhone et le PC doivent être sur le même SSID, sans
   **isolation des clients** (« AP isolation » / « mode invité ») activée sur le routeur —
   cause fréquente d'un échec total alors que tout est correct côté logiciel.
4. **Pas de VPN actif** sur le PC ni sur l'iPhone : il détourne la route vers le LAN.

### 7.4 iPhone — Expo Go SDK 58 (situation actuelle)
- Rien à configurer dans `app.json` : Expo Go applique son propre `Info.plist`.
- **Accepter l'invite « autoriser l'accès au réseau local »** au premier lancement. Si elle
  a été refusée : Réglages → Expo Go → Réseau local → activer.
- Vérifier d'abord dans **Safari** sur l'iPhone (§9) : cela isole un problème réseau d'un
  problème applicatif.

### 7.5 Futur build iOS (développement ou production)
À prévoir **avant** le premier build, sinon l'accès HTTP au LAN sera bloqué (M-004) :
- `ios.infoPlist.NSAppTransportSecurity.NSAllowsLocalNetworking = true` — autorise le
  clair vers les adresses privées **sans** ouvrir `NSAllowsArbitraryLoads`.
- `ios.infoPlist.NSLocalNetworkUsageDescription` — texte expliquant l'usage, obligatoire
  depuis iOS 14 pour accéder au réseau local.
- En production, `APP_ENV=production` et des URL `https://api.yeyamo.com` /
  `wss://api.yeyamo.com/ws/messaging` : le garde-fou `env.ts:40-59` l'exige déjà, et **aucune
  exception ATS n'est alors nécessaire**.

### 7.6 Android
- Expo Go autorise le trafic en clair : rien à faire aujourd'hui.
- Pour un build de développement visant `http://<IP-LAN>`, déclarer explicitement
  `usesCleartextTraffic` (via `expo-build-properties`), le défaut n'étant pas garanti
  (PROBABLE, non vérifié).
- Émulateur Android : le repli `10.0.2.2` de `env.ts:5` ne sert que si `hostUri` est
  indisponible ; avec `auto` et Metro joignable, l'IP LAN est utilisée.

---

## 8. Plan de correction

Ordonné par priorité. **Rien n'a été appliqué.**

### Lot 1 — Rendre le local joignable et honnête *(10 minutes, risque quasi nul)*
- **Anomalies** : M-001, M-002, M-013
- **Fichiers** : `yeyamo-mobile-expo58/.env` **uniquement**
- **Côté** : configuration mobile
- **Action** : `EXPO_PUBLIC_API_BASE_URL=auto`, `EXPO_PUBLIC_MESSAGING_WS_URL=auto`,
  `EXPO_PUBLIC_APP_ENV=development`, puis relancer Metro.
- **Risque** : très faible. Seul point d'attention : si `hostUri` était indisponible, le
  repli devient `127.0.0.1`, inutilisable depuis le téléphone — d'où la vérification §9.
- **Dépendances** : aucune. **À faire en premier : tous les autres tests en dépendent.**

### Lot 2 — Restaurer le diagnostic des erreurs *(risque faible)*
- **Anomalies** : M-010, M-011, M-020
- **Fichiers** : `yeyamo-mobile-expo58/src/services/api/errors.ts` (reporter les cinq
  éléments du SDK 57), et y lire `X-Gateway-Fallback-Reason` pour différencier les causes
  de repli ; message distinct quand un 401 arrive sans jeton en mémoire.
- **Côté** : mobile
- **Risque** : faible, périmètre limité à la normalisation d'erreurs. Un test unitaire par
  format (les 5 de P-100) est recommandé.
- **Dépendances** : indépendant du lot 1, mais **beaucoup plus utile après**, car il rend
  lisibles les erreurs des services arrêtés.

### Lot 3 — Décider du périmètre fonctionnel local *(décision avant code)*
- **Anomalies** : M-003 (13 sous-cas)
- **Fichiers** : `scripts/start-local.ps1` (ensemble `mobile`) et/ou écrans mobiles
- **Côté** : backend (exploitation) **et** mobile (dégradation gracieuse)
- **Deux options, à trancher** :
  - **3a** — élargir l'ensemble `mobile` à `discovery-service` (+ OpenSearch) pour
    débloquer l'écran Lieux. Coût : environ 790 Mio. Contrainte : la marge mémoire et la
    stabilité de l'hôte documentées dans RAPPORT_11.
  - **3b** — faire afficher par le mobile un état « indisponible en local » explicite au
    lieu d'un écran vide, pour les 13 services. Plus de travail, mais aucun coût mémoire et
    utile aussi en production.
- **Risque** : 3a — mémoire (cf. RAPPORT_11 §1.4) ; 3b — nombre d'écrans touchés.
- **Dépendances** : **le lot 2 d'abord**, sinon impossible de distinguer un service éteint
  d'une vraie panne.

### Lot 4 — Corriger les incohérences de contrat backend *(risque moyen, touche la production)*
- **Anomalies** : M-012, M-014, M-015, M-018, M-021, M-031 *(et P-030, P-031, P-032, P-040,
  P-050, P-053, P-064 déjà connus)*
- **Fichiers** : `cloud-conf-yeyamo/api-gateway.properties`,
  `api-gateway/.../config/SecurityConfig.java`, règles de sécurité de `catalog-service`
- **Côté** : backend
- **Risque** : **moyen à élevé** — ce lot modifie des règles de sécurité et la
  configuration partagée avec la production. Chaque changement exige son test de
  non-régression (même procédure de `diff` que RAPPORT_11/12).
- **Dépendances** : indépendant des lots 1-3. **Ne pas mélanger avec eux** : périmètre,
  risque et procédure de validation sont d'une autre nature.

### Lot 5 — Préparer les builds natifs *(à faire avant le premier build, pas avant)*
- **Anomalies** : M-004
- **Fichiers** : `yeyamo-mobile-expo58/app.json` (`ios.infoPlist`), éventuellement
  `expo-build-properties` pour Android
- **Côté** : configuration mobile
- **Risque** : faible, mais **sans effet observable sous Expo Go** — donc non vérifiable
  avant de produire un build.
- **Dépendances** : aucune, mais inutile tant que les tests se font avec Expo Go.

### Lot 6 — Finitions *(risque faible)*
- **Anomalies** : M-016, M-017, M-019, M-030, M-032, M-033, M-034, M-035
- **Fichiers** : écrans et `*.api.ts` concernés ; `yeyamo-mobile/.../reverb.client.ts` si ce
  projet est conservé
- **Côté** : mobile, plus des données de référence côté backend (M-032 : régions à peupler)
- **Risque** : faible
- **Dépendances** : après les lots 1-3.

### Découpage en prompts Claude Code

**Plusieurs prompts indépendants**, et non un seul. Trois raisons : les lots 1-3 et 6
touchent le mobile alors que le lot 4 touche la configuration backend partagée avec la
production (procédures de validation différentes) ; le lot 3 exige **une décision humaine**
avant tout code ; et un prompt unique mélangerait des risques incomparables.

| Prompt | Titre | Périmètre | Lots |
|---|---|---|---|
| **P1** | Rendre la stack locale joignable depuis l'iPhone et restaurer le diagnostic d'erreurs | `.env` mobile + `src/services/api/errors.ts`. Se termine par les tests §9 et un relevé des codes obtenus. | 1 + 2 |
| **P2** | Dégradation gracieuse des écrans dépendant de services non démarrés | Écrans et hooks des 13 services de M-003. **Nécessite la décision 3a/3b en entrée du prompt.** | 3b |
| **P3** | Élargir l'ensemble `mobile` à discovery-service et OpenSearch | `scripts/start-local.ps1` + `docker-compose.override.yml`, avec contrôle mémoire et garde-fou comme RAPPORT_11. | 3a |
| **P4** | Aligner les contrats de sécurité et de routage de la Gateway | `cloud-conf-yeyamo/`, `SecurityConfig.java`, `catalog-service`. **Impose le `diff` de non-régression production.** | 4 |
| **P5** | Préparer les builds natifs iOS et Android pour un backend en HTTP local | `app.json`, `expo-build-properties`. | 5 |
| **P6** | Finitions mobile : paramètres obligatoires, pagination, champs morts, images de démonstration | Écrans et `*.api.ts`. | 6 |

**Ordre conseillé** : P1 → (décision 3a/3b) → P2 ou P3 → P6, et **P4 à part**, sur une
branche dédiée. P5 seulement au moment de produire un build.

---

## 9. Scénarios de validation

### 9.1 Depuis le PC — `cmd`
```cmd
cd /d E:\Daryl\yeyamo-api

REM 0) IP locale du PC (a lire, jamais a coder en dur dans le .env)
ipconfig | findstr /C:"Adresse IPv4" /C:"IPv4 Address"

REM 1) Gateway vivante
curl.exe -s -o nul -w "readiness=%%{http_code}\n" http://localhost:8083/actuator/health/readiness

REM 2) Chemin critique public
curl.exe -s -o nul -w "countries=%%{http_code}\n"            http://localhost:8083/api/v1/countries
curl.exe -s -o nul -w "available=%%{http_code}\n"            http://localhost:8083/api/v1/countries/available
curl.exe -s -o nul -w "features=%%{http_code}\n"             http://localhost:8083/api/v1/countries/CM/features
curl.exe -s -o nul -w "config=%%{http_code}\n"               http://localhost:8083/api/v1/countries/CM/configuration
curl.exe -s -o nul -w "publicfeed=%%{http_code}\n"           http://localhost:8083/api/v1/public/feed
curl.exe -s -o nul -w "places=%%{http_code}\n"               http://localhost:8083/api/v1/places
curl.exe -s -o nul -w "nearby=%%{http_code}\n"               "http://localhost:8083/api/v1/places/nearby?lat=4.05&lng=9.70&radiusKm=5&limit=20"
curl.exe -s -o nul -w "events_upcoming=%%{http_code}\n"      http://localhost:8083/api/v1/events/upcoming
curl.exe -s -o nul -w "culture=%%{http_code}\n"              http://localhost:8083/api/v1/culture/contents
curl.exe -s -o nul -w "artworks=%%{http_code}\n"             http://localhost:8083/api/v1/artworks
curl.exe -s -o nul -w "categories=%%{http_code}\n"           http://localhost:8083/api/v1/categories

REM 3) Login (401 attendu pour un compte inexistant ; changer le suffixe a chaque essai)
curl.exe -s -o nul -w "login=%%{http_code} %%{time_total}s\n" -X POST ^
  http://localhost:8083/api/v1/auth/login -H "Content-Type: application/json" ^
  -d "{\"identifier\":\"audit-1@yeyamo.local\",\"password\":\"Diagnostic123!\"}"

REM 4) Services arretes : doivent repondre 503 ou 401, jamais un blocage
curl.exe -s -o nul -w "artisans=%%{http_code}\n"             http://localhost:8083/api/v1/artisans
curl.exe -s -o nul -w "culturegraph=%%{http_code}\n"         http://localhost:8083/api/v1/culture-graph/discover
curl.exe -s -o nul -w "discovery=%%{http_code}\n"            "http://localhost:8083/api/v1/discovery/search?type=PLACE&page=0&size=20"

REM 5) Cause exacte d'un repli 503 (en-tete ignore par le mobile, cf. M-011)
curl.exe -s -D - -o nul http://localhost:8083/api/v1/artisans | findstr /I "HTTP/ X-Gateway-Fallback-Reason"

REM 6) Chaque service utilise, directement (contourne la Gateway)
for %%P in (8082 8086 8117 8084 8085 8088 8090 8091 8092 8101 8104 8094 8115) do ^
  curl.exe -s -o nul -w "port %%P = %%{http_code}\n" http://localhost:%%P/actuator/health/readiness

REM 7) Eureka : services enregistres (identifiants du compose, non affiches)
curl.exe -s -u eureka:eureka123 -H "Accept: application/json" ^
  http://localhost:8761/eureka/apps | findstr /I "\"name\""

REM 8) Joignabilite depuis le LAN : remplacer <IP> par l'IPv4 lue en 0)
curl.exe -s -o nul -w "lan=%%{http_code}\n" http://<IP>:8083/api/v1/countries
```

### 9.2 Depuis Safari sur l'iPhone
Dans l'ordre ; **arrêter au premier échec**, il localise la cause.

| # | URL (`<IP>` = IPv4 du PC) | Attendu | Si échec |
|---|---|---|---|
| 1 | `http://<IP>:8081` | page du serveur Metro | Wi-Fi différent, isolation du point d'accès, pare-feu, ou Metro arrêté |
| 2 | `http://<IP>:8083/actuator/health/readiness` | `{"status":"UP"}` | port 8083 bloqué par le pare-feu Windows (profil réseau « Public ») |
| 3 | `http://<IP>:8083/api/v1/countries` | tableau JSON de 30 pays | Gateway atteinte mais routage ou country-config en défaut |
| 4 | `http://<IP>:8083/api/v1/countries/available` | un seul élément, `CM` | données de pays non chargées |
| 5 | `http://<IP>:8083/api/v1/public/feed` | `{"page":0,...,"items":[]}` | feed-service en défaut |
| 6 | `http://<IP>:8104/actuator/health/readiness` | `{"status":"UP"}` | port 8104 bloqué → WebSocket impossible même après correction de M-001 |

Si 1 réussit et 2 échoue : c'est le pare-feu ou le profil réseau, **pas** l'application.
Si 1 échoue : c'est le réseau (SSID, isolation, VPN).

### 9.3 Parcours à effectuer dans l'application

| Étape | Action | Appels attendus | Résultat attendu | Anomalie si échec |
|---|---|---|---|---|
| 1 | Ouvrir l'app | — | pas d'écran d'erreur réseau | M-002 si « Connexion au serveur impossible » |
| 2 | **Choix du pays** | `GET /countries/available`, puis `/countries/CM/configuration` + `/features` | **Cameroun** sélectionnable ; les autres pays grisés | M-032 si les régions sont vides plus loin |
| 3 | **Inscription** | `POST /auth/register` | passage à l'écran de code ; téléphone accepté au format `+237…` ; mot de passe **≥ 12 caractères** | 400 si le mot de passe est plus court, ou si le téléphone n'est pas en E.164 |
| 4 | Saisie du code | `POST /auth/email/verification/confirm` | compte vérifié ; **en local, récupérer le code dans les logs** `docker compose logs auth-service` | — |
| 5 | **Connexion** | `POST /auth/login` | session ouverte ; **le premier appel peut prendre jusqu'à 9 s** à froid (RAPPORT_12), sous le timeout de 15 s | 503 = régression de RAPPORT_12 ; 429 `LOGIN_TEMPORARILY_LOCKED` = verrou métier |
| 6 | **Profil** | `GET /users/me`, `/auth/me` | profil affiché | 401 en boucle = refresh en défaut |
| 7 | **Feed** | `GET /feed` (connecté) ou `/public/feed` | liste **vide mais sans erreur** (aucune donnée en local) | — |
| 8 | **Lieux — avec autorisation GPS** | `GET /places/nearby?lat&lng` | liste vide sans erreur | — |
| 9 | **Lieux — sans GPS** | `GET /discovery/search` | ❌ **échec attendu** | **M-003a**, discovery-service arrêté |
| 10 | **Événements** | `GET /events/upcoming` | liste vide sans erreur | — |
| 11 | **Messagerie — liste** | `GET /messaging/conversations` | liste vide sans erreur | — |
| 12 | **Messagerie — temps réel** | WebSocket vers `ENV.MESSAGING_WS_URL` | ❌ **échec attendu avant le lot 1** | **M-001** (vise la production), puis **M-012** si la Gateway est utilisée |
| 13 | Culture | `GET /culture/contents`, `/culture/categories` | catégories présentes, contenus vides | M-017 pour le mot du jour |
| 14 | Artisans / Passeport / Billets / Réservations | divers | ❌ **échecs attendus** | **M-003c/l/e/d** |

---

## 10. Points à vérifier sur le téléphone

Ce qui **n'a pas pu être établi** par lecture du code ni par les sondes locales.

1. **Expo Go et l'ATS** — `http://<IP-LAN>:8083` est-il réellement autorisé par Expo Go
   SDK 58 sans configuration ? Attendu **oui** (Info.plist d'Expo Go), mais à constater.
   *C'est le point le plus important : il conditionne tout le reste.*
2. **Invite « réseau local » iOS** — apparaît-elle au premier lancement ? A-t-elle été
   acceptée ? (Réglages → Expo Go → Réseau local.) Un refus produit des échecs réseau
   silencieux, indiscernables d'un pare-feu.
3. **Valeur réelle de `Constants.expoConfig.hostUri`** sur l'appareil, après passage à
   `auto` — doit contenir l'IP LAN du PC, et **non** `localhost` ni `127.0.0.1`. À lire
   dans les logs Metro ou via un affichage temporaire. Détermine si le lot 1 suffit.
4. **WebSocket depuis le téléphone** — une fois `MESSAGING_WS_URL=auto`,
   `ws://<IP>:8104/ws/messaging` établit-il la frame STOMP `CONNECTED` ? (M-001, M-012.)
5. **Jeton push Expo** — `getExpoPushTokenAsync({projectId})` réussit-il sous Expo Go sur
   un iPhone physique, et `POST /notifications/devices/push-token` répond-il 2xx ?
6. **URL absolues des médias** — téléverser une image depuis l'app, puis vérifier si l'URL
   renvoyée est **joignable depuis l'iPhone** ou construite sur le `R2_PUBLIC_BASE_URL`
   factice (M-022). Impossible à observer ici : aucun média en base
   (`/media/batch` → `404 MEDIA_NOT_FOUND`).
7. **Durée réelle du premier appel** sur le téléphone, à froid — les 8,63 s mesurés en
   local depuis le PC s'ajoutent à la latence Wi-Fi. Le timeout client est de **15 s**
   (`client.ts:166`) : marge à confirmer sur l'appareil, sinon il faudra l'augmenter.
8. **Code de vérification à l'inscription** — en local, par quel canal arrive-t-il
   réellement (log d'`auth-service`, courriel simulé) ? Conditionne la faisabilité de
   l'étape 4 du parcours §9.3.
9. **Comportement après mise en veille** — l'app reprend-elle correctement (reconnexion
   WebSocket, rafraîchissement du jeton) après plusieurs minutes d'écran éteint ?
10. **Stabilité de l'hôte** — RAPPORT_11 a établi que la machine redémarre sous charge
    soutenue (événements Windows 6008, 41, 1074 ; bridage thermique des 4 cœurs). Une
    session de test mobile prolongée peut être interrompue par l'hôte, **sans rapport avec
    le mobile**. À garder en tête avant de conclure à une régression applicative.
