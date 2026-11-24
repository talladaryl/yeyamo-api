# Clôture X5–X7

Manques des trois rapports fermés, et intégration d'HR-Skills Pay terminée.

**Aucun `git commit`.** Aucun appel à l'API réelle de l'agrégateur, ni avec des
clés de test, ni avec des clés de production. Aucune image construite, aucun
conteneur redémarré. Aucune clé lue, affichée ni écrite : les `.env` n'ont pas
été ouverts.

---

## Trois corrections de faits, d'emblée

1. **Votre prompt dit que le rapport X6 affirmait qu'aucun agrégateur n'était
   raccordé.** Ce n'est pas ce qu'il disait : X6 ne parlait pas de paiement, et
   c'est le rapport **X7** qui a identifié HR-Skills Pay comme réellement
   intégré. La confusion vient probablement de la variable
   `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG`, que X6 recommandait de laisser vide —
   recommandation qui, elle, était bien à corriger, et qui l'est ci-dessous.

2. **La documentation HR-Skills Pay n'est pas dans le dépôt.**
   `docs/aggregator/hrskills-pay/` n'existait pas, et il n'y a **aucun PDF** ni
   collection Postman de l'agrégateur nulle part (`docs/` ne contient que
   `docs/postman/YeYamo_API.postman_collection.json`, la collection de YeYamo).
   J'ai donc travaillé **uniquement sur les faits que votre prompt cite** —
   §2, §3, §5, §12, §13, §14, préfixes de clés, TTL du jeton, comportement du
   bac à sable — et sur rien d'autre. Là où le prompt dit que la forme n'est pas
   décrite, j'ai appliqué la lecture défensive demandée.

3. **`PAYMENT_WEBHOOK_PUBLIC_URL` n'existe nulle part.** Votre prompt la dit
   présente dans `.env.example` : elle n'y est pas, et elle n'est lue par aucun
   code — ni Java, ni properties, ni TypeScript. J'ai vérifié les **neuf**
   fichiers `.env*.example` du dépôt. Elle est donc à **créer** dans Dokploy
   seulement si vous voulez la déclarer pour mémoire ; rien ne la consommera.
   L'adresse que l'agrégateur doit appeler se configure **chez lui**, pas chez
   nous.

---

## Partie 0 — Le dépôt git du mobile : **cas A**, appliqué

### Sauvegarde

```
E:\Backup\yeyamo-mobile-expo58-cloture
802 fichiers, 47,1 Mo, 0 échec
src (571 fichiers), app.json, app.config.ts, eas.json, package.json : tous présents
```

> `robocopy` rend le code **1** quand il a copié des fichiers : c'est un succès,
> pas une erreur. Seuls les codes ≥ 8 signalent un échec.

### Diagnostic

| Contrôle | Résultat |
|---|---|
| `yeyamo-mobile-expo58\.git` | **fichier**, contenant `gitdir: E:/Daryl/yeyamo-mobile/.git/worktrees/yeyamo-mobile-expo58` |
| `E:\Daryl\yeyamo-mobile` existe | **non** |
| `git ls-files yeyamo-mobile-expo58` | **797** fichiers suivis |
| `git log -- yeyamo-mobile-expo58` | historique présent (`a92a01c`, `3c77db9`, `368e730`) |
| `git check-ignore … _layout.tsx` | **non ignoré** |
| `git status --short yeyamo-mobile-expo58` | montrait **déjà** les modifications |

> **Correction de ce que je vous avais dit.** J'avais annoncé que « git ne
> fonctionne pas » pour le mobile. C'était faux : il fonctionnait **depuis le
> dépôt parent**, et seulement depuis *l'intérieur* du dossier mobile qu'il
> échouait, parce que le fichier `.git` y redirigeait vers un *worktree*
> introuvable. Je lançais mes commandes depuis l'intérieur.

### Action

- `.git` → **`.git.worktree-casse`** (renommé, rien supprimé).
- Vérifié : `git rev-parse --show-toplevel` depuis le dossier mobile répond
  désormais `E:/Daryl/yeyamo-api`, et `git status` y voit 54 modifications.
- **`.env`** : seul `.env.example` reste suivi. `.env` est bien ignoré
  (`.gitignore:39:.env*`).
- **Un fichier retiré du suivi** : `.env.production.example` était suivi alors
  que `.gitignore` l'ignore désormais (`.env*` sans négation pour lui). C'était
  un doublon périmé de X6 — il listait encore Microsoft et la clé Maps iOS, tous
  deux retirés. `git rm --cached`, **le fichier reste sur le disque**. Vérifié :
  ses quatre variables réellement sensibles étaient **vides**, donc aucun secret
  n'est dans l'historique. Les six lignes à valeur ne portaient que des URL et
  des drapeaux.

### Documentation de l'agrégateur

`git remote -v` : deux dépôts **GitHub** (`origin FulCoding/yeyamo-api`,
`deploy talladaryl/yeyamo-api`) → traité comme public. Ajouté à `.gitignore` :

```
docs/aggregator/hrskills-pay/*.pdf
```

Vérifié par `git check-ignore` : un PDF déposé là **serait ignoré**, la
collection Postman **ne le serait pas**. Le dossier est créé et vide, prêt à
recevoir les fichiers.

---

## Partie 1 — Restes de X5

### Mode démonstration : fermé en `preview` aussi

**Comment il s'activait.** Trois portes, toutes gardées par
`APP_ENV === 'production'` — donc **`preview` passait** :

| Porte | Avant | Après |
|---|---|---|
| Boutons de l'écran de connexion | `login.tsx:235,244` — `__DEV__ \|\| APP_ENV !== 'production'` | `isDemoAllowed()` |
| `authService.loginDemo` | `auth.service.ts:224` — `!__DEV__ && APP_ENV === 'production'` | `isDemoAllowed()` |
| Restauration d'une session enregistrée | `auth.service.ts:112` — même condition | `isDemoAllowed()` |
| `DEV_FORCE_CLEAN_SESSION` | lu tel quel | forcé à **faux** hors `development`, dans `env.ts` |
| `dev-session.ts:17` | déjà `__DEV__` seulement | inchangé |

Le prédicat unique, dans `src/config/env.ts` :

```ts
export function isDemoAllowed(): boolean {
  return APP_ENV === 'development';
}
```

Ancré sur `APP_ENV` et **non** sur `__DEV__` : un build EAS de profil
`development` a `__DEV__` à faux tout en étant un environnement de
développement, où la démonstration doit rester disponible.

**Un APK de preview circule** — c'est son rôle. Il affichait les boutons de
démonstration, acceptait `loginDemo`, et ressuscitait une session de
démonstration enregistrée. C'est fermé. Les boutons cachés ne sont que du
confort : la vraie garde est dans `loginDemo`, par où **tous** les chemins
passent (`useAuth.loginDemo` compris).

### Couleurs écrites en dur

**Un jeton créé** : `danger` et `dangerSoft`, dans les deux palettes de
`src/constants/theme.ts`. `#B91C1C` en clair ; **éclairci à `#F87171` en
sombre**, où `#B91C1C` manque de contraste. Distinct de `primary`, qui est le
rouge de la marque : sans cette distinction, « Supprimer le compte » aurait le
même poids visuel que « Se connecter ».

Remplacés : `security.tsx` (le `#B91C1C` que vous nommez) **et**
`delete-account.tsx`, qui portait la même constante locale.

**Le constat qui a guidé le reste** : sur les 92 couleurs hexadécimales
distinctes de `src/app` et `src/components`, **une seule** vaut la même chose
dans les deux palettes — `#EF4444` = `colors.primary`. Toutes les autres
diffèrent entre clair et sombre : les remplacer **changerait l'apparence** dans
l'un des deux thèmes. C'est précisément ce que votre garde « correspondent
exactement » écarte.

Pour `#EF4444` (300 occurrences), seules les **propriétés de couleur** peuvent
recevoir un jeton :

| Contexte | Nombre | Traitement |
|---|---|---|
| Propriété de couleur (`color=`, `backgroundColor:`…) | 87 | **remplacées** là où `colors` est en portée |
| Classe NativeWind (`bg-[#EF4444]`) | 179 | **laissées** : une valeur calculée à l'exécution ne peut pas entrer dans une classe Tailwind |
| Autre contexte | 34 | laissées |
| Dégradé | 4 | laissées (et contraires à la charte, à traiter séparément) |

**33 fichiers convertis, 10 restaurés.** `tsc` a servi d'oracle : un `colors`
hors de portée est une erreur de compilation. Ma vérification de portée était au
niveau du **fichier**, alors que `colors` peut n'être en portée que dans *un*
composant — `tsc` a attrapé les dix cas, que j'ai restaurés depuis la
sauvegarde. Retour exact au socle de 17 erreurs.

**227 occurrences de `#EF4444` subsistent**, dans 110 fichiers, toutes dans les
trois catégories non remplaçables. Les 91 autres valeurs ne sont pas touchées,
dont `#FFFFFF` (167), `#A1A1AA` (72), `#52525B` (56), `#18181B` (54),
`#F59E0B` (52).

---

## Partie 2 — Restes de X6

### Turnstile

**Ce qui se passe quand il est activé sans sa configuration : la connexion
devient impossible.** Ce n'est pas une dégradation, c'est un verrouillage —
`TurnstileWidget.tsx:34-36` affiche « La vérification anti-robot n'est pas
configurée » et ne produit **aucun jeton** ; l'écran de connexion refuse de
soumettre tant qu'il n'en a pas. Personne n'entre plus.

| Côté | Variable | Rôle |
|---|---|---|
| mobile | `EXPO_PUBLIC_TURNSTILE_ENABLED` | interrupteur |
| mobile | `EXPO_PUBLIC_TURNSTILE_SITE_KEY` | clé publique du widget |
| mobile | `EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL` | page du challenge, pour `forgot-password` et `verify-code` |
| **serveur** | **`TURNSTILE_SECRET_KEY`** | le secret de vérification |
| serveur | `TURNSTILE_ENABLED`, `TURNSTILE_VERIFY_URL`, `TURNSTILE_EXPECTED_HOSTNAME`, `TURNSTILE_TIMEOUT` | `cloud-conf-yeyamo/auth-service.properties:73-77` |

`env.ts` exige désormais **les deux** variables mobiles dès que Turnstile est
activé, en `production` comme en `preview`, avec contrôle de forme sur
l'adresse (`https://` + hôte).

> **Un risque de configuration à vérifier avant d'activer Turnstile.**
> `TURNSTILE_EXPECTED_HOSTNAME` vaut `yeyamo.com` par défaut, et
> `CloudflareTurnstileVerifier.java:61` refuse tout autre hôte avec
> `TURNSTILE_HOSTNAME_MISMATCH`. Or `TurnstileWidget` rend la page sous
> `baseUrl: 'https://challenges.cloudflare.com/'`. Si Cloudflare rapporte ce
> dernier hôte, **toutes** les vérifications échoueront. Le code
> `TURNSTILE_HOSTNAME_MISMATCH` existe déjà et est traduit, ce qui suggère que
> l'auteur l'avait anticipé. À régler par un essai réel, pas par supposition :
> je n'ai rien modifié.

### Connexion Google : **aucune correction nécessaire**

Le serveur accepte **déjà** la liste. `OAuthTokenVerifier` :

| Ligne | Ce qu'elle fait |
|---|---|
| `:34` | `@Value("${oauth.google.client-ids:}")` — variable **`GOOGLE_CLIENT_IDS`**, au pluriel |
| `:185-197` | découpe sur `,`, construit un `Set`, et **ajoute aussi** l'ancienne `GOOGLE_CLIENT_ID` |
| `:143-145` | `audiences.stream().anyMatch(expectedAudiences::contains)` — **n'importe laquelle** des audiences configurées |
| `:148-149` | quand le jeton porte plusieurs audiences, vérifie en plus que `azp` est l'une d'elles |

Et le test existe : `OAuthTokenVerifierSecurityTests.acceptsGoogleTokensIssuedForConfiguredMobileClients()`
(ligne 27). Rien à corriger, rien à ajouter.

**Procédure utilisateur** — clients OAuth à créer dans Google Cloud Console,
même projet, puis à lister dans `GOOGLE_CLIENT_IDS` séparés par des virgules :

1. **Android** : type *Android*, nom de package `com.yeyamo.mobile`, et **deux**
   empreintes SHA-1 — celle de la clé d'envoi (`eas credentials`) **et** celle
   de la clé de signature de Google Play (Play Console → *Intégrité de
   l'application*). Google Play resigne votre AAB : sans la seconde, la connexion
   Google échouerait pour tous les utilisateurs du Store tout en marchant sur
   votre APK de test.
2. **iOS** : type *iOS*, identifiant de bundle `com.yeyamo.mobile`.
3. **Web** : type *Application Web* — c'est l'audience que le serveur vérifie
   quand le mobile passe par `expo-auth-session`.

### `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG`

**Format exact**, d'après `cash-in.ts:31-50` : un objet JSON dont chaque clé est
un code pays à deux lettres, et chaque valeur un tableau d'**objets**
`{id, label}` — `id` de 2 à 32 caractères `[a-z0-9_-]`, `label` non vide.

**Attention : ce n'est pas la même forme que côté serveur.**
`PAYMENT_CASH_IN_CAPABILITIES` attend un tableau de **chaînes**. La valeur
mobile qui correspond à `{"CM":["mtn","orange"]}` est donc :

```json
{"CM":[{"id":"mtn","label":"MTN Mobile Money"},{"id":"orange","label":"Orange Money"}]}
```

**La consigne de X6 « laissez-la vide » est annulée** : avec un agrégateur
intégré, la laisser vide rend le paiement impossible. Vérifié que l'écran se
déclare bien indisponible si elle est vide **ou illisible** :
`parseCapabilities` rend `{}` sur toute anomalie (`!raw`, JSON invalide, forme
inattendue), `cashInOperatorsForCountry` rend une liste vide, et
`MobileMoneyForm` affiche « Le cash-in n'est pas encore disponible pour ce
pays. » Aucun paiement ne part.

**Opérateurs** : `mtn` et `orange` seulement, comme demandé. `camtel` n'est pas
ouvert.

**Casse** : la chaîne envoyée à l'agrégateur est **en minuscules**, et je l'ai
gardée ainsi. C'est la forme de la table des paramètres que votre prompt cite,
et c'est celle de toute la chaîne : la validation du contrôleur de billets
(`UserTicketController.java:215` — `mtn|orange|moov|…`), la carte de capacités,
et le mobile. Côté serveur la comparaison est insensible à la casse
(`equalsIgnoreCase`, `HrSkillsPayService`), seule la valeur **sortante** compte.
Votre prompt signale que les exemples de la documentation montrent des
majuscules : je n'ai pas pu le vérifier, le PDF n'étant pas là. **C'est le test
en bac à sable qui tranchera** — si l'agrégateur refuse `mtn`, un seul
`toUpperCase` dans `HrSkillsPayClient` suffira.

### Manifeste de confidentialité iOS

Ajouté `NSPrivacyCollectedDataTypePurchaseHistory` (fonctionnement, lié à
l'identité, sans pistage). Vérifié sur la configuration résolue :
`NSPrivacyTracking: false`, 4 API à motif requis, **9** types de données.

Le numéro de paiement est bien couvert par `NSPrivacyCollectedDataTypePhoneNumber`,
déjà déclaré.

### Les données collectées — tableau complet

Pour le formulaire « Sécurité des données » de Google Play et les étiquettes de
confidentialité de l'App Store.

| Donnée | Finalité | Partagée | Obligatoire | Supprimable |
|---|---|---|---|---|
| Adresse e-mail | Identification du compte | Non | Oui | **Oui (X5)** |
| Nom affiché | Profil public | Non | Oui | **Oui (X5)** |
| **Numéro de téléphone** | Vérification, **et exécution du paiement** | **Oui — transmis à HR-Skills Pay** | Non | **Oui (X5)** |
| Photos et vidéos | Publications, stories, contributions | Non | Non | **Oui (X5)** |
| Position précise | Lieux et sorties à proximité | Non | Non | **Oui (X5)** |
| Position approximative | Contenus du pays | Non | Non | **Oui (X5)** |
| Identifiant utilisateur | Rattachement des contenus | Non | Oui | **Oui (X5)** |
| Autres contenus | Commentaires, avis, messages | Non | Non | Anonymisés (X5) |
| **Historique d'achat** | Billets, réservations, œuvres | Non | Non | Factures conservées sans le nom |

**Le numéro de paiement est la seule donnée partagée**, et c'est un partage avec
un **prestataire de traitement** : HR-Skills Pay le reçoit pour débiter le
compte Mobile Money, ce qu'aucun autre chemin ne permet. À déclarer comme tel —
Google Play distingue « partagé » d'un transfert à un sous-traitant, et c'est
cette seconde case qui s'applique.

Deux nuances qui viennent de X5 : les **messages et commentaires** survivent à
la suppression du compte, anonymisés sous « Compte supprimé », parce qu'ils
appartiennent à la conversation des autres ; les **factures, commandes et
certificats d'authenticité** sont conservés sans le nom.

---

## Partie 3 — Paiement, côté serveur

### 3.1 Signature du webhook : **déjà conforme**

Le préfixe `sha256=` **est déjà retiré** —
`HrSkillsPayService.java:219-222`. Et le reste l'était aussi :

| Exigence | État |
|---|---|
| HMAC-SHA256 sur le **corps brut** (`byte[]`) | `:228` |
| Hexadécimal, **les deux casses** | `HexFormat.parseHex` les accepte |
| Comparaison **à temps constant sur les octets** | `MessageDigest.isEqual`, `:232` |
| `X-Hub-Signature`, repli `X-Signature` | `HrSkillsPayWebhookController.java:31-34` — le repli **existait déjà**, conservé |
| Signature absente ou fausse → 401, **sans le corps** | `:36,44` |

**Aucune correction.** Les tests que vous demandez existaient en grande partie :
`shouldRejectWebhookWithInvalidSignature` (mauvaise valeur → 401),
`shouldConfirmPaymentAndPublishSuccessEvent` (`sha256=` + bonne valeur → 200),
`shouldNotDuplicatePublicationOnDuplicateWebhook` (rejeu → 200, un seul
traitement via `payment_webhook_receipts`).

### 3.2 Lecture du statut : **construite**

`HrSkillsPayClient.readStatus(reference)` →
`GET {base}/v1/payments/{reference}`, `Authorization: Bearer KEY_A` +
`X-Transaction-Token`.

**Lecture défensive**, la forme n'étant pas décrite : les champs sont cherchés
dans `data` s'il existe, **sinon à la racine** — comme la réponse d'initiation
documentée `{"success": true, "data": {...}}`. `fee` et `net_amount` (ou
`netAmount`) sont lus s'ils sont là. Un `status` absent ou hors de
`PENDING | SUCCESS | FAILED | HOLD | REFUNDED` donne **`UNKNOWN`**, avec
`ERROR event=PAYMENT_STATUS_UNREADABLE` portant **la référence seule**.

**Ne lève jamais** : une lecture qui échoue ne doit pas interrompre un balayage
ni faire échouer un webhook. Elle rend `UNKNOWN`, et on repassera.

Erreurs documentées :

| Cas | Traitement |
|---|---|
| `401 INVALID_TRANSACTION_TOKEN` / `MISSING_TRANSACTION_TOKEN` | jeton invalidé, **un seul** nouvel essai |
| `429 RATE_LIMIT_EXCEEDED`, `500`, `503`, `504` | `UNKNOWN`, sans insister — la réconciliation repassera |
| `403 KYC_NOT_APPROVED` | `ERROR event=AGGREGATOR_KYC_NOT_APPROVED`, **au plus une fois par heure**, aucun changement d'état |

**Jeton de transaction : déjà conforme, vérifié.**
`SAFETY_BUFFER_SECONDS = 300` — exactement la marge de cinq minutes que vous
demandez ; défaut `expires_in` à **2700** s, le TTL documenté ; cache à double
vérification sous verrou ; et deux tests existants
(`shouldObtainAndCacheTransactionToken`, `shouldRenewTokenBeforeExpiry`).
Ajouté : `invalidateToken()`, pour le renouvellement à la demande sur 401. Le
jeton n'est **jamais** journalisé.

**Délais** : initiation **15 s**, statut **10 s**, jeton **10 s**. Le délai de
*connexion* de 5 s n'est pas posé : il demande un connecteur `WebClient` dédié,
ce qui change le transport de tous les appels du service. À faire séparément,
avec un essai réel.

### 3.3 Le webhook ne décide plus rien

**Le défaut qu'il faut nommer** : l'ancien code lisait `status` et `event` dans
le **corps** du webhook et en déduisait directement l'état. Un corps forgé avec
une signature valide — secret fuité, rejeu modifié — pouvait donc **confirmer un
paiement jamais encaissé**. La signature protège l'intégrité, pas la véracité.

Désormais : seule la **référence** (`data.reference`, sinon `reference`) et le
type d'événement sont extraits ; l'état vient de `readStatus`, appliqué par
`AggregatorStatusApplier`. Les quatre événements documentés ne servent qu'à dire
« regarde ce paiement maintenant » — la réconciliation fait la même chose sans
eux.

`AggregatorStatusApplier` est **le seul endroit** qui change un état, partagé
par le webhook et la réconciliation : une divergence entre les deux chemins
serait un bogue impossible à reproduire.

| Statut relu | Effet |
|---|---|
| `SUCCESS` | montant, devise et référence vérifiés → confirmé, `payment.authorized` publié, `fee`/`net_amount` enregistrés. Discordance → **`MISMATCH`**, aucun événement, `ERROR` nommant les **champs** en écart, jamais les valeurs |
| `FAILED` | échoué, `payment.failed` publié (c'est lui qui rend la place) |
| `HOLD` | **`HOLD`**, **aucun événement**, `ERROR event=PAYMENT_AML_HOLD`. **N'expire jamais** |
| `REFUNDED` | `REFUND_REQUIRED`. Si le paiement était `SUCCESS`, `ERROR event=PAYMENT_REFUNDED_WITH_ISSUED_ITEM` — **aucune annulation automatique en V1** |
| `PENDING` / `UNKNOWN` | rien ne change |

Un champ **absent** de la réponse n'est pas une discordance : la forme n'étant
pas documentée, refuser un paiement parce que l'agrégateur n'a pas renvoyé la
devise aurait été une régression.

**Garde de transition** : depuis `SUCCESS`, `FAILED`, `EXPIRED`, `MISMATCH` ou
`REFUND_REQUIRED`, seul le remboursement passe. Toute autre transition est
refusée et journalisée.

`HOLD` conserve son nom d'origine, déjà écrit en base, et c'est l'état que votre
prompt nomme `PROVIDER_HOLD`.

### 3.4 Réconciliation : un ordonnanceur dédié

**Pourquoi dédié plutôt que de remplacer le bouchon.**
`AdminPaymentService.processQueued` tourne sur `payment_reconciliation_jobs` :
c'est la trace des **campagnes demandées par un administrateur**, avec leur
intervalle et leur compte-rendu. Ce que vous demandez ici est une
**surveillance continue**, sans demande et sans trace à produire. Les deux ne se
recouvrent pas, et mêler les deux rythmes dans la même méthode les aurait rendus
illisibles tous les deux. J'ai donc laissé la file en place et ajouté
`PaymentStatusReconciliation`.

- **Chaque minute**, les paiements `INITIATED` depuis plus de **deux minutes**,
  par lots de **50**.
- **Verrou maison** : `@Lock(PESSIMISTIC_WRITE)` +
  `@QueryHints(jakarta.persistence.lock.timeout = -2)` →
  `FOR UPDATE SKIP LOCKED`. Deux instances balaient en parallèle sans s'attendre.
- `HOLD` **exclu de la requête** : un blocage de conformité peut durer des
  jours, et l'expirer libérerait une place dont l'argent est retenu.
- À **30 minutes** sans réponse définitive → `EXPIRED`, `payment.failed` publié,
  alerte `WARN`.
- Un `SUCCESS` **après** `EXPIRED` → **`REFUND_REQUIRED`**, pas `MISMATCH` : le
  paiement est bon, c'est le service qui ne l'est plus.

**Migration `V7__payment_status_readback.sql`** : `provider_fee`,
`provider_net_amount`, et un index `(status, created_at)` pour le balayage.
`H2`-compatible (`ADD COLUMN IF NOT EXISTS`, pas de `TIMESTAMPTZ`). **Aucune
migration de type pour les nouveaux états** : `payment_attempts.status` est un
`VARCHAR(40)` libre, sans `CHECK` (V5:7).

### 3.5 Préfixes de clés

`AggregatorModeGuard` refuse de démarrer en `live` si `KEY_A` ne commence pas
par `hrsk_pk_live_` ou `KEY_B` par `hrsk_sk_live_`. En `sandbox`, une clé `live`
donne un **avertissement** sans bloquer — une recette peut légitimement viser la
production.

**C'est important précisément parce que les deux environnements partagent la
même URL** : rien dans l'adresse ne trahit l'erreur, et une production avec des
clés de test encaisserait des paiements fictifs tout en délivrant de vrais
billets.

Seul le **résultat** est journalisé : ni la valeur, ni aucune partie de la
valeur, pas même le préfixe constaté. Un test le vérifie explicitement.

### 3.6 Durée de réservation : 10 → **15 minutes**

| Endroit | Avant | Après |
|---|---|---|
| `InventoryService.java:32` | `yeyamo.tickets.hold-ttl-minutes:10` | **15** |
| `TicketInventoryService.java:34` | `HOLD_TTL_MINUTES = 10`, **constante en dur** | **propriété**, même nom, défaut 15 |
| `TicketService.java:39` | `ticket.order.expiry-minutes:15` | déjà conforme |

**10 minutes était exactement le délai de l'opérateur**, sans aucune marge pour
saisir le numéro puis le code secret. Et c'est bien le hold qui contraignait :
`OrderService.java:121` fait hériter la commande de `hold.getExpiresAt()`.

**Le mobile suit automatiquement** : son compte à rebours lit `order.expiresAt`
depuis le serveur (`checkout.tsx:34-35`). Aucune modification mobile nécessaire.

### 3.7 commerce-service : 500 → **401**

`ArtworkCommerceController.java:154` lève désormais
`ResponseStatusException(UNAUTHORIZED, "TOKEN_REFRESH_REQUIRED")`. Le
`GlobalExceptionHandler` existant reconnaît une raison en forme de code et la
place dans `code` — aucun gestionnaire nouveau.

C'était un `IllegalStateException` nu, donc un **500** via le gestionnaire de
dernier recours : le client HTTP du mobile ne rafraîchit que sur **401**, donc la
personne restait bloquée sur l'achat d'une œuvre. Test ajouté
(`staleTokenClaimsAnswer401WithTheRefreshCode`).

### 3.8 ticket-service : `FlywaySchemaValidationTest` **passe**

**Ce n'était pas un défaut des migrations.** `ticket_processed_events` est créée
**une seule fois** (`V2__ticket_reliability.sql:1`). Une base PostgreSQL neuve
démarre donc correctement — vérifié : les trois migrations s'exécutent dans
l'ordre sur un schéma vide et Hibernate valide.

La cause était le **partage de la base H2** :
`jdbc:h2:mem:ticket_service;DB_CLOSE_DELAY=-1` est une base nommée qui survit à
la fermeture de ses connexions, et les autres tests y créent le schéma par
`ddl-auto=create-drop`. Ce test trouvait donc un schéma déjà peuplé.

**Je n'ai pas suivi la correction que vous proposez** (`ddl-auto=none` dans le
profil de test) : elle aurait cassé **tous** les autres tests, qui n'ont que
`create-drop` pour construire leur schéma, Flyway étant désactivé pour eux. J'ai
isolé la base de ce seul test — même effet, rien d'autre de cassé.

**Aucune réparation Flyway nécessaire**, ni locale ni en production.

### 3.9 booking-service : la même fuite, fermée

**booking-service n'avait aucun ordonnanceur d'expiration.** Son modèle :
`activity_slots(capacity, reserved_count, CHECK(reserved_count<=capacity))`, et
`BookingApplicationService.create:206` appelle `slot.reserve(quantité)`. Un
paiement abandonné immobilisait la capacité **jusqu'à la date de l'activité** :
le créneau s'affichait complet sans avoir rien vendu.

`BookingExpiryService`, chaque minute : les réservations `PENDING` avec un
paiement `AUTHORIZATION_PENDING` depuis plus de **15 minutes**
(`yeyamo.bookings.payment-grace-minutes`, même valeur que le hold de billet et
pour la même raison). L'annulation passe par **le chemin existant**
`BookingApplicationService.cancel`, qui prend le verrou pessimiste sur le
créneau, rend la capacité, annule la saga et publie la commande d'annulation
d'autorisation. La clé d'idempotence est dérivée de l'identifiant, donc un
second passage retrouve son reçu et ne rend pas la capacité deux fois.

**Le cas miroir existait déjà** et n'a pas eu à être écrit :
`paymentAuthorized:278-289` traite le paiement qui arrive après une annulation
(`authorizationAfterCancellationWithoutRefund`) sans confirmer la réservation ni
rembourser automatiquement. Le balayage le rend simplement atteignable. J'y ai
ajouté l'alerte que vous nommez, `ERROR event=BOOKING_PAYMENT_WITHOUT_SLOT`
(sans numéro), et un événement `booking.refund_required` vers
`payment.commands` pour la visibilité en administration.

### 3.10 Versements — rien implémenté

Ce que l'étape 0 de X7 avait établi reste vrai : **aucune API de versement n'est
appelée par le code**, et `HrSkillsPayClient` n'en a aucune méthode. La seule
occurrence du mot est `BANK_TRANSFER` dans l'énumération `PaymentMethod` — un
moyen de paiement **entrant**.

D'après ce que votre prompt cite de la documentation, un prompt partenaire devra
appeler :

| Opération | Ce qu'il faut savoir |
|---|---|
| `POST /api/v1/payout/mobile-money` | versement unitaire. **Frais de 1 %** à la charge de l'émetteur |
| `402 WALLET_BALANCE_INSUFFICIENT` | le portefeuille HR-Skills Pay doit être approvisionné **avant** le versement |
| `/api/v1/payroll/*` | versements en masse, pour payer plusieurs partenaires en une fois |

**Et la contrainte qui gouverne tout le calendrier** : les fonds encaissés sont
**bloqués 48 h** avant d'être disponibles. Un partenaire ne peut donc pas être
payé le jour de son événement. C'est ce qui rend `provider_fee` et
`provider_net_amount` utiles dès maintenant : le partenaire percevra le **net**,
et la commission d'encaissement n'apparaît que dans la réponse de statut.

---

## Partie 4 — Mobile

| Fait | Où |
|---|---|
| **Tuiles d'opérateur** : grille 2 colonnes, hauteur 64, rayon 12, fond uni, bordure 1 px → 2 px en couleur principale, icône `check` en coin, `accessibilityRole="radio"` | `MobileMoneyForm.tsx` |
| **Aucun logo** — et aucun logo fourni par l'agrégateur n'est présent dans le dépôt | — |
| **Récapitulatif** avant « Payer » : élément acheté, montant (`15 000 FCFA`), opérateur, numéro `+237 6XX XX XX XX` | `MobileMoneyForm.tsx` |
| **« Payer » désactivé** tant que l'opérateur et le numéro ne sont pas valides | `MobileMoneyForm.tsx` |
| **Message à 60 s** : « Sans validation, l'opération sera annulée automatiquement au bout de 10 minutes. » | `checkout.tsx` |
| **Invalidation ciblée** de `ticketingKeys.mine` seule, puis lien direct vers le billet | `checkout.tsx` |
| **`REFUND_REQUIRED`** : « Paiement reçu, place indisponible », bouton vers l'assistance | `checkout.tsx` |
| Six codes de paiement traduits (X7) + les nouveaux | `errors.ts` |

`FormSelect` n'est plus utilisé par ce formulaire. Le formatage du numéro est
**dépendant du pays** : `6XX XX XX XX` et 9 chiffres au Cameroun, jusqu'à 15
ailleurs — imposer la forme camerounaise aurait cassé la Côte d'Ivoire, que le
déploiement déclare et que `HrSkillsPayIntegrationTest` exerce.

### Ce que je n'ai pas pu livrer : l'état `PROVIDER_HOLD` à l'écran

Un `HOLD` **ne publie aucun événement**, par conception — ni succès ni échec,
puisque l'un délivrerait un billet non payé et l'autre libérerait une place dont
l'argent est bloqué. Or ticket-service n'apprend l'état d'un paiement **que**
par `payment.events`. Le mobile ne peut donc pas savoir qu'un paiement est en
blocage de conformité.

L'afficher demanderait un **troisième** type d'événement, non terminal, que
ticket-service propagerait sans rien changer à la commande. C'est une décision
de conception qui vous revient, et je ne l'ai pas prise seul.

**En pratique, l'expérience est déjà correcte** : au bout de trois minutes,
l'écran affiche « Paiement en attente de confirmation » avec « Vérifier à
nouveau » et « Fermer », ce qui est exactement le bon message pour un paiement
retenu. Seul le libellé explicite manque.

---

## Partie 5 — Mise à jour des paquets

Cas A : git suit le mobile, l'état antérieur est identifiable. `package.json` et
`package-lock.json` sauvegardés avant.

**23 paquets mis à jour, tous dans le SDK 58, aucune version majeure :**

| Paquet | Avant | Après | | Paquet | Avant | Après |
|---|---|---|---|---|---|---|
| expo | ^58.0.19 | ~58.0.26 | | expo-linking | ~58.0.14 | ~58.0.17 |
| expo-apple-authentication | ~58.0.2 | ~58.0.3 | | expo-location | ~58.0.19 | ~58.0.22 |
| expo-auth-session | ~58.0.14 | ~58.0.19 | | expo-notifications | ~58.1.6 | ~58.1.9 |
| expo-camera | ~58.0.12 | ~58.0.14 | | expo-router | ~58.0.26 | ~58.0.32 |
| expo-crypto | ~58.0.7 | ~58.0.8 | | expo-secure-store | ~58.0.2 | ~58.0.3 |
| expo-dev-client | ~58.0.15 | ~58.0.21 | | expo-splash-screen | ~58.0.11 | ~58.0.14 |
| expo-gl | ~58.0.3 | ~58.0.4 | | expo-status-bar | ~58.0.4 | ~58.0.5 |
| expo-haptics | ~58.0.7 | ~58.0.8 | | expo-video | ~58.0.12 | ~58.0.14 |
| expo-image | ~58.0.17 | ~58.0.18 | | expo-web-browser | ~58.0.6 | ~58.1.0 |
| expo-image-manipulator | ~58.0.15 | ~58.0.16 | | react-native | 0.88.0 | **0.88.1** |
| expo-linear-gradient | ~58.0.3 | ~58.0.4 | | react-native-safe-area-context | ~5.10.1 | ~5.11.1 |
| | | | | react-native-screens | ~4.30.0 | ~4.30.1 |

> `npx expo install --fix` a rendu un code non nul **tout en ayant fait le
> travail** : son dernier pas met à jour `expo` lui-même. Le second passage
> répond « Dependencies are up to date ».

**`npx expo-doctor` : 20/20, aucun problème.** C'est le résultat que X6 ne
pouvait pas atteindre — il échouait sur deux contrôles au départ, puis sur un
seul après ma correction de configuration.

Et les 17 erreurs `tsc` restent **exactement** les 17 préexistantes : la mise à
jour de `react-native` à 0.88.1 n'a pas corrigé les types qui les causent
(`ViewToken`, `_TextInputInstance`, `ListEmptyComponent`, `initialRouteName`).
Aucune restauration n'a été nécessaire.

---

## Vérifications

| Contrôle | Résultat |
|---|---|
| `mvn -q test` **payment-service** | **92 tests, 0 échec** |
| `mvn -q test` **ticket-service** | **30 tests, 0 échec** (l'échec Flyway est fermé) |
| `mvn -q test` **booking-service** | 47 tests, **1 erreur préexistante** |
| `mvn -q test` **commerce-service** | **25 tests, 0 échec** |
| auth-service | **non touché** : aucune correction nécessaire (audience Google) |
| `npx tsc --noEmit` | **17 erreurs, les 17 préexistantes** |
| ESLint sur les **72** fichiers mobiles modifiés | **0 erreur, 0 avertissement** |
| `npx expo-doctor` | **20/20** |

### L'erreur préexistante de booking-service

`PlaceActivityIntegrationTest.listActivitiesByPlaceReturnsPaginatedResults` :
`NullPointerException`, parce qu'un dépôt simulé rend `null` pour
`findBookableByPlaceIdAfter` (`BookingApplicationService.java:181`).

**Préexistante, vérifiée par `git stash`** : je l'ai reproduite en mettant mes
modifications de côté. Elle ne touche aucun code que j'ai écrit. Je ne l'ai pas
corrigée — le test simule un dépôt sans programmer cette réponse, et décider si
c'est le test ou la méthode qui doit changer vous revient.

### Les tests ajoutés dans cette clôture

| Classe | Tests | Ce qu'elle fixe |
|---|---|---|
| `ReadStatusTest` | **14** | forme `data`/racine, 5 états, casse, `UNKNOWN`, 401 avec un seul réessai, 429/5xx, KYC |
| `AggregatorStatusApplierTest` | **16** | `MISMATCH`, expiration à 30 min, `HOLD` qui n'expire jamais, succès tardif, remboursement, transitions refusées |
| `AggregatorModeGuardTest` | **11** (+4) | clés de test en `live`, clés `live` en bac à sable, aucune valeur journalisée |
| `BookingExpiryServiceTest` | **6** | balayage, idempotence, délai configurable, une ligne en défaut n'arrête pas les autres |
| `GlobalExceptionHandlerTests` | **+1** | `TOKEN_REFRESH_REQUIRED` en 401 |

---

## Les commandes à lancer (PowerShell)

```powershell
cd E:\Daryl\yeyamo-api

# 1. Tout arrêter.
docker compose stop

# 2. Construire les services touchés, un par un (mémoire limitée).
#    api-gateway n'a PAS changé dans cette clôture : inutile de le reconstruire
#    s'il l'a déjà été après X5.
foreach ($s in @('payment-service','ticket-service','booking-service','commerce-service')) {
  Write-Host "== $s" -ForegroundColor Cyan
  docker compose build $s
  if (-not $?) { Write-Host "ECHEC $s" -ForegroundColor Red; break }
}

# 3. Redémarrage par paliers. Le config-server d'abord :
#    cloud-conf-yeyamo/payment-service.properties a changé.
docker compose up -d config-server registry-service
Start-Sleep -Seconds 45
docker compose up -d api-gateway auth-service
Start-Sleep -Seconds 30
docker compose up -d payment-service ticket-service booking-service commerce-service

# 4. Flyway : la V7 de payment-service doit passer.
docker compose logs --tail 60 payment-service | Select-String -Pattern 'Flyway|Migrating|ERROR'
foreach ($s in @('ticket-service','booking-service','commerce-service')) {
  docker compose logs --tail 40 $s | Select-String -Pattern 'Flyway|Migrating|ERROR'
}

# 5. La garde du mode doit parler au démarrage.
docker compose logs payment-service | Select-String -Pattern 'PAYMENT_AGGREGATOR_MODE'

# 6. Le nouvel ordonnanceur de réconciliation, au bout d'une minute.
docker compose logs --tail 40 payment-service | Select-String -Pattern 'PAYMENT_RECONCILIATION'
```

**Aucune réparation Flyway n'est nécessaire** (voir 3.8).

---

## Variables Dokploy

### payment-service

| Variable | Rôle | Forme attendue |
|---|---|---|
| `PAYMENT_PROVIDER_NAME` | fournisseur actif | `hr-skills-pay` |
| `PAYMENT_AGGREGATOR_MODE` | bac à sable ou production | **`live`** en production ; absent = `sandbox` |
| `PAYMENT_AGGREGATOR_BASE_URL` | racine de l'API | **`https://api.hrskills-pay.com`** |
| `PAYMENT_AGGREGATOR_KEY_A` | clé publique, en `Authorization` | secret — doit commencer par **`hrsk_pk_live_`** |
| `PAYMENT_AGGREGATOR_KEY_B` | secret du jeton de transaction | secret — doit commencer par **`hrsk_sk_live_`** |
| `PAYMENT_AGGREGATOR_WEBHOOK_SECRET` | clé HMAC-SHA256 du webhook | secret |
| `PAYMENT_CASH_IN_CAPABILITIES` | couples pays/opérateur ouverts | `{"CM":["mtn","orange"]}` |
| `PAYMENT_WEBHOOK_TOLERANCE_SECONDS` | fenêtre d'acceptation | `300` |
| `PAYMENT_RECONCILIATION_DELAY_MS` | cadence des campagnes administrateur | `30000` |
| `PAYMENT_WEBHOOK_PUBLIC_URL` | **lue par aucun code** — pour mémoire seulement | `https://api.yeyamo.com/api/webhook/payment` |

> En `live` sans clé, ou avec une clé de test, **payment-service refusera de
> démarrer**. C'est voulu.

### auth-service

| Variable | Rôle | Forme attendue |
|---|---|---|
| `GOOGLE_CLIENT_IDS` | **les trois** audiences, séparées par des virgules | `<web>,<ios>,<android>` |
| `TURNSTILE_ENABLED` | interrupteur serveur | `true` seulement si les variables mobiles le sont aussi |
| `TURNSTILE_SECRET_KEY` | secret de vérification | secret |
| `TURNSTILE_EXPECTED_HOSTNAME` | hôte attendu du challenge | **à valider par un essai réel** (voir l'avertissement, Partie 2) |

### Variables EAS

Aux neuf de X6 s'ajoutent, dans **les deux** environnements :

```powershell
eas env:create --environment production --name EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL --visibility plaintext
eas env:create --environment preview    --name EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL --visibility plaintext
```

Valeur : `https://yeyamo.com/turnstile`. Et
`EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` ne doit **plus** être vide :

```json
{"CM":[{"id":"mtn","label":"MTN Mobile Money"},{"id":"orange","label":"Orange Money"}]}
```

---

## Tests en bac à sable

Avec les clés de test dans le `.env` local et `PAYMENT_AGGREGATOR_MODE=sandbox`.
La règle du bac à sable : **montant pair → `SUCCESS`, impair → `FAILED`**.

### Préparer

1. Un événement **privé**, non publié.
2. **Deux** types de billet : **100 FCFA** (succès) et **101 FCFA** (échec).
3. `PAYMENT_CASH_IN_CAPABILITIES={"CM":["mtn","orange"]}` et la valeur mobile
   correspondante.

### Les sept scénarios sur iPhone

1. **Billet à 100 FCFA.** Les deux tuiles d'opérateur s'affichent, le numéro se
   formate en `6XX XX XX XX`, le récapitulatif montre « 100 FCFA », l'opérateur
   et le numéro complet. Après « Payer » : l'attente, puis — sans rechargement
   complet — le billet dans « Mes billets », accessible par le bouton direct.
2. **Billet à 101 FCFA.** Échec, message **en français**, « Réessayer » génère
   une **nouvelle** clé d'idempotence (une nouvelle réservation de place, donc
   un nouvel identifiant de commande).
3. **Arrière-plan pendant l'attente.** Quitter l'application, revenir : le
   statut est à jour **immédiatement**, sans attendre le tour de 3 s.
4. **Double appui sur « Payer ».** Un seul paiement. Vérification :

   ```sql
   -- base yeyamo_ticket
   SELECT id, status, payment_status, created_at FROM ticket_orders
     WHERE event_id = :event ORDER BY created_at DESC LIMIT 5;
   -- base yeyamo_payment : une seule tentative par commande
   SELECT reference, source_id, status, idempotency_key, created_at
     FROM payment_attempts ORDER BY created_at DESC LIMIT 5;
   ```

   Deux lignes `payment_attempts` pour la même `source_id` seraient le défaut.
5. **Sans webhook.** En local, l'agrégateur **ne peut pas joindre votre
   machine** : son appel n'arrivera jamais. C'est précisément ce qui rend ce
   scénario utile — il prouve que la réconciliation suffit. Payer, ne rien
   faire, et attendre : au bout de **trois minutes au plus** (grâce de deux
   minutes + un passage à la minute), le paiement doit passer à `SUCCESS` et le
   billet apparaître. À suivre dans les journaux :

   ```powershell
   docker compose logs -f payment-service | Select-String -Pattern 'PAYMENT_RECONCILIATION|PAYMENT_CONFIRMED'
   ```
6. **« Supprimer mon compte »** (X5) est en couleur de danger, apparence
   inchangée — la couleur vient désormais du thème, et `#B91C1C` en clair est la
   même valeur qu'avant. En thème sombre, elle est **volontairement plus
   claire**.
7. **Aucun accès au mode démonstration** en `preview` :

   ```powershell
   cd E:\Daryl\yeyamo-api\yeyamo-mobile-expo58
   $env:EXPO_PUBLIC_APP_ENV = 'preview'
   npx expo start --clear
   ```

   Les deux boutons de démonstration doivent avoir **disparu** de l'écran de
   connexion. Attention : en `preview`, `env.ts` exige les URL de production et
   la clé Maps Android — le démarrage échouera si elles manquent, ce qui est
   aussi une vérification utile. Pensez à remettre
   `$env:EXPO_PUBLIC_APP_ENV = 'development'` ensuite.

---

## Le diff

**160 fichiers modifiés** (+4 253 / −1 336) et **90 nouveaux**, cumulés depuis
X5. Pour cette clôture seule :

**Créés** — `AggregatorPaymentStatus.java`, `AggregatorStatusApplier.java`,
`PaymentEventPublisher.java`, `PaymentStatusReconciliation.java`,
`V7__payment_status_readback.sql`, `ReadStatusTest.java`,
`AggregatorStatusApplierTest.java` (payment-service) ;
`BookingExpiryService.java`, `BookingExpiryServiceTest.java`
(booking-service).

**Modifiés** — payment-service : `HrSkillsPayClient`, `HrSkillsPayService`,
`HrSkillsPayTokenManager`, `HrSkillsPayProperties`, `AggregatorModeGuard`,
`PaymentAttemptStatus`, `PaymentAttemptEntity`, `PaymentAttemptRepository`,
`HrSkillsPayIntegrationTest`, `AggregatorModeGuardTest` ;
ticket-service : `InventoryService`, `TicketInventoryService`,
`FlywaySchemaValidationTest` ;
booking-service : `BookingApplicationService`, `BookingRepository` ;
commerce-service : `ArtworkCommerceController`, `GlobalExceptionHandlerTests` ;
configuration : `cloud-conf-yeyamo/payment-service.properties`, `.gitignore` ;
mobile : `env.ts`, `theme.ts`, `app.config.ts`, `package.json`,
`package-lock.json`, `auth.service.ts`, `login.tsx`, `security.tsx`,
`delete-account.tsx`, `checkout.tsx`, `MobileMoneyForm.tsx`, `useTicketing.ts`,
plus **33 fichiers** au titre du passage de `#EF4444` au jeton.

**Renommé** — `yeyamo-mobile-expo58/.git` → `.git.worktree-casse`.
**Retiré du suivi** — `yeyamo-mobile-expo58/.env.production.example` (conservé
sur le disque).
