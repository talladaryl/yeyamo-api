# Ce que Daryl doit faire lui-même

Tout ce qui ne peut pas se faire depuis le poste de développement : les commits, les
comptes chez Google, les variables EAS, le VPS, les builds, la Play Console.

**Dans l'ordre.** Chaque étape suppose la précédente faite.

---

## Étape 1 — Les commits

### 1.0 — D'abord, écarter les `.env` de l'index

Les fichiers `.env` ne doivent jamais être commités. Avant tout `git add`, retirez-les de
l'index au cas où un `git add .` les y aurait mis :

```bash
cd E:/Daryl/yeyamo-api
git reset -- .env yeyamo-mobile-expo58/.env yeyamo-admin/.env
git status --short | grep -E "^[AM].*\.env$" ; echo "(aucune ligne = aucun .env indexe)"
```

### 1.1 — `cloud-conf-yeyamo` en premier

**L'ordre n'est pas une préférence.** Le Config Server ne lit pas des fichiers locaux : il
lit un dépôt Git. Une modification restée dans votre copie de travail n'existe pas pour les
services déployés — et le symptôme trompe : tout démarre, tout se déclare sain, et
l'ancienne configuration s'applique. On cherche alors la panne dans le code.

```bash
cd E:/Daryl/yeyamo-api/cloud-conf-yeyamo
git status
git add application.properties
git commit -m "R2 : drapeau yeyamo.payments.enabled, ferme par defaut"
git push origin HEAD
cd ..
```

### 1.2 — Le dépôt principal, avec `git rm --cached`

`yeyamo-admin` est un dépôt Git **séparé**, déployé comme sa propre application Dokploy. Il
figure aujourd'hui dans l'index de `yeyamo-api` sans être un sous-module, ce qui donne un
`git status` trompeur.

```bash
cd E:/Daryl/yeyamo-api
# Retire l'entree de l'index SANS toucher aux fichiers sur le disque.
git rm --cached yeyamo-admin
# `.gitignore` porte deja `yeyamo-admin/`. Aucune entree n'est ajoutee a .gitmodules :
# ce n'est pas un sous-module.
git add -A
git status --short
git commit -m "R2 : recette avant deploiement, lots A a D"
git push origin fix/local-stack-bootstrap
```

Le message de commit complet, détaillé, est proposé dans `RAPPORT_R2.md`, section
« Les commandes à lancer, dans l'ordre ».

### 1.3 — `yeyamo-admin`, dans son propre dépôt

```bash
cd E:/Daryl/yeyamo-admin   # ou le chemin ou vous l'avez clone
git add -A
git status --short
git commit -m "R2 : refus de demarrer sans URL d'API, page de suppression de compte, paiements fermes"
git push origin HEAD
```

**`tsconfig.tsbuildinfo` apparaît modifié** : c'est un artefact de construction, suivi par
Git à tort (**R2-030**). Vous pouvez le laisser, ou l'écarter avec
`git reset -- tsconfig.tsbuildinfo`.

---

## Étape 2 — Google Cloud : les clés cartographiques

Console : `https://console.cloud.google.com`

### 2.1 — La clé Maps SDK for Android

1. **APIs & Services → Library** : activer **Maps SDK for Android**.
2. **APIs & Services → Credentials → Create credentials → API key**.
3. Nommer la clé, par exemple `yeyamo-android-maps`.
4. **Restreindre la clé** — c'est l'étape qu'on saute et qu'on regrette :
   - *Application restrictions* → **Android apps** ;
   - ajouter le nom du paquet **`com.yeyamo.mobile`** avec l'empreinte **SHA-1** ;
   - *API restrictions* → **Maps SDK for Android**, et rien d'autre.

**Deux empreintes SHA-1, pas une.** Les builds signés par EAS et ceux re-signés par Google
Play n'ont pas la même :

```bash
# L'empreinte du certificat de signature EAS
cd E:/Daryl/yeyamo-api/yeyamo-mobile-expo58
eas credentials
# Android -> le profil concerne -> Keystore -> lire SHA-1 Fingerprint
```

La seconde vient de la Play Console, après le premier envoi :
**Play Console → Configuration → Intégrité de l'application → Signature d'application →
Certificat de signature d'application → SHA-1**.

**Ajoutez les deux.** Avec la seule empreinte EAS, la carte s'affiche sur votre APK de test
et reste **grise** pour les utilisateurs du Play Store — un défaut qu'on ne découvre
qu'après publication.

### 2.2 — La clé serveur de géocodage

**Obligatoire** : `discovery-service` **refuse de démarrer** sans elle.
`GoogleMapsProperties` est un `record` dont le constructeur jette si la clé est vide, et
`discovery-service.properties:52` l'écrit sans valeur par défaut.

1. Activer **Geocoding API**.
2. Créer une **seconde** clé, distincte de celle d'Android.
3. La restreindre :
   - *Application restrictions* → **IP addresses**, avec l'adresse IP publique du VPS ;
   - *API restrictions* → **Geocoding API**.
4. La poser dans Dokploy sous le nom **`GOOGLE_MAPS_SERVER_API_KEY`**.

**Ne réutilisez pas la clé Android** : une clé restreinte à un paquet Android est refusée
quand elle vient d'un serveur, et une clé non restreinte est utilisable par n'importe qui.

### 2.3 — Les itinéraires : rien à faire

**Aucune clé n'est nécessaire.** Le mobile ouvre l'application de cartes du téléphone
(`src/features/maps/directions.ts`) et le site construit un lien `google.com/maps`. Aucun
client n'appelle la route serveur de calcul d'itinéraire.

`ORS_API_KEY` (OpenRouteService) reste donc **facultative** : à la laisser vide,
place-service démarre normalement et seule `GET /api/v1/places/directions` répond
indisponible — route que personne n'appelle. Voir la section « FACULTATIVES » de
`deploy/required-env.txt`.

---

## Étape 3 — Firebase : les notifications

Console : `https://console.firebase.google.com`

1. Créer un projet, ou réutiliser celui du projet Google Cloud de l'étape 2.
2. **Ajouter une application Android** :
   - nom du paquet : **`com.yeyamo.mobile`**, exactement ;
   - surnom : `YeYamo Android` ;
   - empreinte SHA-1 : celles de l'étape 2.1.
3. **Télécharger `google-services.json`.**
4. Le placer dans `E:/Daryl/yeyamo-api/yeyamo-mobile-expo58/google-services.json`.
   Il est déjà dans `.gitignore` — **ne le commitez pas.**
5. **Project settings → Cloud Messaging** : si *Firebase Cloud Messaging API (V1)* est
   désactivée, l'activer.
6. **Service accounts → Generate new private key** : télécharger le fichier JSON. C'est
   celui que réclamera `eas credentials` à l'étape 4.3.

**Le nom du paquet est définitif** dès le premier envoi sur Google Play. `com.yeyamo.mobile`
est déjà celui d'`app.json` : ne le changez pas.

---

## Étape 4 — EAS : les variables et les identifiants

```bash
cd E:/Daryl/yeyamo-api/yeyamo-mobile-expo58
eas login
```

### 4.1 — Le profil `preview`

```bash
# La cle Maps Android. Sans elle, le build S'ARRETE en la nommant (voulu).
eas env:create --scope project --name EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY \
  --type string --visibility sensitive --environment preview

# google-services.json, en variable de type FICHIER.
eas env:create --scope project --name GOOGLE_SERVICES_JSON \
  --type file --visibility secret --environment preview \
  --value ./google-services.json

# Les paiements restent fermes en V1.
eas env:create --scope project --name EXPO_PUBLIC_PAYMENTS_ENABLED \
  --type string --visibility plaintext --environment preview --value false

# Les adresses du backend. En `preview` et `production`, src/config/env.ts REFUSE de
# demarrer si elles ne sont pas en https/wss.
eas env:create --scope project --name EXPO_PUBLIC_API_BASE_URL \
  --type string --visibility plaintext --environment preview \
  --value https://api.yeyamo.com
eas env:create --scope project --name EXPO_PUBLIC_MESSAGING_WS_URL \
  --type string --visibility plaintext --environment preview \
  --value wss://api.yeyamo.com

# La connexion Google : un identifiant par plateforme.
eas env:create --scope project --name EXPO_PUBLIC_GOOGLE_ANDROID_CLIENT_ID \
  --type string --visibility sensitive --environment preview
eas env:create --scope project --name EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID \
  --type string --visibility sensitive --environment preview
eas env:create --scope project --name EXPO_PUBLIC_GOOGLE_IOS_CLIENT_ID \
  --type string --visibility sensitive --environment preview

# L'environnement de l'application. eas.json le pose deja par `env`, mais l'ecrire
# evite qu'un futur profil l'herite de travers.
eas env:create --scope project --name EXPO_PUBLIC_APP_ENV \
  --type string --visibility plaintext --environment preview --value preview
```

Sans `--value`, `eas env:create` demande la valeur de façon interactive : c'est préférable
pour une clé, qui ne reste alors pas dans l'historique de votre terminal.

### 4.2 — Le profil `production`

Les mêmes, avec `--environment production`. Le plus simple :

```bash
eas env:list --environment preview
# puis, pour chacune :
eas env:create --scope project --name <NOM> --type <TYPE> --visibility <VIS> \
  --environment production
```

La liste complète des noms, avec un commentaire pour chacun, est dans
`yeyamo-mobile-expo58/.env.example` — qui ne contient **que des noms**, aucune valeur.

### 4.3 — Les identifiants FCM

```bash
eas credentials
# Android -> production -> Google Service Account
#   -> "Manage your Google Service Account Key for Push Notifications (FCM V1)"
#   -> telecharger ou coller le fichier JSON de l'etape 3.6
```

À faire pour `preview` **et** `production` : sans cela, aucune notification n'arrive, et
l'application ne signale aucune erreur.

### 4.4 — Vérifier avant de construire

```bash
eas env:list --environment preview
```

Les six noms attendus au minimum : `EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY`,
`GOOGLE_SERVICES_JSON`, `EXPO_PUBLIC_PAYMENTS_ENABLED`, `EXPO_PUBLIC_API_BASE_URL`,
`EXPO_PUBLIC_MESSAGING_WS_URL`, `EXPO_PUBLIC_APP_ENV`.

---

## Étape 5 — Le VPS et Dokploy

Procédure complète : **`deploy/DEPLOIEMENT.md`**, les huit étapes dans l'ordre.

**Les trois conditions du GO du lot A, à relire avant de commencer** :

1. **`COMPOSE_PROFILES=core,discovery,social,experience`** doit être posée. Sans elle,
   `docker compose up -d` ne démarre **aucun** conteneur en production — sans erreur
   visible, parce que `docker-compose.production.yml` donne un profil à chacun des 41
   services.
2. **`./scripts/check-production-env.sh` doit sortir en 0** avant de construire les images.
   Les 36 variables obligatoires y sont nommées, avec la raison de chacune.
3. **`cloud-conf-yeyamo` doit être poussé avant les images** — l'étape 1.1 ci-dessus.

Deux rappels qui coûtent cher si on les oublie :

- **`MAIL_DELIVERY_ENABLED=true`**, sinon la vérification d'adresse et la réinitialisation
  de mot de passe ne fonctionnent pas. Les courriels sont seulement journalisés, sans
  erreur visible côté mobile.
- **`BOOKING_QR_SECRET` ne doit jamais changer après le lancement.** La changer invalide
  d'un coup **tous** les QR en circulation, et il n'y a pas de rattrapage : la signature est
  recalculée, pas stockée.

Le premier administrateur se crée par `deploy/ADMIN_BOOTSTRAP.md` — et le drapeau doit
être **repassé à `false`** juste après, sinon chaque redémarrage réécrit le mot de passe.

---

## Étape 6 — Les builds

### 6.1 — Le build `preview`

```bash
cd E:/Daryl/yeyamo-api/yeyamo-mobile-expo58
eas build --profile preview --platform android
```

Produit un **APK** installable directement sur un téléphone.

**Si une variable native manque, le build s'arrête tôt en la nommant** — c'est voulu
(R2-011 et R2-014). Avant, Gradle échouait tard sur un message qui parlait de plugin Google
et non de variable absente.

### 6.2 — La recette

Installer l'APK, puis dérouler **`docs/RECETTE_R2.md`**, colonne **production**.

**Tous les cas BLOQUANT doivent être verts avant l'étape 6.3.** Les trois qui ne peuvent se
vérifier que là, et nulle part avant :

| Cas | Pourquoi seulement ici |
|---|---|
| 9.1, la carte s'affiche | Expo Go emploie **sa** clé : une carte qui s'affiche dans Expo Go ne prouve rien sur la vôtre |
| 10.3, la notification arrive | demande `google-services.json` et FCM V1 |
| 3.6, la connexion Google | demande l'empreinte SHA-1 du certificat de signature |

### 6.3 — Le build `production`

```bash
eas build --profile production --platform android
```

Produit un **`.aab`** (Android App Bundle), le format exigé par le Play Store.
`autoIncrement: true` incrémente le `versionCode` tout seul : n'y touchez pas à la main.

---

## Étape 7 — La Play Console

`https://play.google.com/console`

### 7.1 — Créer l'application

**Toutes les applications → Créer une application.** Nom : **YeYamo**. Langue par défaut :
**français (France)**. Type : **Application**. Gratuite.

### 7.2 — La fiche du Play Store

`docs/store/FICHE_PLAY.md` porte la description courte, la description longue, la catégorie
et la liste des visuels avec leurs dimensions exigées.

Les trois visuels obligatoires :

| Visuel | Dimensions |
|---|---|
| Icône | **512 × 512 px** exactement, PNG 32 bits |
| Image de présentation | **1 024 × 500 px** exactement, sans canal alpha |
| Captures téléphone | **2 au minimum**, 8 au maximum |

**Aucune capture ne doit montrer un écran de paiement** : ils n'existent pas dans cette
version, et une capture qui en montrerait un serait une fonctionnalité annoncée mais
absente — motif de rejet.

### 7.3 — Sécurité des données

`docs/store/SECURITE_DES_DONNEES.md`, catégorie par catégorie, chaque réponse avec sa
preuve dans le code.

Le point qui demande le plus d'attention : les **pièces d'identité des partenaires** se
déclarent sous « Informations personnelles → **Pièce d'identité officielle** », et **non**
sous « Photos ». Le fichier est une image, mais Google classe par nature de l'information.

Les deux liens à saisir :

| Champ | Valeur |
|---|---|
| Politique de confidentialité | `https://yeyamo.com/confidentialite` |
| Suppression de compte | `https://yeyamo.com/suppression-compte` |

**Les deux pages doivent être en ligne avant l'envoi.** Un lien qui répond 404 au moment de
l'examen est un rejet immédiat, et c'est le défaut le plus fréquent de ce formulaire.
Vérifiez-les avec `./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com`,
point 7.

### 7.4 — Les déclarations

`docs/store/DECLARATIONS_PLAY.md` : achats intégrés (**non**), autorisations avec la
justification de chacune, classification du contenu, public cible (**18 ans et plus**),
publicités (**non**, vérifié — `ads-delivery-service` n'est pas déployé).

### 7.5 — L'accès pour les examinateurs

`docs/store/ACCES_APPLICATION.md`. Deux comptes : un explorateur et un partenaire **déjà
approuvé**.

**Créez-les et approuvez le partenaire avant l'envoi.** Un examinateur qui s'inscrirait
lui-même resterait bloqué sur « dossier en cours de vérification » et concluerait que
l'espace partenaire ne fonctionne pas.

**Les mots de passe se saisissent dans les champs de la Play Console**, qui les chiffre.
Ils ne figurent dans aucun fichier du dépôt, et ne doivent pas y figurer.

### 7.6 — L'envoi en test fermé

1. **Tests → Test fermé → Créer une version.**
2. Téléverser le **`.aab`** de l'étape 6.3.
3. Notes de version : ce que contient cette première version.
4. **Enregistrer**, puis **Envoyer pour examen**.

### 7.7 — Les 12 testeurs

1. **Test fermé → Testeurs → Créer une liste d'adresses e-mail.**
2. Ajouter **au moins 12** adresses Google distinctes.
3. Copier le **lien d'adhésion** et l'envoyer aux testeurs.

> **Les 14 jours ne commencent à courir qu'à partir du moment où les testeurs sont
> effectivement inscrits.** Google compte 14 jours consécutifs avec **au moins 12 testeurs
> ayant accepté l'invitation**. Ajouter les adresses ne suffit pas : chaque personne doit
> ouvrir le lien et accepter. Un testeur qui n'accepte jamais ne compte pas, et le
> compteur ne démarre pas.

Suivez l'acceptation dans **Test fermé → Testeurs**, puis relancez ceux qui manquent. C'est
l'étape où les 14 jours se perdent le plus souvent.

---

## Récapitulatif

| # | Étape | Où |
|---|---|---|
| 1 | Les trois commits, `.env` écartés, `cloud-conf` en premier | terminal |
| 2 | Clé Maps Android restreinte, clé serveur de géocodage | Google Cloud |
| 3 | `google-services.json`, clé FCM V1 | Firebase |
| 4 | Variables `preview` et `production`, `eas credentials` | EAS |
| 5 | Déploiement du backend et de `yeyamo-admin` | VPS, Dokploy |
| 6 | Build `preview`, recette, build `production` | EAS, téléphone |
| 7 | Fiche, sécurité des données, déclarations, accès, envoi, 12 testeurs | Play Console |
