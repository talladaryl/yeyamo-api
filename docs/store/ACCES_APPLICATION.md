# Instructions pour les examinateurs — Play Console

À saisir dans Play Console → **Contenu de l'application** → **Accès à l'application**,
champ « Instructions ».

**Aucun mot de passe ne figure dans ce document.** Les identifiants sont renseignés par
Daryl directement dans les champs prévus par la Play Console, qui les chiffre. Un mot de
passe écrit dans un fichier du dépôt serait un mot de passe compromis.

---

## Ce qu'il faut déclarer

> **Toutes les fonctionnalités, ou presque, demandent un compte.** Le fil, la carte et les
> fiches de lieux sont consultables sans connexion ; réserver, publier, envoyer un message
> et l'espace partenaire demandent un compte.

Cochez donc : **« Une partie de mon application, ou toute mon application, est
protégée »**, et fournissez les deux comptes ci-dessous.

---

## Les deux comptes à fournir

| Compte | Rôle | Pourquoi il est nécessaire |
|---|---|---|
| **Compte explorateur** | utilisateur ordinaire | fil, carte, réservation d'un billet gratuit, réservation d'une offre, messagerie |
| **Compte partenaire déjà approuvé** | partenaire professionnel vérifié | l'espace partenaire : création d'un événement, création d'une offre, scan d'un QR à l'entrée |

**Le compte partenaire doit être déjà approuvé.** L'approbation passe par une vérification
humaine dans la console d'administration ; un examinateur qui s'inscrirait lui-même
resterait bloqué sur « dossier en cours de vérification » et conclurait que l'espace
partenaire ne fonctionne pas.

Les deux comptes sont créés et approuvés **avant** l'envoi, et leur adresse e-mail est
accessible — l'inscription demande un code envoyé par e-mail.

**Identifiants fournis par Daryl dans la Play Console.**

---

## Les étapes, fonction par fonction

### 1. Se connecter

1. Ouvrir YeYamo.
2. « J'ai déjà un compte ».
3. Saisir l'adresse et le mot de passe du **compte explorateur**.

Le pays est demandé au premier démarrage : choisir **Cameroun**. C'est lui qui détermine
les villes, les catégories et les contenus proposés.

### 2. Le fil

Onglet **Accueil**. Les publications apparaissent avec leurs photos et leurs vidéos. Une
vidéo se lance au toucher.

### 3. La carte

Onglet **Explorer**, puis l'icône de carte. L'application demande l'autorisation de
position : **l'accepter** pour voir la carte centrée sur soi. En la refusant, la carte
reste utilisable, centrée sur Douala.

Toucher un point affiche la fiche du lieu. Le bouton **Itinéraire** ouvre l'application de
cartes du téléphone : c'est volontaire, YeYamo ne trace aucun trajet.

### 4. Un événement, et un billet gratuit

1. Onglet **Explorer**, section **Événements**.
2. Ouvrir un événement, puis **Réserver**.
3. Choisir un billet **gratuit** et une quantité, puis **Réserver**.
4. Le billet est émis aussitôt, avec son QR, dans **Profil → Mes billets**.

**Les billets payants ne sont pas en vente dans cette version.** L'écran l'indique
explicitement et renvoie vers les billets gratuits du même événement. Ce n'est pas une
panne : le paiement en ligne n'est pas ouvert dans la V1, et aucun écran de paiement n'est
atteignable.

Le plafond est de **10 billets gratuits par compte et par événement**. Au-delà, l'écran
l'explique.

### 5. Réserver une offre

1. Onglet **Explorer**, section **Activités et tables**.
2. Ouvrir une offre, choisir un créneau et le nombre de personnes.
3. **Réserver**.

**Aucun acompte n'est demandé** : le message de l'écran le dit, le règlement a lieu sur
place. La réservation est confirmée immédiatement et son QR `YYB1.` apparaît dans
**Profil → Mes réservations**.

Les conditions d'annulation sont affichées avant la réservation et doivent être acceptées
quand l'offre a un prix.

### 6. L'espace partenaire

Se déconnecter, puis se connecter avec le **compte partenaire**.

1. **Profil → Espace partenaire**.
2. **Créer un événement** : titre, date, lieu, un type de billet **gratuit**. Publier.
3. **Créer une offre** : type « Activité » ou « Table », un créneau, un prix. Publier —
   aucun acompte ne sera demandé aux clients dans cette version.
4. **Scanner un billet** : « Contrôle à l'entrée », puis l'appareil photo lit le QR d'un
   billet ou d'une réservation. L'autorisation de l'appareil photo est demandée à ce
   moment-là.

### 7. Supprimer un compte

**Profil → Réglages → Compte → Désactiver / Supprimer le compte.** Trois étapes, avec un
code envoyé par e-mail.

Le compte est désactivé immédiatement puis effacé après **30 jours** ; une reconnexion
pendant ce délai annule la suppression. La procédure complète, y compris sans
l'application, est publiée sur `https://yeyamo.com/suppression-compte`.

**Nous vous demandons de ne pas supprimer les comptes de test** : ils servent aussi aux
mises à jour suivantes. Si vous souhaitez vérifier le parcours, arrêtez-vous à l'écran de
confirmation, ou annulez en vous reconnectant.

---

## Les autorisations, et quand elles sont demandées

| Autorisation | Quand | Nécessaire pour l'examen ? |
|---|---|---|
| **Position** (premier plan) | à l'ouverture de la carte | non — la carte fonctionne sans, centrée sur Douala |
| **Appareil photo** | au premier scan de QR, ou en publiant une photo | **oui** pour l'étape 6.4 |
| **Micro** | en filmant une vidéo | non |
| **Notifications** | au premier démarrage | non |

L'application ne demande **jamais** la position en arrière-plan : elle ne la lit que
pendant qu'elle est ouverte.

---

## Si quelque chose bloque

Écrivez à **support@yeyamo.com** en indiquant l'écran et le message exact. Nous répondons
sous 24 heures ouvrées.

Deux comportements sont **volontaires** et pourraient passer pour des anomalies :

| Observation | Explication |
|---|---|
| aucun écran de paiement n'est accessible | le paiement en ligne n'est pas ouvert dans la V1. Les réservations se font sans acompte, les billets payants ne sont pas en vente |
| un billet payant affiche « indisponible » | même raison. Les billets gratuits du même événement restent réservables |
