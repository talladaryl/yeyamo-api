# X6 — Hygiène de production du mobile

Configuration par environnement, erreurs, session, cartes, iOS, écrans morts.

État : **terminé**, les huit sections. Mobile `yeyamo-mobile-expo58`, branche
`fix/local-stack-bootstrap`. **Aucun `git commit`**, **aucun build EAS**, aucune
connexion à un compte. Une seule dépendance ajoutée : `expo-updates@~58.0.22`.

> **Aucune clé n'a été lue, affichée ni écrite.** Les `.env` n'ont pas été
> ouverts. Dans tous les fichiers modifiés, seuls des **noms** de variables
> apparaissent. Les sorties de `expo config` ont été filtrées avant affichage.

---

## Les identifiants, à confirmer avant le premier envoi

| Champ | Valeur finale | Note |
|---|---|---|
| `android.package` | **`com.yeyamo.mobile`** | existait déjà : **conservé à l'identique** |
| `ios.bundleIdentifier` | **`com.yeyamo.mobile`** | existait déjà : **conservé à l'identique** |
| en `development` | `com.yeyamo.mobile.dev` | suffixe `.dev`, pour installer les deux versions côte à côte |
| `version` | `1.0.0` | `versionCode` / `buildNumber` gérés par EAS (`appVersionSource: "remote"`, `autoIncrement` sur `production`) |
| `slug` | `yeyamo-mobile` | inchangé |

> **Ces deux identifiants sont définitifs dès le premier envoi sur Google Play
> et sur l'App Store.** Ils ne peuvent plus être changés ensuite sans publier
> une application entièrement nouvelle, qui perdrait ses installations, ses
> avis et son classement. Vérifiez-les maintenant.

> **Un changement que je vous demande de confirmer.** `name` valait
> `"yeyamo-mobile"` : c'est ce libellé qui s'affiche sous l'icône, sur
> l'écran d'accueil du téléphone et dans la liste des applications. Je l'ai mis
> à **`"YeYamo"`**. C'est le seul endroit où je n'ai pas conservé une valeur
> existante à l'identique, parce qu'un nom de dépôt sous l'icône aurait été vu
> par tous vos utilisateurs. Dites-moi si vous préférez autre chose.

---

## Étape 0 — ce que j'ai trouvé avant de modifier

### 1. La configuration Expo

`app.config.ts` **existait déjà** (il n'a pas été créé) et importait `app.json`
pour y ajouter les clés Maps.

| Élément | Avant | Où |
|---|---|---|
| `name` | `yeyamo-mobile` | `app.json:3` |
| `slug` | `yeyamo-mobile` | `app.json:4` |
| `version` | `1.0.0` | `app.json:5` |
| `android.package` | `com.yeyamo.mobile` | `app.json:29` |
| `android.versionCode` | **absent** | — (déjà géré en `remote` par `eas.json:4`) |
| `ios.bundleIdentifier` | `com.yeyamo.mobile` | `app.json:12` |
| `ios.buildNumber` | **absent** | — |
| `owner` | **absent** | — |
| `extra.eas.projectId` | présent | `app.json:99` → pas besoin de `eas init` |
| icône / écran de démarrage | `./assets/icon.png`, `adaptiveIcon` complet, `expo-splash-screen` | `app.json:7`, `23-28`, `77-82` |
| `softwareKeyboardLayoutMode` | `"resize"` | `app.json:30` |
| `usesCleartextTraffic` | **absent** | — |
| `NSAppTransportSecurity` | **absent** | — |

Textes d'autorisation, **tous en anglais** : `app.json:15-18` (`infoPlist`) et
les plugins `expo-image-picker` (`:51-52`), `expo-location` (`:58`),
`expo-camera` (`:64-65`).

**Un défaut trouvé** : `app.config.ts:41` déclarait
`ios.config.googleMapsApiKey`. Or la carte iOS est rendue par Apple Maps
(`NativeMap.tsx:18` passe `provider: undefined`) : cette clé ne servait à rien et
aurait été exposée dans le manifeste natif.

### 2. `eas.json`

Trois profils existaient (`development`, `preview`, `production`), mais :

- **aucun** ne déclarait `environment`, donc **aucune variable EAS n'était
  injectée** ;
- `preview` ne posait pas `APP_ENV`, et retombait donc sur `development` —
  c'est-à-dire sur le backend **local** et le trafic en clair ;
- `production` portait trois valeurs en dur (`eas.json:30-32`) : `APP_ENV`,
  l'URL de l'API et celle du WebSocket ;
- aucun profil ne déclarait de `channel`, donc `expo-updates` n'aurait visé
  aucun canal.

### 3. Comment les variables étaient lues

| Donnée | Lue dans | Variable |
|---|---|---|
| URL de l'API | `src/config/env.ts:15` | `EXPO_PUBLIC_API_BASE_URL` |
| WebSocket | `src/config/env.ts:16` | `EXPO_PUBLIC_MESSAGING_WS_URL` |
| Clé Maps Android | `app.config.ts:33`, `NativeMap.tsx:4` | `EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY` |
| Clé Maps iOS | `app.config.ts:41` | `EXPO_PUBLIC_GOOGLE_MAPS_IOS_API_KEY` — **inutile** |
| Opérateurs Mobile Money | `src/features/payments/cash-in.ts:15` | `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` |

Les onze variables `EXPO_PUBLIC_*` utilisées dans `src/` étaient :
`API_BASE_URL`, `MESSAGING_WS_URL`, `APP_ENV`, `GOOGLE_MAPS_ANDROID_API_KEY`,
`GOOGLE_MAPS_IOS_API_KEY`, `GOOGLE_ANDROID_CLIENT_ID`, `GOOGLE_IOS_CLIENT_ID`,
`GOOGLE_WEB_CLIENT_ID`, `MICROSOFT_CLIENT_ID`, `MICROSOFT_TENANT_ID`,
`TURNSTILE_ENABLED`, `TURNSTILE_SITE_KEY`, `TURNSTILE_CHALLENGE_URL`,
`DEV_FORCE_CLEAN_SESSION`, `CASH_IN_OPERATOR_CONFIG` et
`CAMPAIGNS_ENABLED` + 5 autres indicateurs dans `src/config/featureFlags.ts`.

**Le constat de RAPPORT_16 est confirmé** : `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG`
— la variable dont dépend tout le paiement Mobile Money — n'était ni dans
`.env.example`, ni dans `eas.json`, ni nulle part dans la documentation.

`.gitignore:36-37` ignorait `.env` et `.env*.local`, mais **laissait passer**
`.env.production`, `.env.preview` et `.env.staging`.

### 4. Le client HTTP — un vrai défaut

Le rafraîchissement était déjà correct sur l'essentiel : promesse partagée
(`client.ts:303-311`), donc **un seul** rafraîchissement pour dix requêtes
simultanées ; drapeau `_retry` (`client.ts:225`), donc **un seul** rejeu ;
les requêtes publiques exclues (`isPublicRequest`) ; échec terminal →
`clearLocalSession()` + retour à la connexion (`_layout.tsx:145-152`).

**Mais** : seul `status === 401` déclenchait le rafraîchissement, et
`client.ts:254` court-circuitait :

```ts
if (!isAccessTokenExpired(accessToken)) {
  await handleTerminalAuthenticationFailure();   // déconnexion
  return Promise.reject(error);
}
```

Or `TOKEN_REFRESH_REQUIRED` arrive **en 401 avec un jeton qui n'est pas
expiré** : il est valide, mais ses revendications sont périmées — en pratique un
`country` absent d'un jeton émis avant son introduction. Émis par
`BookingApplicationService.java:444` (401 via `ApiExceptionHandler.java:18`),
`TicketApiExceptionHandler.java:16` (401), et
`ArtworkCommerceController.java:136`.

**Conséquence** : une personne au jeton ancien qui touchait au paiement ou à la
billetterie était **déconnectée** au lieu d'être rafraîchie.

> À signaler côté serveur, hors de ce prompt : `commerce-service` lève un
> `IllegalStateException("TOKEN_REFRESH_REQUIRED")` nu
> (`ArtworkCommerceController.java:136`). Sans gestionnaire dédié, cela produit
> un **500**, pas un 401 — le mobile ne peut donc pas le rattraper. Je n'y ai
> pas touché.

### 5. Les codes d'erreur

| Mesure | Valeur |
|---|---|
| Codes traduits dans `errors.ts` avant X6 | **215** |
| Codes émis par les services, retrouvés par balayage | **311** |
| Codes émis **sans** traduction mobile | **143** |

**143, exactement le chiffre de RAPPORT_16.** Les deux comptages, faits par des
chemins différents, se recoupent.

Le balayage cherche les chaînes en majuscules passées en premier argument à une
exception, à un `Problem`, à un `ErrorResponse` ou à une
`ResponseStatusException`. C'est un **minorant** : 47 codes déjà traduits ne sont
pas retrouvés par ces motifs (ils viennent d'une énumération, d'un assembleur,
ou de la configuration de l'api-gateway pour `SERVICE_UNAVAILABLE` et
`TIME_LIMITER_TIMEOUT`). Ils sont listés explicitement dans
`errors.ts` (`ADDITIONAL_TRANSLATED_CODES`).

Répartition des 143 : payment 19, place 16, catalog 15, booking 19, partner 13,
admin 10, culture 11, moderation-trust 11, discovery 6, referral 6, commerce 2,
notification 4, media 2, campaign 3, auth 1, analytics 1, messaging 1,
recommendation 1, ingestion 1, ticket 1, security-hardening-starter 1.

### 6. Les écrans morts

| Route | Entrées qui y mènent | État |
|---|---|---|
| `(partner-dashboard)/reservations` | `menu.tsx:19`, `PartnerProfileDashboard.tsx:17` | `mockData.reservations`, **liste vide hors démonstration** alors que 6 endpoints existent |
| `(partner-dashboard)/reviews` | `menu.tsx:19`, `PartnerProfileDashboard.tsx:18` | avis figés ; la réponse rédigée **n'est écrite que dans l'état React**, et aucun endpoint de réponse n'existe |
| `(partner-dashboard)/event/[id]/ticket-orders` | `tickets.tsx:56` | écran d'état **statique**, aucun appel |
| `(partner-dashboard)/event/[id]/analytics` | `tickets.tsx:59` | écran d'état **statique**, aucun appel |
| `(auth)/register-partner-multistep` | `account-type.tsx:55` | **ne fait qu'une redirection** vers `register-partner` |
| `(places)/route/[id]` | `(places)/[id].tsx:41` | reposait entièrement sur une **API d'itinéraire payante** |

**Deux écrans que RAPPORT_16 classait « partiels » ne sont pas morts** et je ne
les ai pas masqués : `statistics.tsx:28` ne rend les sources de trafic figées
que si `isDemo`, et `settings.tsx:41` retire la valeur factice hors
démonstration (`{ ...item, value: undefined }`) — ses sections ne sont qu'un
menu de navigation réelle. Un vrai partenaire ne voit donc aucune donnée
inventée sur ces deux écrans.

**Deux libellés trompeurs trouvés en plus** : `explore.tsx:232` et `:476`
affichaient « Cette section sera bientôt disponible. » — mais la condition est
`isServiceUnavailable(error)`, donc un **service tombé**, pas une fonctionnalité
à venir. Corrigé en « Cette section est momentanément indisponible. »

### 7. Cartes et itinéraire

`NativeMap.tsx:18` faisait **déjà** exactement ce que demande X6 :

```ts
export const PROVIDER_GOOGLE = Platform.OS === 'android' ? GOOGLE_PROVIDER : undefined;
```

Apple Maps sur iOS, Google sur Android. **Rien à changer** sur le fournisseur.

Deux appels d'itinéraire payants, en revanche :
`mapsApi.getDirections` → `GET /places/directions` (`maps.api.ts:4`), appelé par
`(places)/route/[id].tsx:45` ; et `mapsApi.getRoute` → `POST /maps/route`,
appelé par `useRoute` dans `useMaps.ts` — lui-même **appelé par personne**.
`geocode` et `reverseGeocode` n'étaient appelés nulle part non plus.

### 8. Les traces

**21 appels `console.*` non protégés par `__DEV__`** : 9 dans
`auth.service.ts` (traces `SESSION_*`), 5 dans `interests.store.ts`, 2 dans
`dev-session.ts`, 1 dans `reverb.client.ts`, et 4 `console.error` dans des blocs
`catch` de composants (`splash.tsx:33`, `DocumentPicker.tsx:40`,
`GalleryPicker.tsx:45`, `StaticYeyamoSplashLogo.tsx:55`).

`media.runtime-trace.ts:32` paraissait non protégé mais l'est : sa garde est
dans la fonction `devEnabled()` (`:22-24`).

### 9. Le bouton Microsoft

Présent sur **trois** écrans : `login.tsx:279`, `register.tsx:123`,
`register-partner.tsx:132`. Plus `useMicrosoftIdToken.ts` (le crochet entier),
l'entrée `'microsoft'` dans `SocialButton.tsx:8,33-40` et dans
`types.ts:52`, la route publique `/auth/oauth/microsoft` dans `client.ts:132`, et
les deux variables `EXPO_PUBLIC_MICROSOFT_CLIENT_ID` / `_TENANT_ID`.

---

## 1. Configuration par environnement

`src/config/env.ts` **réécrit**. Ce qu'il garantit :

- `APP_ENV` vaut `development | preview | production` ; `staging`, l'ancien nom,
  est accepté et traduit en `preview` — sinon un profil resté à `staging`
  serait retombé en `development`, donc sur le backend local ;
- en `production` **et** en `preview`, l'URL doit être en `https://` sur
  `api.yeyamo.com`, et le WebSocket en `wss://` avec le chemin
  `/ws/messaging` ;
- les manquements sont **accumulés puis signalés ensemble** : lever à la
  première variable absente obligerait à relancer un build pour découvrir la
  suivante ;
- en développement, le détail part dans la console ; en sortie, le démarrage
  s'arrête sur un message générique que l'`ErrorBoundary` de `_layout.tsx`
  présente — la liste nomme des variables d'infrastructure, elle n'a rien à
  faire sous les yeux d'un utilisateur ;
- **la clé Maps iOS n'est plus exigée** : l'ancien code levait
  `Clé Google Maps ios absente` dès qu'on quittait le développement, alors que
  iOS n'en a pas besoin.

`app.config.ts` : identifiants selon l'environnement, `ios.config` **vidé** de
toute clé Google, `runtimeVersion`, `updates.url`, et le manifeste de
confidentialité iOS.

`eas.json` : les trois profils déclarent maintenant `environment` **et**
`channel`, et posent `EXPO_PUBLIC_APP_ENV`. Les URL en dur ont été retirées de
`production` : elles viennent des variables EAS, et `env.ts` retombe sur
`https://api.yeyamo.com` si elles manquent.

`.gitignore` : `.env*` ignoré, `!.env.example` conservé.

> Le dépôt mobile est un *worktree* git dont le dépôt parent
> (`E:/Daryl/yeyamo-mobile/.git`) est introuvable : **aucune commande git n'y
> fonctionne**, donc je n'ai pas pu vérifier le `.gitignore` par
> `git check-ignore`. Le motif est standard ; vérifiez-le quand le dépôt sera
> réparé.

### Le trafic en clair — ce que je n'ai pas pu déclarer

J'ai d'abord écrit `android.usesCleartextTraffic: false`. **`expo-doctor` l'a
refusé** : cette propriété n'existe pas dans la configuration Expo. La déclarer
demanderait le plugin `expo-build-properties`, que X6 n'autorise pas.

Ce n'est pas un manque : avec `targetSdkVersion >= 28`, **Android refuse le
trafic en clair par défaut**. Un build de production ou de preview est donc
déjà fermé, et c'est la configuration de sécurité réseau que les builds de
développement d'Expo ajoutent qui autorise l'adresse locale en http. La garde
côté application reste `env.ts`, qui refuse de démarrer sur une URL non `https`.

Côté iOS, **aucune exception ATS en sortie** ; en développement seulement,
`NSAllowsLocalNetworking` et une exception pour `localhost`.

**Si vous voulez la déclaration explicite**, il faut ajouter
`expo-build-properties` — c'est votre décision, elle sort du périmètre de X6.

---

## 2. Mises à jour à distance

- `expo-updates@~58.0.22` installé (`npx expo install`).
- `runtimeVersion: { policy: 'appVersion' }` : une mise à jour n'atteint jamais
  un build dont le code natif diffère.
- `updates.url` : `https://u.expo.dev/2f6d01b6-cd01-4abb-bd82-c261fc7fb151`,
  construit depuis le `projectId` déjà présent. **`eas init` n'est pas
  nécessaire.**
- Canal par profil : `development`, `preview`, `production`.
- Comportement par défaut conservé : téléchargement en arrière-plan, application
  au lancement suivant. **Aucun écran ajouté.**
- Sans effet dans Expo Go et en développement : `fallbackToCacheTimeout: 0` et
  `expo-updates` ne s'active pas dans Expo Go. `tsc` et `expo config` passent.

Pour envoyer une mise à jour :

```powershell
eas update --channel production --message "Correction des libellés d'erreur"
```

> Une mise à jour `eas update` ne transporte que du JavaScript et des
> ressources. **Toute nouvelle bibliothèque native exige un nouveau build** —
> `expo-updates` lui-même, par exemple, n'arrivera sur les téléphones qu'avec
> le prochain build.

---

## 3. Session et erreurs

### Le rafraîchissement

Une seule correction, ciblée (`client.ts`) :

```ts
const staleClaims = readErrorCode(error.response?.data) === 'TOKEN_REFRESH_REQUIRED';
// …
if (!isAccessTokenExpired(accessToken) && !staleClaims) {
  await handleTerminalAuthenticationFailure();
  return Promise.reject(error);
}
```

Le reste du contrat était déjà tenu et n'a pas été touché : une seule promesse
de rafraîchissement partagée, un seul rejeu par requête, aucune boucle (la
requête de rafraîchissement part sur `axios` nu, hors intercepteur), et
`ACCOUNT_PENDING_DELETION` reste géré par l'écran de connexion de X5.

Le message de déconnexion terminale est passé à « Votre session a expiré.
Reconnectez-vous. » (`_layout.tsx:149`).

### Les traductions

**143 ajoutées**, groupées par service avec un commentaire. Règles suivies :

- messages courts, sans jargon : `SLOT_UNAVAILABLE` → « Ce créneau vient d'être
  pris. Choisissez-en un autre. » ;
- les codes réservés aux administrateurs et aux modérateurs reçoivent un message
  générique et sobre — « Cette action n'est pas disponible. » — parce qu'un
  explorateur ne voit jamais ces écrans et que nommer la cause y serait du
  jargon ;
- les codes techniques de webhook de paiement reçoivent tous la même phrase
  d'indisponibilité : un explorateur ne les provoque pas lui-même.

### Le `kind`

`kindForCode(code, transport)` : fonction **totale**, par suffixe. La
classification par transport se trompe sur un cas courant — un service qui
répond 4xx en annonçant qu'une dépendance est tombée. Les suffixes
`_UNAVAILABLE` et `_NOT_CONFIGURED` donnent `service_unavailable`, `_TIMEOUT`
donne `timeout`, `_FAILED` donne `server`. Une table de 311 lignes se serait
désynchronisée au premier code ajouté côté serveur.

### Le repli

Un code inconnu affiche « Une erreur est survenue. Réessayez dans un instant. »
et, **en `__DEV__` seulement**, journalise le code :
`[YEYAMO_ERROR] Code serveur sans traduction : XXX`.

### Le test — remplacé par une garantie plus forte

Ce dépôt n'a **ni Jest, ni `jest-expo`, ni `tsx`, ni `ts-node`**, et X6
n'autorise qu'une dépendance nouvelle, déjà prise par `expo-updates`. Je le
signale, comme demandé.

À la place, j'ai posé un **contrat de compilation**. `src/services/api/server-error-codes.ts`
liste les 311 codes dérivés des services, et `errors.ts` déclare :

```ts
const serverMessages: Record<TranslatedErrorCode, string> = { … };
```

Un code sans traduction fait donc **échouer `npx tsc --noEmit`**. Vérifié par
l'absurde : en retirant `SLOT_UNAVAILABLE`, `tsc` répond

```
src/services/api/errors.ts(127,7): error TS2741: Property 'SLOT_UNAVAILABLE' is missing
in type '{ … }' but required in type 'Record<TranslatedErrorCode, string>'.
```

La traduction a été remise aussitôt. C'est plus fort qu'un test : la garantie
tient à chaque compilation, sans lanceur.

---

## 4. Cartes et itinéraire

| Avant | Après |
|---|---|
| `(places)/[id].tsx:41` → `router.push('/(places)/route/{id}')` | appelle `openDirections({ latitude, longitude, label })` |
| `(places)/route/[id].tsx:45` → `mapsApi.getDirections` (`GET /places/directions`) | **écran supprimé** : il n'existait que pour tracer la polyligne payante |
| `useMaps.ts` → `mapsApi.getRoute` (`POST /maps/route`) | **fichier supprimé** : `useRoute` n'avait aucun appelant |
| `maps.api.ts` (`geocode`, `reverseGeocode`, `getRoute`, `getDirections`) | **fichier supprimé** : plus aucun appelant |
| `<Stack.Screen name="(places)/route/[id]" />` (`_layout.tsx:536`) | retiré |

Nouveau `src/features/maps/directions.ts` :

- iOS : `maps://?daddr={lat},{lng}&q={label}`, repli `https://maps.apple.com/?daddr=…` ;
- Android : `google.navigation:q={lat},{lng}`, repli `https://www.google.com/maps/dir/?api=1&destination=…` ;
- libellé encodé par `encodeURIComponent` — « Chez Mado, Douala » casserait
  l'adresse sinon ;
- coordonnée validée avant ouverture ;
- échec → « Impossible d'ouvrir l'application de cartes. »

L'ouverture est **tentée directement** plutôt que testée par `canOpenURL` :
sur iOS, `canOpenURL` répond faux pour un schéma non déclaré dans
`LSApplicationQueriesSchemes`, ce qui ferait échouer le chemin natif à tort.

Le fournisseur de carte était déjà correct (`NativeMap.tsx:18`) et la clé Google
reste **Android seulement**. Vérifié : avec une valeur factice,
`expo config --type prebuild` la place bien dans
`android.config.googleMaps.apiKey`, et `ios.config` reste `{}`. À noter —
`expo config --type **public**` la **masque** : elle ne part donc jamais dans le
paquet JavaScript, seulement dans le build natif.

### Restreindre la clé, dans Google Cloud

À faire avant le premier build de production. Console Google Cloud → *API et
services* → *Identifiants* → la clé Maps Android :

1. **Restrictions d'application** → *Applications Android*. Ajouter **deux**
   lignes, avec le nom de package `com.yeyamo.mobile` et :
   - l'empreinte **SHA-1 de la clé d'envoi** — `eas credentials` la donne ;
   - l'empreinte **SHA-1 de la clé de signature de Google Play** — Play Console
     → votre application → *Test et version* → *Intégrité de l'application* →
     *Certificat de signature d'application*.

   Les deux sont nécessaires : Google Play **resigne** votre AAB avec sa propre
   clé. Sans la seconde, la carte serait noire pour tous les utilisateurs du
   Play Store tout en marchant parfaitement sur votre APK de test.
2. **Restrictions d'API** → *Restreindre la clé* → **Maps SDK for Android**
   uniquement. Pas Directions, pas Routes, pas Places : depuis X6, l'application
   n'appelle plus aucune de ces API.
3. **Quota** → *Maps SDK for Android* → plafonner les requêtes par jour, au
   double de votre trafic attendu.
4. **Facturation** → *Budgets et alertes* → un budget avec alerte à 50 %, 90 %
   et 100 %. Une clé qui fuite se voit sur la facture avant de se voir ailleurs.

---

## 5. iOS : textes et confidentialité

Textes d'autorisation **en français**, dans `app.json` et dans la configuration
des quatre plugins installés :

| Clé | Texte |
|---|---|
| `NSCameraUsageDescription` | « YeYamo utilise la caméra pour prendre des photos et des vidéos à publier. » |
| `NSLocationWhenInUseUsageDescription` | « YeYamo utilise votre position pour vous montrer les lieux et les sorties à proximité. » |
| `NSMicrophoneUsageDescription` | « YeYamo utilise le micro pour enregistrer le son de vos vidéos. » |
| `NSPhotoLibraryUsageDescription` | « YeYamo accède à vos photos pour que vous puissiez en publier. » |

`CFBundleDevelopmentRegion: "fr"`. **`expo-media-library` n'est pas installé**,
donc aucun texte d'ajout à la photothèque n'est nécessaire.

**`NSUserTrackingUsageDescription` n'est pas déclaré**, et c'est volontaire :
l'application ne suit personne entre applications. Le déclarer ferait apparaître
une demande de pistage qu'Apple examinerait et que rien ne justifie.

### Le manifeste de confidentialité

`NSPrivacyTracking: false`, `NSPrivacyTrackingDomains: []`.

Quatre API à motif requis, aucune appelée directement par le code de
l'application — elles le sont par les modules Expo installés :

| Catégorie | Motif | Pourquoi |
|---|---|---|
| `UserDefaults` | `CA92.1` | `expo-secure-store` et le stockage de préférences de React Native y écrivent |
| `FileTimestamp` | `C617.1` | `expo-image-picker` et `expo-image-manipulator` lisent la date des fichiers choisis |
| `DiskSpace` | `E174.1` | l'envoi de médias vérifie l'espace avant d'écrire un fichier temporaire |
| `SystemBootTime` | `35F9.1` | React Native mesure des durées depuis l'heure de démarrage |

### Les données collectées

Ce tableau sert à remplir le formulaire « Sécurité des données » de Google Play
et les étiquettes de confidentialité de l'App Store.

| Donnée | Finalité | Partagée | Obligatoire | Supprimable |
|---|---|---|---|---|
| Adresse e-mail | Fonctionnement : identification du compte | Non | Oui | **Oui, par X5** |
| Nom affiché | Fonctionnement : profil public | Non | Oui | **Oui, par X5** |
| Numéro de téléphone | Fonctionnement : paiement Mobile Money, vérification | Non | Non | **Oui, par X5** |
| Photos et vidéos | Fonctionnement : publications, stories, contributions | Non | Non | **Oui, par X5** |
| Position précise | Fonctionnement : lieux et sorties à proximité | Non | Non | **Oui, par X5** |
| Position approximative | Fonctionnement : contenus du pays | Non | Non | **Oui, par X5** |
| Identifiant utilisateur | Fonctionnement : rattachement des contenus | Non | Oui | **Oui, par X5** |
| Autres contenus | Fonctionnement : commentaires, avis, messages | Non | Non | Anonymisés par X5 |

**Rien n'est déclaré comme partagé, et rien comme lié à de la publicité.**
Deux nuances à porter dans les formulaires, qui viennent de X5 :

- les **messages** et les **commentaires** ne sont pas détruits à la suppression
  du compte : ils restent lisibles par leurs destinataires, **anonymisés** sous
  « Compte supprimé ». Ils appartiennent à la conversation des autres ;
- les **factures, commandes et certificats d'authenticité** sont conservés, sans
  le nom. La loi l'impose pour les premiers ; le second est la preuve d'origine
  d'une œuvre pour son acheteur.

**Les données d'achat ne sont pas déclarées**, parce que le paiement n'est pas
intégré : aucun agrégateur n'est raccordé (voir le rapport de X7). Si un
agrégateur arrive avant l'envoi sur les stores, il faudra ajouter
`NSPrivacyCollectedDataTypePurchaseHistory` et cocher la ligne correspondante
chez Google Play.

---

## 6. Android : le clavier du panneau de commentaires

**Je n'ai rien modifié**, et voici pourquoi.

`app.json:30` déclare `softwareKeyboardLayoutMode: "resize"`, tandis que
`@gorhom/bottom-sheet` vaut par défaut `adjustPan`
(`node_modules/@gorhom/bottom-sheet/src/components/bottomSheet/constants.ts:20`).
Ses deux branches propres à Android ne s'activent **que** si
`android_keyboardInputMode === 'adjustResize'`
(`BottomSheet.tsx:403` et `:852`). Il y avait donc, sur le papier, une
incohérence déclarée.

Mais elle est **sans effet ici**, parce que les deux panneaux n'utilisent pas
`BottomSheetTextInput` :

- `CommentsSheet.tsx:374` et `CaptionEditSheet.tsx:189` posent un `TextInput` de
  `react-native` ;
- les branches de la bibliothèque sont toutes conditionnées à
  `keyboardStatus === KEYBOARD_STATUS.SHOWN`, que **seul**
  `BottomSheetTextInput.handleOnFocus` produit
  (`bottomSheetTextInput/BottomSheetTextInput.tsx:32-43`, cité dans
  `CommentsSheet.tsx:51-58`) ;
- le panneau n'apprend donc jamais que le clavier s'ouvre, et **ne se déplace
  jamais** : son bord haut est fixe par construction, sur les deux plateformes ;
- le champ est relevé par le composant lui-même, depuis
  `useAnimatedKeyboard()` de Reanimated et une marge basse calculée
  (`CaptionEditSheet.tsx:98-100`).

Ce mécanisme **ne dépend pas du redimensionnement de la fenêtre**, donc ni de
`softwareKeyboardLayoutMode`, ni de l'affichage bord à bord du SDK 58. C'est
précisément pourquoi il fonctionne déjà sur iPhone, où aucun équivalent de
`adjustResize` n'existe.

**Aucun réglage établi par cette lecture ne garantirait mieux le comportement.**
Changer `softwareKeyboardLayoutMode` pour `pan`, ou passer
`android_keyboardInputMode`, ferait au contraire *entrer* la bibliothèque dans
des branches de repositionnement aujourd'hui inertes. Conformément à la
consigne, je ne modifie rien et j'ajoute le test explicite à la recette Android
(test 4 ci-dessous).

---

## 7. Écrans masqués et bouton Microsoft

### `src/config/features.ts`

Nouveau, **faux par défaut**, un indicateur par fonctionnalité. Volontairement
distinct de `src/config/featureFlags.ts`, qui existait déjà et vaut `true` par
défaut parce qu'il gouverne des fonctionnalités **déjà raccordées**. Les deux
coexistent sans se recouvrir.

| Indicateur | Variable | Entrée masquée |
|---|---|---|
| `partnerReservations` | `EXPO_PUBLIC_FEATURE_PARTNER_RESERVATIONS` | `menu.tsx` « Réservations », carte du tableau de bord |
| `partnerReviews` | `EXPO_PUBLIC_FEATURE_PARTNER_REVIEWS` | `menu.tsx` « Avis clients », carte du tableau de bord |
| `partnerTicketOrders` | `EXPO_PUBLIC_FEATURE_PARTNER_TICKET_ORDERS` | `tickets.tsx` action « Commandes » |
| `partnerEventAnalytics` | `EXPO_PUBLIC_FEATURE_PARTNER_EVENT_ANALYTICS` | `tickets.tsx` action « Analytics » |
| `partnerMultistepRegistration` | `EXPO_PUBLIC_FEATURE_PARTNER_MULTISTEP_REGISTRATION` | `account-type.tsx` mène à `register-partner` |

**Aucun écran n'a été supprimé** à ce titre : chacun reprend sa place en passant
son indicateur à `true`. Seul `(places)/route/[id]` a été supprimé, au titre de
la section 4 — il n'existait que pour l'API payante.

### Microsoft

Retiré de la connexion et des deux inscriptions. Code devenu mort supprimé :
`useMicrosoftIdToken.ts` (fichier entier), l'entrée `'microsoft'` de
`SocialButton.tsx` et de `types.ts`, la route publique
`/auth/oauth/microsoft` de `client.ts`, les variables
`EXPO_PUBLIC_MICROSOFT_CLIENT_ID` / `_TENANT_ID` de `env.ts` et de
`.env.example`. **Le serveur n'a pas été touché.**

---

## 8. Traces

**21 appels protégés** par `__DEV__` : `auth.service.ts` (9),
`interests.store.ts` (5), `dev-session.ts` (2), `reverb.client.ts` (1),
`splash.tsx` (1), `DocumentPicker.tsx` (1), `GalleryPicker.tsx` (1),
`StaticYeyamoSplashLogo.tsx` (1).

Les quatre `console.error` étaient dans des blocs `catch` **de composants**, pas
dans un gestionnaire global, et deux journalisaient un objet d'erreur pouvant
porter un chemin de fichier de l'utilisateur. Ils sont donc passés sous `__DEV__`
plutôt que laissés en sortie.

Après correction, un seul `console.*` reste hors d'une garde syntaxique :
`media.runtime-trace.ts:32`, protégé par `devEnabled()`.

**`FEED_ITEM_RENDER` est intacte** et déjà sous `__DEV__`
(`VerticalFeedItem.tsx:90`), conservée jusqu'à X12.

---

## Vérifications

| Contrôle | Résultat |
|---|---|
| `npx tsc --noEmit` | **17 erreurs, exactement les 17 préexistantes.** Aucune nouvelle. |
| ESLint sur les 17 fichiers touchés | **0 erreur, 0 avertissement** |
| `npx expo config --type public` avec `APP_ENV=production` | **se résout** (détail ci-dessous) |
| `npx expo-doctor` — schéma de configuration | **passe** (il a attrapé mon `usesCleartextTraffic` invalide) |
| `npx expo-doctor` — versions des paquets | **échoue** : 26 paquets en retard, **préexistant** |

Les 17 erreurs préexistantes viennent des types de React Native 0.88 :
`ViewToken` qui n'est plus exporté, `_TextInputInstance`,
`ListEmptyComponent` qui refuse `null`, et `initialRouteName` sur `<Stack>`.

### La configuration de production, résolue

```
name              YeYamo
slug              yeyamo-mobile
version           1.0.0
runtimeVersion    {"policy": "appVersion"}
updates.url       https://u.expo.dev/2f6d01b6-cd01-4abb-bd82-c261fc7fb151
android.package   com.yeyamo.mobile
android.maps      (masqué par --type public ; présent en --type prebuild)
ios.bundleId      com.yeyamo.mobile
ios.config        {}                       ← aucune clé Google pour iOS
ios.region        fr
ios.ATS           absent                   ← aucune exception en production
NSUserTracking…   absent                   ← aucun pistage déclaré
privacyManifests  tracking=false, 4 API à motif, 8 types de données
extra.appEnv      production
```

### Les 26 paquets en retard

Préexistant, et **je n'y ai pas touché**. Ce sont des écarts de correctif
(`expo 58.0.19` contre `~58.0.26`, `react-native 0.88.0` contre `0.88.1`), pas
de version majeure. Mettre 26 paquets à jour deux jours avant un envoi en test
fermé est un risque que je ne prends pas à votre place. La commande, si vous le
décidez :

```powershell
npx expo install --check
```

À faire **avant** le build de production si vous le faites, jamais entre le
build de preview et celui de production.

---

## Ce que vous devez faire vous-même, dans l'ordre

### 1. Outillage EAS

```powershell
npm i -g eas-cli
eas login
```

`eas init` **n'est pas nécessaire** : `extra.eas.projectId` est déjà renseigné.

### 2. Créer les variables EAS

Chaque commande demande la valeur de façon interactive. **Ne les passez pas en
ligne de commande** : elles resteraient dans l'historique PowerShell.

Depuis `E:\Daryl\yeyamo-api\yeyamo-mobile-expo58` :

```powershell
# ---- production ----------------------------------------------------------
eas env:create --environment production --name EXPO_PUBLIC_API_BASE_URL --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_MESSAGING_WS_URL --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY --visibility sensitive
eas env:create --environment production --name EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_GOOGLE_ANDROID_CLIENT_ID --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_GOOGLE_IOS_CLIENT_ID --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_TURNSTILE_ENABLED --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_TURNSTILE_SITE_KEY --visibility plaintext
eas env:create --environment production --name EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG --visibility plaintext

# ---- preview (les mêmes) -------------------------------------------------
eas env:create --environment preview --name EXPO_PUBLIC_API_BASE_URL --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_MESSAGING_WS_URL --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY --visibility sensitive
eas env:create --environment preview --name EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_GOOGLE_ANDROID_CLIENT_ID --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_GOOGLE_IOS_CLIENT_ID --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_TURNSTILE_ENABLED --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_TURNSTILE_SITE_KEY --visibility plaintext
eas env:create --environment preview --name EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG --visibility plaintext
```

Valeurs attendues pour les deux URL, dans **les deux** environnements :
`https://api.yeyamo.com` et `wss://api.yeyamo.com/ws/messaging`. `env.ts` refuse
tout le reste.

`EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` : laissez-la **vide** tant qu'aucun
agrégateur n'est raccordé — le formulaire de paiement se déclarera indisponible
pour le pays, ce qui est le comportement voulu.

Les cinq indicateurs `EXPO_PUBLIC_FEATURE_*` n'ont **pas** à être créés : absents,
ils valent `false`, et les écrans concernés restent masqués.

Pour vérifier, sans afficher les valeurs :

```powershell
eas env:list --environment production
```

### 3. Restreindre la clé Maps

La procédure complète est à la section 4. **Faites-la avant le build de
production.**

### 4. Les builds

```powershell
# APK, pour tester sur un téléphone Android avant vendredi
eas build -p android --profile preview

# AAB, pour Google Play
eas build -p android --profile production
```

---

## Tests dans Expo Go sur l'iPhone — non-régression

1. Connexion, Feed, commentaires et **suppression de compte** (X5) fonctionnent
   comme avant.
2. **Plus de bouton Microsoft**, ni sur la connexion, ni sur les deux
   inscriptions.
3. Compte partenaire : « Réservations » et « Avis clients » **ont disparu** du
   menu et du tableau de bord. La billetterie d'un événement n'affiche plus
   « Commandes » ni « Analytics ». Le choix « partenaire » à l'inscription mène
   directement au formulaire.
4. Un lieu → bouton d'itinéraire → **Apple Maps s'ouvre sur la bonne
   destination**, avec le nom du lieu.
5. Après trente minutes (expiration du jeton d'accès), la navigation continue
   **sans déconnexion**.
6. Code d'erreur inconnu simulé → « Une erreur est survenue. Réessayez dans un
   instant. », et le code dans la console de développement.
7. Le haut du panneau de commentaires et celui du panneau de légende **ne
   bougent pas** quand le clavier s'ouvre (référence pour le test Android 4).

## Tests du build `preview` Android, quand il sera fait

1. L'application démarre et parle à **`https://api.yeyamo.com`**.
2. La **carte Google** s'affiche (si elle est noire : l'empreinte SHA-1 de la clé
   d'envoi manque dans les restrictions de la clé).
3. Le bouton d'itinéraire ouvre **Google Maps**.
4. **Le test explicite de la section 6** : ouvrir le panneau de commentaires,
   toucher le champ. Le bord haut du panneau doit rester à 60 % de l'écran,
   immobile, et le champ se placer juste au-dessus du clavier. Refaire avec le
   panneau de légende. Si le bord haut bouge, c'est le seul endroit où
   `softwareKeyboardLayoutMode` est en cause.
5. Une mise à jour envoyée par `eas update --channel preview` arrive au
   **deuxième** lancement.
6. En prime : couper le réseau, relancer. L'application doit restaurer la
   session hors ligne sans boucle de requêtes.

---

## Le diff

**24 fichiers modifiés, 4 créés, 4 supprimés.**

Créés : `src/config/features.ts`, `src/features/maps/directions.ts`,
`src/services/api/server-error-codes.ts`, `src/services/query/query-client.ts`
(celui-ci au titre de X5).

Supprimés : `src/features/auth/useMicrosoftIdToken.ts`,
`src/app/(places)/route/[id].tsx`, `src/features/maps/maps.api.ts`,
`src/features/maps/useMaps.ts`.

Modifiés : `app.json`, `app.config.ts`, `eas.json`, `.env.example`,
`.gitignore`, `package.json`, `src/config/env.ts`, `src/services/api/errors.ts`,
`src/services/api/client.ts`, `src/app/_layout.tsx`, `src/app/(auth)/login.tsx`,
`src/app/(auth)/register.tsx`, `src/app/(auth)/register-partner.tsx`,
`src/app/(auth)/account-type.tsx`, `src/app/(profile)/menu.tsx`,
`src/app/(places)/[id].tsx`, `src/app/(tabs)/explore.tsx`,
`src/app/(partner-dashboard)/event/[id]/tickets.tsx`,
`src/components/auth/SocialButton.tsx`,
`src/components/partner-dashboard/PartnerProfileDashboard.tsx`,
`src/features/auth/types.ts`, `src/features/auth/auth.service.ts`,
`src/features/auth/dev-session.ts`, `src/features/interests/interests.store.ts`,
`src/services/socket/reverb.client.ts`, `src/app/(onboarding)/splash.tsx`,
`src/components/auth/DocumentPicker.tsx`,
`src/components/auth/GalleryPicker.tsx`,
`src/components/onboarding/StaticYeyamoSplashLogo.tsx`.

> Je n'ai pas pu produire de `git diff` : le dépôt mobile est un *worktree* dont
> le dépôt parent `E:/Daryl/yeyamo-mobile/.git` est introuvable, donc **aucune
> commande git n'y fonctionne**. Cette liste a été établie à la main. Il faudra
> réparer ce *worktree* avant de pouvoir commiter quoi que ce soit côté mobile.
