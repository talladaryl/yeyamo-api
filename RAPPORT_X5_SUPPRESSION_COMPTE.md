# X5 — Suppression de compte

Code par e-mail, désactivation immédiate, effacement à trente jours, réactivation
par simple reconnexion.

État : **terminé** (parties 1, 2 et 3, plus l'annexe « légende ou média »).
Branche `fix/local-stack-bootstrap`. **Aucun commit n'a été fait**, aucune image
n'a été construite, aucun conteneur n'a été redémarré — les commandes sont à la
fin de ce document.

---

## 1. Le parcours, de bout en bout

| # | Action | Route | Effet |
|---|--------|-------|-------|
| 1 | Demander un code | `POST /api/v1/auth/account/deletion/request` | 202, code à six chiffres par e-mail |
| 2 | Confirmer | `POST /api/v1/auth/account/deletion/confirm` | 200, compte `PENDING_DELETION`, `user.deletion_requested` publié |
| 3 | Revenir | `POST /api/v1/auth/account/reactivate` | 200, session ouverte, `user.deletion_cancelled` publié |
| 4 | Échéance | ordonnanceur `purge-cron` | compte `DELETED`, `user.deleted` publié |

La réactivation est **publique** (ajoutée à `PUBLIC_AUTH_PATHS` de l'api-gateway) :
la personne n'a plus de session à ce moment-là. Le jeton à usage unique qu'elle
fournit vient du corps du `403 ACCOUNT_PENDING_DELETION` renvoyé par la
connexion — elle vient donc déjà de prouver qu'elle connaît son mot de passe, et
on ne le lui redemande pas.

### Le point de sécurité de l'étape 2

Un compte `PENDING_DELETION` dont on ignore le mot de passe ne doit pas pouvoir
être réactivé. `AuthService` vérifie donc **l'empreinte à la main** avant
d'émettre le jeton :

```java
if (user.getStatus() == UserStatus.DELETED) { loginAttemptService.failed(identifier); throw invalidCredentials(); }
if (user.getStatus() == UserStatus.PENDING_DELETION) {
    if (user.getPasswordHash() == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
        loginAttemptService.failed(identifier); throw invalidCredentials();
    }
    loginAttemptService.succeeded(identifier);
    throw accountDeletion().pendingDeletionFailure(user);
}
```

Un compte `DELETED` répond `INVALID_CREDENTIALS`, jamais « ce compte a été
supprimé » : la différence révélerait qu'une adresse a existé. Le chemin Google
a été aligné dans le même esprit : `assertOAuthLoginAllowed` refuse aussi
`BLOCKED` et `SUSPENDED` avec `invalidCredentials()`.

---

## 2. Les trois événements

Topic `user-events`, clé Kafka = `authUserId` (donc l'ordre est garanti par
partition pour une même personne), enveloppe standard
`{eventId, eventType, eventVersion, occurredAt, producer, correlationId, actorId, payload}`.

```json
// user.deletion_requested
{ "authUserId": "4812", "profileId": "a3f1…", "occurredAt": "2026-11-18T09:14:22Z",
  "scheduledDeletionAt": "2026-12-18T09:14:22Z" }

// user.deletion_cancelled   et   user.deleted
{ "authUserId": "4812", "profileId": "a3f1…", "occurredAt": "2026-11-18T09:31:07Z" }
```

`profileId` n'est présent que si auth-service le connaît — il arrive par la
projection du profil social et peut manquer. **Les consommateurs travaillent
tous sur `authUserId`**, qui est la clé des contenus.

### La garde d'ordre

La clé de partition suffit en théorie. Un rejeu depuis une DLQ, lui, peut
arriver dans n'importe quel ordre : chaque service garde donc un curseur
`last_event_at` et un drapeau `erased` absorbant.

```java
public boolean accepts(Instant occurredAt) {
    if (erased) return false;
    return occurredAt == null || lastEventAt == null || !occurredAt.isBefore(lastEventAt);
}
```

Un `user.deletion_cancelled` qui arriverait **après** un `user.deleted` ne
ressuscite donc rien. Chaque consommateur a aussi son propre `groupId`
(suffixe `-account-deletion`) et une table de reçus idempotents.

### Le masquage est par *auteur*, pas par contenu

Le jeton d'accès vit trente minutes après la désactivation. Masquer les
publications une par une laisserait donc passer tout ce qui serait publié
pendant cette fenêtre. Chaque service porteur tient à la place une projection
locale des comptes désactivés, et ses lectures publiques excluent la
**personne** :

```sql
and not exists (select 1 from content_deactivated_authors d
                where d.author_id = p.author_id and d.masked = true)
```

---

## 3. Les migrations créées

Toutes versionnées après l'existant et compatibles H2 (`TIMESTAMP WITH TIME ZONE`
et non `TIMESTAMPTZ` ; aucun index partiel — H2 refuse `WHERE` sur
`CREATE INDEX`).

| Service | Migration | Contenu |
|---|---|---|
| auth-service | `V7__account_deletion.sql` | `password_hash` rendu nullable, `deletion_requested_at`, `deletion_scheduled_at`, `account_deletion_codes`, `account_reactivation_tokens` |
| user-service | `V8__add_lifecycle_event_cursor.sql` | `lifecycle_event_at` sur `user_profiles` |
| content-service | `V11__deactivated_authors.sql`, `V12__author_lifecycle_cursor.sql` | projection + `masked`, `erased`, `last_event_at` |
| feed-service | `V10__feed_deactivated_authors.sql` | projection |
| interaction-service | `V9__interaction_deactivated_authors.sql` | projection |
| messaging-service | `V4__messaging_deactivated_authors.sql` | projection |
| event-service | `V11__event_deactivated_owners.sql` | projection |
| gamification-service | `V4__gamification_account_deactivation.sql` | `deactivated`, `lifecycle_event_at` sur `gamification_profiles` |
| culture-service | `V7__culture_deactivated_authors.sql` | projection |

notification-service, media-service, recommendation-service,
mission-reward-service, referral-service et ads-delivery-service **n'ont pas de
migration** : ils n'ont pas besoin de masquage, et leur effacement passe par des
colonnes qui existaient déjà.

---

## 4. La carte des tables

> **Correction d'un chiffre annoncé plus tôt.** J'avais parlé d'une carte de
> « 131 tables ». Ce nombre venait de l'inventaire d'étape 0 et je ne peux plus
> le reproduire tel quel. Le recensement ci-dessous est **redérivé des
> migrations** : 170 tables dans les 15 services concernés, dont **80 portent un
> identifiant de personne**. C'est ce chiffre-là qui est vérifiable, et c'est
> celui que ce rapport utilise.

### auth-service — la source

| Table | Action |
|---|---|
| `users` | `status` → `PENDING_DELETION` puis `DELETED` ; e-mail remplacé par `<id>@deleted.invalid`, `password_hash` mis à `NULL` |
| `account_deletion_codes` | créée ; empreinte SHA-256 du code, jamais le code |
| `account_reactivation_tokens` | créée ; empreinte SHA-256 du jeton |
| `refresh_tokens`, `oauth_accounts`, `user_roles` | supprimées à l'effacement |
| `user_country_migration_audit`, `admin_user_profile_projection` | conservées |

### Les services porteurs, avec masquage

| Service | Masqué pendant les 30 jours | Effacé à l'échéance | `masked` après effacement |
|---|---|---|---|
| user-service | `user_profiles` → « Compte supprimé », pas d'avatar | `follows`, champs de profil anonymisés | — |
| content-service | `content_posts`, `stories` | publications et stories supprimées | **vrai** |
| feed-service | `feed_posts`, `feed_user_post_signals` | projection purgée | **vrai** |
| interaction-service | `interaction_comments`, `reviews` | likes et favoris retirés, commentaires anonymisés | **faux** |
| messaging-service | `messages`, `conversation_members` | expéditeur anonymisé, messages conservés | **faux** |
| event-service | sorties dont la personne est propriétaire | inscriptions retirées, sorties `CANCELLED` | **vrai** |
| culture-service | `culture_challenge_submissions` | soumissions `WITHDRAWN`, participations et tentatives supprimées | **vrai** |
| gamification-service | classement et rang (`gamification_profiles.deactivated`) | six tables porteuses supprimées | — |

**L'asymétrie est volontaire.** Dans interaction et messaging, `masked` revient
à **faux** à l'effacement : un commentaire et un message appartiennent à la
conversation des autres, ils reviennent donc anonymisés plutôt que de laisser un
trou. Ailleurs il reste à **vrai** : une publication ou une contribution à un
défi n'appartient qu'à son auteur.

### Les services sans masquage

| Service | Action à l'effacement |
|---|---|
| notification-service | jetons push révoqués **dès la demande** ; préférences, notifications et digests supprimés à l'échéance |
| media-service | médias supprimés en deux temps (ligne `DELETED` puis `storage.delete`), **sauf `CERTIFICATE_DOCUMENT`** |
| recommendation-service | préférences, signaux, retours et plans supprimés |
| mission-reward-service | récompenses **avant** missions (clé étrangère sans cascade) ; `mission_fraud_alerts` **conservée** |
| referral-service | codes désactivés, `invited_user_id` détaché ; **rien n'est supprimé** |
| ads-delivery-service | `ad_delivery_records.user_id` mis à `NULL` — anonymisation, pas suppression |

### Les écarts assumés, à confirmer

1. **`fraud_prevention_log` (gamification) et `mission_fraud_alerts` sont
   conservées**, alors que la consigne disait « gamification-service :
   supprime ». Les effacer offrirait une remise à zéro du casier à qui supprime
   son compte.
2. **`CERTIFICATE_DOCUMENT` survit** : c'est la preuve d'authenticité d'une
   œuvre pour son acheteur, qui n'est pas partie à la suppression.
3. **`referral_history` ne peut pas être touchée** : elle porte un déclencheur
   `trg_referral_history_immutable` qui refuse `UPDATE` et `DELETE`. Le toucher
   aurait fait échouer toute la transaction d'effacement en production. Les
   attributions et récompenses sont référencées par des clés étrangères
   `NOT NULL` appartenant à des tiers.
4. **`outing_group_links` est conservée** et les conversations dont la personne
   est propriétaire ne sont pas détruites : elles appartiennent au groupe.

---

## 5. Le mobile

Expo SDK 58 / RN 0.88. **Aucune dépendance ajoutée.** Couleurs pleines, aucun
dégradé, aucun emoji, icônes `Icon` en Feather, rayons ≥ 12 px.

| Fichier | Rôle |
|---|---|
| `src/app/(profile)/delete-account.tsx` | les trois étapes dans un seul écran (remplace l'écran-bouchon « action protégée ») |
| `src/app/(profile)/security.tsx` | entrée en bas, en rouge sombre `#B91C1C` |
| `src/app/(auth)/login.tsx` | panneau de réactivation sur `ACCOUNT_PENDING_DELETION` |
| `src/features/auth/account-deletion.api.ts` | les trois appels, les cinq raisons, les deux lecteurs d'erreur |
| `src/features/auth/auth.service.ts` | `reactivateAccount` ; `queryClient.clear()` dans `clearLocalSession` |
| `src/services/query/query-client.ts` | le `QueryClient` sorti de `_layout.tsx` pour être atteignable |
| `src/services/api/errors.ts` | huit nouveaux codes traduits |
| `src/components/ui/Avatar.tsx` | prop `muted` : silhouette grise, ni photo ni initiales |
| `src/components/feed/CaptionEditSheet.tsx` | l'annexe « légende ou média » |

### Trois décisions à expliquer

**`queryClient.clear()` plutôt qu'un retrait de clés.** `_layout.tsx` énumérait
déjà quelques clés à retirer au changement d'utilisateur. Une clé oubliée dans
cette liste, c'est un contenu de l'ancien compte qui réapparaît au premier rendu
du suivant. Le vidage complet ne laisse pas ce choix. Le pays, lui, reste :
c'est une préférence d'appareil, pas une donnée de compte.

**Deux champs ajoutés à `AppApiError`.** Le corps du `403` porte
`scheduledDeletionAt` et `reactivationToken` ; celui du `400 DELETION_CODE_INVALID`
porte `attemptsLeft`. Or `normalizeApiError` ramène toute erreur à une forme
fixe, et l'intercepteur du client normalise **tout** — ces champs seraient donc
perdus avant d'atteindre l'écran. D'où `accountDeletion` et
`deletionAttemptsLeft`, typés et renseignés seulement sur ces deux codes.

**Les huit codes, pas neuf.** `PROFILE_NOT_FOUND` était déjà traduit dans la
section user-service de `errors.ts`.

### Les huit codes ajoutés

`DELETION_CODE_INVALID`, `DELETION_CODE_EXPIRED`,
`DELETION_CODE_TOO_MANY_ATTEMPTS`, `DELETION_CODE_RESEND_TOO_SOON`,
`DELETION_REQUEST_RATE_LIMITED`, `ACCOUNT_PENDING_DELETION`,
`REACTIVATION_TOKEN_INVALID`, `PARTNER_ACCOUNT_ACTIVE`.

### « Compte supprimé » à l'écran

`accountState: 'ACTIVE' | 'UNAVAILABLE' | 'DELETED'` descend de
`FeedAuthorIdentityResponse` jusqu'à `UserSummary.account_state`. Quand il n'est
pas `ACTIVE` : avatar en silhouette grise, nom non cliquable, bouton d'abonnement
absent. Câblé dans le Feed (`VerticalFeedItem`), les commentaires
(`CommentItem`) et les messages (`MessageBubble`).

---

## 6. L'annexe « légende ou média »

Une publication **sans média** ne peut plus avoir sa légende vidée. C'est
exactement la règle de `publish()`, avec le même message, donc le même code
`INVALID_POST_OPERATION` produit par `GlobalExceptionHandler` :

```java
if (next == null && mediaIds.isEmpty())
    throw new IllegalStateException("A post requires a caption or media");
```

Côté mobile, `CaptionEditSheet` refuse avant l'aller-retour — le texte tapé
reste à l'écran — et le libellé sous le champ devient « Sans photo, la légende
est obligatoire. » au lieu de « Une légende vide retire le texte. »

---

## 7. Le diff

- **76 fichiers modifiés**, +1 774 / −200
- **67 fichiers nouveaux** (services, consommateurs, migrations, tests, écrans)
- La **partie 1** (auth-service, api-gateway, configuration) est déjà dans votre
  commit `a92a01c` ; les parties 2 et 3 sont dans l'arbre de travail.

### Les tests

**840 tests, aucun échec**, service par service :

| Service | Tests | | Service | Tests |
|---|---|---|---|---|
| auth-service | 122 | | gamification-service | 45 |
| media-service | 129 | | event-service | 44 |
| messaging-service | 73 | | recommendation-service | 43 |
| feed-service | 70 | | notification-service | 42 |
| content-service | 69 | | culture-service | 30 |
| interaction-service | 51 | | ads-delivery-service | 29 |
| user-service | 49 | | referral-service | 23 |
| | | | mission-reward-service | 21 |

Mobile : `tsc --noEmit` donne **17 erreurs, toutes préexistantes** (types RN 0.88
— `ViewToken`, `_TextInputInstance`, `ListEmptyComponent`, et `initialRouteName`
sur `<Stack>`). **Aucune dans les fichiers de X5.**

### Un défaut de production trouvé en chemin

`interaction_command_receipts.result_id` est `NOT NULL`, et le service
n'écrivait pas cette colonne : tout reçu aurait fait échouer son insertion.
Corrigé (`resultId` = UUID de l'événement, `changed = true`).

---

## 8. Les commandes à lancer (PowerShell)

Rien n'a été construit ni redémarré. Dans `E:\Daryl\yeyamo-api` :

```powershell
# 1. Les services touchés, dans l'ordre des dépendances.
$services = @(
  'auth-service','user-service','content-service','feed-service',
  'interaction-service','messaging-service','event-service',
  'notification-service','media-service','gamification-service',
  'recommendation-service','mission-reward-service','referral-service',
  'culture-service','ads-delivery-service'
)

# 2. Construction des images, un service à la fois (mémoire limitée).
foreach ($s in $services) {
  Write-Host "== $s" -ForegroundColor Cyan
  docker compose build $s
  if (-not $?) { Write-Host "ECHEC $s" -ForegroundColor Red; break }
}

# 3. Redémarrage par paliers : la configuration et le registre d'abord.
docker compose up -d config-server registry-service
Start-Sleep -Seconds 45
docker compose up -d api-gateway auth-service user-service
Start-Sleep -Seconds 30
docker compose up -d content-service feed-service interaction-service messaging-service
Start-Sleep -Seconds 30
docker compose up -d event-service notification-service media-service gamification-service
Start-Sleep -Seconds 30
docker compose up -d recommendation-service mission-reward-service referral-service culture-service ads-delivery-service

# 4. Les migrations Flyway tournent au démarrage : vérifiez qu'aucune n'a échoué.
foreach ($s in $services) { docker compose logs --tail 40 $s | Select-String -Pattern 'Flyway|Migrating|ERROR' }
```

L'api-gateway doit être reconstruit lui aussi (`PUBLIC_AUTH_PATHS`), et le
config-server relu (`cloud-conf-yeyamo/auth-service.properties`).

En local, `docker-compose.override.yml` raccourcit le délai pour que le parcours
soit testable : `YEYAMO_ACCOUNT_DELETION_GRACE_PERIOD: "PT5M"` et
`YEYAMO_ACCOUNT_DELETION_PURGE_CRON: "0 * * * * *"`. **En production, le délai
reste `P30D` et la purge passe à 3 h 15.**

---

## 9. Les vérifications SQL (lecture seule)

Toutes en `SELECT`. Remplacez `:id` par l'identifiant du compte de test.

```sql
-- 1. L'état du compte et les deux échéances.
SELECT id, status, email, (password_hash IS NULL) AS sans_mot_de_passe,
       deletion_requested_at, deletion_scheduled_at
  FROM users WHERE id = :id;

-- 2. Le code et le jeton : seules des empreintes, jamais la valeur.
SELECT user_id, length(code_hash) AS taille_empreinte, attempts, expires_at, consumed_at
  FROM account_deletion_codes WHERE user_id = :id ORDER BY created_at DESC;
SELECT user_id, length(token_hash) AS taille_empreinte, expires_at, consumed_at
  FROM account_reactivation_tokens WHERE user_id = :id ORDER BY created_at DESC;

-- 3. Les projections ont-elles reçu l'événement ? (une requête par base)
SELECT author_id, masked, erased, last_event_at FROM content_deactivated_authors WHERE author_id = :id;
SELECT author_id, masked, erased, last_event_at FROM feed_deactivated_authors WHERE author_id = :id;
SELECT author_id, masked, erased, last_event_at FROM interaction_deactivated_authors WHERE author_id = :id;
SELECT author_id, masked, erased, last_event_at FROM messaging_deactivated_authors WHERE author_id = :id;
SELECT user_id, masked, erased, last_event_at FROM event_deactivated_owners WHERE user_id = :id;
SELECT user_id, masked, erased, last_event_at FROM culture_deactivated_authors WHERE user_id = :id;
SELECT user_id, deactivated, lifecycle_event_at FROM gamification_profiles WHERE user_id = :id;
SELECT auth_user_id, display_name, lifecycle_event_at FROM user_profiles WHERE auth_user_id = :id;

-- 4. L'outbox a-t-elle publié les trois événements ?
SELECT event_type, aggregate_id, occurred_at, published_at, attempts, last_error
  FROM auth_outbox_events WHERE aggregate_id = :id ORDER BY occurred_at;

-- 5. Rien n'est parti en DLQ ?
--    (côté Redpanda, pas en SQL : docker compose exec kafka rpk topic consume user-events.DLT)

-- 6. Après l'effacement : ce qui doit avoir disparu, et ce qui doit rester.
SELECT count(*) AS publications_restantes FROM content_posts WHERE author_id = :id;
SELECT count(*) AS messages_restants       FROM messages      WHERE sender_id = :id;   -- > 0 attendu
SELECT count(*) AS diffusions_nominatives  FROM ad_delivery_records WHERE user_id = :id; -- 0 attendu
SELECT count(*) AS certificats_restants    FROM media_assets
  WHERE owner_id = :id AND usage_type = 'CERTIFICATE_DOCUMENT';                        -- > 0 attendu
SELECT count(*) AS alertes_fraude_restantes FROM mission_fraud_alerts WHERE user_id = :id; -- > 0 attendu
```

---

## 10. Les tests à faire sur iPhone

Avec `GRACE_PERIOD` à 5 minutes et la purge à la minute, le parcours complet
tient en un quart d'heure.

**Le chemin normal**

1. Profil → Sécurité → « Supprimer le compte » : l'entrée est en bas, en rouge sombre.
2. L'écran liste bien ce qui part, ce qui revient, ce qui est conservé.
3. Choisir une raison, puis la **désélectionner** : un second appui doit la retirer.
4. « Recevoir le code par e-mail » → l'étape 2 s'affiche, le compte à rebours tourne.
5. Saisir un **mauvais** code : le message et le nombre d'essais restants s'affichent, le champ se vide.
6. Attendre la fin du compte à rebours : « Envoyer un nouveau code » redevient actif.
7. Saisir le bon code → l'étape 3 affiche **la date** d'effacement.
8. « Fermer la session » → retour à l'accueil, et le cache est vide (aucun contenu de l'ancien compte au premier rendu).

**La réactivation**

9. Se reconnecter avec les **mêmes** identifiants → le panneau de réactivation s'affiche, avec la date.
10. « Annuler la suppression et me connecter » → l'application s'ouvre, abonnés, points et badges intacts.
11. Recommencer, puis choisir « Laisser la suppression se poursuivre » → le panneau disparaît, la connexion reste refusée.
12. Se reconnecter avec un **mauvais** mot de passe sur un compte en attente → « Identifiant ou mot de passe incorrect », **aucun** panneau de réactivation.

**Ce que les autres voient**

13. Depuis un **second** appareil, pendant les 5 minutes : le profil de la personne n'est plus accessible, ses publications ont quitté le Feed, elle a quitté le classement.
14. Ses commentaires et ses messages restent lisibles, sous « Compte supprimé », avec une silhouette grise, et **le nom n'est pas cliquable**.
15. Après la purge : même affichage, et le profil est définitivement introuvable.

**L'annexe**

16. Publication **avec** photo → vider la légende : accepté, le texte disparaît.
17. Publication **sans** photo → vider la légende : refusée à l'écran, le texte tapé reste, le libellé sous le champ dit « Sans photo, la légende est obligatoire. »

**Les cas limites**

18. Compte partenaire encore actif → `PARTNER_ACCOUNT_ACTIVE` et son message.
19. Mode démonstration → l'écran affiche « Indisponible en mode démonstration », aucun appel réseau.
20. Couper le réseau à l'étape 2 → message de réseau, le code saisi n'est pas perdu.
