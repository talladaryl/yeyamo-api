# Audit de migration Expo SDK 57 → SDK 58

Date de l’audit : 2026-10-27  
Projet audité : `E:\Daryl\yeyamo-mobile`  
Périmètre : audit statique et diagnostics non destructifs uniquement.

## 1. Résumé exécutif

Le dépôt est un projet Expo SDK 57 managed/CNG : aucun dossier `ios/` ou `android/` n’est présent. Les versions déclarées et verrouillées sont cohérentes avec SDK 57 : Expo `57.0.22`, React Native `0.86.3` et React `19.2.3`.

La migration vers SDK 58 est envisageable, mais elle impose le réalignement du noyau Expo/RN/React et des modules natifs. SDK 58 cible React Native `0.88`, React `19.3.0` et Node.js `22.13.x` minimum sur la ligne Node 22.

**Conclusion actuelle : NO-GO pour lancer la migration dans l’arbre de travail actuel.** Le dépôt contient déjà des modifications locales non liées à cette mission, et la mission interdit toute migration. Le résultat est un **GO conditionnel** pour une branche/worktree propre après validation des points P1.

Le blocage Expo Go est réel : un client Expo Go SDK 58 ne peut pas exécuter ce projet SDK 57. La migration rétablira cette compatibilité, mais `@react-native-google-signin/google-signin` est un module natif absent d’Expo Go ; le parcours Google nécessitera donc un development build.

## 2. État vérifié du projet

### 2.1 Dépôt et outillage

| Élément | État constaté | Preuve |
|---|---|---|
| Dépôt mobile | Présent séparément du backend | `E:\Daryl\yeyamo-mobile\.git` |
| Gestionnaire | npm | `package.json`, `package-lock.json` |
| Verrouillage | `package-lock.json`, lockfile v3 | `package-lock.json:1-5` |
| Node actif | `v22.23.0` | `node --version` |
| npm actif | `10.9.8` | `npm --version` |
| Yarn/pnpm | Yarn installé, aucun `yarn.lock`/`pnpm-lock.yaml` | inventaire racine |
| TypeScript | `6.0.3` effectivement installé | `package.json:67`, lockfile |
| Dossiers natifs | Absents : `ios/` et `android/` | inventaire racine |
| CNG/EAS | Configuré; aucun binaire development build prouvé | `app.config.ts`, `eas.json` |

`package.json` ne déclare pas `engines`; la version Node n’est donc pas imposée automatiquement par le projet.

### 2.2 Configuration Expo

| Fichier | Constats |
|---|---|
| `package.json:15-67` | SDK 57, Router 57, RN 0.86.3, React 19.2.3 et modules Expo 57 |
| `app.json:2-102` | Identifiants iOS/Android, permissions, plugins Expo, typed routes |
| `app.config.ts:13-45` | Configuration dynamique; injecte les clés Maps depuis `EXPO_PUBLIC_*` |
| `babel.config.js:1-9` | `babel-preset-expo`, NativeWind et plugin Reanimated explicite |
| `metro.config.js:1-8` | `expo/metro-config`, NativeWind, extension asset `html` |
| `tsconfig.json:1-17` | `expo/tsconfig.base`, strict TypeScript, alias `@/*` |
| `eas.json:2-41` | Profils development/preview/production; development build activé |

`npx expo config --json` réussit localement. Le résultat calculé contient les plugins Expo et les clés Maps dans `ios.config`/`android.config`, mais **aucun plugin `react-native-maps` explicite**. La documentation SDK 58 décrit ce plugin pour injecter les clés lors d’un build; ce point doit être confirmé par un prebuild/build de branche, sans conclure à une panne certaine avant cette vérification.

### 2.3 État Git avant l’audit

Le mobile contenait déjà les modifications suivantes avant ce rapport :

```text
M src/app/(auth)/register-partner.tsx
M src/app/(auth)/verify-code.tsx
M src/features/auth/auth.api.ts
M src/features/auth/auth.service.ts
M src/features/auth/types.ts
M src/features/auth/useAuth.ts
M src/services/api/client.ts
M src/services/socket/reverb.client.ts
M src/services/storage/secure-store.ts
?? src/features/partner/partner-registration-draft.ts
```

Ces changements n’ont pas été réinitialisés, modifiés ni inclus comme changements SDK 58.

## 3. Versions et compatibilité des dépendances

Les versions « installées » proviennent du lockfile et de `npm ls --depth=0`. Les cibles SDK 58 ci-dessous proviennent des pages versionnées Expo SDK 58; aucune version cible non confirmée n’est présentée comme certaine.

### 3.1 Noyau Expo/RN et modules Expo

| Dépendance | Déclarée / installée | Cible SDK 58 confirmée | Action | Risque |
|---|---:|---:|---|---|
| `expo` | `~57.0.22` / `57.0.22` | `^58.0.0` | Mettre à jour en premier | P0 |
| `react-native` | `0.86.3` / `0.86.3` | `0.88` | Réaligner avec Expo 58 | P1 |
| `react` | `19.2.3` / `19.2.3` | `19.3.0` | Réaligner avec RN/Expo | P1 |
| `react-dom` | `19.2.3` / `19.2.3` | `19.3.0` à aligner | Vérifier si web conservé | P2 |
| `react-native-web` | `^0.21.0` / `0.21.2` | `0.21.0` dans la matrice | Résoudre par Expo | P2 |
| `expo-router` | `~57.0.21` / `57.0.21` | `~58.0.26` | Mettre à jour avec Expo | P1 |
| `expo-apple-authentication` | `~57.0.2` / `57.0.2` | `~58.0.2` | Mettre à jour | P1 |
| `expo-asset` | `~57.0.16` / `57.0.17` | `~58.0.18` | Mettre à jour | P2 |
| `expo-auth-session` | `~57.0.12` / `57.0.12` | `~58.0.14` | Mettre à jour | P1 |
| `expo-camera` | `~57.0.5` / `57.0.5` | `~58.0.12` | Mettre à jour et tester caméra/QR | P1 |
| `expo-constants` | `~57.0.17` / `57.0.18` | `~58.0.13` | Mettre à jour | P2 |
| `expo-crypto` | `~57.0.3` / `57.0.3` | `~58.0.7` | Mettre à jour | P2 |
| `expo-dev-client` | `~57.0.19` / `57.0.19` | `~58.0.15` | Recréer le development build | P1 |
| `expo-device` | `~57.0.2` / `57.0.2` | `~58.0.5` | Mettre à jour | P2 |
| `expo-font` | `~57.0.3` / `57.0.4` | `~58.0.10` | Mettre à jour et tester fonts | P2 |
| `expo-gl` | `~57.0.2` / `57.0.2` | `~58.0.3` | Mettre à jour; tester éditeur image | P2 |
| `expo-haptics` | `~57.0.3` / `57.0.3` | `~58.0.7` | Mettre à jour | P3 |
| `expo-image` | `~57.0.5` / `57.0.5` | `~58.0.17` | Mettre à jour et tester images | P1 |
| `expo-image-manipulator` | `~57.0.20` / `57.0.20` | `~58.0.15` | Mettre à jour; tester HEIC/JPEG | P1 |
| `expo-image-picker` | `~57.0.17` / `57.0.17` | `~58.0.10` | Mettre à jour; tester médias | P1 |
| `expo-linear-gradient` | `~57.0.2` / `57.0.2` | `~58.0.3` | Mettre à jour | P3 |
| `expo-linking` | `~57.0.10` / `57.0.10` | `~58.0.14` | Mettre à jour et tester deep links | P1 |
| `expo-location` | `~57.0.17` / `57.0.17` | `~58.0.19` | Mettre à jour; API stable | P1 |
| `expo-navigation-bar` | `~57.0.2` / `57.0.2` | `~58.0.4` | Mettre à jour et tester Android | P2 |
| `expo-notifications` | `~57.0.18` / `57.0.18` | `~58.1.6` | Mettre à jour; tester foreground | P1 |
| `expo-secure-store` | `~57.0.4` / `57.0.4` | `~58.0.2` | Mettre à jour et tester session | P1 |
| `expo-splash-screen` | `~57.0.9` / `57.0.9` | `~58.0.11` | Mettre à jour sans changer le comportement | P1 |
| `expo-status-bar` | `~57.0.1` / `57.0.1` | `~58.0.4` | Mettre à jour | P2 |
| `expo-video` | `~57.0.4` / `57.0.4` | `~58.0.12` | Mettre à jour et tester stories | P1 |
| `expo-web-browser` | `~57.0.3` / `57.0.3` | `~58.0.6` | Mettre à jour; tester OAuth | P1 |

Pour `expo-notifications`, SDK 58 change la présentation par défaut des notifications au premier plan. Le projet configure déjà explicitement `setNotificationHandler` dans `src/features/notifications/push.service.ts:22-31`; ce contrat doit être testé.

### 3.2 Bibliothèques natives et intégrations

| Dépendance | Installée | Référence SDK 58 / cible | Action | Risque |
|---|---:|---|---|---|
| `react-native-gesture-handler` | `2.32.0` | `~3.3.0` recommandé | Mettre à jour avec Expo; valider sheets/navigation | P1 |
| `react-native-reanimated` | `4.5.1` | `4.7.1` recommandé | Mettre à jour avec Worklets; revoir Babel | P1 |
| `react-native-worklets` | `0.10.1` | Version couplée à résoudre par l’installateur | Ne pas deviner la version | P1 |
| `react-native-safe-area-context` | `5.7.0` | `~5.10.1` recommandé | Mettre à jour; vérifier iPhone/web | P1 |
| `react-native-screens` | `4.26.2` | `~4.30.0` recommandé | Mettre à jour; tester Stack/modales | P1 |
| `react-native-svg` | `15.15.4` | `15.16.0` recommandé | Mettre à jour avec QR/SVG | P2 |
| `react-native-maps` | `1.27.2` | `1.29.11` recommandé | Mettre à jour; vérifier plugin/clé | P1 |
| `react-native-webview` | `13.16.1` | `14.0.1` recommandé | Mettre à jour; tester splash/OAuth | P1 |
| `@react-native-community/netinfo` | `12.0.1` | `12.0.1` recommandé | Conserver après validation | P2 |
| `@react-native-community/datetimepicker` | `9.1.0` | Cible Expo 58 non confirmée ici | Résoudre avec `expo install` | P1 |
| `@react-native-google-signin/google-signin` | `16.1.4` | Peer Expo >=52, RN `*` | Vérifier plugin; dev build requis | P1 |
| `@gorhom/bottom-sheet` | `5.2.14` | Peer Reanimated 4/Gesture >=2.16 | Conserver si peers passent | P1 |
| `react-native-qrcode-svg` | `6.3.21` | Peer RN >=0.63, SVG >=14 | Conserver après test RN 0.88 | P2 |
| `nativewind` | `4.2.5` | Non versionné par Expo SDK 58 | Conserver; valider Babel/Metro | P1 |

`react-native-reanimated@4.5.1` et `react-native-worklets@0.10.1` déclarent actuellement un peer React Native `0.83 - 0.86`. Ils ne peuvent donc pas être conservés tels quels avec RN 0.88; c’est une incompatibilité de migration confirmée par les métadonnées installées.

### 3.3 JavaScript et outillage

| Dépendances | Installées | Compatibilité/action |
|---|---:|---|
| `@expo/vector-icons` | `15.1.1` | Pas de cible SDK imposée; vérifier après `expo install --fix` |
| `@hookform/resolvers` | `5.4.0` | Indépendante d’Expo; conserver |
| `@react-navigation/bottom-tabs` | `7.18.18` | Aucun import applicatif direct trouvé; ne pas supprimer pendant l’audit |
| `@tanstack/react-query` | `5.101.0` | Indépendante d’Expo; conserver |
| `axios` | `1.18.0` | Indépendante; timeout réseau actuel 15 s |
| `react-hook-form` | `7.80.0` | Indépendante; conserver |
| `tailwindcss` | `3.4.19` | Couplée à NativeWind; valider transformer |
| `uuid`, `zod`, `zustand` | `14.0.1`, `4.4.3`, `5.0.14` | Indépendantes; conserver |
| `@expo/ngrok` | `4.1.0` | Optionnel; SDK 58 utilise un tunnel différent par défaut |
| `babel-preset-expo` | `57.0.11` | Aligner sur la ligne `58.x` |
| `eslint-config-expo` | `57.0.2` | Aligner sur la ligne `58.x` |
| `eslint` | `9.39.5` | Non versionné par Expo; conserver si config compatible |
| `@types/react` | `19.2.18` | Vérifier avec React 19.3 |
| `typescript` | `6.0.3` | Pas de cible Expo imposée; conserver d’abord |

Les versions finales doivent être produites par `npx expo install --fix` dans une branche dédiée puis enregistrées dans `package-lock.json`; aucune version non vérifiée ne doit être inventée.

## 4. Changements SDK 58 applicables

### 4.1 React Native et TypeScript

SDK 58 passe de RN 0.86 à RN 0.88, avec React 19.3.0. Le Strict TypeScript API de RN 0.87 devient le comportement par défaut : les deep imports `react-native/Libraries/*` deviennent des erreurs et certaines formes de types, notamment les refs, changent.

Le scan du dépôt ne trouve pas :

- `InteractionManager`;
- de deep imports `react-native/Libraries/*`;
- d’import `expo-router/react-navigation`;
- `withLayoutContext`;
- la prop RN `Modal animated`;
- les props RN `StatusBar` supprimées;
- l’export racine `Touchable`;
- `ImageBackground`.

Cela réduit le risque de correction obligatoire. Il reste nécessaire de compiler après l’upgrade, car les types des bibliothèques tierces et les refs peuvent changer sans être détectés par une recherche textuelle.

### 4.2 Expo Router

Le projet utilise Router de manière intensive : environ 195 fichiers de routes sous `src/app`, `Stack`, `Tabs`, `useRouter`, `useSegments`, `useLocalSearchParams`, redirections et routes typées.

Constats favorables :

- `unstable_settings.initialRouteName` existe déjà dans `src/app/_layout.tsx:53-55`;
- aucune API `expo-router/react-navigation` ni custom navigator détectée;
- la navigation utilise les APIs usuelles `useRouter`, `Stack`, `Tabs`, `Redirect` et `Href`.

Points à valider :

- SDK 58 rend l’état de navigation et les clés de routes plus déterministes;
- le dispatch de navigation est différé après commit;
- le rendu web devient `server` par défaut si `web.output` n’est pas fixé;
- les routes asynchrones sont activées par défaut sur web;
- les safe areas web ne sont plus fournies via `react-native-safe-area-context` comme auparavant.

Pour iOS/Android, aucun changement de code Router n’est démontré par l’audit. Pour préserver explicitement le comportement web antérieur, décider dans la branche de migration si `web.output: "static"` et la configuration Router correspondante doivent être déclarés.

### 4.3 Metro et Babel

`metro.config.js` utilise l’API standard Expo et le wrapper NativeWind. L’extension `html` est nécessaire au splash animé et aux WebViews locales. Aucun alias Metro concurrent n’a été trouvé.

`babel.config.js` possède deux presets et le plugin Reanimated explicite. La documentation SDK 58 indique que le plugin Reanimated est automatiquement configuré par `babel-preset-expo`; cette ligne doit donc être revue après la mise à niveau pour éviter une double configuration, mais ne doit pas être supprimée pendant cet audit.

Le transformateur Rust expérimental de SDK 58 ne s’applique pas automatiquement ici : le projet utilise des presets/plugins Babel personnalisés et Reanimated/Worklets. Il ne doit pas être activé dans la première migration.

### 4.4 iOS et Android

Le projet est managed/CNG : les projets natifs seront générés par prebuild/EAS. SDK 58 introduit des changements de cycle de vie iOS liés au SDK iOS 27, mais aucun `AppDelegate.swift` personnalisé ni dossier iOS n’existe dans ce dépôt. Le risque natif est inférieur à celui d’un projet bare, mais un nouveau development build est obligatoire.

La matrice officielle SDK 58 indique iOS `16.4+`, Xcode `26.4+`, Android `7+`, compile SDK `37` et target SDK `36`. Windows ne peut pas produire un build iOS local avec Xcode; la validation iPhone physique devra passer par EAS ou macOS.

## 5. Audit fonctionnel Yeyamo

| Fonctionnalité | Fichiers/dépendances observés | Risque | Tests nécessaires |
|---|---|---|---|
| Splash | `app.json:77-82`, route onboarding, `StartupSplash`, Splash, Asset, WebView | P1 | cold start, asset, tap, route, timers 2,6 s/6 s et splash natif |
| Authentification | `src/app/(auth)/*`, `src/features/auth/*`, AuthSession, Apple, Google natif, SecureStore, Axios | P1 | register/login, OTP, refresh, logout, reprise à froid, Apple iOS, Google dev build |
| Explorer/carte | `src/app/(explore)/map.tsx`, `places.tsx`, `src/components/maps/*`, `useLocation`, Maps/Location | P1 | permissions, Apple Maps iOS, Google Maps Android, markers/polyline, reprise réseau |
| Feed/publications | `src/features/feed/*`, `post/*`, Image, ImagePicker, ImageManipulator, Video | P1 | photo/vidéo, HEIC→JPEG, compression, preview, publication, reprise |
| Culture | `src/features/culture/*`, routes `culture*`, image/audio/video | P2 | listes, filtres, détails, audio, recettes, langues, médias |
| Messagerie | `src/features/chat/*`, `reverb.client.ts`, WebSocket, notifications | P1 | inbox, conversation, envoi, reconnexion, background, deep link |
| Réservations/paiements | `src/app/(bookings)/*`, ticketing, DateTimePicker | P1 | dates, validation, prix serveur, paiement, annulation, double soumission |
| Partenaire | routes partner/dashboard, bottom sheet, caméra, média, maps, SecureStore | P1 | profil, brouillons, médias, événements, dashboard, sheets |
| Interface générale | `_layout.tsx`, NativeWind, Reanimated, Gesture, Screens, Safe Area | P1/P2 | thème, tabs, modales, clavier, safe areas iPhone, gestes, retour |

### Auth et réseau

Le client utilise Axios avec base URL calculée dans `src/config/env.ts:14-43`, préfixe `/api/v1`, timeout de 15 secondes, injection JWT, refresh single-flight et `X-Correlation-ID` (`src/services/api/client.ts:163-300`). Aucun endpoint, contrat API ou logique HTTP 503 ne doit être changé par cette migration.

SDK 58 change le comportement de `NODE_ENV` dans Expo CLI et le chargement des fichiers `.env`. Le projet lit surtout `EXPO_PUBLIC_*`, mais `eas.json` ne définit explicitement que les URL production. Avant un build, vérifier que les variables publiques Maps, OAuth et Turnstile attendues sont présentes dans l’environnement EAS approprié. Aucune valeur de secret n’est reproduite dans ce rapport.

## 6. Cartographie des fichiers à modifier après approbation

La mission actuelle n’a modifié aucun de ces fichiers. Dans une migration contrôlée, la liste prévisionnelle est :

### Modifications attendues

1. `package.json` : Expo 58, RN 0.88, React 19.3.0 et versions SDK 58.
2. `package-lock.json` : verrouillage reproductible correspondant.
3. `app.config.ts` et/ou `app.json` : plugin `react-native-maps` si le prebuild confirme que les champs actuels ne suffisent pas; éventuelle déclaration du comportement web.
4. `babel.config.js` : uniquement si la configuration Reanimated/NativeWind SDK 58 le requiert.
5. `tsconfig.json` : uniquement si des erreurs RN Strict TypeScript API apparaissent.
6. `eas.json` : uniquement pour expliciter un profil development build iPhone physique ou les variables nécessaires.

### Fichiers à ne pas modifier a priori

- `src/services/api/client.ts` et `src/config/env.ts` : aucun changement réseau requis;
- `src/features/auth/*` : aucune incompatibilité Expo directe trouvée;
- `src/app/(onboarding)/splash.tsx` et `src/components/onboarding/StartupSplash.tsx` : préserver le comportement;
- routes métier, contrats API et backend : hors périmètre.

Une modification source ne sera justifiée que par une erreur reproductible de compilation ou un test fonctionnel SDK 58.

## 7. Plan de migration contrôlée

### Phase 1 — Sécurisation

Commandes recommandées, non exécutées :

```powershell
git status --short
git diff --check
git switch -c chore/expo-sdk58
```

Ne pas lancer la migration dans l’arbre actuellement modifié. Créer une branche ou un worktree depuis un état documenté, en conservant séparément les modifications locales existantes.

### Phase 2 — Dépendances

```powershell
npm install expo@^58.0.0
npx expo install --fix
npm ls --depth=0
npx expo-doctor
```

Ces commandes sont des commandes de migration; elles n’ont pas été exécutées. Elles doivent être faites une seule fois dans la branche dédiée. Ne pas mettre à jour React Native, Reanimated, Worklets ou les modules Expo isolément.

### Phase 3 — Adaptation conditionnelle

1. Corriger les erreurs TypeScript RN 0.88 strictes uniquement après compilation.
2. Vérifier le plugin Maps et la présence des clés dans le prebuild généré.
3. Revoir la ligne Reanimated de `babel.config.js` selon la sortie SDK 58.
4. Fixer explicitement le comportement web si le rendu SDK 57 doit être conservé.
5. Ne pas toucher aux endpoints, JWT, contrats API, temporisations du splash ou logique métier.

### Phase 4 — Vérifications statiques

```powershell
npx expo config --json
npx expo-doctor
npm ls --depth=0
npx tsc --noEmit
npx eslint src
git diff --check
```

### Phase 5 — Development build iOS

Sur Windows, utiliser macOS ou EAS; ne pas prétendre qu’un test iPhone physique a été exécuté localement :

```powershell
eas build --profile development --platform ios
npx expo start --dev-client
```

Pour un smoke test Expo Go sans Google Sign-In natif, lancer le projet après l’upgrade avec le client SDK 58 correspondant. Le parcours Google doit être testé dans le development build.

### Phase 6 — Android

```powershell
eas build --profile development --platform android
npx expo start --dev-client
```

Tester les permissions, Maps Google, caméra, QR, notifications, navigation immersive et date picker sur appareil réel; ne pas se limiter au web ou à un émulateur sans Google Play Services.

## 8. Plan de validation fonctionnelle

### iOS prioritaire

- démarrage à froid et splash natif/custom sans changement visuel ni temporisation;
- onboarding, inscription, login, OTP, refresh, logout et reprise SecureStore;
- Apple Sign-In et Google Sign-In dans le bon type de build;
- Feed, images, vidéos, stories, WebView Turnstile et upload HEIC;
- Explorer, permission localisation, Apple Maps, markers, polyline et fiches;
- notifications : permission, réception foreground, tap et navigation profonde;
- messagerie : connexion, envoi, reconnexion après background et notification;
- formulaires, clavier, modales, bottom sheets, safe areas et tabs;
- réservations, date picker, prix serveur et paiement existant sans double soumission.

### Android secondaire

Rejouer les mêmes parcours avec, en plus, Google Maps API key, permissions Android, caméra/QR, navigation bar immersive, notification channels et comportement R8 du release build. SDK 58 active R8 par défaut pour les releases; les modules réfléchis doivent être vérifiés dans le build release.

### Critères de réussite

- `expo-doctor` sans erreur bloquante;
- lockfile propre et `npm ls` sans conflit de peer critique;
- TypeScript et ESLint sans erreur;
- Expo config résolue sans variable obligatoire manquante;
- development build iOS installé sur iPhone physique;
- parcours critiques réussis sur iOS et Android;
- aucune modification backend, API, secret ou contrat public;
- diff limité aux fichiers de migration approuvés.

## 9. Rollback

Ne pas exécuter maintenant. Une migration doit être faite dans une branche/worktree dédié. Le rollback doit restaurer uniquement les fichiers de migration (`package.json`, `package-lock.json`, `app.json`, `app.config.ts`, `babel.config.js`, `metro.config.js`, `tsconfig.json`, `eas.json` si modifiés), sans effacer les changements locaux métier.

Procédure recommandée après création d’un point de référence :

```powershell
git status --short
git diff --check
git switch <branche-pre-migration>
git restore --source <sha-pre-migration> -- package.json package-lock.json app.json app.config.ts babel.config.js metro.config.js tsconfig.json eas.json
Remove-Item -Recurse -Force .expo
Remove-Item -Recurse -Force node_modules
npm ci
npx expo start --clear
```

Les suppressions ne doivent être exécutées que dans le worktree de migration après vérification du chemin. Elles ne doivent pas être appliquées à l’arbre actuel. Aucun rollback n’a été exécuté.

Pour un projet CNG, ne pas conserver des dossiers `ios/`/`android/` générés avec SDK 57 dans un worktree SDK 58; les régénérer depuis la configuration approuvée. Dans ce dépôt, ces dossiers sont absents au début de l’audit.

## 10. Risques classés

| Niveau | Risque | État |
|---|---|---|
| P0 | Expo Go SDK 58 contre projet SDK 57 | Confirmé; bloque le développement actuel |
| P0 | Lancer la migration dans un arbre déjà modifié | Confirmé; interdit par la stratégie de l’audit |
| P1 | RN 0.86→0.88 et React 19.2→19.3 | Confirmé; compilation et types à refaire |
| P1 | Reanimated/Worklets et Gesture Handler non alignés RN 0.88 | Confirmé par peers/recommandations SDK 58 |
| P1 | Router 58 et navigation/safe areas web | Applicable; aucune API interdite détectée |
| P1 | `react-native-maps` et injection des clés de build | À confirmer par prebuild; iOS/Android sensibles |
| P1 | Google Sign-In natif non disponible dans Expo Go | Confirmé; development build requis |
| P1 | Caméra, WebView, vidéo, image picker et notifications | Modules natifs; tests appareil obligatoires |
| P2 | `web.output` non fixé et changement de défaut Router web | Applicable au web |
| P2 | `NODE_ENV`/`.env` et variables EAS | À contrôler avant chaque build |
| P2 | R8 Android release | À contrôler dans un build release |
| P3 | Transformateur Rust/Noxcturnal | Optionnel; ne pas activer en première migration |

## 11. Diagnostics exécutés et limites

### Réussis

- inventaire des fichiers de configuration et dépendances;
- `npm ls --depth=0` : exit `0`;
- `npx tsc --noEmit` : exit `0`;
- `npx expo config --json` : exit `0`;
- ESLint direct `node_modules/.bin/eslint.cmd src` : exit `0`, 0 erreur et 2 avertissements préexistants (`src/features/feed/useFeed.ts:1:41`, `src/features/partner-dashboard/partner.api.ts:38:14`);
- `git diff --check` : exit `0`;
- scan des APIs RN/Router retirées ou déconseillées : aucune occurrence applicative détectée parmi les motifs contrôlés.

### Non exécutés ou non concluants

- aucune installation, migration, prebuild, build EAS ou build natif;
- aucun démarrage Expo Go, development build, iPhone physique ou appareil Android;
- aucun test fonctionnel réel de Maps, OAuth, push, caméra, vidéo, paiement ou WebSocket;
- `npx expo-doctor` n’a pas pu être exécuté : paquet absent du cache et accès réseau de l’environnement échoué;
- `npm run lint` (`expo lint`) est resté bloqué après le chargement de `.env`; le lint direct a néanmoins terminé avec exit `0`;
- aucun service backend n’a été modifié, redémarré ou appelé pour contourner le périmètre.

## 12. Sources officielles consultées

- [Expo SDK 58 reference](https://docs.expo.dev/versions/v58.0.0/)
- [Expo SDK 58 changelog](https://expo.dev/changelog/sdk-58)
- [Expo upgrade walkthrough](https://docs.expo.dev/workflow/upgrading-expo-sdk-walkthrough/)
- [Expo Router SDK 57 → 58 migration](https://docs.expo.dev/router/migrate/sdk-57-to-58/)
- [SDK 58 Expo Router](https://docs.expo.dev/versions/v58.0.0/sdk/router/)
- [SDK 58 react-native-maps](https://docs.expo.dev/versions/v58.0.0/sdk/map-view/)
- [SDK 58 Reanimated](https://docs.expo.dev/versions/v58.0.0/sdk/reanimated/)
- [SDK 58 Safe Area Context](https://docs.expo.dev/versions/v58.0.0/sdk/safe-area-context/)
- [SDK 58 Screens](https://docs.expo.dev/versions/v58.0.0/sdk/screens/)
- [SDK 58 Gesture Handler](https://docs.expo.dev/versions/v58.0.0/sdk/gesture-handler/)
- [SDK 58 WebView](https://docs.expo.dev/versions/v58.0.0/sdk/webview/)

## 13. Conclusion GO / NO-GO

**État de l’audit : terminé.** La seule modification autorisée par la mission est ce fichier `EXPO_57_TO_58_AUDIT.md`.

- **Migration possible :** oui, après alignement du noyau Expo/RN/React, des modules Expo et des bibliothèques natives.
- **Migration immédiate :** NO-GO dans l’arbre actuel, car il est déjà modifié et aucun upgrade ne doit être exécuté pendant cet audit.
- **Obstacle actuel :** incompatibilité Expo Go SDK 57/58; Google Sign-In exige en plus un development build.
- **Modification métier/API :** non nécessaire d’après l’audit; réseau, JWT et contrats restent hors périmètre.
- **Risque global :** moyen à élevé, principalement RN 0.86→0.88, modules natifs, Maps et Router.
- **Condition de lancement :** branche/worktree propre, versions résolues par SDK 58, `expo-doctor`, TypeScript, lint, prebuild et tests iOS physiques réussis avant toute décision de déploiement.
