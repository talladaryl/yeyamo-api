# Mise en service du parcours public de suppression (W.3)

Le drapeau reste à **`false`** dans le code et dans `cloud-conf-yeyamo`. Rien de
ce qui suit n'est fait automatiquement : c'est une procédure, dans cet ordre.

> **L'ordre n'est pas négociable.** Allumer le drapeau avant que la page existe
> expose deux routes publiques et destructrices que rien n'appelle. Les allumer
> avant d'avoir vérifié le CORS donne une page qui échoue sous les yeux du
> premier visiteur, avec une erreur de console incompréhensible.

## 1. Déployer la page — le drapeau reste à false

Reconstruire et déployer `yeyamo-admin`. Les trois pages sortent en même temps.

```bash
# NEXT_PUBLIC_TURNSTILE_SITE_KEY doit etre un ARG de construction : Next.js fige
# les variables NEXT_PUBLIC_* au BUILD, pas au demarrage du conteneur.
docker build --build-arg NEXT_PUBLIC_API_URL=... --build-arg NEXT_PUBLIC_APP_URL=... .
```

À ce stade, le formulaire s'affiche et répond « La suppression depuis le web n'est
pas encore ouverte » — c'est la traduction du 404 que rendent les routes éteintes.
C'est volontaire : la page est visible, inoffensive, et testable.

## 2. Vérifier la politique de sécurité du contenu

```bash
curl -sI https://yeyamo.com/conditions | grep -i "content-security-policy\|permissions-policy\|x-content-type"
curl -sI https://yeyamo.com/suppression-compte | grep -i "content-security-policy"
```

Attendu sur `/conditions` : `default-src 'none'`, `connect-src 'self'`,
`frame-src 'none'`. Attendu sur `/suppression-compte` : un `nonce-…` différent à
chaque appel, `connect-src 'self' https://api.yeyamo.com https://challenges.cloudflare.com`,
`frame-src https://challenges.cloudflare.com`.

Puis **ouvrir la page dans un navigateur** et regarder la console : aucune
violation de politique. C'est la seule vérification qui compte vraiment — `curl`
lit l'en-tête, il n'exécute pas la page.

## 3. Vérifier le CORS, avant d'allumer

La requête préalable doit déjà répondre correctement, drapeau éteint ou non : le
CORS est à la passerelle, il ne dépend pas du drapeau.

```bash
# Attendu : 200 ou 204, avec access-control-allow-origin: https://yeyamo.com
curl -s -o /dev/null -D - -X OPTIONS \
  -H 'Origin: https://yeyamo.com' \
  -H 'Access-Control-Request-Method: POST' \
  -H 'Access-Control-Request-Headers: content-type' \
  https://api.yeyamo.com/api/v1/auth/account/deletion/web/request | grep -i access-control

# Attendu : AUCUN en-tete access-control-allow-origin (origine refusee)
curl -s -o /dev/null -D - -X OPTIONS \
  -H 'Origin: https://evil.test' \
  -H 'Access-Control-Request-Method: POST' \
  https://api.yeyamo.com/api/v1/auth/account/deletion/web/request | grep -i access-control

# Attendu : AUCUN en-tete non plus (le site n'ouvre que ces deux routes)
curl -s -o /dev/null -D - -X OPTIONS \
  -H 'Origin: https://yeyamo.com' \
  -H 'Access-Control-Request-Method: POST' \
  https://api.yeyamo.com/api/v1/auth/login | grep -i access-control
```

Les trois doivent se comporter comme indiqué. Si la deuxième ou la troisième rend
un `access-control-allow-origin`, **arrête-toi** : l'ouverture est plus large que
prévu.

## 4. Allumer

```
ACCOUNT_DELETION_WEB_ENABLED=true
```

Dans l'environnement d'`auth-service`, puis redémarrer **auth-service seul**. Rien
d'autre n'a besoin de bouger : la passerelle route déjà, le CORS est déjà en
place, la page est déjà déployée.

Contrôle immédiat — la route ne doit plus rendre 404 :

```bash
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
  -H 'Content-Type: application/json' \
  --data '{"email":"inconnu@example.com"}' \
  https://api.yeyamo.com/api/v1/auth/account/deletion/web/request
```

Attendu : **403** (`ANTIBOT_FAILED`, parce qu'il n'y a pas de jeton Turnstile
dans cet appel), et non 404. Un 403 prouve que la route est vivante et que
l'anti-robot travaille.

## 5. L'essai complet, avec un compte de test

À faire **soi-même**, dans un navigateur, et pas avec `curl` : c'est le seul moyen
de vérifier Turnstile.

1. Créer un compte de test avec une adresse dont on relève la boîte. **Pas un
   compte partenaire** : il serait refusé en silence, ce qui est le comportement
   voulu mais ne teste rien.
2. Ouvrir `https://yeyamo.com/suppression-compte`, saisir l'adresse, résoudre
   Turnstile, envoyer.
3. Vérifier le message invariable, **et le courriel reçu** : bandeau rouge, le
   code en grand et espacé, la durée de validité, la phrase d'avertissement. Le
   code ne doit **pas** figurer dans l'objet.
4. Saisir le code. Vérifier la date de suppression affichée, et le rappel qu'une
   reconnexion annule tout.
5. Vérifier en base, en lecture seule :

```sql
SELECT status, deletion_requested_at, deletion_scheduled_at
  FROM users WHERE email = '<adresse de test>';
```

Attendu : `PENDING_DELETION`, et une échéance à 30 jours.

6. **Vérifier l'annulation** : se reconnecter dans l'application mobile avec ce
   compte. Le compte doit redevenir actif. C'est la route `/account/reactivate`,
   qui était inatteignable avant le correctif de la phase 4 — c'est donc aussi le
   test de ce correctif-là.
7. Saisir trois fois un code faux : le message doit passer à « Trop de
   tentatives » et non rester « Ce code n'est pas valide ».

## Retour en arrière

**Immédiat, et sans redéploiement :**

```
ACCOUNT_DELETION_WEB_ENABLED=false
```

puis redémarrer auth-service. Les deux routes rendent de nouveau 404, et la page
affiche son message d'indisponibilité. La page reste en ligne — il n'y a aucune
raison de la retirer, Google Play l'exige.

**Ce que le retour en arrière NE défait PAS :** les suppressions déjà confirmées
restent programmées. Elles sont annulables une par une, par la personne elle-même
(reconnexion) ou par toi :

```sql
-- LECTURE SEULE : qui a demande une suppression depuis le web, et quand
SELECT id, status, deletion_requested_at, deletion_scheduled_at
  FROM users
 WHERE status = chr(80)||chr(69)||chr(78)||chr(68)||chr(73)||chr(78)||chr(71)
             ||chr(95)||chr(68)||chr(69)||chr(76)||chr(69)||chr(84)||chr(73)||chr(79)||chr(78)
   AND deletion_requested_at > now() - interval '7 days'
 ORDER BY deletion_requested_at DESC;
```

Le journal d'auth-service porte `event=ACCOUNT_DELETION_CONFIRMED` avec
`reason=web` pour celles qui viennent de la page : c'est ce qui permet de les
distinguer de celles faites depuis l'application.

**Si le problème vient de la page et non des routes** — une violation de politique
de sécurité, un Turnstile qui ne charge pas — redéployer `yeyamo-admin` sur la
version précédente suffit : les routes peuvent rester allumées, personne ne les
appelle.
