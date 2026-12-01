# Déclarations Play Console — réponses proposées

Play Console → **Contenu de l'application**. Chaque réponse est accompagnée de sa raison et
de sa preuve dans le code. Les justifications sont rédigées pour être collées telles quelles
dans les champs libres.

---

## 1. Achats dans l'application

| Question | Réponse |
|---|---|
| L'application contient-elle des achats intégrés ? | **Non** |
| L'application contient-elle des publicités ? | **Non** — voir §4 |

**Preuve.** La V1 n'encaisse rien : `yeyamo.payments.enabled=false` par défaut, et les
routes d'encaissement **refusent** (`@RequiresPayments`, `409 PAYMENTS_DISABLED` et
`422 PAID_TICKETS_DISABLED`). Aucune bibliothèque de facturation Google Play n'est
installée — aucune dépendance `com.android.billingclient` dans le projet.

**À savoir pour plus tard.** Un paiement de service — réserver une table, acheter un
billet d'événement — relève des **biens et services physiques**, et Google n'impose pas sa
facturation pour cela. Quand les paiements rouvriront en V1.1, la réponse à la première
question restera **Non** ; ce sont les « Informations financières » du formulaire Sécurité
des données qui changeront.

---

## 2. Autorisations et API sensibles

Trois autorisations sont demandées. Les deux premières ouvrent une boîte de dialogue au
moment où la fonctionnalité est utilisée, jamais au démarrage.

### Appareil photo — `android.permission.CAMERA`

> YeYamo utilise l'appareil photo pour deux usages : lire le code QR d'un billet ou d'une
> réservation lors du contrôle à l'entrée d'un événement, et prendre une photo ou une
> vidéo à publier. L'autorisation est demandée au moment où l'utilisateur ouvre le
> scanner ou choisit de prendre une photo, jamais au démarrage. Aucune image n'est
> capturée ni transmise sans action explicite de l'utilisateur.

Preuve : greffon `expo-camera` avec `cameraPermission`, scanner de QR dans l'espace
partenaire, `expo-image-picker` pour la publication.

### Position au premier plan — `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`

> YeYamo utilise la position de l'appareil pour afficher les lieux, les événements et les
> activités à proximité, et pour centrer la carte sur l'utilisateur. La position n'est lue
> que pendant l'utilisation de l'application : aucune collecte en arrière-plan, aucun
> suivi lorsque l'application est fermée. L'autorisation est facultative — l'application
> reste entièrement utilisable sans elle, la carte s'ouvre alors sur Douala.

**Ne déclarez PAS la position en arrière-plan.** Vérifié sur la configuration résolue
(`expo config --type prebuild`) :

- `useLocation.ts` n'appelle que `requestForegroundPermissionsAsync` ;
- le greffon `expo-location` porte `isIosBackgroundLocationEnabled: false`,
  `isAndroidBackgroundLocationEnabled: false`, `isAndroidForegroundServiceEnabled: false` ;
- la configuration résolue ne contient **ni** `ACCESS_BACKGROUND_LOCATION` **ni**
  `FOREGROUND_SERVICE_LOCATION`, et la seule clé iOS est
  `NSLocationWhenInUseUsageDescription`.

### Notifications — `android.permission.POST_NOTIFICATIONS`

> YeYamo envoie des notifications pour prévenir d'un message reçu, de la validation d'un
> dossier partenaire, de la confirmation d'une réservation et d'un rappel avant un
> événement réservé. L'autorisation est demandée au premier démarrage et reste
> révocable à tout moment dans les réglages du téléphone.

Cette autorisation est déclarée par le module `expo-notifications` lui-même
(`node_modules/expo-notifications/android/src/main/AndroidManifest.xml`) et fusionne au
moment de la compilation ; elle n'apparaît donc pas dans `app.json`.

### Micro — `android.permission.RECORD_AUDIO`

> Le micro sert uniquement à enregistrer la bande-son d'une vidéo que l'utilisateur filme
> lui-même pour la publier. YeYamo ne propose aucun enregistrement audio seul et ne capte
> jamais de son en dehors d'un enregistrement vidéo lancé par l'utilisateur.

### Stockage — `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`

Ajoutées par les greffons `expo-image-picker` et `expo-camera`, pour lire la photo choisie
et écrire le fichier temporaire d'une capture. Avec le `targetSdkVersion` actuel, Android
les cantonne automatiquement aux fichiers de l'application. **REPORTABLE (R2-033)** : les
retirer demanderait `android.blockedPermissions` et un essai sur appareil réel.

### Aucune API à usage restreint

| API restreinte | Utilisée ? |
|---|---|
| Service d'accessibilité | Non |
| `SMS` ou `CALL_LOG` | Non |
| `MANAGE_EXTERNAL_STORAGE` | Non |
| `QUERY_ALL_PACKAGES` | Non |
| `AlarmManager` exact | Non |
| Localisation en arrière-plan | **Non** — voir ci-dessus |

---

## 3. Classification du contenu

Questionnaire **IARC**. Réponses proposées, catégorie « Réseaux sociaux et communication » :

| Question | Réponse | Raison |
|---|---|---|
| Violence | Non | — |
| Contenu sexuel | Non | — |
| Langage grossier | Non | aucun contenu éditorial de ce type. La modération retire les signalements fondés |
| Substances contrôlées | Non | — |
| Jeux d'argent | Non | — |
| **Les utilisateurs peuvent-ils interagir ou échanger du contenu ?** | **Oui** | messagerie, commentaires, publications. C'est le point à ne pas minimiser |
| Les utilisateurs peuvent-ils partager leur position avec d'autres ? | **Oui, indirectement** | une publication ou un événement peut porter un lieu, choisi par l'auteur |
| L'application permet-elle d'acheter des biens numériques ? | Non | — |
| L'application donne-t-elle accès à des services financiers ? | Non | la V1 n'encaisse rien |

**Déclarez l'interaction entre utilisateurs.** Elle fait monter la classification, et c'est
normal pour une application sociale. La sous-déclarer est un motif de suspension après
publication — un risque bien plus coûteux qu'une classification d'un cran plus haute.

Les outils de modération existent et peuvent être cités : signalement d'une publication ou
d'un compte, blocage, mise en sourdine, et `moderation-trust-service` côté serveur.

---

## 4. Publicités

| Question | Réponse |
|---|---|
| L'application contient-elle des publicités ? | **Non** |

**Vérifié, pas supposé.** `ads-delivery-service` porte `profiles: ["advanced"]` dans
`docker-compose.production.yml`, et le déploiement V1 recommandé utilise
`COMPOSE_PROFILES=core,discovery,social,experience` — **le profil `advanced` n'en fait pas
partie**. Le service n'est donc pas démarré.

Et côté mobile, deux barrières indépendantes : `yeyamo.ads.enabled` vaut `false` par défaut
dans `feed-service.properties:42` et `discovery-service.properties:30`, ce qui câble le
client **à vide** (`NoOpAdsDeliveryClient`, annoté
`@ConditionalOnProperty(havingValue = "false", matchIfMissing = true)`) ; et
`EXPO_PUBLIC_ADS_DELIVERY_ENABLED=false` dans le modèle d'environnement du mobile.

Aucun SDK publicitaire n'est installé, donc **aucun identifiant publicitaire** n'est
collecté : la permission `com.google.android.gms.permission.AD_ID` n'est pas déclarée.

---

## 5. Public cible et contenu

| Question | Réponse | Raison |
|---|---|---|
| Tranches d'âge visées | **18 ans et plus** | — |
| L'application cible-t-elle les enfants ? | **Non** | — |
| Conçue pour les familles | **Non** | — |
| Contenu généré par les utilisateurs | **Oui** | avec signalement, blocage et modération |

**Pourquoi 18 ans et plus**, et pourquoi ne pas élargir : l'application permet d'échanger
des messages privés, de publier des photos et d'organiser des rencontres physiques
(« sorties »). Déclarer un public plus jeune activerait les exigences du programme
« Conçu pour les familles » — contrôle parental, modération renforcée, restrictions
publicitaires — que la V1 ne remplit pas.

La politique de confidentialité porte une rubrique 13 « Protection des mineurs ».

---

## 6. Données sensibles et conformité

| Déclaration | Réponse |
|---|---|
| Application financière | **Non** |
| Application de santé | **Non** |
| Application de rencontre | **Non** — les « sorties » sont des activités de groupe, pas de la mise en relation amoureuse |
| Application de VPN | **Non** |
| COVID-19 | **Non** |
| Prêt d'argent | **Non** |
| Actualités | **Non** |
| Gouvernement | **Non** |

---

## 7. Les deux liens obligatoires

| Champ | Valeur |
|---|---|
| **Politique de confidentialité** | `https://yeyamo.com/confidentialite` |
| **Suppression de compte** | `https://yeyamo.com/suppression-compte` |

Les deux pages existent en français et en anglais (`?lang=en`), sont liées depuis le pied
de page du site, et `scripts/smoke-test.sh` attend un 200 sur chacune des quatre adresses.

**La page de suppression doit être en ligne avant l'envoi.** Un lien qui répond 404 au
moment de l'examen est un motif de rejet immédiat, et c'est le défaut le plus fréquent de
ce formulaire.

---

## 8. Sécurité des données

Voir `docs/store/SECURITE_DES_DONNEES.md`, catégorie par catégorie, chaque réponse avec sa
preuve.

Le point qui demande le plus d'attention : les **pièces d'identité des partenaires** sont à
déclarer sous « Informations personnelles → Pièce d'identité officielle », et **non** sous
« Photos ». La raison est expliquée dans ce document.
