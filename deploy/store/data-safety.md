# Formulaire « Sécurité des données » de Google Play — YeYamo

**À reporter dans la Play Console**, section *Règles > Contenu de l'application >
Sécurité des données*. Ce fichier est la source : la console est le reflet.

Établi le **28 décembre 2026**, par lecture du code et des migrations, pas de
mémoire. Chaque ligne est vérifiable : la colonne « où » nomme le service et la
table ou le champ.

> **Avertissement sur l'exactitude.** Une déclaration fausse dans ce formulaire
> est un manquement aux règles de Google Play, pas une simple erreur de saisie.
> Les lignes marquées **À CONFIRMER** n'ont pas pu être établies depuis le code
> seul : elles dépendent de l'hébergeur ou d'un contrat. Ne les reporte pas sans
> les avoir tranchées.

---

## 1. Les réponses globales du formulaire

| Question de la console | Réponse | Pourquoi |
|---|---|---|
| Votre application collecte-t-elle des données ? | **Oui** | Compte, profil, contenus publiés, réservations |
| Les données sont-elles chiffrées en transit ? | **Oui** | Tout passe par HTTPS via la passerelle ; aucune route en clair |
| Proposez-vous un moyen de demander la suppression des données ? | **Oui** | Écran « Supprimer le compte » dans l'application, et page web publique (AP 4.2) |
| Les données sont-elles partagées avec des tiers ? | **Oui, partiellement** | Voir la section 4 : jetons de notification et vérification anti-robot |
| Toutes les données collectées sont-elles facultatives ? | **Non** | L'adresse e-mail et le nom affiché sont nécessaires à la création du compte |
| Avez-vous recours à un chiffrement de bout en bout ? | **Non** | Les messages privés sont chiffrés en transit, pas de bout en bout. Ne pas le déclarer. |

---

## 2. Le tableau, service par service

Colonnes : **type** (catégorie de la console) · **finalité** · **partage** ·
**transit** (chiffré ou non) · **suppression** (effacé ou anonymisé à l'échéance)
· **obligatoire ou facultatif**.

### auth-service — le compte

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Adresse e-mail | Informations personnelles > Adresse e-mail | Gestion du compte, code à usage unique, alerte de sécurité | Non | Chiffré | Remplacée par une adresse du domaine réservé `@deleted.invalid` | **Obligatoire** |
| Numéro de téléphone | Informations personnelles > Numéro de téléphone | Identification du compte | Non | Chiffré | Effacé | Facultatif |
| Nom affiché | Informations personnelles > Nom | Identifier la personne dans l'application | Non | Chiffré | Anonymisé | **Obligatoire** |
| Mot de passe | Informations personnelles > Autres | Authentification | Non | Chiffré | Effacé | Facultatif (absent d'un compte Google ou Apple) |
| Identifiant Google / Apple | Informations personnelles > ID utilisateur | Connexion déléguée | Reçu de Google / Apple | Chiffré | Effacé | Facultatif |
| Pays | Position > Position approximative | Ouvrir les fonctions disponibles dans le pays | Non | Chiffré | Effacé | **Obligatoire** |

Le mot de passe est stocké haché (BCrypt), le code de suppression haché en
SHA-256. **Aucun des deux n'est déclarable comme « stocké »** au sens de la
console : un haché n'est pas la donnée. Déclare le mot de passe comme *collecté*
(il transite) mais pas *partagé*.

### user-service — le profil et le graphe social

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Photo de profil | Photos et vidéos > Photos | Affichage du profil | Non | Chiffré | Effacée | Facultatif |
| Biographie, ville | Informations personnelles > Autres | Affichage du profil | Non | Chiffré | Anonymisée | Facultatif |
| Abonnements, abonnés | Activité dans l'application > Interactions | Fil, découverte | Non | Chiffré | Effacés | Facultatif |
| Comptes bloqués | Activité dans l'application > Autres | Faire respecter le blocage | Non | Chiffré | Effacés | Facultatif |

### content-service, interaction-service, feed-service — ce qui est publié

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Publications, stories | Activité dans l'application > Contenu généré | Fonctionnalité principale | Visible des autres selon la confidentialité choisie | Chiffré | Masqué à la demande, effacé à l'échéance | Facultatif |
| Mentions J'aime, commentaires, partages | Activité dans l'application > Interactions | Fonctionnalité principale | Visible des autres | Chiffré | Effacés | Facultatif |

### messaging-service — les messages privés

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Messages, pièces jointes | Messages > Autres messages dans l'application | Messagerie | Avec les destinataires choisis | Chiffré | Effacés | Facultatif |

**Point de vigilance.** La console demande si les messages sont chiffrés **de
bout en bout**. Ils ne le sont pas : le serveur les lit pour les projeter et pour
les notifications. Répondre « non ». Une réponse « oui » serait fausse.

### media-service — les images et les vidéos

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Photos, vidéos | Photos et vidéos | Publications, profil, lieux, œuvres | Visible des autres selon le contenu | Chiffré | Effacées | Facultatif |

**Les métadonnées sont retirées à l'envoi** (AP 1.1,
`ImageMetadataScrubber`) : EXIF, XMP et IPTC, donc la position GPS et le modèle
d'appareil. Une photo servie par YeYamo ne porte plus la position où elle a été
prise. Cela **ne se déclare pas** dans le formulaire — c'est une mesure de
sécurité, pas une catégorie de données — mais c'est à dire dans la politique de
confidentialité.

### place-service — les suggestions de lieu

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Adresse et position d'un LIEU | Position > Position précise | Publier le lieu suggéré | Publié avec le lieu | Chiffré | Conservée (le lieu survit à son auteur) | Facultatif |

**Lire attentivement.** Il s'agit de la position d'un **lieu public**, pas de
celle de la personne. Le lieu reste publié après la suppression du compte de
celui qui l'a suggéré : seul le lien d'auteur est anonymisé. C'est une décision
de produit, et elle doit figurer dans la politique de confidentialité.

### L'application mobile — la position de l'appareil

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Position de l'appareil | Position > Position précise | Afficher les lieux et événements proches | Non | Chiffré | **Jamais stockée** | Facultatif |

Vérifié : `src/hooks/useLocation.ts` demande la position au premier plan
uniquement (`getForegroundPermissionsAsync`, précision `Balanced`), et l'envoie
en paramètre de requête pour la recherche de proximité. **Aucune table ne la
conserve.** Dans la console, coche « collectée », **pas** « stockée ». Les
autorisations déclarées sont `ACCESS_FINE_LOCATION` et
`ACCESS_COARSE_LOCATION` (`app.json`), donc Google attend « position précise ».

### booking-service, ticket-service, commerce-service — réservations et billets

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Réservations | Activité dans l'application > Autres | Fonctionnalité de réservation | Avec le partenaire concerné | Chiffré | **Conservées** : obligation comptable | Facultatif |
| Billets et leur QR | Activité dans l'application > Autres | Contrôle à l'entrée | Avec l'organisateur | Chiffré | Conservés | Facultatif |
| Commandes d'œuvres | Achats dans l'application > Historique des achats | Vente d'artisanat | Avec l'artisan | Chiffré | Conservées | Facultatif |

**Point de vigilance.** Réservations, billets et commandes **survivent** à la
suppression du compte, pour des raisons comptables et parce qu'un partenaire doit
pouvoir justifier une prestation. La console autorise cette réponse, à condition
que la politique de confidentialité le dise. C'est le seul endroit du produit où
« supprimer mon compte » n'efface pas tout, et il faut l'écrire noir sur blanc.

**Aucune donnée financière n'est collectée.** `yeyamo.payments.enabled=false`
(`cloud-conf-yeyamo/application.properties:84`) et le garde `@RequiresPayments`
est actif : aucun numéro de carte, aucun compte *mobile money*, aucune
transaction. **Ne coche AUCUNE case de la catégorie « Informations financières ».**
À revoir le jour où les paiements s'ouvrent.

### partner-service — le dossier partenaire ⚠️

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| **Pièce d'identité** (carte nationale ou passeport, recto et verso) | **Informations personnelles > Pièce d'identité officielle** | Vérification d'un dossier partenaire | Non | Chiffré | **Oui, 90 jours après la décision** (voir ci-dessous) | Facultatif |
| Raison sociale, registre de commerce | Informations personnelles > Autres | Vérification du dossier | Non | Chiffré | Conservés | Facultatif |

**C'est la ligne la plus sensible du formulaire.**
`partner_documents.identity_document_kind` vaut `NATIONAL_ID_CARD` ou `PASSPORT`
(`partner-service/.../V7__partner_identity_documents.sql:6`), ce qui tombe
exactement dans la catégorie **« Pièce d'identité officielle »** de Google. Cette
catégorie déclenche un examen renforcé. Deux conséquences :

1. Elle doit être déclarée. L'omettre est un motif de retrait.
2. La politique de confidentialité doit dire **combien de temps** ces pièces sont
   conservées et **qui** y accède.

**La durée est désormais tranchée, et appliquée par le code (F6.2) : le fichier
est effacé 90 jours après la décision du dossier**, qu'elle soit une approbation
ou un refus. C'est `IdentityDocumentPurge`
(`partner-service/.../infrastructure/retention/IdentityDocumentPurge.java`), une
tâche planifiée qui balaie toutes les heures.

Ce qui est **conservé au-delà**, et c'est délibéré : le **type** de pièce
(`identity_document_kind`), la **face** (`document_side`), la **date de dépôt**
(`uploaded_at`) et le **résultat** du dossier (`partners.status`,
`status_reason`, `status_changed_at`). Une vérification d'identité doit pouvoir
être prouvée des années plus tard ; c'est le fichier qui n'a plus de raison
d'exister, pas la trace de son examen. La colonne `purged_at`
(`V9__identity_document_retention.sql`) dit quand il a été effacé.

Ce qu'il faut écrire dans la politique de confidentialité, mot pour mot :
« La pièce d'identité que vous transmettez pour un dossier partenaire est
supprimée **90 jours après la décision** sur ce dossier. Nous conservons ensuite
uniquement le type de pièce, la date de dépôt et le résultat de la vérification,
afin de pouvoir prouver que celle-ci a bien été faite. »

**Qui y accède**, pendant ces 90 jours : les administrateurs qui examinent les
dossiers, par la console. Aucun partage avec un tiers.

### notification-service

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Jeton de notification | Identifiants de l'appareil | Envoyer les notifications | **Oui** : Expo, puis Apple ou Google | Chiffré | Effacé | Facultatif |
| Adresse e-mail | Informations personnelles > Adresse e-mail | Courriel de sécurité, confirmation, résumé | **Oui** : le service SMTP d'acheminement | Chiffré | Effacée | Facultatif |

Depuis AP 1.3, le contenu d'une notification passe par une **liste blanche**
(`NotificationDataWhitelist`) : seuls les champs nécessaires partent, et jamais
l'adresse ni le téléphone. Avant ce correctif, `user.created` envoyait les deux
en clair jusque chez Apple et Google. À mentionner dans la politique.

### recommendation-service, discovery-service, graph-service, analytics-service

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Centres d'intérêt, plannings d'aventure | Activité dans l'application > Autres | Personnaliser la découverte | Non | Chiffré | Effacés | Facultatif |
| ~~Historique de recherche~~ | **Ne rien cocher** | — | — | — | — | — |
| Mesures d'usage agrégées | **Non déclarable** | Pilotage | Non | Chiffré | Sans objet | — |

**Aucun historique de recherche n'est conservé.** Vérifié :
`grep -rn "search_histor\|recent_search\|searchHistory"` sur toutes les
migrations et tout le code Java ne rend **aucun** résultat, et l'application
mobile n'en garde pas non plus en local. Une première version de ce fichier
déclarait cette catégorie par analogie avec d'autres applications sociales :
c'était faux. **Ne coche pas « Historique de recherche »** — déclarer une collecte
qui n'existe pas est aussi un écart, et cela oblige à la justifier dans la
politique de confidentialité.

Les mesures d'analytics sont **agrégées par pays, par langue et par territoire**,
sans identifiant de personne : elles ne constituent pas une collecte de données
personnelles et **ne se déclarent pas**. Vérifier qu'aucune migration à venir n'y
ajoute un identifiant, faute de quoi cette ligne change de nature.

### culture-service, referral-service, gamification-service

| Donnée | Type (console) | Finalité | Partage | Transit | Suppression | O/F |
|---|---|---|---|---|---|---|
| Contributions culturelles, traductions | Activité dans l'application > Contenu généré | Patrimoine partagé | Publiées | Chiffré | Auteur anonymisé, contribution conservée | Facultatif |
| Code de parrainage | Informations personnelles > ID utilisateur | Parrainage | Non | Chiffré | Effacé | Facultatif |
| Points, badges | Activité dans l'application > Autres | Animation | Non | Chiffré | Effacés | Facultatif |

---

## 3. La suppression, telle qu'elle fonctionne vraiment

Trois affirmations à pouvoir tenir devant un examinateur :

1. **Deux chemins.** L'écran « Supprimer le compte » dans l'application
   (Paramètres > Gestion du compte), et la page web publique exigée par Google
   (AP 4.2). Les deux aboutissent à `AccountDeletionService.scheduleDeletion` :
   même délai, même événement, même effet.
2. **Un délai de grâce**, pendant lequel le compte est désactivé et les contenus
   masqués, mais rien n'est détruit. La personne peut revenir en arrière. À
   l'échéance, `user.deleted` déclenche l'effacement et l'anonymisation chez
   **quinze services** : auth, user, content, interaction, feed, media,
   messaging, notification, recommendation, culture, event, referral,
   gamification, mission-reward, ads-delivery.
3. **Ce qui survit, et pourquoi** : les réservations, les billets, les commandes
   (obligation comptable), les lieux suggérés et les contributions culturelles
   (contenu public dont l'auteur est anonymisé). **Rien d'autre.**

---

## 4. Le partage avec des tiers

| Tiers | Ce qu'il reçoit | Pourquoi | Statut |
|---|---|---|---|
| Expo, puis Apple Push Notification service ou Firebase Cloud Messaging | Le jeton de l'appareil, le titre et le corps de la notification | Acheminer les notifications | Nécessaire |
| Service SMTP d'acheminement | L'adresse de destination et le contenu du courriel | Acheminer les courriels | Nécessaire |
| Cloudflare Turnstile | L'adresse IP et le jeton de vérification | Anti-robot sur l'inscription, la connexion, le mot de passe oublié et la suppression web | Nécessaire |
| Google, Apple | Rien n'est envoyé : YeYamo **reçoit** l'identité à la connexion déléguée | Connexion | Réception seule |

Aucun réseau publicitaire, aucun traceur analytique tiers, aucun courtier de
données. **Ne coche aucune case de la catégorie « Publicité ou marketing »**
tant que `ads-delivery-service` ne sert pas de publicité tierce.

---

## 5. À trancher avant de soumettre

Quatre points que le code ne peut pas répondre seul :

1. **La conservation des pièces d'identité des partenaires.** Combien de temps
   après l'approbation du dossier ? Qui y accède ? Aucune purge automatique n'est
   en place. C'est la question la plus susceptible d'être posée par un
   examinateur.
2. **Le chiffrement au repos.** La colonne « transit » est établie ; le repos
   dépend de l'hébergeur (volumes des conteneurs PostgreSQL). La console ne le
   demande pas, la politique de confidentialité peut l'affirmer — ne l'affirme
   pas sans l'avoir vérifié.
3. **La durée de conservation des réservations et des billets.** « Obligation
   comptable » suppose une durée ; le droit camerounais la fixe, pas le code.
4. **Le sous-traitant SMTP.** Son nom doit figurer dans la politique de
   confidentialité, et il doit être hors de ce fichier comme de tout fichier
   versionné : c'est une variable d'environnement.
