# Les trois pages publiques exigées par Google Play

**Pour : Daryl, et le collègue qui tient `yeyamo-admin`.**

Google Play exige trois adresses atteignables depuis un navigateur, **sans
installer l'application** — un examinateur doit pouvoir les ouvrir, et quelqu'un
qui a désinstallé YeYamo aussi.

| Page | URL déclarée | Déclarée où |
|---|---|---|
| Politique de confidentialité | `https://yeyamo.com/confidentialite` | `PRIVACY_POLICY_URL` |
| Suppression du compte | `https://yeyamo.com/suppression-compte` | `ACCOUNT_DELETION_URL` |
| Conditions d'utilisation | `https://yeyamo.com/conditions` | `TERMS_URL` (AP 4.1) |

Les trois constantes vivent au même endroit :
`yeyamo-mobile-expo58/src/config/legal-links.ts`. Une adresse qui change se
change là, et nulle part ailleurs.

---

## Où les servir : la recommandation

**`yeyamo-admin`, et non la passerelle.** Ce n'est pas un statu quo subi, c'est
le bon choix, pour quatre raisons :

1. **L'adresse est déjà déclarée dans la Play Console** sur `yeyamo.com`
   (décision R2 lot C). La changer pour `api.yeyamo.com` oblige à modifier la
   fiche et à repasser en examen, sans rien gagner.
2. **`api.yeyamo.com/suppression-compte` est une adresse absurde** pour une
   personne comme pour un examinateur. Un sous-domaine d'API n'est pas un site.
3. **`api-gateway` est une passerelle Spring Cloud Gateway.** Lui faire servir du
   HTML est possible mais à contre-emploi : elle n'a pas de moteur de rendu, pas
   de gestion d'actifs, et chaque page ajoutée élargit la surface d'un composant
   dont le rôle est de router, pas de répondre.
4. **`yeyamo-admin` est en Next.js** et sert déjà `yeyamo.com` : une page de plus
   y est un fichier de plus.

**La seule réserve, et elle est réelle.** `yeyamo-admin` est une application
d'**administration**. Y servir une page publique, non authentifiée, qui déclenche
l'envoi de courriels, élargit l'exposition d'un déploiement qui devrait être
fermé. Deux façons de la lever, au choix :

- servir les trois pages depuis un déploiement **statique séparé** (les trois
  sont du HTML, elles n'ont besoin d'aucun serveur) ; ou
- les servir depuis `yeyamo-admin` mais sur un chemin sans session, sans cookie
  d'administration, et avec les en-têtes de sécurité habituels.

À trancher avec le collègue. **Ce n'est pas bloquant** : les deux conviennent à
Google.

---

## Le partage du travail

```
yeyamo-admin (ou statique)          ce dépôt (auth-service)
─────────────────────────          ───────────────────────────────────
Les trois pages HTML        ───►   POST /api/v1/auth/account/deletion/web/request
Le formulaire                      POST /api/v1/auth/account/deletion/web/confirm
Le widget Turnstile
```

**Les deux routes sont déjà écrites, testées, et livrées ÉTEINTES.** Elles vivent
dans ce dépôt parce que c'est là qu'est la logique de suppression ; la page, elle,
n'y vit pas, et n'a donc pas été écrite ici.

### Allumer les routes

```
yeyamo.account-deletion.web-enabled=${ACCOUNT_DELETION_WEB_ENABLED:false}
```

À poser dans `cloud-conf-yeyamo/auth-service.properties`. **Tant que la valeur est
`false`, les deux routes répondent 404** — pas 403 : une route éteinte ne doit pas
se signaler. À passer à `true` le jour où la page est en ligne, et pas avant :
livrer une route publique et destructrice sans la page qui l'appelle, c'est de la
surface d'attaque sans contrepartie.

---

## Le contrat, pour le collègue

### 1. Demander le code

```http
POST https://api.yeyamo.com/api/v1/auth/account/deletion/web/request
Content-Type: application/json

{ "email": "personne@example.com", "turnstileToken": "<jeton Turnstile>" }
```

**Réponse : `202`, toujours.** Que l'adresse ait un compte ou non, qu'il
s'agisse d'un compte partenaire ou d'un compte déjà supprimé. La page doit donc
afficher, dans tous les cas, le même message :

> Si un compte YeYamo est associé à cette adresse, un code de confirmation vient
> de vous être envoyé.

**Ne cherche pas à être plus précis.** C'est délibéré : une réponse différente
selon l'existence du compte transformerait cette page en annuaire — n'importe qui
pourrait vérifier qu'une adresse est inscrite sur YeYamo.

Autres réponses possibles : `403 ANTIBOT_FAILED` (jeton Turnstile refusé),
`404` (routes éteintes), `400` (adresse mal formée).

### 2. Confirmer

```http
POST https://api.yeyamo.com/api/v1/auth/account/deletion/web/confirm
Content-Type: application/json

{ "email": "personne@example.com", "code": "483915" }
```

**`200`** et le corps `{ "scheduledAt": "2027-01-27T09:12:00Z" }` : la suppression
est programmée à cette date. La page affiche la date et explique qu'une connexion
dans l'application avant cette échéance annule la suppression.

| Erreur | Code HTTP | À afficher |
|---|---|---|
| `OTP_INVALID` | 400 | « Ce code n'est pas valide. » |
| `OTP_MAX_ATTEMPTS` | 429 | « Trop de tentatives. Demandez un nouveau code. » |

`OTP_INVALID` couvre **aussi** le cas d'une adresse sans compte, et c'est voulu :
une adresse qui n'a jamais reçu de code échoue exactement comme un code faux.

### 3. Ce que la page doit dire, en plus du formulaire

Trois choses que l'API ne peut pas dire à la place de la page :

- **Ce qui est supprimé et ce qui ne l'est pas.** Les réservations, les billets et
  les commandes sont conservés pour des raisons comptables ; les lieux suggérés et
  les contributions culturelles restent publiés, avec leur auteur anonymisé. Tout
  le reste est effacé. Voir `data-safety.md`, section 3.
- **Le délai de grâce**, et qu'une connexion pendant ce délai annule tout.
- **Les comptes partenaires.** Ils ne peuvent pas être supprimés par ce parcours :
  ils portent des réservations, des billets et des paiements. L'API refuse
  **silencieusement** — elle ne peut pas le dire sans révéler que l'adresse est
  celle d'un partenaire. La page doit donc porter la consigne pour tout le monde :

  > Vous gérez un établissement, un événement ou une boutique sur YeYamo ?
  > Écrivez à support@yeyamo.com : la suppression d'un compte partenaire se fait
  > avec notre aide, parce qu'elle touche vos réservations et vos billets.

### 4. Turnstile

La page doit porter le widget Cloudflare Turnstile et transmettre son jeton dans
`turnstileToken`. C'est le même mécanisme que l'inscription, la connexion et le
mot de passe oublié. Sans lui, cette route est un envoyeur de courriels à la
demande. La clé publique du site est à récupérer auprès de Daryl ; **la clé
secrète reste côté serveur**, elle ne doit jamais apparaître dans la page.

---

## Les deux autres pages

Elles n'ont **aucune** API : ce sont deux textes.

- **`/confidentialite`** — doit reprendre le contenu de
  `src/app/(profile)/privacy-policy.tsx` (sept sections, dans l'i18n sous
  `support.privacySections`), et y ajouter ce que `data-safety.md` a établi :
  le retrait des métadonnées des photos, la conservation des pièces d'identité
  des partenaires, ce qui survit à la suppression, et les sous-traitants.
- **`/conditions`** — le texte que Daryl remplit dans
  `src/content/terms-of-service.ts`. Les treize titres y sont déjà posés, dans
  l'ordre d'un contrat de service. La page web et l'écran de l'application doivent
  dire la même chose ; la page web fait foi.

L'écran embarqué reste utile : il est lisible hors connexion, ce qu'une URL n'est
pas. Les deux coexistent, et chacun renvoie vers l'autre.
