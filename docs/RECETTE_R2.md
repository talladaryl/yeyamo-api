# Recette R2 — liste à cocher

Pour Daryl. Deux colonnes de résultat : **local** (iPhone, Expo Go) et **production**
(Android, build `preview`). Niveau **BLOQUANT** = ne pas soumettre sans ce cas vert ;
**REPORTABLE** = à noter, pas à bloquer.

Notez la date et, en cas d'échec, le message **exact** et l'écran. « Ça ne marche pas » ne
permet pas de corriger.

| Légende | Sens |
|---|---|
| ☐ | à faire |
| ☑ | vert |
| ☒ | échec — noter le message exact |
| — | sans objet sur cette plateforme |

---

## 1. Validation d'un partenaire, de bout en bout — **BLOQUANT**

C'est le parcours qui décide du GO. Il traverse le mobile, la console web, Kafka et
l'actualisation du jeton. S'il casse, aucun partenaire ne peut ouvrir boutique.

**Préalable** : une adresse e-mail joignable, une photo de pièce d'identité sur le
téléphone, et l'accès à `https://yeyamo.com/admin` avec le compte `SUPER_ADMIN` créé par
`deploy/ADMIN_BOOTSTRAP.md`.

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 1.1 | S'inscrire comme professionnel sur le mobile | compte créé, code OTP reçu, session ouverte | ☐ | ☐ |
| 1.2 | Remplir le dossier : raison sociale, catégorie, ville | enregistré, statut `DRAFT` | ☐ | ☐ |
| 1.3 | Joindre une pièce d'identité | l'aperçu s'affiche, l'envoi aboutit | ☐ | ☐ |
| 1.4 | Soumettre le dossier | statut `SUBMITTED`, écran « dossier en cours de vérification » | ☐ | ☐ |
| 1.5 | Se connecter sur `https://yeyamo.com/admin` | tableau de bord, le partenaire apparaît dans « à vérifier » | — | ☐ |
| 1.6 | Ouvrir le dossier, afficher la pièce d'identité | l'image s'affiche. **Vérifier qu'elle n'est pas mise en cache** : revenir en arrière puis avancer la redemande au serveur | — | ☐ |
| 1.7 | Approuver | le dialogue affiche **« Décision enregistrée, mise à jour en cours… »** et **ne se ferme pas** tout de suite | — | ☐ |
| 1.8 | Attendre | le statut passe à **`APPROVED`** dans la console, en moins de 30 secondes | — | ☐ |
| 1.9 | Revenir sur le mobile, **sans se reconnecter** | l'espace partenaire s'ouvre | ☐ | ☐ |
| 1.10 | Créer un événement **gratuit** avec un type de billet à 0 | publié, visible dans l'explorateur | ☐ | ☐ |
| 1.11 | Créer une offre `ACTIVITY` ou `TABLE` avec un créneau | publiée, **aucun acompte demandé** | ☐ | ☐ |

**L'étape 1.9 est celle qui mérite le plus d'attention.** Le rôle `PARTNER` arrive dans un
jeton signé : sans rafraîchissement, le mobile l'ignorerait pendant 30 minutes. Trois
déclencheurs ont été posés — ouverture de l'espace partenaire, retour au premier plan,
réception d'une notification. Si l'espace ne s'ouvre pas, **mettez l'application en
arrière-plan puis revenez** : c'est le deuxième déclencheur, et son succès indique que le
premier a échoué.

**Si l'étape 1.8 dépasse 30 secondes**, le dialogue affiche le message de délai dépassé et
**ne renvoie aucune décision**. Cherchez alors un consommateur Kafka arrêté :

```bash
./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com
```

Son point 5 vérifie les huit groupes de consommateurs. Un groupe sans membre actif est la
cause la plus probable.

---

## 2. Les variantes de la validation — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 2.1 | Refuser un dossier avec un motif | motif obligatoire dans la console | — | ☐ |
| 2.2 | Sur le mobile, ouvrir le dossier refusé | **le motif est affiché**, et le dossier redevient modifiable | ☐ | ☐ |
| 2.3 | Corriger, puis soumettre à nouveau | statut `SUBMITTED`, le dossier réapparaît dans la console | ☐ | ☐ |
| 2.4 | Approuver, puis **suspendre** | statut `SUSPENDED`. Le mobile ne permet plus de publier, mais **l'espace reste accessible** | ☐ | ☐ |
| 2.5 | Réintégrer | statut `APPROVED`, la publication redevient possible | ☐ | ☐ |

Le rôle `PARTNER` **n'est jamais retiré**, même à la suspension : c'est le statut qui
barre, pas le rôle. Un espace partenaire qui disparaîtrait à la suspension serait un
défaut.

---

## 3. Inscription, connexion, déconnexion — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 3.1 | S'inscrire par e-mail | code OTP reçu **en moins de 2 minutes** | ☐ | ☐ |
| 3.2 | Saisir un code faux | message clair, nombre d'essais restants | ☐ | ☐ |
| 3.3 | Saisir le bon code | compte vérifié, session ouverte | ☐ | ☐ |
| 3.4 | Se déconnecter, se reconnecter | session rétablie | ☐ | ☐ |
| 3.5 | « Mot de passe oublié » | e-mail reçu, réinitialisation possible | ☐ | ☐ |
| 3.6 | **Connexion Google** | compte créé ou retrouvé, session ouverte | — | ☐ |
| 3.7 | Connexion Apple | session ouverte | ☐ | — |

**3.1 et 3.5 échouent si `MAIL_DELIVERY_ENABLED` n'est pas à `true`.** Les courriels sont
alors seulement journalisés — sans erreur visible côté mobile. `check-production-env.sh` le
refuse, mais il faut l'avoir lancé.

**3.6 n'est testable que sur un build `preview`** : la connexion Google demande l'empreinte
SHA-1 du certificat de signature, qu'Expo Go n'a pas.

---

## 4. Pays et ville — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 4.1 | Premier démarrage : choisir **Cameroun** | la liste des pays s'affiche, le choix est retenu | ☐ | ☐ |
| 4.2 | Choisir une ville | la liste des villes du pays s'affiche | ☐ | ☐ |
| 4.3 | Vérifier que les contenus suivent | lieux et événements de cette ville | ☐ | ☐ |
| 4.4 | Changer de ville dans les réglages | les contenus changent | ☐ | ☐ |

Une liste de pays vide signifie que `country-config-service` n'a pas démarré ou que ses
migrations n'ont pas abouti. Le point 4 du test de fumée le dit.

---

## 5. Publication, photos et vidéo — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 5.1 | Publier avec 3 photos | la publication apparaît dans le fil, les 3 photos s'affichent | ☐ | ☐ |
| 5.2 | Publier avec une vidéo | **la publication apparaît tout de suite**, la vidéo avec la tuile « play » | ☐ | ☐ |
| 5.3 | Attendre, puis rafraîchir | la **vignette** de la vidéo remplace la tuile | ☐ | ☐ |
| 5.4 | Lancer la vidéo | elle se lit | ☐ | ☐ |
| 5.5 | **Couper le réseau pendant l'envoi** | message d'erreur, possibilité de réessayer | ☐ | ☐ |
| 5.6 | Rétablir, puis réessayer | **une seule** publication, pas deux | ☐ | ☐ |
| 5.7 | Appuyer deux fois vite sur « Publier » | **une seule** publication | ☐ | ☐ |

**5.2 et 5.3 sont le cœur de la correction R1.** La vidéo sort de l'envoi en `READY` avec
sa vignette en `PENDING` : elle est donc regardable immédiatement, et la vignette arrive
ensuite. Si la publication affiche « Vidéo indisponible », c'est le défaut que R1 a corrigé
qui serait revenu.

**5.6 et 5.7 vérifient qu'aucun doublon n'est possible.** Une publication en double est un
échec, même si tout le reste fonctionne.

---

## 6. Billet gratuit — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 6.1 | Réserver 1 billet gratuit | émis immédiatement, visible dans « Mes billets » | ☐ | ☐ |
| 6.2 | Afficher son QR | le code s'affiche | ☐ | ☐ |
| 6.3 | Afficher le QR **sans réseau** | le code s'affiche quand même | ☐ | ☐ |
| 6.4 | Réserver jusqu'à **10** billets pour le même événement | les 10 sont émis | ☐ | ☐ |
| 6.5 | Tenter le **11e** | refusé, message qui **nomme le plafond de 10** | ☐ | ☐ |
| 6.6 | Le **propriétaire** scanne le billet | accepté, marqué utilisé | ☐ | ☐ |
| 6.7 | Scanner **le même billet** une seconde fois | refusé, « déjà utilisé » | ☐ | ☐ |
| 6.8 | Un **contrôleur d'accès** désigné scanne un autre billet | accepté | ☐ | ☐ |
| 6.9 | Un compte **sans droit** scanne | refusé **403**, pas une erreur interne | ☐ | ☐ |

---

## 7. Offre sans acompte — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 7.1 | Ouvrir une offre payante | le prix s'affiche, et le message « réservez sans acompte » | ☐ | ☐ |
| 7.2 | Réserver un créneau | **aucun formulaire de paiement**, confirmation immédiate | ☐ | ☐ |
| 7.3 | Afficher le QR de la réservation | commence par **`YYB1.`** | ☐ | ☐ |
| 7.4 | Le partenaire scanne le QR | présence enregistrée | ☐ | ☐ |
| 7.5 | Annuler **dans** le délai annoncé | annulation acceptée | ☐ | ☐ |
| 7.6 | Annuler **hors** délai | refusée, message qui **rappelle le délai** | ☐ | ☐ |
| 7.7 | Arriver après la tolérance de retard | le partenaire peut refuser l'entrée | ☐ | ☐ |

Le délai d'annulation et la tolérance de retard sont lus sur la **copie** portée par la
réservation, pas sur l'offre — qui peut avoir changé depuis. Modifier l'offre après une
réservation ne doit pas changer les conditions du client.

---

## 8. Les paiements sont absents — **BLOQUANT**

Ce cas vérifie une absence. Il demande d'essayer d'atteindre ce qui ne doit plus exister.

| # | Chemin tenté | Attendu | Local | Prod |
|---|---|---|---|---|
| 8.1 | Événement → billet **payant** | « indisponible », renvoi vers les billets gratuits. **Aucun champ Mobile Money** | ☐ | ☐ |
| 8.2 | Offre payante → réserver | aucun formulaire de paiement | ☐ | ☐ |
| 8.3 | Espace partenaire → **Finances** | aucun encaissement, message explicatif | ☐ | ☐ |
| 8.4 | Commande d'œuvre | création **fermée**, raison affichée ; l'historique reste consultable | ☐ | ☐ |
| 8.5 | Lien profond vers un écran de paiement | aucun formulaire ne s'affiche | ☐ | ☐ |
| 8.6 | Toucher une notification de paiement, si une ancienne traîne | aucun formulaire | ☐ | ☐ |
| 8.7 | **Depuis la console web** : `/admin/payments` | liste vide **avec le bandeau** qui explique pourquoi | — | ☐ |

**8.5 est REPORTABLE (R2-036)** : les écrans restent atteignables par navigation directe,
mais ils n'affichent plus de formulaire et le serveur refuse. Seule l'entrée visible a été
retirée.

---

## 9. Carte, position, itinéraire — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 9.1 | Ouvrir la carte | **elle s'affiche**. Une carte **grise** sur Android = clé Google Maps absente ou mal restreinte | ☐ | ☐ |
| 9.2 | Accepter la position | la carte se centre sur vous | ☐ | ☐ |
| 9.3 | **Refuser** la position | la carte reste utilisable, message clair | ☐ | ☐ |
| 9.4 | Refuser **définitivement** (« Ne plus demander ») | le bouton devient **« Ouvrir les Réglages »** et y mène | ☐ | ☐ |
| 9.5 | Toucher un point, puis « Itinéraire » | **l'application de cartes du téléphone** s'ouvre, destination remplie | ☐ | ☐ |
| 9.6 | Vérifier le fournisseur de la carte | **Google Maps** sur Android, **Apple Plans** sur iPhone | ☐ | ☐ |

**9.1 ne peut se vérifier que sur un build `preview`** avec une vraie clé : Expo Go utilise
sa propre clé, donc une carte qui s'affiche dans Expo Go ne prouve **rien** sur la vôtre.

**9.4 est la correction du lot B** : avant, le bouton disait « Réessayer » et ne faisait
rien, parce que le système ne représente plus la boîte de dialogue après un refus
définitif.

---

## 10. Notification poussée — **BLOQUANT**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 10.1 | Accepter les notifications au premier démarrage | autorisation accordée | ☐ | ☐ |
| 10.2 | **Fermer complètement l'application** | — | — | ☐ |
| 10.3 | Déclencher une notification (un message envoyé depuis un autre compte) | **elle arrive** sur l'écran verrouillé | — | ☐ |
| 10.4 | Toucher la notification | l'application ouvre **le bon écran** | — | ☐ |
| 10.5 | Refuser les notifications, puis vérifier | aucune notification, l'application reste utilisable | ☐ | ☐ |

**Non testable dans Expo Go** : les notifications poussées demandent un build avec
`google-services.json` et la clé FCM V1 configurée par `eas credentials`.

Si rien n'arrive : vérifier `PUSH_PROVIDER_ACCESS_TOKEN` côté serveur, puis que FCM V1 est
bien configuré dans EAS (`deploy/ACTIONS_DARYL.md`, étape 4).

---

## 11. Suppression de compte — **BLOQUANT**

Google Play vérifie ce parcours. Utilisez un compte de test, **pas** le vôtre.

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 11.1 | Réglages → Compte → « Désactiver / Supprimer le compte » | l'écran s'ouvre en trois étapes | ☐ | ☐ |
| 11.2 | Demander la suppression | code reçu par e-mail | ☐ | ☐ |
| 11.3 | **Annuler** avant de confirmer | le compte reste intact | ☐ | ☐ |
| 11.4 | Recommencer et **confirmer** avec le code | déconnexion immédiate de tous les appareils | ☐ | ☐ |
| 11.5 | Vérifier que les notifications cessent | **plus aucune notification** | — | ☐ |
| 11.6 | **Se reconnecter** avec les mêmes identifiants | la suppression est **annulée**, le compte reprend sa place intact | ☐ | ☐ |
| 11.7 | Avec un compte **partenaire** : tenter la suppression | **refusée**, message qui explique et renvoie vers le support | ☐ | ☐ |
| 11.8 | Ouvrir `https://yeyamo.com/suppression-compte` | la page s'affiche, en français | — | ☐ |
| 11.9 | Ouvrir `.../suppression-compte?lang=en` | la page s'affiche, en anglais | — | ☐ |

**11.7 est volontaire** : un espace partenaire porte des engagements envers des tiers que la
V1 ne sait pas dénouer automatiquement. La page web donne le chemin par le support.

L'effacement définitif a lieu **30 jours** après. Il n'est pas vérifiable le jour de la
recette ; notez la date pour revenir le vérifier.

---

## 12. Mise à jour OTA — **REPORTABLE**

| # | Étape | Attendu | Local | Prod |
|---|---|---|---|---|
| 12.1 | Publier une mise à jour sur le canal `preview` : `eas update --branch preview` | publication confirmée | — | ☐ |
| 12.2 | Fermer puis réouvrir l'application | la mise à jour est téléchargée | — | ☐ |
| 12.3 | Réouvrir une seconde fois | le changement est **visible** | — | ☐ |

La politique est `runtimeVersion: { policy: 'appVersion' }` : une mise à jour **n'atteint
jamais** un build dont le code natif diffère. Si rien n'arrive après un changement de
version native, c'est le comportement attendu, pas une panne.

---

## 13. Pages web — **BLOQUANT**

| # | Adresse | Attendu | Prod |
|---|---|---|---|
| 13.1 | `https://yeyamo.com/` | page d'accueil, aucune image cassée | ☐ |
| 13.2 | `https://yeyamo.com/?lang=en` | la même, en anglais | ☐ |
| 13.3 | `https://yeyamo.com/confidentialite` | **14 rubriques**, prestataires nommés | ☐ |
| 13.4 | `.../confidentialite?lang=en` | la même, en anglais | ☐ |
| 13.5 | `https://yeyamo.com/suppression-compte` | **7 rubriques**, le chemin dans l'application et par e-mail | ☐ |
| 13.6 | `.../suppression-compte?lang=en` | la même, en anglais | ☐ |
| 13.7 | Le **pied de page** de la page d'accueil | le lien « Supprimer mon compte » est présent et fonctionne | ☐ |
| 13.8 | `https://yeyamo.com/admin` | redirige vers `/admin/login` | ☐ |
| 13.9 | Se connecter sur `/admin` | tableau de bord | ☐ |

Les six premières sont vérifiées automatiquement par `scripts/smoke-test.sh`, point 7. Mais
un 200 ne dit pas que la page est **lisible** : lisez-la une fois, dans les deux langues.

---

## Avant de soumettre

| Contrôle | Commande ou écran |
|---|---|
| Tous les cas **BLOQUANT** verts en colonne **production** | cette liste |
| Test de fumée vert | `./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com` |
| Environnement complet | `./scripts/check-production-env.sh` |
| Les deux liens de la Play Console répondent | 13.3 et 13.5 |
| Les comptes d'examen créés et le partenaire **approuvé** | `docs/store/ACCES_APPLICATION.md` |
