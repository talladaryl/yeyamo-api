# Rapport de migration Expo SDK 57 → SDK 58

Date : 2026-10-27  
Projet : `E:\Daryl\yeyamo-mobile`  
Worktree de migration : `E:\Daryl\yeyamo-mobile-expo58`  
Branche de migration : `chore/expo-sdk58`

## Décision

**NO-GO — migration non validée.**

La migration a été isolée dans un worktree dédié. Les déclarations `package.json` et le
`package-lock.json` ont été préparés pour Expo SDK 58, mais l’installation complète des
dépendances n’a pas abouti. Les tests de compilation, lint et runtime SDK 58 ne sont donc
pas recevables.

## Référence et préservation

- Branche initiale : `daryl`, HEAD `39e3eb1c850e480b122423f1f96375a8017ed69b`.
- Référence locale avant migration : `codex/expo-sdk58-reference`, commit `02f17f3`.
- Cette référence contient les modifications mobiles préexistantes et `EXPO_57_TO_58_AUDIT.md`.
- L’arbre initial reste inchangé après préparation du worktree.
- Aucun fichier `.env` n’a été ajouté ou affiché ; `.env` reste ignoré.
- Le dépôt backend `E:\Daryl\yeyamo-api` n’a pas été modifié.

## Cause du blocage

1. `npm install expo@^58.0.0` a réussi et a installé `expo@58.0.19`.
2. `npx expo install --fix` a correctement calculé les versions SDK 58 et a mis à jour
   les déclarations racine et le lockfile.
3. L’installation interne npm a échoué avec `ERESOLVE` sur
   `@react-native-community/datetimepicker@9.2.1`, dont le peer optionnel
   `react-native-windows@0.85.0` entre en conflit avec `react-native@0.88.0`.
4. Aucune option `--force` ou `--legacy-peer-deps` n’a été utilisée.
5. Une relance réseau autorisée a dépassé 300 secondes. Une relance bornée ultérieure
   n’a pas pu être autorisée par l’environnement ; elle n’a donc pas été exécutée.

## Modifications préparées

Dans le worktree isolé uniquement :

- `package.json` : Expo `^58.0.19`, React `19.3.0`, React Native `0.88.0`, Expo Router
  `~58.0.26` et versions natives compatibles calculées par Expo.
- `package-lock.json` : résolution partielle correspondant à ces déclarations.
- `EXPO_58_MIGRATION_REPORT.md` : présent rapport.

Aucun fichier source, aucune configuration applicative, aucune URL d’API, aucun secret,
aucun contrat métier et aucun fichier backend n’a été modifié.

## Tests et preuves

| Contrôle | Résultat |
|---|---|
| Node | `v22.23.0` |
| npm | `10.9.8` |
| `npm install expo@^58.0.0` | Réussi, `expo@58.0.19` |
| `npx expo install --fix` | Échec `ERESOLVE` |
| `npm ls --depth=0` | Échec `ELSPROBLEMS` : `node_modules` contient encore plusieurs paquets SDK 57 invalides par rapport aux déclarations SDK 58 |
| `npx expo config --json` | Non concluant : délai dépassé à 60 s dans l’état partiellement installé |
| `git diff --check` worktree migration | Réussi |
| `git diff --check` arbre initial | Réussi |
| `git diff --check` backend | Réussi |

Non exécutés ou non validables : `npx expo-doctor`, `npx tsc --noEmit`, lint, tests
automatisés, prébuild natif, build Android/iOS, Expo Go, simulateur, device réel et EAS.

## Compatibilité et risques résiduels

La cible Expo 58 implique notamment React Native `0.88.0` et React `19.3.0`. Tant que
l’installation npm complète n’est pas réussie, il est impossible de confirmer la
compatibilité effective de Reanimated/Worklets, Gesture Handler, Maps, WebView, Router,
NativeWind, des plugins Expo, du TypeScript ou du bundler Metro.

Le risque principal est de reprendre avec un `node_modules` mélangé SDK 57/SDK 58. Il ne
faut pas lancer de build ou de test de release à partir de cet état.

## Reprise recommandée

Dans `E:\Daryl\yeyamo-mobile-expo58`, avec accès npm stable, résoudre le peer optionnel
`react-native-windows` puis relancer sans `--force` ni `--legacy-peer-deps` :

```powershell
npm install
npx expo install --fix
npm ls --depth=0
npx expo-doctor
npx tsc --noEmit
& .\node_modules\.bin\eslint.cmd src
git diff --check
```

La migration ne pourra être classée GO ou GO CONDITIONNEL qu’après une installation
complète et des résultats reproductibles de ces contrôles.

## Retour arrière

L’arbre initial n’a pas besoin de retour arrière : il est resté sur `daryl` et inchangé.
Pour annuler uniquement la préparation dans le worktree isolé, après sauvegarde éventuelle
du diff à examiner :

```powershell
git -C E:\Daryl\yeyamo-mobile-expo58 restore --source=codex/expo-sdk58-reference -- package.json package-lock.json
```

Le worktree et les branches locales de référence sont conservés volontairement afin de
permettre une reprise sans perte des changements préexistants. Aucun déploiement, push,
redémarrage ou publication d’image n’a été effectué.

## Diagnostic complémentaire du conflit npm

Les vérifications effectuées dans le worktree confirment :

- La branche active est bien `chore/expo-sdk58`.
- `react-native-windows` n’est ni déclaré directement dans `package.json`, ni présent
  dans `package-lock.json`, ni installé dans `node_modules`.
- `npm explain react-native-windows` ne trouve aucune dépendance installée correspondante.
- Le package installé est encore `@react-native-community/datetimepicker@9.1.0`, alors que
  `package.json` demande `9.2.1`.
- Le lockfile racine demande encore `9.1.0` et verrouille encore `9.1.0`.
- Les métadonnées locales du date picker montrent que `react-native-windows` est un peer
  optionnel, et non une dépendance runtime directe de Yeyamo.
- Les métadonnées npm de `datetimepicker@9.2.1` et `react-native-windows` ne sont pas
  disponibles dans le cache local. Les requêtes hors ligne échouent avec `ENOTCACHED`.

La version `react-native-windows@0.85.0` mentionnée par le journal `ERESOLVE` est donc une
version que npm tentait de résoudre pour le peer optionnel ; elle n’est pas une dépendance
présente dans le projet. Aucune correction de version n’a été appliquée sur cette seule
preuve, car cela risquerait de produire un lockfile non vérifiable.

La correction minimale fiable reste à effectuer avec un registre npm accessible : laisser
npm récupérer les métadonnées et l’archive exactes de `datetimepicker@9.2.1`, puis vérifier
la résolution complète. Il ne faut pas ajouter artificiellement `react-native-windows`, ni
revenir à `9.1.0` uniquement pour contourner le conflit attendu par Expo SDK 58.

## Reprise du 27-10-2026

L’installation a été retentée dans le worktree de migration, et non dans l’arbre initial.
L’arbre initial `E:\Daryl\yeyamo-mobile` est resté propre. Le registre est accessible après
neutralisation des variables proxy globales `HTTP_PROXY`, `HTTPS_PROXY` et `ALL_PROXY`, qui
pointaient vers `127.0.0.1:9`, avec un cache npm temporaire autorisé.

Résultats :

- Les métadonnées officielles de `datetimepicker@9.2.1` confirment le peer optionnel
  `react-native-windows: *`.
- Le registre ne propose actuellement que `react-native-windows@0.85.0`, dont le peer
  `react-native` est `^0.85.0`; il est incompatible avec RN `0.88.0`.
- `npm install` échoue encore avec `ERESOLVE` exactement sur cette résolution.
- `npm install --omit=peer` échoue également.
- `npm install --omit=optional` échoue également.
- Aucun fichier du worktree n’a été modifié par ces tentatives échouées.

La correction par `--force` ou `--legacy-peer-deps` reste explicitement exclue. La version
`datetimepicker@9.1.0` présente dans le lockfile est compatible par ses plages de peer, mais
elle n’est pas la version demandée par `expo install --fix` pour SDK 58 ; la choisir seulement
pour contourner npm ne serait pas une migration SDK 58 propre et reproductible.

La condition d’arrêt est donc atteinte : il faut soit une version DateTimePicker publiée
avec un peer Windows compatible avec RN `0.88.0`, soit une résolution npm officielle qui
ignore ce peer optionnel sans ignorer les autres peers. Aucune de ces deux conditions n’est
disponible avec npm `10.9.8` et les contraintes de cette mission.
