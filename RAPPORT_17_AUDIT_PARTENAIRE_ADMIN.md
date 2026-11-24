# RAPPORT 17 — Audit du parcours partenaire et de la console `yeyamo-admin`

Lecture seule. Aucun fichier modifié hors de ce rapport et de son annexe.
Aucun `npm install`, aucun `git commit`, aucune image construite, aucun service
lancé. Aucun `.env` ouvert.

---

## Résumé

La console est **techniquement saine** : Next.js 15 / React 19, `tsc` à **0
erreur**, ESLint à **0 erreur** (14 avertissements), aucune donnée factice,
aucun emoji, Lucide partout, en-têtes de sécurité posés. Côté administrateur
elle est **largement raccordée** (71 % des fonctions V1) : file des dossiers,
décision qui publie bien `partner.approved`, paiements, remboursement manuel,
modération, utilisateurs, tableau de bord. Côté **partenaire elle est un
squelette** : 4 pages sur 127, 40 % des fonctions V1, et **rien pour vendre**.

Le serveur, lui, est prêt à **90 %** : dépôt de pièces, soumission, décision par
Kafka, attribution du rôle `PARTNER` sur `partner.approved`, isolation par le
JWT. Trois constats de RAPPORT_16 sont **périmés** et je les corrige plus bas.

**Les cinq risques les plus graves**

1. **Un administrateur ne peut pas ouvrir une pièce d'identité** avant
   d'approuver. La route existe, la console ne l'appelle pas. Approuver à
   l'aveugle ou ne pas approuver : il n'y a pas de troisième choix.
2. **Aucune surface ne permet de déposer une pièce KYC.** Ni console, ni mobile.
   Or `POST /partners/me/submit` les exige : **aucun partenaire ne peut être
   approuvé aujourd'hui**.
3. **Un partenaire ne peut créer aucune offre depuis la console** — ni
   événement, ni billet, ni activité, ni lieu.
4. **Le rôle `PARTNER` n'est jamais révoqué.** Un partenaire suspendu ou rejeté
   après approbation continue de vendre.
5. **`APPROVED` n'est vérifié que dans place-service.** event-service,
   ticket-service, booking-service et catalog-service se contentent du rôle.

**Répartition recommandée** : la console porte **tout le parcours
administrateur** et **tout le dossier partenaire** (candidature, pièces,
statut) ainsi que la **création des offres**, qui demande un clavier et un grand
écran. Le mobile garde ce qui se fait debout : le **contrôle des billets par
QR** et la consultation rapide des ventes. Cette ligne est déjà celle du code —
il n'y a qu'à la compléter.

---

## Pourcentages de raccordement

**Méthode**, identique à RAPPORT_16 pour rester comparable : chaque fonction de
la liste V1 vaut **1** si elle est raccordée de bout en bout, **0,5** si elle est
partielle (l'écran existe et appelle le serveur, mais une étape manque), **0**
si elle est absente, morte ou factice. Le pourcentage est la somme divisée par
le nombre de fonctions.

| Surface | Score | Base |
|---|---|---|
| **Console administrateur** | **71 %** | 5,0 / 7 fonctions |
| **Console partenaire** | **40 %** | 4,0 / 10 fonctions |
| *(console partenaire hors QR, qui appartient au mobile)* | *44 %* | *4,0 / 9* |
| **Mobile partenaire** | **≈ 50 %** | mise à jour de RAPPORT_16 (44 %), voir §5 |
| **Serveur partenaire** | **90 %** | 9,0 / 10 fonctions |

L'écart entre **90 %** côté serveur et **40 %** côté console partenaire est le
cœur de ce rapport : presque tout est déjà construit, et personne ne peut s'en
servir.

> **Le mobile n'a pas été réaudité**, conformément à la consigne. J'ai vérifié
> seulement les quatre constats de RAPPORT_16 qui pouvaient avoir bougé (§5).

---

## 1. Identité de la console

### Pile technique

| Élément | Valeur | Où |
|---|---|---|
| Framework | **Next.js `^15.4.0`**, App Router | `package.json` |
| Vue | React `^19.1.0` | `package.json` |
| Routage | App Router, `typedRoutes: true` | `next.config.ts` |
| État serveur | **TanStack React Query `^5.84.1`** | `package.json` |
| Client HTTP | `fetch` natif, encapsulé | `lib/api/client.ts`, `lib/user-auth/client.ts` |
| Validation | **Zod `^4.0.17`** | ex. `features/partner-portal/mapper.ts:5` |
| Icônes | **`lucide-react` `^1.27.0`**, dans 45 fichiers | — |
| Style | Tailwind (PostCSS) + CSS maison à jetons | `styles/tokens.css` |
| Graphiques | `recharts ^3.1.0` | — |
| Cartes | `mapbox-gl ^3.27.0` | — |
| Animation | `framer-motion ^12.42.2` | — |
| Tests | **`vitest`**, scripts `test`, `test:watch`, `test:coverage` | `package.json` |

**12 dépendances de production seulement** — c'est remarquablement sobre pour
127 pages.

### Structure

```
app/          127 pages, 63 routes API Next, 5 layouts
  (auth)/         connexion administrateur
  (dashboard)/    95 pages d'administration
  (public)/       10 pages publiques (feed, lieux, œuvres, artisans)
  (user)/         explorateur et partenaire — dont 4 pages partenaire
  (user-auth)/    inscription et connexion explorateur
  api/            63 routes : 3 d'authentification admin, 1 proxy fourre-tout,
                  37 routes utilisateur, 20 routes publiques, 1 santé
features/     30 modules, chacun avec api/, components/, types/
lib/          api/, server/, user-auth/, public/, query/, forms/
middleware.ts  redirection de /admin/* vers la connexion
```

### Configuration

| Variable | Lue où | Remarque |
|---|---|---|
| `API_BASE_URL`, `API_URL` | `lib/server/backend.ts:11-12` | **serveur seulement** — correct |
| `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_API_BASE_URL` | `lib/server/backend.ts:13-14` | repli ; l'URL finit dans le paquet navigateur. Une URL d'API n'est pas un secret. |
| `NEXT_PUBLIC_MAPBOX_ACCESS_TOKEN` | 4 usages | **exposée au navigateur, et c'est normal** pour un jeton Mapbox public (`pk.*`) — **à condition qu'il soit restreint par domaine** dans la console Mapbox. À vérifier : sans restriction, il est utilisable par n'importe qui et **vous est facturé**. |
| `NEXT_PUBLIC_TURNSTILE_SITE_KEY` | **nulle part** | déclarée dans `.env.example`, lue par aucun code — variable morte |
| `USER_REFRESH_COOKIE_MAX_AGE` | `lib/user-auth/cookies.ts` | serveur seulement |
| `NODE_ENV` | `lib/server/backend.ts:21` | pilote `secure` sur les cookies |

**Aucun secret en dur.** J'ai cherché toute chaîne de 16 caractères ou plus
affectée à une variable nommée `secret`, `password`, `api_key`, `token` ou
`bearer` dans `app`, `lib`, `features` et `components` : **aucune occurrence**.

### Construction et hébergement

- `Dockerfile` en **trois étapes** (`deps`, `builder`, `runner`),
  `node:22-alpine`, utilisateur **non privilégié** créé (`Dockerfile:39`),
  `output: "standalone"`, port 3000.
- `docker-compose.production.yml` propre à la console : réseau **Dokploy**,
  sonde de santé sur `/api/health`, `restart: unless-stopped`.
- Domaine prévu : **`admin.yeyamo.com`**, API `https://api.yeyamo.com`
  (`docker-compose.production.yml:7-8,14-16`).
- **Absente du `docker-compose.yml` principal** : elle se déploie seule, par
  Dokploy. C'est cohérent.

> **Un manque à corriger avant le déploiement** :
> `NEXT_PUBLIC_MAPBOX_ACCESS_TOKEN` n'est **ni un argument de build, ni une
> variable** du compose de production. Les cartes seront vides, sauf si Dokploy
> l'injecte par ailleurs. C'est une variable `NEXT_PUBLIC_*`, donc elle doit
> être présente **au moment du `npm run build`**, pas seulement à l'exécution.

### État de compilation

`node_modules` est présent, les deux contrôles ont donc pu être lancés :

| Contrôle | Résultat |
|---|---|
| `npx tsc --noEmit` | **0 erreur** |
| `npx eslint .` | **0 erreur, 14 avertissements** |

Les 14 avertissements : 6 `<img>` au lieu de `next/image`, 5 dépendances de
`useEffect` manquantes, 3 variables inutilisées. Rien de bloquant.

---

## 2. Authentification et séparation des rôles

### Deux familles de cookies, étanches

| | Administrateur | Explorateur / partenaire |
|---|---|---|
| Accès | `yeyamo_admin_access` | `yeyamo_user_access` |
| Rafraîchissement | `yeyamo_admin_refresh` | `yeyamo_user_refresh` |
| Identité | `yeyamo_admin_user` (JSON) | — |
| CSRF | **aucun** | `yeyamo_user_csrf` |
| Déclarés | `lib/server/backend.ts:5-7` | `lib/user-auth/cookies.ts:4-6` |

Tous `httpOnly`, `secure` en production seulement
(`lib/server/backend.ts:21`), `sameSite: lax` pour l'accès et **`strict` pour le
rafraîchissement**. Le jeton n'est **jamais** dans `localStorage` — c'est le bon
choix, et il élimine le vol par injection de script.

### Où l'autorisation est réellement appliquée

**Trois couches, et c'est la troisième qui compte.**

1. **Le middleware** (`middleware.ts:10`) ne vérifie que la **présence** d'un
   cookie : ni signature, ni rôle. Il ne fait que rediriger vers la connexion.
   C'est une commodité d'affichage, pas une sécurité.
2. **La connexion administrateur** (`app/api/auth/login/route.ts:19-21`) refuse
   avec `ADMIN_ACCESS_REQUIRED` **avant de poser les cookies** si le compte n'a
   aucun rôle de `privilegedRoles` = `SUPER_ADMIN, ADMIN, MODERATOR, EDITOR,
   SUPPORT, COMMERCIAL` (`lib/server/backend.ts:18`). **`PARTNER` n'en fait pas
   partie.**
3. **Les services**, par `@PreAuthorize`. C'est la seule autorisation qui
   compte, et elle est au bon endroit.

**Un partenaire qui tape `/admin/payments`** : il n'a pas de cookie
`yeyamo_admin_access` — la connexion le lui a refusé — donc le middleware le
**redirige vers `/admin/login`**. S'il s'y connecte, il reçoit un **403
`ADMIN_ACCESS_REQUIRED`** et aucun cookie. **Aucun appel API ne part.**

**Le proxy fourre-tout** (`app/api/backend/[...path]/route.ts`) exige un jeton
(ligne 9) et applique une **liste blanche de 24 préfixes** (ligne 5). Il ne
filtre pas par rôle, et c'est correct : il transporte, les services décident.

> **Une asymétrie à noter** : la liste blanche ne contient pas
> `api/v1/partners`. L'administration des partenaires passe par
> `api/v1/admin/partners`, qui est couvert par `api/v1/admin/` — donc rien n'est
> cassé. Mais si quelqu'un ajoute un appel console vers `/api/v1/partners/...`,
> il recevra `PROXY_PATH_FORBIDDEN` sans comprendre pourquoi.

**Le côté utilisateur n'a pas de proxy fourre-tout** : chacune des 37 routes
`/api/user/*` écrit son chemin amont **en dur** et appelle `userBackendFetch`,
qui refuse tout chemin hors `/api/v1/` (`lib/user-auth/backend.ts:8`). C'est
une meilleure conception que le côté administrateur, et elle rend toute liste
blanche inutile.

### Ce que chacun peut faire

| Profil | Console administrateur | Portail partenaire | Reste |
|---|---|---|---|
| Explorateur sans rôle | **rien** (403 à la connexion) | il peut **candidater** : créer un profil partenaire et le soumettre | feed, lieux, billets, réservations |
| Partenaire `SUBMITTED` / `UNDER_REVIEW` | rien | lecture seule : `canEdit` est faux, le dossier est figé | idem explorateur |
| Partenaire `NEEDS_INFO` / `REQUIRES_CHANGES` | rien | il peut **corriger et resoumettre** | idem |
| Partenaire `APPROVED` | rien | profil, réservations, œuvres, messagerie | **vend depuis le mobile** |
| `SUPPORT`, `COMMERCIAL` | entre, mais chaque service filtre | — | — |
| `ADMIN`, `SUPER_ADMIN` | tout | — | — |

### Sécurité web

| Point | État |
|---|---|
| Jeton hors `localStorage` | **oui** — cookies `httpOnly` |
| CSRF côté utilisateur | **oui** — `yeyamo_user_csrf` + en-tête `X-CSRF-Token` |
| CSRF côté administrateur | **non** — repose sur `sameSite: lax`, qui bloque bien les `POST` inter-sites. Acceptable, mais l'asymétrie n'est pas documentée. |
| `X-Frame-Options: DENY` | **oui** — `next.config.ts` |
| `X-Content-Type-Options: nosniff` | **oui** |
| `Referrer-Policy` | **oui** — `strict-origin-when-cross-origin` |
| `Permissions-Policy` | **oui** — caméra et micro coupés |
| **CSP** | **absente** — le seul en-tête qui manque |
| Injection de HTML | **aucun `dangerouslySetInnerHTML`**, vérifié sur les quatre dossiers |
| Journalisation navigateur | **aucun `console.*`** dans `app`, `features`, `components` ni `lib` |
| Secrets exposés | aucun (voir §1) |

---

## 3. Inventaire des écrans

**127 pages.** Pour ne pas noyer l'essentiel, voici la synthèse par zone, puis
le détail des écrans qui posent problème.

| Zone | Pages | État d'ensemble |
|---|---|---|
| `(dashboard)/admin` | **95** | 72 pages réelles raccordées, 2 écrans d'attente, le reste avec paramètre |
| `(public)` | 10 | `RACCORDÉ` — 20 routes `/api/public/*` |
| `(user)` | 11 | `RACCORDÉ` — 37 routes `/api/user/*` |
| `(user)/partner` | **4** | **le point faible**, détaillé ci-dessous |
| `(user-auth)` | 5 | `RACCORDÉ` |
| racine | 4 | pages éditoriales |

### Les 4 pages du partenaire

| Route | Fonction | Appels | État |
|---|---|---|---|
| `/partner` | accueil : 4 tuiles | `GET /api/v1/partners/me` | **RACCORDÉ** |
| `/partner/profile` | candidature, statut, motif de refus, resoumission | `POST`/`PUT /api/v1/partners`, `POST /partners/me/submit` | **PARTIEL** — tout est là **sauf le dépôt des pièces**, sans lequel la soumission échoue |
| `/partner/bookings` | réservations de ses activités | `GET /api/v1/bookings/partner/me` | **RACCORDÉ** |
| `/partner/artworks` | catalogue privé | `GET /api/v1/artworks/partner/me` | **RACCORDÉ**, lecture seule |

Le portail **documente lui-même ses manques**, ce qui est à mettre à son
crédit :

> « Les revenus, commandes et statistiques ne sont pas affichés faute de source
> Partner fiable et isolée. »
> — `features/partner-portal/components/partner-portal.tsx:22`

> « La soumission nécessite les documents KYC exigés par le Backend. »
> — `features/partner-portal/components/partner-portal.tsx:27`

### Les écrans morts ou trompeurs côté administrateur

| Route | État | Détail |
|---|---|---|
| `/admin/payments/anomalies` | **MORT** | affiche « API d'anomalies absente. Aucune donnée fictive n'est affichée. » (`features/finance/components/payments.tsx:6`). **Or l'API existe** : `GET /api/v1/payments/admin/anomalies`, `AdminPaymentController` |
| `/admin/payments` | **RACCORDÉ, mais son texte ment** | l'en-tête dit « GET /payments/admin n'existe pas dans payment-service » alors que l'appel part et que la route existe (`financeApi.payments`, `features/finance/api/finance-api.ts:7`) |
| `/admin/places-events` | **écran d'attente** | aucune page dédiée : le fourre-tout `[...slug]` rend `ModulePage`, un bandeau décoratif sans appel |
| `/admin/reports` | **écran d'attente** | idem |

**Aucune donnée factice dans toute la console** : zéro occurrence de `mock`,
`fake`, `dummy` ou équivalent dans `features` et `app`. Quand une source
manque, la console affiche un état vide honnête. C'est une qualité rare, et elle
mérite d'être préservée.

---

## 4. Inventaire des appels API

Annexe : **`RAPPORT_17_annexe_appels_api.csv`**, 246 lignes.

**Méthode.** Deux sources complémentaires :
- les appels du navigateur (`apiFetch`, `userAuthFetch`) dans `features`, `lib`
  et `components` ;
- les **63 routes Next** `app/api/**`, avec le chemin amont qu'elles appellent —
  c'est là le contrat réel avec la Gateway pour les surfaces utilisateur,
  partenaire et publique.

Chaque chemin est confronté aux **73 routes de la Gateway**, extraites de
`cloud-conf-yeyamo/api-gateway.properties`, par correspondance du motif le plus
spécifique.

| Mesure | Valeur |
|---|---|
| Lignes | 246 |
| Services atteints | 29 |
| `OK` (vérifié contre le contrôleur Java) | **14** |
| `NON_VERIFIABLE` | 230 |
| `CHEMIN_INCONNU` | **2** |

**Les 14 `OK`** couvrent les appels dont dépend la V1 : les six du partenaire et
les huit du dossier administrateur, chacun avec son contrôleur et sa ligne.

**Les 230 `NON_VERIFIABLE`** : le chemin est bien servi par une route de la
Gateway et par un service identifié, mais je n'ai pas ouvert le contrôleur pour
comparer champ à champ. Les ouvrir tous aurait demandé de lire ~230 contrôleurs ;
j'ai préféré vérifier à fond ce qui porte la V1.

**Les 2 `CHEMIN_INCONNU`** sont des artefacts d'analyse, pas des défauts : des
chemins construits dynamiquement que l'analyse statique ne peut pas résoudre.

> **Limite à connaître.** L'extraction capture **~97 %** des appels : elle
> manque ceux dont le type générique contient des guillemets, comme
> `apiFetch<Omit<PartnerPage, "content">>(...)` à
> `features/partners/api/partners-api.ts:10`. Le chiffre est donc un **plancher**.

### Ce que la comparaison champ à champ a donné

Sur les appels vérifiés, **aucun `CORPS_DIFFERENT`**. Le cas le plus exposé est
la création de partenaire :

| Côté | Champs |
|---|---|
| Serveur, `PartnerRequest` | `legalName`, `tradeName`, `businessType`, `registrationNumber`, `taxId`, `contactEmail`, `contactPhone`, `websiteUrl`, `description`, `primaryCountryCode`, `operatingCountries` |
| Console, `PartnerInput` | **les mêmes onze**, par `Pick<PartnerProfile, …>` (`features/partner-portal/types.ts:7`) |

Et la réponse est validée par Zod contre les **neuf** valeurs réelles de
`PartnerStatus` (`features/partner-portal/mapper.ts:5`). C'est exact.

---

## 5. Couverture fonctionnelle V1

### Partenaire

| # | Fonction | Console | Mobile | Serveur | Écart |
|---|---|---|---|---|---|
| 1 | Inscription et type | **1** | 0,5 | **1** | console : les 11 types sont offerts. Mobile : le formulaire ne propose qu'un sous-ensemble |
| 2 | Infos légales et **pièces** | **0,5** | **0** | **1** | RCCM et NIU saisis en console ; **le dépôt de pièces n'existe sur aucune surface**. `POST /partners/me/documents` attend |
| 3 | Soumission, statut, motif, resoumission | **1** | 0,5 | **1** | console complète. Mobile : `submit` existe, le motif n'est pas affiché |
| 4 | Création d'offres | **0** | 0,5 | **1** | **rien en console**. Mobile : lieux et événements partiels |
| 5 | Suivi des ventes | **0,5** | 0,5 | **1** | console : réservations seules, pas les commandes de billets |
| 6 | Contrôle QR le jour J | **0** | **1** | **1** | **et c'est bien ainsi** : `ticketing.api.ts:216` côté mobile. La console ne lit que les statistiques de scan |
| 7 | Avis reçus | **0** | 0,5 | **1** | absent du portail |
| 8 | Statistiques | **0** | **0** | **1** | **le serveur est ouvert depuis RAPPORT_16** — voir ci-dessous |
| 9 | Revenus (brut, frais, net, dû) | **0** | **0** | **0,5** | `provider_fee` et `provider_net_amount` viennent d'être ajoutés ; aucun agrégat « dû au partenaire » |
| 10 | Profil et paramètres | **1** | 0,5 | **1** | — |
| | **Total** | **4,0 / 10 = 40 %** | **≈ 5 / 10** | **9,0 / 10 = 90 %** | |

### Administrateur

| # | Fonction | Console | Serveur | Écart |
|---|---|---|---|---|
| 1 | File des dossiers, approbation, refus | **0,5** | **1** | liste, détail, historique et décision `PATCH` sont câblés. **Mais la console ne sait pas ouvrir une pièce** : `GET /admin/partners/{id}/kyc/documents/{documentId}` n'est appelé **nulle part**. Le délai de 24 h n'est affiché nulle part |
| 2 | Paiements, alertes, remboursement | **0,5** | **1** | recherche, détail et remboursement câblés. **Page anomalies morte** alors que l'API existe. Aucun filtre `REFUND_REQUIRED` |
| 3 | Versements manuels | **0,5** | **1** | `commerce/admin/ledger` : solde, mouvements, ajustements. Pas de vue « ce qui est dû par partenaire » |
| 4 | Modération | **1** | **1** | signalements, détail, audit, `POST /admin/moderation-actions` |
| 5 | Utilisateurs | **0,5** | **1** | recherche, statut, rôles, révocation de sessions. **`PENDING_DELETION` n'apparaît nulle part** |
| 6 | Masquer un contenu | **1** | **1** | par `moderation-actions` |
| 7 | Tableau de bord | **1** | **1** | `analytics/admin/dashboard` et `kpis` |
| | **Total** | **5,0 / 7 = 71 %** | **7 / 7** | |

### Ce qui a changé depuis RAPPORT_16

**Trois de ses constats sont périmés. Je les corrige :**

1. **« `/api/v1/analytics/**` réservé aux administrateurs (403 pour les
   partenaires) » — faux aujourd'hui.**
   `AnalyticsAccess.canReadPartner` (`analytics-service/…/AnalyticsAccess.java:32-45`)
   autorise un administrateur **ou** un appelant dont le jeton accorde
   `partner:analytics-view` sur ce partenaire, vérifié auprès de
   partner-service. Les routes `/analytics/partners/{partnerId}/dashboard`
   (`:83-84`) et `/partners/{partnerId}/campaigns/{campaignId}` sont donc
   **ouvertes au partenaire pour ses propres données**. Le blocage est levé
   côté serveur ; il ne reste qu'à appeler.

2. **« Aucune soumission » — faux.** Le mobile a
   `POST /partners/me/submit` (`src/features/partner-dashboard/partner.api.ts:65`),
   et la console l'a aussi.

3. **« `VERIFIED` au lieu de `APPROVED` » — partiellement corrigé.** La garde
   utilise bien `APPROVED` (`src/app/(partner)/add-place-step4.tsx:40`), mais
   l'affichage du badge teste encore `VERIFIED`
   (`src/app/(partner-dashboard)/settings.tsx:34`), valeur qui **n'existe pas**
   dans `PartnerStatus`. Le badge ne s'affiche donc jamais.

**Deux constats restent vrais :** aucun dépôt de pièces côté mobile, et le RCCM
n'est jamais collecté — `usePartnerDashboard.ts:22-23` envoie
`registrationNumber: null` et `taxId: null` **en dur**.

---

## 6. Côté serveur

### partner-service

**Modèle.** `PartnerStatus` (`domain/model/PartnerStatus.java`) a **neuf**
valeurs : `DRAFT, SUBMITTED, UNDER_REVIEW, NEEDS_INFO, REQUIRES_CHANGES,
APPROVED, REJECTED, SUSPENDED, DELETED`.

`BusinessType` (`domain/model/BusinessType.java`) en a **onze** :
`INDIVIDUAL, COMPANY, ASSOCIATION, PUBLIC_ORGANIZATION, BUSINESS, ARTISAN,
ARTIST, CULTURAL_ASSOCIATION, MUSEUM, CULTURAL_EXPERT, TOURISM_OPERATOR`.

> Votre décision n°3 nomme `COMPANY`, `BUSINESS` et `TOURISM_OPERATOR` pour le
> RCCM obligatoire. **Huit autres valeurs existent**, dont `ASSOCIATION`,
> `PUBLIC_ORGANIZATION` et `MUSEUM`, qui ont elles aussi un numéro
> d'enregistrement dans la vraie vie. À trancher (question 2 plus bas).

`DocumentType` en a **neuf** : `BUSINESS_REGISTRATION, TAX_CERTIFICATE,
OWNER_IDENTITY, ADDRESS_PROOF, ARTISAN_ASSOCIATION_MEMBERSHIP,
PROOF_OF_WORKSHOP, PORTFOLIO, CERTIFICATION, OTHER`.

**Routes** (`PartnerController`, `/api/v1/partners`) :

| Méthode | Chemin | Ligne |
|---|---|---|
| `POST` | `/` | 45 |
| `GET` | `/me` | 55 |
| `PUT` | `/me` | 60 |
| `GET` | **`/me/documents`** | 68 |
| `POST` | **`/me/documents`** (multipart) | 73 |
| `DELETE` | **`/me/documents/{id}`** | 85 |
| `POST` | `/me/submit` | 92 |
| `GET` | `/{id}` | 98 |

Côté administrateur (`AdminPartnerController`, `/api/v1/admin/partners`) :
`GET /` et `GET /{id}` (SUPPORT, ADMIN, SUPER_ADMIN) ; `GET /{id}/kyc`,
`GET /{id}/validation-history`, **`GET /{partnerId}/kyc/documents/{documentId}`**
(ADMIN, SUPER_ADMIN).

Et `PartnerOnboardingController` : `GET /api/v1/partners/onboarding/requirements?countryCode&partnerType`,
qui dit **quelles pièces sont exigées** pour un couple pays/type. La console ne
l'appelle pas.

**Événements.** La décision n'arrive **pas** par HTTP dans partner-service :
admin-service publie sur `admin.events` depuis
`ValidationService.java:124-129` — `partner.under_review`, `partner.approved`,
`partner.rejected`, `partner.needs_info`, `partner.requires_changes` — et
`PartnerDecisionConsumer` les applique, avec table de reçus idempotents et
historique de validation.

**La route qui déclenche tout** : `PATCH /api/v1/admin/validations/partners/{id}/review`
(`ValidationController.java:55`, ADMIN/SUPER_ADMIN). **La console l'appelle
correctement** (`features/partners/api/partners-api.ts:17`), avec le bon corps.

**Votre décision n°1 est implémentée** : `PartnerApprovedConsumer`
(auth-service, `:38-51`) écoute `partner.approved`, pose `AccountType.PARTNER`
et ajoute le rôle `PARTNER`.

### Le statut `APPROVED` est-il vérifié côté serveur ?

| Service | Contrôle du statut | Garde effective |
|---|---|---|
| **place-service** | **OUI** — `PlaceService.java:143, 200, 271` via `PartnerReadModel.isApproved()` | statut |
| event-service | **ABSENT** | `hasAnyRole("ADMIN","SUPER_ADMIN","PARTNER")` |
| booking-service | **ABSENT** | `hasAnyRole("ADMIN","PARTNER")` |
| catalog-service | **ABSENT** | `hasAnyRole("ADMIN","SUPER_ADMIN","PARTNER")` |
| ticket-service | **ABSENT** | **permission déléguée** — voir ci-dessous |

**Pourquoi ce n'est pas catastrophique aujourd'hui** : le rôle `PARTNER` n'est
accordé **que** sur `partner.approved`. Le rôle est donc un substitut du statut.

**Pourquoi c'est quand même un risque** : **rien ne révoque ce rôle**. J'ai
cherché dans auth-service un consommateur de `partner.rejected` ou de
suspension : il n'y en a aucun. Un partenaire suspendu après approbation
**garde son rôle et continue de vendre**. place-service l'arrêterait ; les
quatre autres non.

### Les données d'un partenaire sont-elles isolées ?

**Oui, partout où j'ai regardé**, et par deux mécanismes différents.

**Par le JWT**, pour les routes `/me` — l'identifiant n'est jamais dans l'URL ni
dans le corps :

| Route | Source de l'identité |
|---|---|
| `GET/PUT /api/v1/partners/me` | `authentication.getName()` (`PartnerController.java:56,61`) |
| `GET /api/v1/bookings/partner/me` | JWT (`BookingController.java:55`) |
| `GET /api/v1/artworks/partner/me` | `jwt.getSubject()` (`ArtworkController.java:10`) |

**Par délégation**, pour les routes qui portent l'identifiant dans l'URL.
`PartnerTicketController` (`/api/v1/partners/{partnerId}/tickets`) appelle
`allow(partnerId, permission, auth)` **dans chacune de ses huit méthodes**
(`PartnerTicketController.java:19`), qui demande à partner-service
`/api/v1/partners/{p}/staff/permissions/{x}` **en transmettant le jeton de
l'appelant**, et lève `SecurityException` si la réponse n'est pas `allowed`.
Idem pour `AnalyticsAccess` et `PartnerOperationsController`.

**Je n'ai trouvé aucune route de partenaire vulnérable.** Je le dis avec cette
réserve : j'ai vérifié les contrôleurs de partner-service, ticket-service,
booking-service, catalog-service et analytics-service, pas les 29 services.

> **Un point de fragilité, non de sécurité** : `allow()` fait un appel HTTP
> **par requête**. Si partner-service tombe, `retrieve()` lève et la requête
> échoue — ce qui est le bon comportement (fermeture par défaut), mais sans
> cache ni repli, une panne de partner-service arrête toute la billetterie
> partenaire.

### `/api/v1/analytics/**` — ce qu'un partenaire peut déjà lire

Rien à ouvrir : **c'est déjà fait**, et bien fait.

| Route | Garde |
|---|---|
| `/analytics/partners/{partnerId}/dashboard` | `@analyticsAccess.canReadPartner` |
| `/analytics/partners/{partnerId}/campaigns/{campaignId}` | idem |
| `/analytics/users/{userId}/engagement` | `canReadUser` |
| `/analytics/admin/dashboard`, `/kpis`, `/event-logs` | `ADMIN, SUPER_ADMIN` — et c'est correct |

Le modèle est le bon : l'identifiant est dans l'URL, mais l'autorisation est
vérifiée auprès de partner-service avec le jeton de l'appelant. **Il ne manque
que l'appel côté interface.**

---

## 7. Charte

| Point | Mesure | Verdict |
|---|---|---|
| Dégradés | **5 occurrences**, toutes en CSS : `admin.css:906, 907, 951, 1144`, `public.css:8` | à retirer |
| Emojis | **0** | conforme |
| Bibliothèque d'icônes | **Lucide uniquement**, 45 fichiers. Aucune autre bibliothèque | conforme |
| Jetons de rayon | `--yy-radius-sm: 10px`, `-md: 16px`, `-lg: 24px` (`styles/tokens.css:8-9`) | **`sm` est à 10 px**, sous le seuil |
| Rayons écrits en dur sous 12 px | **20 déclarations** : 3 px, 4 px, 6 px ×2, 7 px ×2, 8 px ×4, 9 px ×4, 10 px ×6 | à relever |
| Données factices | **0** | conforme |

---

## Répartition recommandée console / mobile

**Le principe** : la console est un poste de travail, le mobile est un outil de
terrain. Un dossier de candidature avec pièces jointes se remplit assis ; un
billet se valide debout, à l'entrée, une main occupée.

| Fonction | Où | Pourquoi |
|---|---|---|
| Candidature, pièces, statut, resoumission | **Console seule** | téléverser une photo de RCCM et relire un motif de refus demandent un écran. Le doublon mobile coûterait cher pour un usage unique par partenaire |
| Création et modification des offres | **Console seule** | décrire un événement, fixer des tarifs, définir des créneaux : clavier et tableaux |
| Suivi des ventes et revenus | **Console d'abord**, mobile en consultation | le détail et l'export se lisent sur grand écran ; le partenaire veut « combien aujourd'hui ? » sur son téléphone |
| **Contrôle des billets par QR** | **Mobile seul** | debout, à l'entrée, hors réseau parfois. Déjà là : `ticketing.api.ts:216` |
| Avis reçus | Les deux, lecture seule | court, se lit partout. Pas de réponse (décision n°6) |
| Statistiques | **Console d'abord** | graphiques. Le serveur est déjà ouvert |
| **Tout l'administrateur** | **Console seule** | un administrateur travaille sur ordinateur |

**Cette ligne est déjà celle du code.** Le QR est sur mobile, l'administration
sur la console. Il n'y a pas d'architecture à changer : il y a des écrans
partenaire à écrire dans la console.

---

## Manques classés

### BLOQUANT — empêche de vendre ou d'approuver

| # | Manque | Où |
|---|---|---|
| B1 | **Aucun dépôt de pièce KYC**, sur aucune surface. `POST /partners/me/submit` les exige : **aucun partenaire ne peut être approuvé** | serveur prêt (`PartnerController.java:73`) |
| B2 | **L'administrateur ne peut pas ouvrir une pièce.** Il voit la liste, pas le document | `GET /admin/partners/{id}/kyc/documents/{documentId}` jamais appelé |
| B3 | **Aucune création d'offre en console** : ni événement, ni type de billet, ni activité, ni créneau, ni lieu | — |
| B4 | **Le rôle `PARTNER` n'est jamais révoqué** : un partenaire suspendu continue de vendre | aucun consommateur de `partner.rejected` dans auth-service |
| B5 | **`APPROVED` non vérifié** dans event, ticket, booking et catalog | voir §6 |

### IMPORTANT — dégradé mais contournable

| # | Manque | Note |
|---|---|---|
| I1 | Statistiques partenaire jamais appelées, alors que le serveur est ouvert | travail d'interface seul |
| I2 | Revenus : ni brut, ni frais, ni net, ni « dû » | `provider_fee` / `provider_net_amount` viennent d'arriver |
| I3 | Page anomalies **morte** alors que l'API existe | correction de quelques lignes |
| I4 | Aucun filtre `REFUND_REQUIRED`, aucune des quatre alertes listée | |
| I5 | `PENDING_DELETION` invisible en console | |
| I6 | Commandes de billets absentes du suivi partenaire | |
| I7 | `onboarding/requirements` jamais appelé : les pièces exigées ne sont pas annoncées | |
| I8 | Avis reçus absents du portail | |
| I9 | `MAPBOX_ACCESS_TOKEN` absent du compose de production — cartes vides | et jeton à restreindre par domaine |
| I10 | Badge mobile testant `VERIFIED`, valeur inexistante | `settings.tsx:34` |
| I11 | RCCM envoyé `null` en dur par le mobile | `usePartnerDashboard.ts:22-23` |

### CONFORT

| # | Manque |
|---|---|
| C1 | CSP absente |
| C2 | 5 dégradés, 20 rayons sous 12 px, jeton `--yy-radius-sm` à 10 px |
| C3 | Deux écrans d'attente (`places-events`, `reports`) |
| C4 | Texte trompeur sur `/admin/payments` |
| C5 | `NEXT_PUBLIC_TURNSTILE_SITE_KEY` déclarée, jamais lue |
| C6 | Pas de CSRF côté administrateur (couvert par `sameSite`) |
| C7 | 14 avertissements ESLint |
| C8 | `api/v1/partners` absent de la liste blanche du proxy |

---

## Plan de travail

**Neuf prompts**, dans l'ordre des dépendances. Les quatre premiers suffisent à
rendre le parcours vendable ; les cinq suivants le rendent tenable.

| # | Chantier | Poids | Dépend de | Contenu |
|---|---|---|---|---|
| **P2** | **Dossier KYC de bout en bout** | **lourd** | — | Console : dépôt, liste et retrait des pièces (`/me/documents`), appel de `onboarding/requirements` pour annoncer les pièces exigées, RCCM conditionnel. Administrateur : **ouverture d'une pièce** (B2), délai de 24 h affiché. Ferme **B1 et B2** |
| **P3** | **Statut du partenaire, partout** | moyen | P2 | Révocation du rôle sur `partner.rejected` et suspension (B4) ; contrôle d'`APPROVED` dans event, ticket, booking et catalog, sur le modèle de place-service (B5) ; correction du badge `VERIFIED` (I10) et du RCCM `null` (I11) côté mobile |
| **P4** | **Créer et publier une offre** — événements et billetterie | **lourd** | P3 | Console : création et modification d'événement, types de billets, publication, désactivation. Ferme la moitié de **B3** |
| **P5** | **Créer et publier une offre** — activités, créneaux, lieux | **lourd** | P3 | Console : activités, `activity_slots`, lieux. Ferme l'autre moitié de **B3** |
| **P6** | **Ventes, revenus et statistiques du partenaire** | moyen | P4, P5 | Commandes de billets et réservations (I6) ; revenus brut / frais / net / dû à partir de `provider_fee` et `provider_net_amount` (I2) ; branchement des statistiques déjà ouvertes (I1) ; avis en lecture seule (I8) |
| **P7** | **Console administrateur : paiements et comptes** | léger | — | Page anomalies ressuscitée (I3), filtre `REFUND_REQUIRED` et les quatre alertes (I4), `PENDING_DELETION` (I5), texte trompeur de `/admin/payments` (C4). *Deux chantiers légers regroupés : mêmes fichiers (`features/finance`, `features/users`)* |
| **P8** | **Versements manuels** | moyen | P6 | Vue « dû par partenaire » à partir du grand livre, enregistrement d'un versement fait hors application, trace. Prépare l'API de versement d'HR-Skills Pay (frais 1 %, fonds bloqués 48 h) |
| **P9** | **Déploiement de la console** | léger | — | `MAPBOX_ACCESS_TOKEN` en argument de build et restriction du jeton (I9), CSP (C1), écrans d'attente (C3), variable morte (C5), liste blanche du proxy (C8) |
| **P10** | **Charte et finition** | léger | P2–P6 | 5 dégradés, 20 rayons sous 12 px, `--yy-radius-sm` à 12 px, 14 avertissements ESLint (C2, C7) |

**Tenir le 2 décembre.** P2, P3, P4 et P5 sont le chemin critique et pèsent
lourd. Si le temps manque, voici ce qui passe en **V1.1**, par ordre de
sacrifice :

1. **P10** — cosmétique, aucun effet sur la vente ;
2. **P8** — les premiers versements peuvent se faire à la main, hors
   application, puisqu'ils sont manuels de toute façon ;
3. **P6 partiellement** — garder les ventes, reporter revenus et statistiques ;
4. **P5** — si vous ouvrez d'abord la billetterie d'événements seule, les
   activités et les lieux peuvent attendre.

**Ce qui ne peut pas attendre** : P2 et P3. Sans eux, aucun partenaire n'existe,
et le 15 décembre il n'y a rien à vendre.

---

## Questions

Seules celles dont la réponse change le plan.

1. **Les huit autres types d'activité.** Votre décision n°3 impose le RCCM à
   `COMPANY`, `BUSINESS` et `TOURISM_OPERATOR`. Mais `ASSOCIATION`,
   `PUBLIC_ORGANIZATION`, `MUSEUM`, `CULTURAL_ASSOCIATION`, `ARTISAN`,
   `ARTIST`, `CULTURAL_EXPERT` et `INDIVIDUAL` existent aussi. **Lesquels
   ouvre-t-on en V1, et lesquels exigent le RCCM ?** Cela change le formulaire
   de P2 et les règles de `onboarding/requirements`.

2. **Un partenaire suspendu : quel effet ?** Perd-il le rôle `PARTNER` — et donc
   l'accès immédiat —, ou garde-t-il la lecture de ses ventes passées en perdant
   seulement le droit de vendre ? Cela change la conception de P3.

3. **La création d'offres en V1 : tout ou une partie ?** P4 et P5 sont les deux
   chantiers les plus lourds. Si un seul tient avant le 2 décembre, lequel —
   **événements avec billetterie**, ou **activités avec créneaux** ? Autrement
   dit : qu'est-ce qui se vend le 15 décembre ?

4. **La console partenaire doit-elle marcher sur téléphone ?** Un partenaire
   qui n'a pas d'ordinateur devra candidater depuis son téléphone, sur le
   navigateur. Si oui, P2 doit soigner l'affichage mobile de la console, ce qui
   l'alourdit — mais évite de reconstruire le dépôt de pièces dans
   l'application.

5. **Le jeton Mapbox est-il restreint ?** Je n'ai pas pu — ni voulu — lire sa
   valeur. S'il n'est pas restreint par domaine dans la console Mapbox, il est
   utilisable par n'importe qui **à vos frais**. C'est une vérification de
   cinq minutes qui conditionne P9.
