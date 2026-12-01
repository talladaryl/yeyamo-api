# Formulaire « Sécurité des données » — Play Console

Les réponses à saisir dans Play Console → **Contenu de l'application** → **Sécurité des
données**. Chaque réponse cite sa preuve dans le code ; aucune n'est supposée.

**Version concernée : V1.** Elle ne prend **aucun paiement** (voir `RAPPORT_R2.md`, lot B),
et le profil compose `advanced` — qui porte `ads-delivery-service` — **n'est pas déployé**
(`docker-compose.production.yml`, `ads-delivery-service` : `profiles: ["advanced"]`).

---

## Les trois réponses globales, en tête du formulaire

| Question | Réponse | Preuve |
|---|---|---|
| Vos données sont-elles chiffrées en transit ? | **Oui** | tout passe par HTTPS ; `src/config/env.ts` **refuse de démarrer** si l'adresse du serveur n'est pas en `https://` en `preview` et `production` |
| Fournissez-vous un moyen de demander la suppression des données ? | **Oui** | `https://yeyamo.com/suppression-compte`, et l'écran `src/app/(profile)/delete-account.tsx` |
| Vos données sont-elles transmises à des tiers ? | **Oui, en partie** | détaillé ligne par ligne ci-dessous |

Google distingue **« partagé »** — transmis à un tiers pour **son** usage — de **« traité
par un sous-traitant »**, qui n'est pas un partage. Les colonnes ci-dessous emploient cette
distinction, et c'est ce qui explique les « Non » de la colonne « Partagé » : Cloudflare R2
héberge, Expo délivre, ils n'exploitent rien pour leur compte.

---

## Catégorie « Informations personnelles »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Adresse e-mail** | Oui | Non | **Obligatoire** | création du compte, connexion, vérification de l'adresse, réinitialisation du mot de passe, confirmation de suppression | `register.tsx`, `AccountDeletionService` ; transmise au relais d'envoi d'e-mails, qui est un sous-traitant |
| **Nom ou pseudonyme** | Oui | Non | **Obligatoire** | identifier l'auteur d'une publication, d'un commentaire, d'une réservation | `UserProfile.displayName` |
| **Numéro de téléphone** | Oui | Non | **Facultatif** | contact d'un partenaire, et le champ Mobile Money — **inerte en V1** | `UserProfile`, `MobileMoneyForm.tsx` |
| **Autres informations** (biographie, photo de profil, centres d'intérêt) | Oui | Non | **Facultatif** | personnalisation du profil et des recommandations | `UserProfile.bio`, `avatarUrl` |

Pour chacune : **suppression possible — Oui** (voir la page de suppression).

---

## Catégorie « Informations financières »

| Type de donnée | Collecté | Preuve |
|---|---|---|
| Informations de paiement | **Non** | **Vérifié** : aucun champ de carte bancaire n'existe dans l'application. Recherche de `cardNumber`, « numéro de carte », « carte bancaire », `credit card` sur `src/` : **aucun résultat** |
| Historique d'achats | **Non** | la V1 n'encaisse rien. `yeyamo.payments.enabled=false`, et les routes d'encaissement **refusent** (`@RequiresPayments`) |
| Solvabilité, autres informations financières | **Non** | — |

Le seul champ de la famille paiement est le trio Mobile Money — opérateur, numéro,
pays — porté par `MobileMoneyForm.tsx`. En V1, **aucun des cinq écrans qui le présentaient
ne l'affiche** : les réservations se font sans acompte et les billets payants ne sont pas
en vente. Il n'y a donc rien à déclarer ici, et c'est un fait vérifié, pas une intention.

**Si les paiements rouvrent en V1.1, cette section devra être redéclarée** avant la mise à
jour : « Informations de paiement », collecté, non partagé, obligatoire pour la
transaction.

---

## Catégorie « Position »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Position approximative** | Oui | Non | **Facultatif** | afficher les lieux et les sorties à proximité | `useLocation.ts`, `Accuracy.Balanced` |
| **Position précise** | Oui | Non | **Facultatif** | centrer la carte sur l'utilisateur | `ACCESS_FINE_LOCATION` |

**Point important pour le formulaire** : l'application demande **uniquement** la position
au **premier plan**. `useLocation.ts` n'appelle que `requestForegroundPermissionsAsync` ;
le greffon `expo-location` est configuré avec `isIosBackgroundLocationEnabled: false`,
`isAndroidBackgroundLocationEnabled: false` et `isAndroidForegroundServiceEnabled: false`.
Vérifié sur la configuration résolue (`expo config --type prebuild`) : seule
`NSLocationWhenInUseUsageDescription` est présente, et il n'y a ni
`ACCESS_BACKGROUND_LOCATION` ni `FOREGROUND_SERVICE_LOCATION`.

Ne cochez donc **pas** la position en arrière-plan. La cocher déclencherait la procédure
d'autorisation sensible de Google Play, pour un usage que l'application n'a pas.

---

## Catégorie « Photos et vidéos »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Photos** | Oui | Non | **Facultatif** | publier dans le fil, illustrer un lieu, un événement ou une offre | `expo-image-picker`, `media-service` |
| **Vidéos** | Oui | Non | **Facultatif** | publier dans le fil | `expo-video`, `media-service` |

Stockées chez **Cloudflare R2**, sous-traitant d'hébergement. Deux espaces distincts :
public pour les contenus publiés, **privé** pour les documents de vérification des
partenaires.

Suppression : **Oui**. À l'effacement du compte, les fichiers **et leurs vignettes** sont
retirés du stockage, pas seulement marqués supprimés
(`media-service/.../AccountLifecycleService.erase()`).

---

## Catégorie « Messages »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Autres messages dans l'application** | Oui | Non | **Facultatif** | la messagerie entre utilisateurs | `messaging-service` |

Suppression : **partielle, et il faut le déclarer ainsi.** À l'effacement du compte,
l'appartenance aux conversations est supprimée, mais **le texte des messages reste**,
affiché sous « Compte supprimé ». La raison est documentée dans le code : les supprimer
détruirait la conversation de **tous les autres participants**. La page
`/suppression-compte` le dit explicitement, rubrique 5.

---

## Catégorie « Photos » — les pièces d'identité des partenaires

**La catégorie Google proposée : « Informations personnelles » → « Pièce d'identité
officielle » (*Government ID*).**

Pourquoi celle-là et pas « Photos » : le fichier est techniquement une image, mais Google
classe par **nature de l'information**, pas par format. Déclarer une carte nationale
d'identité comme une simple « photo » sous-déclarerait la sensibilité de la collecte, et
c'est le genre d'écart qui vaut un rejet ou une suspension après coup.

| Question | Réponse |
|---|---|
| Collecté | **Oui** |
| Partagé | **Non** |
| Obligatoire | **Obligatoire**, mais seulement pour qui demande un espace **partenaire professionnel**. Un explorateur ordinaire n'en fournit jamais |
| Finalité | **Gestion du compte** — vérifier que la personne derrière un espace partenaire est bien celle qu'elle annonce |
| Chiffré en transit | **Oui** |
| Suppression possible | **Oui, sur demande** à `support@yeyamo.com` |

Les faits à connaître avant de remplir, tous relevés dans le code :

- stockées hors base, sur un volume du serveur : `PARTNER_DOCUMENT_ROOT:
  /app/data/partner-documents` (`docker-compose.production.yml:274`) ;
- servies avec `Cache-Control: no-store`, `Pragma: no-cache` et
  `X-Content-Type-Options: nosniff` (`AdminPartnerController.java:91-93`) ;
- **jamais publiques** : aucune page ni écran ne les expose ;
- accès réservé à `ADMIN` et `SUPER_ADMIN`. **`SUPPORT` est explicitement refusé**, ce que
  dix cas de `AdminPartnerSecurityTest` affirment ;
- chaque consultation est journalisée : `event=PARTNER_KYC_DOCUMENT_VIEWED adminId=…` ;
- **aucune purge automatique n'existe** dans le code. La réponse « supprimé sur demande »
  est donc exacte ; répondre « supprimé automatiquement après N mois » serait faux.
  C'est **R2-037**, à traiter en V1.1.

---

## Catégorie « Identifiants »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Identifiants utilisateur** | Oui | Non | **Obligatoire** | identifier le compte entre les services | `authUserId` dans tous les événements |
| **Identifiants d'appareil** | Oui | **Non** | **Facultatif** | le jeton de notification poussée | `expo-notifications` ; Expo le reçoit comme sous-traitant de distribution |

Le jeton n'est pas un identifiant publicitaire et ne sert à aucun suivi. Il est **effacé
dès la demande de suppression de compte**, pas au bout des 30 jours
(`notification-service/.../AccountLifecycleService`).

---

## Catégorie « Activité dans l'application »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Interactions dans l'application** | Oui | Non | **Facultatif** | « j'aime », favoris, partages, participations | `interaction-service` |
| **Contenu généré par l'utilisateur** | Oui | Non | **Facultatif** | publications, commentaires, avis | `content-service`, `interaction-service` |
| Historique de recherche | **Non** | — | — | aucune recherche n'est enregistrée côté serveur | — |

---

## Catégorie « Informations et performances de l'application »

| Type de donnée | Collecté | Partagé | Obligatoire | Finalité | Preuve |
|---|---|---|---|---|---|
| **Journaux techniques** | Oui | Non | **Obligatoire** | diagnostic, sécurité, détection d'abus. Adresse IP, type de client, identifiant de corrélation | journaux serveur |
| Rapports de plantage | **Non** | — | — | aucun service de rapport de plantage n'est intégré | aucune dépendance de ce type dans `package.json` |
| Diagnostics de performance | **Non** | — | — | — | — |

Les journaux ne portent **jamais** de mot de passe, **jamais** de numéro de téléphone en
clair — masqué en `6XX XX XX 12` — et **jamais** le corps complet d'une requête de
paiement. C'est une règle tenue dans le code, pas une intention.

---

## Ce qui n'est PAS collecté — à laisser décoché

| Catégorie Google | Pourquoi |
|---|---|
| Informations de santé et de forme | aucune fonctionnalité de ce type |
| Contacts | l'application ne lit jamais le carnet d'adresses. « Trouver des amis » cherche **dans YeYamo**, pas dans les contacts du téléphone |
| Calendrier | aucun accès |
| SMS et appels | aucun accès |
| Fichiers et documents | hors photos, vidéos et pièces d'identité partenaires, déjà déclarés |
| Enregistrements audio | le micro sert **uniquement** à la bande-son d'une vidéo que l'utilisateur filme. Aucun enregistrement audio seul n'est collecté |
| Informations financières | **vérifié** : aucun champ bancaire n'existe |
| Identifiant publicitaire | aucune publicité en V1 ; `ads-delivery-service` n'est pas déployé |

---

## Liens à saisir dans le formulaire

| Champ | Valeur |
|---|---|
| Politique de confidentialité | `https://yeyamo.com/confidentialite` |
| Suppression de compte | `https://yeyamo.com/suppression-compte` |

Les deux pages existent en français et en anglais (`?lang=en`) et sont vérifiées par
`scripts/smoke-test.sh`, qui attend un 200 sur chacune des quatre adresses.
