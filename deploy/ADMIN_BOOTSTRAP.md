# Créer le premier administrateur

Juste après le premier déploiement, la base `yeyamo_auth` est vide : **aucun compte
n'existe**. La page `/admin/login` s'affiche normalement et refuse toutes les
combinaisons qu'on lui présente — il n'y a rien à refuser d'autre. Il n'existe aucune
inscription publique pour un `SUPER_ADMIN`, et c'est voulu.

Ce document décrit le seul chemin : l'amorçage par variables d'environnement.

---

## 1. Ce que fait l'amorçage

Au démarrage d'`auth-service`, si `YEYAMO_BOOTSTRAP_ADMIN_ENABLED=true` :

1. l'adresse est **normalisée** — espaces retirés, passée en minuscules ;
2. si l'adresse est vide, ou le mot de passe plus court que **12 caractères**, le service
   **refuse de démarrer** (`IllegalStateException`) ;
3. le compte est créé s'il n'existe pas, ou **retrouvé par son adresse** s'il existe ;
4. son mot de passe est **écrit** (haché par `PasswordEncoder`) ;
5. son statut passe à `ACTIVE` et son adresse est marquée **vérifiée** — aucun courriel
   n'est attendu, ce qui est indispensable puisqu'au premier démarrage
   `MAIL_DELIVERY_ENABLED` peut encore valoir `false` ;
6. les rôles `USER` et `SUPER_ADMIN` lui sont **ajoutés** ;
7. un avertissement est écrit dans le journal, avec l'adresse mais **jamais** le mot de
   passe.

Le code : `auth-service/src/main/java/.../config/LocalAdminBootstrap.java`.

L'ordre compte : `RoleSeeder` est `@Order(0)` et `LocalAdminBootstrap` est `@Order(10)`,
donc les rôles existent avant qu'on tente de les attacher. Si un rôle manque malgré tout,
le démarrage échoue en nommant le rôle.

---

## 2. Le point à ne pas manquer

> **Tant que `YEYAMO_BOOTSTRAP_ADMIN_ENABLED=true`, le mot de passe du compte est écrasé à
> CHAQUE démarrage d'`auth-service`.**

Ce n'est pas un défaut, c'est la façon de reprendre la main sur un compte dont le mot de
passe est perdu. Mais la conséquence est réelle : si vous changez votre mot de passe depuis
la console et qu'`auth-service` redémarre — un redéploiement, un plantage, une mise à jour
Dokploy — il **revient** à la valeur de la variable.

D'où l'étape 5 ci-dessous, qui n'est pas optionnelle.

---

## 3. La marche à suivre

### Étape 1 — poser les trois variables dans Dokploy

```
YEYAMO_BOOTSTRAP_ADMIN_ENABLED=true
YEYAMO_BOOTSTRAP_ADMIN_EMAIL=daryl@yeyamo.com
YEYAMO_BOOTSTRAP_ADMIN_PASSWORD=<au moins 12 caractères>
```

L'adresse d'administration n'apparaît sur **aucune page publique** : les pages publiques
portent `support@yeyamo.com`.

Le mot de passe : 12 caractères est le minimum que le code accepte, pas une
recommandation. Prenez-en davantage, et un mot de passe qui ne sert qu'ici.

### Étape 2 — démarrer, ou redémarrer, `auth-service`

```bash
docker compose -f docker-compose.yml -f docker-compose.production.yml up -d auth-service
```

### Étape 3 — vérifier dans le journal

```bash
docker compose logs auth-service | grep "SUPER_ADMIN bootstrap"
```

Attendu :

```
WARN  … Local SUPER_ADMIN bootstrap applied for daryl@yeyamo.com. Disable it after provisioning.
```

Si cette ligne n'apparaît pas, l'amorçage ne s'est pas exécuté. Les deux causes
habituelles :

| Symptôme dans le journal | Cause |
|---|---|
| rien, et le service démarre | `YEYAMO_BOOTSTRAP_ADMIN_ENABLED` ne vaut pas exactement `true` |
| `requires an email and a password of at least 12 characters` | adresse vide, ou mot de passe trop court |
| `Required role is missing: SUPER_ADMIN` | les migrations ou `RoleSeeder` n'ont pas abouti — regardez `flyway_schema_history` avant d'aller plus loin |

### Étape 4 — se connecter

`https://yeyamo.com/admin/login`, avec l'adresse et le mot de passe posés à l'étape 1.

À ce moment, créez depuis la console les comptes d'administration dont vous avez besoin
(`ADMIN`, `SUPPORT`, `MODERATOR`). Le `SUPER_ADMIN` amorcé n'est pas un compte de travail
quotidien.

### Étape 5 — refermer la porte

```
YEYAMO_BOOTSTRAP_ADMIN_ENABLED=false
```

Puis redéployer `auth-service`. Vous pouvez laisser l'adresse en place ; **retirez la
valeur du mot de passe** de Dokploy, elle n'a plus de raison d'y être.

Tant que cette étape n'est pas faite, le mot de passe de votre compte est, de fait, celui
écrit dans Dokploy.

---

## 4. Si le mot de passe est perdu plus tard

C'est la seule reprise en main prévue, et elle suffit :

1. reposer les trois variables, `ENABLED=true`, avec un nouveau mot de passe ;
2. redémarrer `auth-service` ;
3. se connecter ;
4. repasser `ENABLED=false` et retirer la valeur du mot de passe.

Le compte garde son identifiant, ses rôles et son historique : seule l'empreinte du mot de
passe change.

---

## 5. Ce que l'amorçage ne fait pas

- il **ne retire aucun rôle** et ne supprime aucun compte ;
- il **ne crée pas de partenaire** — un partenaire s'inscrit depuis le mobile et se fait
  approuver depuis la console ;
- il **n'envoie aucun courriel** ;
- il **ne journalise jamais** le mot de passe, ni en clair ni haché.

---

## 6. Lié

- `deploy/required-env.txt` — les 36 variables obligatoires en production
- `scripts/check-production-env.sh` — vérifie, entre autres, que le mot de passe d'amorçage
  atteint 12 caractères, et **rappelle** de repasser le drapeau à `false`
- `deploy/DEPLOIEMENT.md` — l'ordre complet des étapes de déploiement
