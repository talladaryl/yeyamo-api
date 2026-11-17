# RAPPORT 16 — Audit du raccordement API du mobile YeYamo au backend

**Dépôt** : `E:\Daryl\yeyamo-api` (backend Spring Boot, microservices, Gateway Spring Cloud **MVC**)
**Mobile** : `E:\Daryl\yeyamo-api\yeyamo-mobile-expo58` (Expo SDK 58)
**Branche** : `fix/local-stack-bootstrap`
**Date** : 14 novembre 2026
**Échéance produit** : publication App Store / Play Store **fin novembre 2026**
**Nature de l'audit** : statique, lecture seule. Aucun service démarré, aucun `curl`, aucune requête SQL, aucun `git commit`.

---

## Synthèse

### Les pourcentages

Calculés sur l'inventaire complet de `RAPPORT_16_annexe_appels_api.csv` — **340 lignes** : 288 appels HTTP et WebSocket réels du mobile, plus 52 écrans ou actions qui devraient appeler le backend et ne le font pas. Formule du §4 de la méthode : somme des points / nombre de lignes × 100.

| Parcours | Lignes | **Raccordement** | **Conformité stricte** |
|---|---|---|---|
| **Partenaire** | 87 | **44 %** | **38 %** |
| **Explorateur** | 215 | **82 %** | **75 %** |
| **Commun** (authentification, pays, médias) | 38 | **92 %** | **89 %** |
| **ENSEMBLE DU MOBILE** | **340** | **73 %** | **67 %** |

Répartition : **229 `CONFORME`**, 41 `ÉCART_MINEUR`, 10 `ÉCART_BLOQUANT`, 8 `ENDPOINT_ABSENT`, 52 `NON_RACCORDÉ`, **0 `ROUTE_ABSENTE`**, **0 `MOCK`**.

Les deux zéros sont des bonnes nouvelles mesurées : **toutes** les routes de la Gateway nécessaires aux appels du mobile existent, et **tous** les jeux de données fictives sont conditionnés par un mode démo explicite (`sessionMode?.startsWith('demo-')`), donc aucun appel réel n'est court-circuité pour un utilisateur réel.

**Par domaine — les cinq meilleurs** : Explorer 100 %, Interactions 100 %, Médias 100 %, Pays et configuration 97 %, Graphe social 95 %.
**Par domaine — les cinq plus faibles** : Paramètres (suppression de compte) 0 %, Inscription partenaire **7 %**, Tableau de bord partenaire **14 %**, Modération 25 %, Finance partenaire 30 %.

### Les 10 constats majeurs

1. **Le parcours partenaire est structurellement interrompu.** Le mobile sait créer un dossier (`POST /partners`, 201, statut `DRAFT`) mais **aucune interface ne permet de déposer un document KYC ni de soumettre le dossier**. Sans l'événement `partner.approved`, `auth-service` n'accorde jamais le rôle `PARTNER` (`event/PartnerApprovedConsumer.java:45-50`). Tout ce qui suit en dépend.
2. **La suppression de compte n'existe pas de bout en bout.** L'écran `(profile)/delete-account.tsx` est volontairement inerte ; `settingsApi.deleteAccount()` et `authApi.deactivateAccount()` ne sont appelés par aucun composant. C'est une **exigence formelle de l'App Store (5.1.1(v)) et du Play Store** : le seul blocage de publication certain de tout le rapport.
3. **La Gateway réserve `/api/v1/analytics/**` aux rôles d'administration** (`api-gateway/.../SecurityConfig.java:62-63`), la seule exception étant `/api/v1/analytics/artisans/me`. Trois appels du tableau de bord partenaire — statistiques générales, analytique de billetterie, analytique de campagne — reçoivent donc **403**.
4. **Deux variables de build conditionnent le démarrage et l'encaissement, et aucune n'est injectée par `eas.json`.** Sans clé Google Maps, `env.ts:46` lève une exception au chargement du module : **l'application de production ne démarre pas**. Sans `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` — qui n'est documentée nulle part, pas même dans `.env.production.example` — aucun opérateur Mobile Money n'est sélectionnable : **ni billet ni œuvre ne peut être payé**.
5. **Le nom saisi à l'inscription est perdu, pour tous les comptes.** `displayName` est validé par `RegisterRequest` mais jamais affecté à l'entité `User` (`AuthService.java:145-165`) ni émis dans `user.created` (`AuthEventOutbox.java:21-33`). `GET /users/me` retombe alors sur la revendication `email` du jeton (`UserProfileController.java:44`) : **tout nouvel utilisateur porte son adresse e-mail comme nom affiché** dans le Feed, les commentaires et la messagerie. Le champ `username` du formulaire explorateur n'existe pas davantage dans le DTO.
6. **La connexion Microsoft est inutilisable** : `/api/v1/auth/oauth/microsoft` existe dans `AuthController.java:67` et est traité comme public par le mobile (`client.ts:119`), mais il est absent de `PUBLIC_AUTH_PATHS` — la Gateway répond 401 avant d'atteindre le service. Le bouton est pourtant affiché sur les trois écrans d'authentification.
7. **Le socle technique du mobile est solide, et c'est ce qui explique les 92 % du parcours commun.** Un seul client HTTP, rotation de jeton à promesse partagée et génération invalidable, `Idempotency-Key` sur toutes les écritures sensibles, `X-Correlation-ID` systématique, jetons exclusivement en `expo-secure-store`, traces de développement intégralement gardées par `__DEV__`, et un `normalizeApiError` qui absorbe **cinq** formats d'erreur distincts, y compris le `ProblemDetail` RFC 7807 de campaign-service. La distinction `authUserId` / `profileId` est correctement respectée partout où elle compte.
8. **Quatre services n'ont aucun `@ControllerAdvice`** — `commerce-service`, `feed-service`, `graph-service`, `ads-delivery-service` — et renvoient donc le format Spring par défaut, **sans champ `code`**. Aggravation dans `commerce-service` : `PartnerFinanceController.allow()` lève une `SecurityException` nue (`:92`), qui sort en **500 au lieu de 403**. Par ailleurs, sur les 287 codes métier levés par le backend, **143 ne sont pas traduits** dans les 205 entrées d'`errors.ts` — dont **la totalité** des codes du parcours d'inscription partenaire et les 12 codes `PAYMENT_*`.
9. **Le tableau de bord partenaire promet six fonctions qu'il ne rend pas.** Réservations et avis clients affichent une liste vide hors mode démo alors que 6 et 3 endpoints existent ; la réponse à un avis n'est écrite que dans l'état React et **aucun endpoint de réponse partenaire n'existe côté backend** ; `supports_ticketing: false` est codé en dur (`events.tsx:34`), ce qui rend la billetterie injoignable par navigation ; les sections de réglages viennent de `mockData` ; les sources de trafic et l'activité récente sont figées.
10. **216 des 480 endpoints backend ne sont appelés par aucun appel raccordé du mobile.** Deux ensembles entiers sont construits et inexploités : le **mode invité** (`/public/feed`, `/public/feed/users/{id}/posts`, `/public/search`, déjà ouverts sans jeton par la Gateway) et le **parrainage** (9 endpoints, un service complet). S'y ajoutent l'édition de contenu (publication, story, commentaire, avis), l'ajout de lieux dans une collection, les check-ins, le catalogue de badges et l'historique de paiement.

### Verdict sur l'inscription partenaire

**Avec le formulaire actuel, l'inscription d'un partenaire ne peut pas aboutir.** Elle crée un dossier, mais ce dossier ne peut jamais être soumis ni approuvé.

Déroulé déduit du code :

| Étape | Résultat |
|---|---|
| `POST /api/v1/auth/register` | **succès** si le téléphone est vide ou en E.164 ; **400** si le téléphone est en format local, car le formulaire partenaire n'ajoute pas l'indicatif (contrairement au formulaire explorateur, `register.tsx:99`) |
| `POST /api/v1/auth/email/verification/confirm` | succès, session ouverte avec `roles = [USER]` |
| `POST /api/v1/partners` (rejoué depuis un brouillon `SecureStore` de 24 h) | **201**, statut `DRAFT`, `registrationNumber = null` |
| Dépôt du document `OWNER_IDENTITY` | **jamais exécuté — aucun écran, aucun appel** |
| `POST /api/v1/partners/me/submit` | **jamais exécuté** ; `partnerApi.submit()` n'est référencé par aucun composant. S'il l'était : **409 `INVALID_PARTNER_STATE`** (`registrationNumber is required`, `Partner.java:18`), puis **409** faute de document, puis **400 `KYC_DOCUMENT_MISSING`** sans `OWNER_IDENTITY` |
| Décision administrateur | impossible : `Partner.review()` n'accepte que `SUBMITTED` ou `UNDER_REVIEW` |
| Rôle `PARTNER` | **jamais accordé** |

**Point d'arrêt : l'étape de dépôt des documents**, parce que l'interface n'existe pas. Deuxième point d'arrêt si l'on forçait la soumission : **409 `INVALID_PARTNER_STATE`** — un code absent d'`errors.ts`, donc affiché à l'utilisateur sous la forme d'un message générique.

Causes, par ordre de gravité :
1. aucun écran de dépôt de document (`POST /partners/me/documents` exposé, jamais appelé) ;
2. `registrationNumber`, `taxId` et `websiteUrl` ne sont pas collectés par le formulaire ;
3. `partnerApi.submit()` et `partnerApi.update()` existent dans `partner-dashboard/partner.api.ts:64-65` mais ne sont appelés par aucun composant ;
4. deux modules `partnerApi` concurrents exportent le même symbole avec des types incompatibles — l'un omet `registrationNumber`, l'autre omet `primaryCountryCode` ;
5. le code pays est saisi en texte libre avec `'CM'` en dur, sans appel à `GET /countries/available` pourtant utilisé par l'inscription explorateur ;
6. les écrans testent `status === 'VERIFIED'`, valeur qui n'existe pas dans `PartnerStatus` — le badge de vérification ne s'affiche jamais, et `reviewComment` n'est lu nulle part, donc un partenaire refusé n'en est jamais informé.

Conséquence directement observable : `(partner)/add-place-step4.tsx:40-42` refuse toute création de lieu tant que `status !== 'APPROVED'`. **Un partenaire inscrit par le mobile ne peut donc jamais créer d'établissement.**

### Échéance

Le périmètre V1 détaillé en C3 représente **31 jours-personne**, soit environ six semaines à un développeur ou trois semaines à deux. Il reste **deux semaines** avant fin novembre 2026, revue des stores non comprise. Le rapport propose trois arbitrages en C3.2 et recommande de **publier fin novembre le parcours explorateur seul** — mesurablement prêt à 82 %, et 92 % pour le socle commun — après les lots 0 et 1 (10 jours), en reportant le parcours partenaire en V1.1.

---

---

## Note de méthode

L'inventaire couvre **chaque fonction** des fichiers `src/features/**/*.api.ts`, `*.service.ts`, tout appel direct à `apiGet/apiPost/apiPut/apiPatch/apiDelete`, tout appel direct à `apiClient.*` (axios) et le transport WebSocket STOMP de la messagerie. Chaque ligne est classée `CONFORME` (1 pt), `ÉCART_MINEUR` (0,5), `ÉCART_BLOQUANT` (0), `ROUTE_ABSENTE` (0), `ENDPOINT_ABSENT` (0), `MOCK` (0). Les écrans ou actions qui devraient appeler le backend et ne le font pas forment des lignes `NON_RACCORDÉ` (0).

Référentiels utilisés :
- routes Gateway : `cloud-conf-yeyamo/api-gateway.properties`, lignes 24 à 542 (`spring.cloud.gateway.server.webmvc.routes[n]`) ;
- règles publiques / rôles : `api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/SecurityConfig.java:34-112` ;
- client HTTP mobile : `yeyamo-mobile-expo58/src/services/api/client.ts` (préfixe `` `${API_BASE_URL}/api/v1` ``, ligne 29) ;
- inventaire backend : 691 couples (verbe, chemin) extraits des `@RestController` des 32 services.

Sommaire : **Synthèse** · **Partie A** parcours partenaire (A1 à A4) · **Partie B** parcours explorateur · **Partie C** ensemble du mobile et préparation à la production (C1 à C3) · **Questions bloquantes** pour le propriétaire du produit.

---

# PARTIE A — PARCOURS PARTENAIRE

## A1. Cartographie

### A1.1 Écrans partenaire du mobile

| Route Expo | Fichier | Rôle attendu | Appels backend |
|---|---|---|---|
| `/(auth)/account-type` | `src/app/(auth)/account-type.tsx` | invité | aucun (navigation seule) |
| `/(auth)/register-partner` | `src/app/(auth)/register-partner.tsx` | invité → authentifié | `POST /auth/register`, `POST /auth/oauth/{provider}`, `POST /partners` (uniquement si social) |
| `/(auth)/register-partner-multistep` | `src/app/(auth)/register-partner-multistep.tsx:4` | — | **redirection** vers `register-partner` (écran mort) |
| `/(auth)/verify-code` | `src/app/(auth)/verify-code.tsx` | invité | `POST /auth/email/verification/confirm`, puis `POST /partners` via le brouillon local |
| `/(partner-dashboard)/dashboard` | `dashboard.tsx` → `components/partner-dashboard/PartnerProfileDashboard.tsx` | partenaire | `GET /partners/me`, `GET /analytics/partners/{id}/dashboard`, `GET /places/me` |
| `/(partner-dashboard)/establishments` | `establishments.tsx` | partenaire | `GET /places/me` |
| `/(partner-dashboard)/events` | `events.tsx` | partenaire | `GET /events/organized/me` |
| `/(partner-dashboard)/event/[id]/tickets` | `event/[id]/tickets.tsx` | partenaire | `GET /partners/{pid}/tickets/events/{eid}/types`, `GET /analytics/partners/{pid}/ticket-events/{eid}` |
| `/(partner-dashboard)/event/[id]/ticket-create` | `event/[id]/ticket-create.tsx` | partenaire | `PUT /partners/{pid}/tickets/configuration` puis `POST /partners/{pid}/tickets/configurations/{cid}/types` |
| `/(partner-dashboard)/event/[id]/ticket-orders` | `event/[id]/ticket-orders.tsx:8` | partenaire | **aucun** (écran d'état statique) |
| `/(partner-dashboard)/event/[id]/ticket-scans` | `event/[id]/ticket-scans.tsx` | staff | `POST /tickets/scan` |
| `/(partner-dashboard)/event/[id]/analytics` | `event/[id]/analytics.tsx:8` | partenaire | **aucun** (écran d'état statique) |
| `/(partner-dashboard)/event/[id]/staff` | `event/[id]/staff.tsx` | partenaire | `GET/POST/PUT/DELETE /partners/{pid}/…/staff` |
| `/(partner-dashboard)/reservations` | `reservations.tsx:20` | partenaire | **aucun** — liste vide hors démo |
| `/(partner-dashboard)/reviews` | `reviews.tsx:6` | partenaire | **aucun** — liste vide hors démo, réponse d'avis en état local |
| `/(partner-dashboard)/promotions` | `promotions.tsx:20` | partenaire | `GET /commerce/partners/{pid}/promotions` |
| `/(partner-dashboard)/promotion-create` | `promotion-create.tsx` | partenaire | `POST /commerce/partners/{pid}/promotions` |
| `/(partner-dashboard)/campaigns`, `campaign-create`, `campaign/[id]` | `campaigns.tsx`, … | partenaire | `GET/POST/PUT /campaigns…` |
| `/(partner-dashboard)/finance`, `transaction/[id]` | `finance.tsx`, … | partenaire | `GET /commerce/partners/{pid}/finance/{summary,transactions,transactions/{id}}` |
| `/(partner-dashboard)/statistics` | `statistics.tsx` | partenaire | `GET /analytics/partners/{id}/dashboard` (sources de trafic en dur, démo seulement) |
| `/(partner-dashboard)/artisan-statistics` | `artisan-statistics.tsx:14` | partenaire | `GET /analytics/artisans/me?periodDays=…` |
| `/(partner-dashboard)/artisan-profile` | `artisan-profile.tsx` | partenaire | `GET /partners/me/artisan-profile` |
| `/(partner-dashboard)/artworks`, `artworks/[id]` | `artworks.tsx`, … | partenaire | `GET /artworks…`, `POST /artworks` |
| `/(partner-dashboard)/artwork-orders`, `artwork-orders/[id]` | … | partenaire | `GET /artisan/orders/{id}`, `PATCH /artisan/orders/{id}/status` |
| `/(partner-dashboard)/notifications` | `notifications.tsx` | partenaire | `GET /notifications`, `POST /notifications/{id}/read`, `POST /notifications/read-all` |
| `/(partner-dashboard)/settings` | `settings.tsx:36` | partenaire | `GET /partners/me` ; sections de réglages **en dur** (`mockData.settingsSections`) |
| `/(partner)/add-place-step1…4` | `src/app/(partner)/add-place-step*.tsx` | partenaire approuvé | `GET /categories`, `GET /regions`, `GET /cities/region/{id}`, `GET /partners/me`, `POST /places` |
| `/(partner)/add-event-step1…4` | `src/app/(partner)/add-event-step*.tsx` | partenaire | `POST /media`, `POST /events` |
| `/(partner)/offer`, `publication`, `story`, `choice` | `src/app/(partner)/*.tsx` | partenaire | voir A4 |

**Écrans absents** : aucun écran de dépôt de documents KYC, aucun écran d'édition du dossier partenaire (`PUT /partners/me`), aucun écran de soumission du dossier (`POST /partners/me/submit`). Les fonctions `partnerApi.update` et `partnerApi.submit` existent dans `src/features/partner-dashboard/partner.api.ts:64-65` mais **ne sont appelées par aucun composant** (recherche de `partnerApi.` sur tout `src/` : 8 occurrences, aucune sur `update` ni `submit`).

**Doublon de module** : deux clients partenaire coexistent — `src/features/partner/partner.api.ts` (typage `Partner` à 9 champs, `CreatePartnerInput` **sans** `registrationNumber` ni `taxId`) et `src/features/partner-dashboard/partner.api.ts` (typage `PartnerProfile` à 13 champs, `CreatePartnerInput` **avec** `registrationNumber`, `taxId`, `websiteUrl` mais **sans** `primaryCountryCode` ni `operatingCountries`). Les deux exportent un symbole nommé `partnerApi`. Le formulaire d'inscription utilise le premier, le tableau de bord le second.

### A1.2 Backend partenaire

**partner-service** (`partner-service/src/main/java/…/partner_service/`)

| Élément | Fichier:ligne | Contenu |
|---|---|---|
| `PartnerController` | `interfaces/rest/PartnerController.java:35` | `POST /api/v1/partners`, `GET /me`, `PUT /me`, `GET /me/documents`, `POST /me/documents` (multipart), `DELETE /me/documents/{id}`, `POST /me/submit`, `GET /{id}`, `GET /` |
| `PartnerOnboardingController` | `interfaces/rest/PartnerOnboardingController.java:3-5` | `GET /api/v1/partners/onboarding/requirements?countryCode&partnerType` |
| `PartnerOperationsController` | `interfaces/rest/PartnerOperationsController.java:9-16` | `GET/PUT /api/v1/partners/{id}/operations/billing-preferences`, `GET …/commercial-statistics`, `GET …/advertising-credits` |
| `PartnerStaffController` | `interfaces/rest/PartnerStaffController.java` | rôles, invitations, membres, audit, `GET …/staff/permissions/{permission}` |
| `ArtisanController` | `interfaces/rest/ArtisanController.java:2` | `POST/GET/PUT /api/v1/partners/me/artisan-profile`, `GET /api/v1/artisans`, `GET /api/v1/artisans/{id}[/profile]`, `GET /api/v1/artisan-specialties` |
| `AdminPartnerController` | `interfaces/rest/AdminPartnerController.java:17-32` | `GET /api/v1/admin/partners`, `/{id}`, `/{id}/kyc`, `/{id}/validation-history`, `/{id}/establishments`, `/{partnerId}/kyc/documents/{documentId}` |
| `PartnerRequest` (DTO entrant) | `interfaces/rest/PartnerRequest.java:3` | 11 champs, détaillé en A2.2 |
| `PartnerResponse` (DTO sortant) | `interfaces/rest/PartnerResponse.java:6` | 19 champs |
| `BusinessType` | `domain/model/BusinessType.java:2` | `INDIVIDUAL, COMPANY, ASSOCIATION, PUBLIC_ORGANIZATION, BUSINESS, ARTISAN, ARTIST, CULTURAL_ASSOCIATION, MUSEUM, CULTURAL_EXPERT, TOURISM_OPERATOR` |
| `PartnerStatus` | `domain/model/PartnerStatus.java:2` | `DRAFT, SUBMITTED, UNDER_REVIEW, NEEDS_INFO, REQUIRES_CHANGES, APPROVED, REJECTED, SUSPENDED, DELETED` |
| `DocumentType` | `domain/model/DocumentType.java:2` | `BUSINESS_REGISTRATION, TAX_CERTIFICATE, OWNER_IDENTITY, ADDRESS_PROOF, ARTISAN_ASSOCIATION_MEMBERSHIP, PROOF_OF_WORKSHOP, PORTFOLIO, CERTIFICATION, OTHER` |
| Règles métier | `application/PartnerService.java:41-122`, `domain/model/Partner.java:16-21` | unicité par `ownerUserId`, `registrationNumber` obligatoire **à la soumission**, ≥ 1 document, statuts éditables |
| Politique KYC | `application/DefaultKycPolicy.java:3` | `OWNER_IDENTITY` toujours obligatoire ; `BUSINESS_REGISTRATION` obligatoire si `businessType = COMPANY` |
| Exigences par pays | `application/CountryKycRequirementsService.java:6-11`, migration `src/main/resources/db/migration/V6__country_kyc_requirements.sql` | table `country_kyc_requirements` **créée mais non alimentée** (aucun `INSERT` dans V6 ni ailleurs) |
| Politique de téléversement | `interfaces/rest/DocumentUploadPolicy.java:34-65` | PDF / JPEG / PNG, contrôle des octets magiques, 10 Mio par défaut (`yeyamo.documents.max-size-bytes`) |
| Permissions du staff | `infrastructure/staff/PartnerStaffService.java:4,13` | 11 permissions ; le propriétaire du dossier les obtient toutes inconditionnellement |
| Sécurité | `infrastructure/security/SecurityConfig.java:29-34` | tout est `authenticated()` sauf `GET /api/v1/partners`, `GET /api/v1/partners/{uuid}`, `/api/v1/artisans/**`, `/api/v1/artisan-specialties`, `/internal/**` |

**auth-service**

| Élément | Fichier:ligne | Contenu |
|---|---|---|
| `AuthController` | `controller/AuthController.java:37-135` | 15 endpoints `/api/v1/auth/**` |
| `RegisterRequest` | `dto/RegisterRequest.java:22-33` | `email, phone, password, displayName, turnstileToken, countryCode, cityId, preferredLanguageCode, timezone, accountType` |
| `AccountType` | `enums/AccountType.java:5-8` | `EXPLORER, PARTNER` — « deliberately separate from authorization roles » |
| Enregistrement | `service/AuthService.java:124-173` | `accountType` persisté ; **rôle attribué = `USER` uniquement** (`defaultUserRole()`, ligne 400) |
| Attribution de `ROLE_PARTNER` | `event/PartnerApprovedConsumer.java:38-51` | consommateur Kafka de `partner.approved` → `AccountType.PARTNER` + rôle `PARTNER` + événement `user.role_added` |
| Revendications JWT | `security/JwtService.java:76-87` | `token_type, email, phone, country, email_verified, account_status, roles, scope, scopes, permissions` — **pas de revendication `accountType`** |

**Autres services du périmètre partenaire** : `place-service` (`POST /api/v1/places` avec `partnerId`), `event-service` (`POST /api/v1/events`, `GET /api/v1/events/organized/me`), `catalog-service` (`/api/v1/artworks`, `/api/v1/artwork-materials`, `/api/v1/artwork-techniques`), `commerce-service` (`/api/v1/commerce/partners/{id}/finance|promotions`, `/api/v1/artwork-orders`, `/api/v1/artisan/orders`), `campaign-service` (`/api/v1/campaigns`), `ads-delivery-service` (`/api/v1/ads/*`), `ticket-service` (billetterie et staff), `booking-service` (`/api/v1/bookings/partner/me`, `/api/v1/booking-management/**`), `payment-service` (`/api/v1/payments/**`), `analytics-service` (`/api/v1/analytics/partners/{id}/dashboard`, `/api/v1/analytics/artisans/me`), `media-service` (`/api/v1/media`, `/api/v1/media/culture`), `country-config-service` (`/api/v1/countries/**`).

### A1.3 Parcours de bout en bout, tel qu'il est réellement codé

```
┌─ ÉTAPE 1 — Compte d'authentification ──────────────────────────────────────┐
│ Mobile  (auth)/register-partner.tsx:73  → POST /api/v1/auth/register       │
│          body.accountType = 'PARTNER'                                      │
│ Gateway routes[0] /api/v1/auth/**  →  lb://auth-service                    │
│          chemin public (SecurityConfig.PUBLIC_AUTH_PATHS)                  │
│ auth-service AuthService.register():                                       │
│   • crée users(status=PENDING, account_type=PARTNER, roles={USER})         │
│   • Kafka outbox  user.created  { userId, email, phone, status,            │
│       countryCode, cityId, preferredLanguageCode, timezone }               │
│       ← displayName N'EST PAS ÉMIS (AuthEventOutbox.java:21-33)            │
│   • réponse AuthResponse(accessToken=null, verificationRequired=true)      │
│ Identifiant créé : authUserId = users.id (Long, ex. "1") = sub du JWT      │
└────────────────────────────────────────────────────────────────────────────┘
                                   │
┌─ ÉTAPE 2 — Vérification de l'e-mail ───────────────────────────────────────┐
│ Mobile  (auth)/verify-code.tsx → POST /api/v1/auth/email/verification/     │
│          confirm { email, otp }                                            │
│ auth-service → EmailVerificationResponse.authenticated(session)            │
│          accessToken + refreshToken ; roles = [USER]                       │
│ user-service consomme user.created → crée user_profiles(profileId UUID,    │
│          authUserId)      ← identifiant social                             │
└────────────────────────────────────────────────────────────────────────────┘
                                   │
┌─ ÉTAPE 3 — Dossier partenaire ────────────────────────────────────────────┐
│ Mobile  partner-registration-draft.ts:48 (completePartnerRegistration)     │
│          → POST /api/v1/partners  { legalName, tradeName, businessType,    │
│            contactEmail, contactPhone, description, primaryCountryCode,     │
│            operatingCountries }                                            │
│ Gateway routes[7] /api/v1/partners/**  →  lb://partner-service (order -100)│
│          authentifié, aucun rôle exigé                                     │
│ partner-service PartnerService.create() :                                  │
│   • partners(id UUID, owner_user_id = sub du JWT, status = DRAFT)          │
│   • Kafka outbox  partner.created                                          │
│ Identifiant créé : partnerId = partners.id (UUID)                          │
└────────────────────────────────────────────────────────────────────────────┘
                                   │
┌─ ÉTAPE 4 — Documents KYC ──────────── ❌ JAMAIS ATTEINTE PAR LE MOBILE ───┐
│ Backend  POST /api/v1/partners/me/documents (multipart, ?type=DocumentType)│
│ Mobile   AUCUN appel, AUCUN écran                                          │
└────────────────────────────────────────────────────────────────────────────┘
                                   │
┌─ ÉTAPE 5 — Soumission ───────────────  ❌ JAMAIS ATTEINTE PAR LE MOBILE ──┐
│ Backend  POST /api/v1/partners/me/submit                                   │
│   Partner.submit() exige : registrationNumber != null ET documents >= 1    │
│   DefaultKycPolicy exige : OWNER_IDENTITY (+ BUSINESS_REGISTRATION si      │
│   businessType = COMPANY)                                                  │
│   → Kafka outbox  partner.submitted { partnerId, requesterId, countryCode, │
│     kycDocumentKeys, kycDocumentTypes }                                     │
│ Mobile   partnerApi.submit() existe (partner-dashboard/partner.api.ts:65)  │
│          mais n'est appelé par aucun écran                                 │
└────────────────────────────────────────────────────────────────────────────┘
                                   │
┌─ ÉTAPE 6 — Décision administrateur ───────────────────────────────────────┐
│ admin-service → Kafka → PartnerDecisionConsumer →                          │
│   PartnerService.applyDecision() → Partner.review()                        │
│   SUBMITTED|UNDER_REVIEW → UNDER_REVIEW|APPROVED|REJECTED|NEEDS_INFO|      │
│   REQUIRES_CHANGES                                                         │
│   → Kafka outbox  partner.approved { partnerId, ownerUserId, status,       │
│     legalName, countryCode }                                               │
│ auth-service PartnerApprovedConsumer → roles += PARTNER,                   │
│   account_type = PARTNER  (le JWT ne porte ROLE_PARTNER qu'au prochain     │
│   refresh / login)                                                         │
└────────────────────────────────────────────────────────────────────────────┘
                                   │
┌─ ÉTAPE 7 — Tableau de bord ───────────────────────────────────────────────┐
│ Mobile  GET /api/v1/partners/me  → status attendu 'VERIFIED'              │
│         (PartnerProfileDashboard.tsx:82, settings.tsx:34)                  │
│         ❌ valeur inexistante : le backend renvoie 'APPROVED'              │
└────────────────────────────────────────────────────────────────────────────┘
```

**Conclusion de A1** : le parcours partenaire s'arrête structurellement à l'étape 3. Les étapes 4, 5 et 6 ne sont déclenchables par aucune interface mobile. Un dossier créé par le mobile reste indéfiniment en `DRAFT`, donc le compte n'obtient jamais `ROLE_PARTNER`.

---

## A2. Formulaire d'inscription partenaire contre le backend

### A2.1 Champs du formulaire mobile

Fichier : `yeyamo-mobile-expo58/src/app/(auth)/register-partner.tsx`. Formulaire à 4 étapes, un seul composant, 179 lignes.

| Libellé affiché | État | Ligne | Type de saisie | Défaut | Validation client | Envoyé où |
|---|---|---|---|---|---|---|
| « Nom du responsable » | `displayName` | 46, 125 | texte | `''` | non vide (58) | `POST /auth/register` → `displayName` |
| « E-mail professionnel » | `email` | 47, 126 | e-mail, `autoCapitalize=none` | `authUser?.email ?? ''` | non vide (58) | `POST /auth/register` → `email` ; `POST /partners` → `contactEmail` |
| « Mot de passe » | `password` | 48, 127 | secret | `''` | `length >= 12` (58) | `POST /auth/register` → `password` |
| « Confirmer le mot de passe » | `passwordConfirmation` | 49, 136 | secret | `''` | égalité (60, 66) | `POST /auth/register` → `password_confirmation` *(clé ignorée)* |
| « Raison sociale » | `legalName` | 50, 137 | texte | `''` | non vide (60) | `POST /partners` → `legalName` |
| « Nom commercial (facultatif) » | `tradeName` | 51, 138 | texte | `''` | aucune | `POST /partners` → `tradeName` (ou `undefined`) |
| « Activité principale » (11 pastilles radio) | `businessType` | 52, 144-150 | choix unique | `null` | non nul (62) | `POST /partners` → `businessType` |
| « Téléphone professionnel (facultatif) » | `phone` | 53, 151 | `phone-pad` | `''` | aucune | `POST /auth/register` → `phone` ; `POST /partners` → `contactPhone` |
| « Code pays » | `countryCode` | 54, 152 | 2 caractères, majuscules forcées | **`'CM'` en dur** | `/^[A-Za-z]{2}$/` (62) | `POST /auth/register` → `countryCode` ; `POST /partners` → `primaryCountryCode` et `operatingCountries: [code]` |
| « Description (facultative) » | `description` | 55, 157 | multiligne | `''` | aucune | `POST /partners` → `description` |

**Valeurs en dur ou clés orphelines envoyées** :
- `register-partner.tsx:74` — `username: email.split('@')[0]` : clé **inconnue** de `RegisterRequest` ;
- `register-partner.tsx:75` — `password_confirmation` : clé **inconnue** de `RegisterRequest` (la confirmation n'est donc contrôlée que côté client) ;
- `register-partner.tsx:84` — `operatingCountries: [countryCode]` : un seul pays, toujours égal au pays principal ;
- `register-partner.tsx:54` — `countryCode` initialisé à `'CM'`, saisi en texte libre sans liste de pays, alors que `country-config-service` expose `GET /api/v1/countries/available` (utilisé, lui, par l'inscription explorateur via `country.api.ts:16`).

**Champs jamais collectés** : `registrationNumber`, `taxId`, `websiteUrl`, `cityId`, `preferredLanguageCode`, `timezone` — et **aucun document**.

**Chemin d'envoi différé** : hors connexion sociale, `POST /partners` n'est pas appelé à la validation du formulaire. Le corps est sérialisé dans `SecureStore` (`partner-registration-draft.ts:12-19`, durée de vie 24 h) et rejoué après la confirmation de l'OTP par `completePartnerRegistration()` (`features/auth/auth.service.ts:14`). Si l'utilisateur ne confirme pas son e-mail dans les 24 h, ou désinstalle l'application, **le dossier partenaire n'est jamais créé** et aucune trace n'en subsiste côté serveur.

### A2.2 DTO attendus

**`POST /api/v1/auth/register` → `RegisterRequest`** (`auth-service/src/main/java/…/dto/RegisterRequest.java:22-33`)

| Champ | Type | Obligatoire | Contraintes |
|---|---|---|---|
| `email` | String | de fait (flux OTP) | `@Email @Size(max=254)` |
| `phone` | String | non | `@Pattern("\\+[1-9]\\d{1,14}")` — **E.164 strict** |
| `password` | String | pas de `@NotBlank` | `@Size(min=12, max=128)` |
| `displayName` | String | non | `@Size(max=80) @Pattern("[\\p{L}\\p{N} .'-]*")` |
| `turnstileToken` | String | non | `@Size(max=4096)` |
| `countryCode` | String | vérifié en service | `@Pattern("[A-Z]{2}")` — **majuscules uniquement** |
| `cityId` | UUID | non | validé contre le pays si présent (`AuthService.java:134`) |
| `preferredLanguageCode` | String | non | `@Size(max=10)` |
| `timezone` | String | non | `@Size(max=50)` |
| `accountType` | `AccountType` | non | `EXPLORER` \| `PARTNER`, défaut `EXPLORER` |

Règles de service (`AuthService.java:124-173`) : éligibilité du pays via `CountryValidationService`, unicité e-mail (`EMAIL_ALREADY_USED`, 409), unicité téléphone (`PHONE_ALREADY_USED`, 409), statut initial `PENDING` si e-mail présent, envoi de l'OTP, rôle `USER`.

**`POST /api/v1/partners` → `PartnerRequest`** (`partner-service/src/main/java/…/interfaces/rest/PartnerRequest.java:3`)

| Champ | Type | Obligatoire | Contraintes |
|---|---|---|---|
| `legalName` | String | **oui** | `@NotBlank @Size(max=160)` |
| `tradeName` | String | non | `@Size(max=160)` |
| `businessType` | `BusinessType` | **oui** | `@NotNull`, 11 valeurs |
| `registrationNumber` | String | non à la création, **oui à la soumission** | `@Size(max=100)` |
| `taxId` | String | non | `@Size(max=100)` |
| `contactEmail` | String | **oui** | `@NotBlank @Email` |
| `contactPhone` | String | non | `@Size(max=40)` — **aucun format imposé** |
| `websiteUrl` | String | non | `@Size(max=2048)` |
| `description` | String | non | `@Size(max=1000)` |
| `primaryCountryCode` | String | non | `@Pattern("^[A-Za-z]{2}$")` |
| `operatingCountries` | `Set<String>` | non | chaque élément `@Pattern("^[A-Za-z]{2}$")` |

Règles de service :
- `PartnerService.create():41` — `PARTNER_ALREADY_EXISTS` (**409**) si un dossier existe déjà pour ce `ownerUserId` ;
- `Partner.create():16` — statut initial **`DRAFT`** ;
- `Partner.submit():18` — `registrationNumber is required`, puis `At least one KYC document is required`, remontés en `INVALID_PARTNER_STATE` (**409**) par `PartnerService.state():135` ;
- `DefaultKycPolicy.validate()` — `KYC_DOCUMENT_MISSING` (**400**) si pas de `OWNER_IDENTITY`, ou pas de `BUSINESS_REGISTRATION` quand `businessType = COMPANY` ;
- aucune restriction de pays ni de catégorie à la création.

### A2.3 Exigences par pays (country-config-service et partner-service)

- `partner-service/src/main/resources/db/migration/V6__country_kyc_requirements.sql:1-26` crée `country_kyc_requirements(country_code, partner_type, document_type, required, validity_period_days, description, active, configuration_version)` et `partner_kyc_configuration_history`. **Aucune ligne n'est insérée** : la migration ne contient que des `CREATE TABLE` / `CREATE INDEX`, et aucun autre fichier du dépôt n'alimente cette table.
- `CountryKycRequirementsService.requirements()` (`application/CountryKycRequirementsService.java:8`) lit cette table. Pour `countryCode=CM` et n'importe quel `partnerType`, elle renvoie donc aujourd'hui `rules: []`, `missingDocuments: []`, `configurationVersion: 0`.
- `GET /api/v1/partners/onboarding/requirements` est exposé et routé (`routes[7]` couvre `/api/v1/partners/**`), mais **le mobile ne l'appelle jamais** (aucune occurrence de `onboarding/requirements` dans `src/`).
- `country-config-service` ne définit **aucune** exigence documentaire. Son modèle couvre pays, langues, devises, fuseaux, zones administratives, villes, localités et `features` : `GET /api/v1/countries/{code}/configuration`, `/features`, `/currencies`, `/languages`, `/timezones`, `/administrative-labels`, `/administrative-areas`, `/cities`. Aucun champ RCCM, NIU, pièce d'identité du gérant, justificatif d'adresse ou compte Mobile Money n'y figure.
- Les seules exigences réellement appliquées pour un partenaire camerounais sont donc **globales, non paramétrées par pays** : `registrationNumber` renseigné + un document `OWNER_IDENTITY` + (si `COMPANY`) un `BUSINESS_REGISTRATION`. Le vocabulaire `DocumentType` prévoit `TAX_CERTIFICATE` et `ADDRESS_PROOF` mais **aucune règle ne les exige**.
- Aucune notion de compte Mobile Money partenaire n'existe dans `partner-service` ; `PartnerBillingPreferences` (`infrastructure/staff/PartnerBillingPreferences.java`) ne porte que `invoiceEmail`, `billingAddress`, `taxIdentifier`, `purchaseOrderRequired`, et son endpoint `PUT /api/v1/partners/{id}/operations/billing-preferences` n'est appelé par aucun écran mobile.

### A2.4 Tableau de correspondance champ par champ

**Bloc 1 — `POST /api/v1/auth/register`**

| Champ backend (DTO.champ) | Obligatoire | Validation serveur | Champ mobile (fichier:ligne) | Envoyé ? | Validation mobile | Statut |
|---|---|---|---|---|---|---|
| `RegisterRequest.email` | de fait | `@Email`, `max 254`, unicité | `email` (`register-partner.tsx:47`) | oui (`auth.api.ts:23`) | non vide | `OK` |
| `RegisterRequest.phone` | non | `@Pattern("\\+[1-9]\\d{1,14}")` | `phone` (`:53`) | oui (`auth.api.ts:24`) | **aucune** | `VALIDATION_DIFFÉRENTE` — un numéro local camerounais (`699999999`) provoque un **400** de validation Jakarta ; le placeholder « +237… » n'est pas contraignant |
| `RegisterRequest.password` | de fait | `@Size(min=12,max=128)` | `password` (`:48`) | oui | `length >= 12` | `OK` |
| `RegisterRequest.displayName` | non | `max 80`, `@Pattern("[\\p{L}\\p{N} .'-]*")` | `displayName` (`:46`) | oui | non vide | `OK` à l'entrée, mais **jamais persisté** : `AuthService.register():145-165` ne l'affecte pas à `User` et `AuthEventOutbox.userCreated():21-33` ne l'émet pas → le nom du responsable est perdu |
| `RegisterRequest.countryCode` | validé en service | `@Pattern("[A-Z]{2}")` + éligibilité pays | `countryCode` (`:54`) | oui, `.toUpperCase()` (`:76`) | 2 lettres | `VALEUR_EN_DUR` — défaut `'CM'`, saisie libre, aucun appel à `GET /countries/available` |
| `RegisterRequest.cityId` | non | validé contre le pays | — | **non** | — | `MANQUANT_DANS_LE_FORMULAIRE` |
| `RegisterRequest.preferredLanguageCode` | non | `max 10` | — | non (`auth.api.ts:30` envoie `null`) | — | `MANQUANT_DANS_LE_FORMULAIRE` |
| `RegisterRequest.timezone` | non | `max 50` | — | non (`null`) | — | `MANQUANT_DANS_LE_FORMULAIRE` |
| `RegisterRequest.turnstileToken` | non | `max 4096` | — | optionnel (`auth.api.ts:27`) | — | `OK` |
| `RegisterRequest.accountType` | non | `EXPLORER`\|`PARTNER` | littéral `'PARTNER'` (`:74`) | oui | — | `OK` |
| *(aucun)* | — | — | `username` (`:74`) | oui | — | `INCONNU_DU_BACKEND` — clé ignorée par Jackson |
| *(aucun)* | — | — | `password_confirmation` (`:75`) | oui | égalité client | `INCONNU_DU_BACKEND` |

**Bloc 2 — `POST /api/v1/partners`**

| Champ backend (DTO.champ) | Obligatoire | Validation serveur | Champ mobile (fichier:ligne) | Envoyé ? | Validation mobile | Statut |
|---|---|---|---|---|---|---|
| `PartnerRequest.legalName` | **oui** | `@NotBlank @Size(max=160)` | `legalName` (`:50`) | oui (`:80`) | non vide | `OK` — aucun contrôle de longueur côté mobile (>160 → 400) |
| `PartnerRequest.tradeName` | non | `max 160` | `tradeName` (`:51`) | oui | aucune | `VALIDATION_DIFFÉRENTE` (mineur) |
| `PartnerRequest.businessType` | **oui** | `@NotNull`, 11 valeurs | `businessType` (`:52`) | oui | non nul | `OK` — les 11 libellés de `BUSINESS_TYPES` (`:20-32`) correspondent exactement à l'énumération |
| `PartnerRequest.registrationNumber` | **oui à la soumission** | `max 100` | — | **non** | — | **`MANQUANT_DANS_LE_FORMULAIRE` — bloquant** |
| `PartnerRequest.taxId` | non | `max 100` | — | **non** | — | `MANQUANT_DANS_LE_FORMULAIRE` |
| `PartnerRequest.contactEmail` | **oui** | `@NotBlank @Email` | `email` (`:47`) réutilisé (`:81`) | oui | non vide | `OK` — mais l'e-mail de connexion et l'e-mail de contact public sont confondus |
| `PartnerRequest.contactPhone` | non | `max 40`, aucun format | `phone` (`:53`) | oui | aucune | `OK` |
| `PartnerRequest.websiteUrl` | non | `max 2048` | — | **non** | — | `MANQUANT_DANS_LE_FORMULAIRE` |
| `PartnerRequest.description` | non | `max 1000` | `description` (`:55`) | oui | aucune | `VALIDATION_DIFFÉRENTE` (mineur, >1000 → 400) |
| `PartnerRequest.primaryCountryCode` | non | `^[A-Za-z]{2}$` | `countryCode` (`:54`) | oui (`:83`) | 2 lettres | `VALEUR_EN_DUR` (`'CM'` par défaut) |
| `PartnerRequest.operatingCountries` | non | chaque élément `^[A-Za-z]{2}$` | dérivé (`:84`) | oui | — | `VALEUR_EN_DUR` — toujours `[primaryCountryCode]`, aucun choix multi-pays alors que `V5__add_multi_country_partner_scope.sql` l'a introduit |
| Document `OWNER_IDENTITY` (`POST /partners/me/documents`) | **oui à la soumission** | PDF/JPEG/PNG, ≤ 10 Mio, octets magiques | — | **non** | — | **`MANQUANT_DANS_LE_FORMULAIRE` — bloquant** |
| Document `BUSINESS_REGISTRATION` si `COMPANY` | **oui à la soumission** | idem | — | **non** | — | **`MANQUANT_DANS_LE_FORMULAIRE` — bloquant** |

Aucun champ du formulaire partenaire n'est orphelin sur ce second bloc : les 6 champs envoyés existent tous dans `PartnerRequest`.

### A2.5 Verdict sur l'inscription partenaire

**Avec le formulaire actuel, l'inscription d'un partenaire ne peut pas aboutir.** Elle crée un dossier, mais ce dossier ne peut jamais être soumis ni approuvé, donc le compte n'obtient jamais le rôle `PARTNER`.

| # | Appel | Résultat déduit du code | Statut / code |
|---|---|---|---|
| 1 | `POST /api/v1/auth/register` | succès si le téléphone est vide ou en E.164 ; **échec** si le téléphone est en format local (`RegisterRequest.java:24`) ; 409 si l'e-mail existe | 200 / **400** / 409 `EMAIL_ALREADY_USED` |
| 2 | `POST /api/v1/auth/email/verification/confirm` | succès, session ouverte avec `roles=[USER]` | 200 |
| 3 | `POST /api/v1/partners` (rejoué depuis le brouillon, `partner-registration-draft.ts:48`) | succès, `status = DRAFT`, `registrationNumber = null` | **201** |
| 4 | dépôt du document `OWNER_IDENTITY` | **jamais exécuté** — aucun écran, aucun appel | — |
| 5 | `POST /api/v1/partners/me/submit` | **jamais exécuté** — `partnerApi.submit()` n'est référencé par aucun composant. S'il l'était en l'état : `Partner.submit()` lève `IllegalStateException("registrationNumber is required")`, converti en `PartnerException("INVALID_PARTNER_STATE", …, CONFLICT)` | **409 `INVALID_PARTNER_STATE`** |
| 5′ | même appel avec `registrationNumber` renseigné mais sans document | `IllegalStateException("At least one KYC document is required")` | **409 `INVALID_PARTNER_STATE`** |
| 5″ | même appel avec un document d'un autre type que `OWNER_IDENTITY` | `DefaultKycPolicy` | **400 `KYC_DOCUMENT_MISSING`** |
| 6 | décision administrateur | `Partner.review()` n'accepte que `SUBMITTED` ou `UNDER_REVIEW` | **409 `INVALID_PARTNER_STATE`** |
| 7 | attribution de `ROLE_PARTNER` | jamais : `PartnerApprovedConsumer` n'est déclenché que par `partner.approved` | — |

**Point d'arrêt : étape 4** (absence d'interface de dépôt de documents). Deuxième point d'arrêt si l'on forçait l'étape 5 : **409 `INVALID_PARTNER_STATE`**.

Conséquences fonctionnelles directement observables dans le mobile :
1. `(partner)/add-place-step4.tsx:40-42` refuse toute création de lieu tant que `partner.status !== 'APPROVED'` → le partenaire inscrit par le mobile ne peut **jamais** créer d'établissement.
2. `/api/v1/analytics/artisans/me` exige `hasRole('PARTNER')` à la Gateway (`SecurityConfig.java:59`) → l'écran `artisan-statistics.tsx` renvoie **403**.
3. Le badge « partenaire vérifié » est testé sur `status === 'VERIFIED'` (`PartnerProfileDashboard.tsx:82`, `settings.tsx:34`) alors que l'énumération serveur ne contient que `APPROVED` → le badge **ne s'affiche jamais**, même pour un dossier réellement approuvé par la console d'administration.
4. Aucun écran n'affiche `reviewComment` (motif de refus), `riskScore`, `submittedAt` ni `verifiedAt`, pourtant présents dans `PartnerResponse` : un partenaire refusé ou invité à compléter son dossier n'en est jamais informé.

### A2.6 Documents : attendus, exposés, et absence côté mobile

| Aspect | Valeur réelle | Référence |
|---|---|---|
| Endpoint de dépôt | `POST /api/v1/partners/me/documents`, `multipart/form-data`, partie `file`, paramètre de requête `type` (`DocumentType`) | `PartnerController.java:73-83` |
| Types de documents | 9 valeurs : `BUSINESS_REGISTRATION`, `TAX_CERTIFICATE`, `OWNER_IDENTITY`, `ADDRESS_PROOF`, `ARTISAN_ASSOCIATION_MEMBERSHIP`, `PROOF_OF_WORKSHOP`, `PORTFOLIO`, `CERTIFICATION`, `OTHER` | `DocumentType.java:2` |
| Formats acceptés | `application/pdf`, `image/jpeg`, `image/png`, vérifiés par octets magiques (`%PDF-`, `\x89PNG`, `\xff\xd8\xff`) | `DocumentUploadPolicy.java:34,54-65` |
| Taille | `> 0` et `≤ yeyamo.documents.max-size-bytes` (défaut **10 485 760 octets**) ; contrôle doublé dans `PartnerService.addDocument():89` | `DocumentUploadPolicy.java:37-43` |
| Listage / suppression | `GET /api/v1/partners/me/documents`, `DELETE /api/v1/partners/me/documents/{id}` ; interdits hors statut éditable (`PARTNER_NOT_EDITABLE`, 409) | `PartnerController.java:68-90`, `Partner.java:8,20` |
| Stockage | système de fichiers, clé opaque ; relecture réservée à l'administration via `GET /api/v1/admin/partners/{partnerId}/kyc/documents/{documentId}` (`ADMIN`/`SUPER_ADMIN`), `Cache-Control: no-store` | `infrastructure/storage/FilesystemDocumentStorageAdapter.java`, `AdminPartnerController.java:31-32` |
| Rattachement au dossier | `partner_documents.partner_id` → `partners.id` ; les clés sont recopiées dans l'événement `partner.submitted` | `PartnerService.java:118-119` |

**media-service n'intervient pas dans le KYC partenaire.** Ses catégories `DOCUMENT` et `CERTIFICATE` (`MediaContentPolicy.java:17,28`, `MediaUsageType.HISTORICAL_DOCUMENT`, `MediaUsageType.CERTIFICATE_DOCUMENT`) sont réservées au contenu culturel : PDF uniquement, 50 Mio pour un document et 10 Mio pour un certificat (`MediaContentPolicy.java:41-42`), visibilité privée imposée (`MediaController.java:110-117,162-165`) et lecture par URL signée (`POST /api/v1/media/{id}/signed-url`, `MediaController.java:136-148`, propriétaire ou administrateur seulement). Deux chaînes de téléversement de documents coexistent donc dans le backend, et le mobile n'en utilise **aucune** pour les pièces partenaire.

**Le mobile ne permet pas d'envoyer de document partenaire** : aucune occurrence de `partners/me/documents`, de `DocumentType` ou de `OWNER_IDENTITY` dans `yeyamo-mobile-expo58/src/`.

---

## A3. Statuts et vérification

### A3.1 Statuts et transitions

`PartnerStatus` : `DRAFT, SUBMITTED, UNDER_REVIEW, NEEDS_INFO, REQUIRES_CHANGES, APPROVED, REJECTED, SUSPENDED, DELETED`.

| Transition | Déclencheur | Code | Acteur |
|---|---|---|---|
| ∅ → `DRAFT` | `POST /partners` | `Partner.create():16` | partenaire |
| éditable → `DRAFT` (remise à zéro de `reviewComment`) | `PUT /partners/me` | `Partner.update():17` | partenaire |
| `DRAFT`\|`NEEDS_INFO`\|`REQUIRES_CHANGES`\|`REJECTED` → `SUBMITTED` | `POST /partners/me/submit` | `Partner.submit():18` | partenaire |
| `SUBMITTED`\|`UNDER_REVIEW` → `UNDER_REVIEW`\|`APPROVED`\|`REJECTED`\|`NEEDS_INFO`\|`REQUIRES_CHANGES` | `PartnerService.applyDecision()` via Kafka | `Partner.review():19` | administrateur |
| toute → `DELETED` | `Partner.delete():20` | — | administrateur |
| → `SUSPENDED` | **aucune transition ne produit cette valeur** dans le code lu | — | — |

Ensemble éditable : `EDITABLE = {DRAFT, NEEDS_INFO, REQUIRES_CHANGES, REJECTED}` (`Partner.java:8`). Les documents ne sont modifiables que dans ces statuts (`canEditDocuments()`), et `isPublic()` ne vaut `true` que pour `APPROVED` — d'où `PARTNER_NOT_ACCESSIBLE` (404) sur `GET /api/v1/partners/{id}` pour tout dossier non approuvé.

### A3.2 Validation par un administrateur

- **Lecture** : `GET /api/v1/admin/partners`, `/{id}`, `/{id}/kyc`, `/{id}/validation-history`, `/{id}/establishments`, `/{partnerId}/kyc/documents/{documentId}` (`AdminPartnerController.java:21-32`), rôles `SUPPORT`/`ADMIN`/`SUPER_ADMIN` selon l'endpoint. Routage par `routes[7]` (`/api/v1/admin/partners/**`, ordre -100), filtrage Gateway `ADMIN`/`SUPER_ADMIN`/`MODERATOR` (`SecurityConfig.java:62-63`).
- **Écriture de la décision** : **aucun endpoint REST d'écriture dans `partner-service`**. `PartnerService.applyDecision()` est appelé par `infrastructure/messaging/PartnerDecisionConsumer.java`, c'est-à-dire par un événement Kafka émis par `admin-service`. La validation est donc **manuelle, par la console d'administration, et asynchrone**.
- **Côté mobile** : rien n'est affiché. Le tableau de bord ne distingue pas `DRAFT`, `SUBMITTED`, `NEEDS_INFO`, `REQUIRES_CHANGES` ni `REJECTED` ; il n'affiche ni « en attente », ni « refusé » avec motif, ni « à compléter ». `settings.tsx:33` affiche la valeur brute (`profile?.status ?? 'Chargement'`), sans traduction française et sans action associée. `reviewComment` n'est lu nulle part.

### A3.3 Ce qu'un partenaire non vérifié peut faire

| Action | Contrôle serveur | Contrôle mobile |
|---|---|---|
| Créer / modifier son dossier | autorisé en statut éditable (`Partner.editable()`) | aucun écran de modification |
| Déposer des documents | autorisé en statut éditable | aucun écran |
| Soumettre | exige `registrationNumber` + ≥ 1 document + `OWNER_IDENTITY` | aucun écran |
| Créer un lieu | `POST /api/v1/places` n'exige qu'une authentification — **aucun contrôle du statut partenaire dans `place-service`** | **bloqué** : `add-place-step4.tsx:40-42` exige `status === 'APPROVED'` |
| Créer un événement | `POST /api/v1/events` n'exige qu'une authentification | **aucun contrôle** |
| Figurer dans l'annuaire public | `isPublic()` → `APPROVED` seulement | — |
| Statistiques artisan | `hasRole('PARTNER')` à la Gateway (`SecurityConfig.java:59`) → **403** | aucun contrôle, l'écran échoue |
| Finances, promotions | permission `partner:finance-view` ; le propriétaire du dossier l'obtient **inconditionnellement** et **quel que soit le statut** (`PartnerStaffService.allowed():13`) | drapeaux `EXPO_PUBLIC_*` seulement |

Le contrôle est donc incohérent dans les deux sens : le serveur laisse un partenaire `DRAFT` créer des lieux et des événements et consulter son grand livre, tandis que le mobile lui interdit les lieux et lui autorise les événements.

### A3.4 Attribution de `user_type = partner`

- `accountType` est écrit **à l'inscription**, depuis le corps de la requête (`AuthService.java:150` pour l'inscription classique, `:232` et `:439` pour OAuth) : un compte créé par le formulaire partenaire est immédiatement `accountType = PARTNER` dans `auth-service`.
- Le **rôle** `PARTNER` n'est attribué qu'à l'approbation du dossier, par le consommateur Kafka `PartnerApprovedConsumer` (`event/PartnerApprovedConsumer.java:45-50`). Le JWT ne porte `ROLE_PARTNER` qu'après un `POST /auth/refresh` ou un nouveau `POST /auth/login`, les revendications étant figées à l'émission (`security/JwtService.java:84`).
- `accountType` **n'est pas une revendication du JWT** (`JwtService.java:76-87`). Le mobile ne le connaît que par `AuthResponse.user.accountType`, mappé sur `user.user_type`.
- Un même compte **peut** être simultanément utilisateur et partenaire : les rôles s'accumulent (`user.getRoles().add(role)`), `USER` n'est jamais retiré, et le profil social (`user_profiles`) reste attaché au même `authUserId`. Le modèle le permet ; aucune interface mobile ne permet toutefois de basculer explicitement entre les deux parcours, en dehors de la lecture de `user_type === 'partner'` dans `(tabs)/_layout.tsx` et `(tabs)/profile`.

---

## A4. Tableau de bord partenaire — fonction par fonction

| Fonction | Écran | Appels réels | Endpoint backend | Statut de synthèse |
|---|---|---|---|---|
| Profil de l'entreprise (nom, description, coordonnées) | `dashboard.tsx`, `settings.tsx` | `GET /partners/me` | `PartnerController.java:55` | **PARTIEL** — lecture seule ; `PUT /partners/me` existe des deux côtés mais aucun écran ne l'appelle ; `status` comparé à `VERIFIED` (inexistant) |
| Logo, catégories, horaires du partenaire | — | aucun | **aucun champ backend** (`PartnerRequest` n'a ni logo, ni catégories, ni horaires) | **ABSENT** des deux côtés |
| Établissements et lieux | `establishments.tsx`, `(partner)/add-place-step1…4` | `GET /places/me`, `GET /categories`, `GET /regions`, `GET /cities/region/{id}`, `GET /partners/me`, `POST /places` | `place-service` `PlaceController` | **PARTIEL** — création conditionnée à `APPROVED` (donc jamais atteignable, A2.5) ; `PUT /api/v1/places/{id}` jamais appelé ; horaires, description, e-mail de contact et pays collectés mais non envoyés (`add-place-step4.tsx:46-56`, avertissement assumé à la ligne 70) |
| Offres / produits / catalogue | `(partner)/offer.tsx` | **aucun** — alimente `usePartnerStore.offerForm` (`features/partner/partner.store.ts:51-53`) | `catalog-service` `/api/v1/catalog/assets` (POST réservé à l'administration) | **MAQUETTE** |
| Œuvres d'artisans (`artwork`) | `artworks.tsx`, `artworks/[id].tsx`, `(create)/artwork/*` | `GET /artworks`, `/artworks/{id}`, `/artworks/{id}/{history,media,related}`, `POST /artworks`, `POST /artwork-offers`, `GET /artwork-offers/{artworkId}` | `catalog-service`, `commerce-service` | **FONCTIONNEL** |
| Commandes d'œuvres (vendeur) | `artwork-orders.tsx`, `artwork-orders/[id].tsx` | `GET /artisan/orders/{id}`, `PATCH /artisan/orders/{id}/status` | `commerce-service` `ArtworkCommerceController` | **PARTIEL** — `GET /api/v1/artisan/orders` (liste paginée) **n'est pas appelé** ; seule la fiche unitaire l'est |
| Profil artisan | `artisan-profile.tsx`, `(profile)/become-artisan.tsx` | `GET /partners/me/artisan-profile`, `POST /partners/me/artisan-profile`, `GET /artisan-specialties` | `ArtisanController.java:2` | **PARTIEL** — `PUT /partners/me/artisan-profile` jamais appelé (aucune modification possible) ; `avatarUrl`/`coverImageUrl` lus côté mobile mais absents de tous les DTO |
| Réservations | `reservations.tsx` | **aucun** | `GET /api/v1/bookings/partner/me`, `GET /api/v1/booking-management/bookings`, `/stats`, `/{id}`, `POST /{id}/cancel`, `/{id}/complete` | **MAQUETTE** — `mockData.reservations`, liste vide hors démo (`reservations.tsx:20`) alors que 6 endpoints existent |
| Sorties / événements | `events.tsx` | `GET /events/organized/me` | `event-service` | **PARTIEL** — `supports_ticketing: false` **en dur** (`events.tsx:34`) : le bouton « billetterie » de la carte ne s'affiche jamais (`:50`) ; `PUT /api/v1/events/{id}` et `PATCH /api/v1/events/{id}/status` jamais appelés |
| Billetterie — types de billets | `event/[id]/tickets.tsx`, `ticket-create.tsx` | `GET /partners/{pid}/tickets/events/{eid}/types`, `PUT /partners/{pid}/tickets/configuration`, `POST /partners/{pid}/tickets/configurations/{cid}/types` | `ticket-service` `interfaces/rest/PartnerTicketController.java:8-10` | **FONCTIONNEL**, mais accessible seulement par URL directe (cf. ligne précédente) |
| Billetterie — commandes | `event/[id]/ticket-orders.tsx` | `ticketingApi.getEventTicketOrders()` → rejet explicite `unavailable()` (`ticketing.api.ts:130-131`) | aucun endpoint partenaire **actif**. `GET /api/v1/tickets/orders` existe mais dans `presentation/controller/UserTicketController.java`, annoté **`@Profile("legacy-ticket-api")`** donc inactif par défaut | **MAQUETTE** |
| Billetterie — analytique | `event/[id]/tickets.tsx` (encarts), `event/[id]/analytics.tsx` | `GET /analytics/partners/{pid}/ticket-events/{eid}` ; `analytics.tsx` n'appelle rien | `analytics-service` | **PARTIEL** |
| Billetterie — contrôle par QR | `event/[id]/ticket-scans.tsx` | `POST /tickets/scan` | `ticket-service` `interfaces/rest/ScanController.java:29` | **FONCTIONNEL** pour le scan. **Historique et statistiques non raccordés** : `getTicketScanHistory()` rejette (`ticketing.api.ts:150-151`) alors que `GET /api/v1/tickets/scans/stats/{eventId}` existe et est actif (`ScanController.java:63`) |
| Staff / collaborateurs d'événement | `event/[id]/staff.tsx` | `GET /partners/{pid}/tickets/events/{eid}/staff`, `POST /partners/{pid}/staff/invitations`, `POST /partners/{pid}/tickets/staff`, `PUT …/staff/{assignmentId}/role`, `DELETE …/staff/{assignmentId}` | `ticket-service`, `partner-service` `PartnerStaffController` | **FONCTIONNEL** |
| Rôles et permissions du staff | — | aucun | `POST /api/v1/partners/{pid}/staff/roles`, `GET …/staff/audit`, `DELETE …/staff/{userId}`, `POST …/staff/invitations/accept` | **BACKEND_SEUL** — aucun écran ne crée de rôle ni n'accepte une invitation, alors que `POST …/staff/invitations` exige un `roleId` existant |
| Promotions | `promotions.tsx`, `promotion-create.tsx` | `GET/POST/PUT/POST-disable /commerce/partners/{pid}/promotions…` | `commerce-service` `PartnerPromotionController.java:114` | **FONCTIONNEL** |
| Campagnes publicitaires | `campaigns.tsx`, `campaign-create.tsx`, `campaign/[id].tsx` | `GET/POST/PUT /campaigns`, `POST /campaigns/{id}/{submit,pause,resume,cancel}`, métriques | `campaign-service` | **FONCTIONNEL** |
| Publicités servies | composants de feed sponsorisé | `POST /ads/impressions`, `/clicks`, `/conversions` | `ads-delivery-service` | **PARTIEL** — `POST /api/v1/ads/select` jamais appelé |
| Crédits publicitaires | — | aucun | `GET /api/v1/partners/{pid}/operations/advertising-credits` | **BACKEND_SEUL** |
| Statistiques | `statistics.tsx`, `artisan-statistics.tsx` | `GET /analytics/partners/{id}/dashboard`, `GET /analytics/artisans/me` | `analytics-service` | **PARTIEL** — « Sources de trafic » en dur et visible en démo seulement (`statistics.tsx:28-36`) ; l'endpoint `dashboard` ne fournit pas cette dimension |
| Paiements, encaissements, versements Mobile Money | `finance.tsx`, `transaction/[id].tsx` | `GET /commerce/partners/{pid}/finance/{summary,transactions,transactions/{id}}` | `commerce-service` `PartnerFinanceController.java:25` | **PARTIEL** — lecture du grand livre uniquement, devise forcée `XAF` (`useFinance.ts:15-17`). **Aucun versement** : `payment-service` n'expose aucun endpoint de *payout* partenaire, et le mobile n'appelle aucun endpoint `payment-service` côté partenaire |
| Préférences de facturation | — | aucun | `GET/PUT /api/v1/partners/{pid}/operations/billing-preferences` | **BACKEND_SEUL** |
| Statistiques commerciales consolidées | — | aucun | `GET /api/v1/partners/{pid}/operations/commercial-statistics` | **BACKEND_SEUL** |
| Avis clients et réponses | `reviews.tsx` | **aucun** | `GET /api/v1/reviews/{targetType}/{targetId}`, `/aggregate`, `GET /api/v1/interactions/places/{placeId}/reviews` ; **aucun endpoint de réponse du partenaire à un avis** | **MAQUETTE** — avis en dur, liste vide hors démo, et la réponse rédigée dans la fenêtre modale n'est écrite que dans l'état React (`reviews.tsx:5`) |
| Notifications partenaire | `notifications.tsx` | `GET /notifications`, `POST /notifications/{id}/read`, `POST /notifications/read-all` | `notification-service` | **FONCTIONNEL** |
| Paramètres du compte professionnel | `settings.tsx` | `GET /partners/me` | — | **PARTIEL** — sections issues de `mockData.settingsSections` (`settings.tsx:6,36`) ; seules les navigations sont réelles |
| Dossier KYC (dépôt, suivi, soumission) | — | aucun | `GET/POST/DELETE /api/v1/partners/me/documents`, `POST /api/v1/partners/me/submit`, `GET /api/v1/partners/onboarding/requirements` | **BACKEND_SEUL** — voir A2.6 |

---

# PARTIE B — PARCOURS EXPLORATEUR (UTILISATEUR SIMPLE)

## B1. Inscription, vérification, connexion, mot de passe, session

| Fonction | Mobile (fichier:ligne) | Appel | Backend | Classe |
|---|---|---|---|---|
| Inscription e-mail (4 étapes) | `(auth)/register.tsx:101` → `auth.service.ts:183` → `auth.api.ts:22` | `POST /auth/register` | `AuthController.java:46` / `RegisterRequest.java:22` | `ÉCART_MINEUR` |
| Choix du pays | `register.tsx:35` → `country.api.ts:15` | `GET /countries` | `CountryController` | `CONFORME` |
| Configuration du pays (langues, fuseau, indicatif, `features.registrationEnabled`) | `register.tsx:36` → `country.api.ts:18` | `GET /countries/{code}/configuration` | `CountryController` | `CONFORME` |
| Choix de la ville | `register.tsx:37` → `country.api.ts:24` | `GET /countries/{code}/cities` | `CountryController` | `CONFORME` |
| Vérification de l'e-mail (OTP) | `(auth)/verify-code.tsx:67` → `auth.api.ts:42,45` | `POST /auth/email/verification/request`, `POST /auth/email/verification/confirm` | `AuthController.java:77,83` | `CONFORME` |
| Connexion | `auth.service.ts:179` → `auth.api.ts:14` | `POST /auth/login` | `AuthController.java:52` | `CONFORME` |
| Mot de passe oublié | `useAuth.ts:93` → `auth.api.ts:51` | `POST /auth/password/forgot` | `AuthController.java:88` | `CONFORME` |
| Réinitialisation | `(auth)/reset-password.tsx:27` → `auth.api.ts:54` | `POST /auth/password/reset` | `AuthController.java:94` | `CONFORME` |
| Changement de mot de passe | `useSecurity.ts:21` → `auth.api.ts:70` | `PUT /auth/password` | `AuthController.java:111` | `CONFORME` |
| Déconnexion | `auth.service.ts:222` → `auth.api.ts:35` | `POST /auth/logout` | `AuthController.java:105` | `CONFORME` |
| Profil de session | `auth.service.ts:127` → `auth.api.ts:37` | `GET /auth/me` | `AuthController.java:100` | `CONFORME` |
| Rafraîchissement du jeton | `client.ts:286` (intercepteur) et `auth.api.ts:39` | `POST /auth/refresh` | `AuthController.java:72` | `CONFORME` |
| Liste des sessions | `useSecurity.ts:9` → `auth.api.ts:76` | `GET /auth/sessions` | `AuthController.java:128` | `ÉCART_MINEUR` |
| Révocation d'une session | `useSecurity.ts:15` → `auth.api.ts:78` | `DELETE /auth/sessions/{id}` | `AuthController.java:133` | `CONFORME` |
| Désactivation du compte | `auth.api.ts:73` | `POST /auth/account/deactivate` | `AuthController.java:120` | **`NON_RACCORDÉ`** — fonction jamais appelée |

**Détail des écarts**

- *Inscription* : `registerSchema` (`src/utils/validation.ts:12-33`) impose un `username` (3 à 30 caractères, `^[a-z0-9_]+$`), dérivé automatiquement du nom affiché (`register.tsx:56-60`). Ce champ est envoyé dans le corps par `useAuth.register` mais **`RegisterRequest` ne le déclare pas** : Jackson l'ignore silencieusement. Confirmation du constat M-030 du RAPPORT_13. Conséquence réelle : `GET /api/v1/users/me` construit le profil avec `displayName = token.claim("email")` (`UserProfileController.java:44`), donc **le profil social d'un nouvel explorateur porte son adresse e-mail comme nom affiché**, et non le nom saisi. Le nom affiché saisi au formulaire n'est persisté nulle part (voir aussi A2.4, `displayName`).
- *Téléphone* : contrairement au formulaire partenaire, l'inscription explorateur construit le E.164 à partir de l'indicatif du pays (`register.tsx:99` : `` `${configuration.data.callingCode}${phone.replace(/^0+/,'')}` ``). C'est le comportement correct, et il manque au formulaire partenaire.
- *Sessions* : `SessionResponse` (`auth-service/dto/SessionResponse.java:138`) expose `id, expiresAt, revokedAt, active`. Le commentaire de `auth.api.ts:81` note explicitement l'absence de métadonnées d'appareil, d'IP et de géolocalisation. L'écran de sécurité ne peut donc pas dire *où* une session est ouverte.
- *Turnstile* : `ENV.TURNSTILE_ENABLED` conditionne le widget (`register.tsx:30,100`). `EXPO_PUBLIC_TURNSTILE_ENABLED` et `EXPO_PUBLIC_TURNSTILE_SITE_KEY` ne figurent pas dans `eas.json` → en production, la protection anti-robot est **désactivée côté client** alors que `AntiBotVerifier` peut l'exiger côté serveur (`TURNSTILE_REQUIRED`).

**Statut de synthèse du domaine : FONCTIONNEL**, avec perte du nom affiché à l'inscription.

## B2. Connexions tierces (Google, Apple, Microsoft)

| Fournisseur | Mobile | Appel | Route Gateway | Chemin public Gateway | Classe |
|---|---|---|---|---|---|
| Google | `useGoogleIdToken.ts` → `auth.api.ts:61,67` | `POST /auth/oauth/google` | `routes[0]` | **oui** (`SecurityConfig.java:38`) | `CONFORME` |
| Apple | `useAppleIdToken.ts` → `auth.api.ts:61` | `POST /auth/oauth/apple` | `routes[0]` | **oui** (`SecurityConfig.java:39`) | `CONFORME` |
| Microsoft | `useMicrosoftIdToken.ts:40` → `auth.api.ts:61` | `POST /auth/oauth/microsoft` | `routes[0]` | **NON** | **`ÉCART_BLOQUANT`** |

Le contrôleur `AuthController.java:67` expose bien `POST /api/v1/auth/oauth/microsoft`, et `client.ts:119` classe ce chemin comme public côté mobile (il n'envoie donc **aucun** jeton `Authorization`). Mais `PUBLIC_AUTH_PATHS` (`api-gateway/.../SecurityConfig.java:34-43`) ne contient que `google` et `apple`. La règle `.anyRequest().authenticated()` s'applique donc à `/api/v1/auth/oauth/microsoft` : la Gateway répond **401** avant même d'atteindre auth-service. **La connexion Microsoft est inutilisable**, sur les trois écrans qui la proposent (`register.tsx:112`, `login.tsx`, `register-partner.tsx:131`).

Côté configuration : `EXPO_PUBLIC_MICROSOFT_CLIENT_ID` et les trois `EXPO_PUBLIC_GOOGLE_*_CLIENT_ID` ne sont pas déclarés dans `eas.json` (voir C2). Dans un build de production, `useGoogleIdToken` et `useMicrosoftIdToken` renvoient donc leur message « non configurée » et seule la connexion Apple reste opérationnelle.

**Statut de synthèse du domaine : PARTIEL.**

## B3. Centres d'intérêt et préférences

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Lecture des centres d'intérêt | `interests.api.ts:9` | `GET /users/me` | `UserProfileController.java:41` | `CONFORME` |
| Enregistrement | `interests.api.ts:10` | `PUT /users/me/interests` `{categoryCodes, completeOnboarding}` | `UserProfileController.java:69` / `UpdateInterestsRequest` | `CONFORME` |
| Trace d'activité | `interests.api.ts:11` | `POST /users/me/activity?login=…` | `UserProfileController.java:76` | `CONFORME` |
| Localisation | `country.api.ts:27`, `settings.api.ts:56` | `PATCH /users/me/location` | `UserProfileController.java:85` | `CONFORME` |
| Langue | `country.api.ts:29` | `PATCH /users/me/language` | `UserProfileController.java:98` | `CONFORME` |
| Préférences de découverte | `country.api.ts:31` | `PATCH /users/me/discovery-preferences` | `UserProfileController.java:110` | `ÉCART_MINEUR` |
| Préférences générales | `settings.api.ts:51` | `PATCH /users/me/preferences` | `UserProfileController.java:61` | **`NON_RACCORDÉ`** — fonction jamais appelée par un écran |

*Écart mineur* : `updateDiscoveryPreferences` retire `contentLanguages` du corps avant l'envoi (`country.api.ts:32`) parce que `UpdateDiscoveryPreferencesRequest` ne l'accepte pas ; la langue de contenu doit passer par `PATCH /users/me/language`. L'appelant croit pouvoir la modifier là et elle est silencieusement perdue.

**Statut de synthèse : FONCTIONNEL.**

## B4. Feed, publications, interactions, stories

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Feed « Pour vous » / « Abonnements » | `feed.api.ts:221` | `GET /feed?page&size=20&audience=FOR_YOU\|FOLLOWING` | `FeedController.java:2` / `FeedPage`, `FeedItem`, `FeedAudience` | `CONFORME` |
| Résolution des auteurs | `social.api.ts:116` | `GET /users/social/identities?authUserIds=…` | `SocialGraphController.java:53` | `CONFORME` |
| Métadonnées média du feed | `media.api.ts:56` | `GET /media/batch?ids=…` (≤ 50) | `MediaController.java:87` | `CONFORME` |
| Résumés d'interaction (lot) | `feed.api.ts:235` | `POST /interactions/posts/summaries` | `interaction-service` | `CONFORME` |
| Résumé d'interaction (repli unitaire) | `feed.api.ts:243` | `GET /interactions/posts/{id}/summary` | `interaction-service` | `CONFORME` |
| « J'aime » / retrait | `feed.api.ts:271,276` | `PUT`/`DELETE /interactions/posts/{id}/like` + `Idempotency-Key` | `interaction-service` | `CONFORME` |
| Enregistrer / retirer | `feed.api.ts:281,286` | `PUT`/`DELETE /interactions/posts/{id}/favorite` | `interaction-service` | `CONFORME` |
| Fiche publication + commentaires | `feed.api.ts:293-295` | `GET /posts/{id}`, `/interactions/posts/{id}/summary`, `/interactions/posts/{id}/comments?limit=50` | `PostController.java:23`, `interaction-service` | `CONFORME` |
| Ajouter un commentaire / réponse | `feed.api.ts:324` | `POST /interactions/posts/{id}/comments` `{parentId, body}` | `interaction-service` | `CONFORME` |
| Aimer un commentaire | `feed.api.ts:335,338` | `PUT`/`DELETE /interactions/comments/{id}/like` | `interaction-service` | `CONFORME` |
| Partager | `feed.api.ts:341` | `POST /interactions/posts/{id}/shares` `{channel:'NATIVE_SHARE'}` | `interaction-service` | `CONFORME` |
| Vue de publication | `feed.api.ts:349` | `POST /interactions/posts/{id}/view` | `interaction-service` | `CONFORME` |
| Signaler | `moderation.api.ts:104` | `POST /moderation/reports` | `moderation-trust-service` | `ÉCART_MINEUR` |
| Créer une publication | `post.api.ts:47,61` | `POST /posts` puis `POST /posts/{id}/publish` | `PostController.java:8,14` / `PostRequest` | `ÉCART_MINEUR` |
| Supprimer une publication | `post.api.ts:70` | `DELETE /posts/{id}` | `PostController.java:21` | `CONFORME` |
| Stories actives | `story.api.ts:93` | `GET /stories` | `StoryController.java:33` | `CONFORME` |
| Fiche story | `story.api.ts:109` | `GET /stories/{id}` | `StoryController.java:50` | `CONFORME` |
| Créer une story | `story.api.ts:118` | `POST /stories` + `Idempotency-Key` | `StoryController.java:85` / `StoryRequest` | `ÉCART_MINEUR` |
| Marquer une story vue | `story.api.ts:147` | `POST /stories/{id}/view` | `StoryController.java:67` | `CONFORME` |
| Supprimer une story | — | — | `DELETE /api/v1/stories/{id}` | **`NON_RACCORDÉ`** |
| Modifier une publication | — | — | `PUT /api/v1/posts/{id}`, `PATCH /api/v1/posts/{id}/visibility`, `POST /api/v1/posts/{id}/archive` | **`NON_RACCORDÉ`** |
| Supprimer un commentaire | — | — | `DELETE /api/v1/interactions/comments/{id}`, `PUT /api/v1/interactions/comments/{id}` | **`NON_RACCORDÉ`** |
| Feed sponsorisé (fonction morte) | `sponsored-feed.api.ts:4` | `GET /feed/sponsored` | **aucun endpoint** (`feed-service` n'expose que `GET /api/v1/feed`) | **`ENDPOINT_ABSENT`** |

**Détail des écarts**

- *Création de publication* : `PostRequest` accepte 10 champs géographiques et linguistiques (`countryCode`, `adminLevel1Id`, `adminLevel2Id`, `cityId`, `localityId`, `latitude`, `longitude`, `languageCode`) ; le mobile n'en envoie **aucun** (`post.api.ts:47-54`). Pour une application multi-pays dont le feed et la découverte sont géolocalisés, chaque publication créée depuis le mobile naît sans géographie. Même constat pour `POST /stories` (`StoryRequest` : 8 champs géographiques, aucun envoyé).
- *Signalement* : l'union `ReportTargetType` du mobile compte 19 valeurs et `ReportReason` 19 valeurs (`moderation.api.ts:93-94`). Aucun des codes d'erreur de l'endpoint — `REPORT_ALREADY_OPEN`, `REPORT_TARGET_NOT_FOUND`, `REPORT_NOT_FOUND` — n'est traduit dans `errors.ts`.
- *`cardType`* : `FeedItem.cardType` est renvoyé par le backend et n'est pas lu par `mapFeedItem` ; le type de carte est redéduit du nombre de médias (`feed.api.ts:192`).

**Statut de synthèse : FONCTIONNEL en lecture et en interaction, PARTIEL en création (géographie perdue) et en édition (modification, archivage, suppression de commentaire absents).**

## B5. Explorer, recommandations, recherche, lieux

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Recommandations | `recommendations.api.ts:22` | `GET /recommendations?lat&lng&languageCodes&ctx&page&size` | `recommendation-service` | `CONFORME` |
| Tendances | `discovery.api.ts:5`, `explore.api.ts:68` | `GET /discovery/trending` | `discovery-service` | `CONFORME` |
| Recherche unifiée | `discovery.api.ts:4`, `places.api.ts:198` | `GET /discovery/search` | `discovery-service` | `CONFORME` |
| Régions | `explore.api.ts:50`, `places.api.ts:152` | `GET /regions` | `place-service` | `CONFORME` |
| Catégories | `explore.api.ts:63`, `places.api.ts:151` | `GET /categories` | `place-service` | `CONFORME` |
| Villes d'une région | `places.api.ts:153` | `GET /cities/region/{regionId}` | `place-service` | `CONFORME` |
| Lieux à proximité | `places.api.ts:190` | `GET /places/nearby?lat&lng&radiusKm&limit` | `place-service` | `CONFORME` |
| Fiche de lieu | `places.api.ts:219` | `GET /places/{id}` | `place-service` | `CONFORME` |
| Itinéraire | `maps.api.ts:4` | `POST /maps/route`, `GET /places/directions`, `GET /maps/geocode`, `GET /maps/reverse-geocode` | `discovery-service`, `place-service` | `CONFORME` |
| Suggestion de lieu | `places.api.ts:168,177,179` | `POST /place-suggestions`, `POST /place-suggestions/check-duplicates`, `GET /place-suggestions/me` | `place-service` | `CONFORME` |
| Plans d'aventure | `adventure.api.ts:55-66` | `POST /explore/adventure-plans/preview`, `POST`, `GET`, `GET /{id}`, `DELETE /{id}`, `POST /{id}/recommendations/{rid}/skip` | `recommendation-service` | `CONFORME` |
| Expériences (catalogue) | `experiences.api.ts:73` | `GET /catalog/assets/{id}` | `catalog-service` | `CONFORME` |
| Avis d'une cible | `reviews.api.ts:32,34,36` | `GET /reviews/{targetType}/{targetId}`, `/aggregate`, `/eligibility` | `VerifiedReviewController.java:72,78,41` | `ÉCART_MINEUR` |
| Déposer un avis | `reviews.api.ts:38` | `POST /reviews` + `Idempotency-Key` | `VerifiedReviewController.java:32` | `CONFORME` |
| Supprimer un avis | `reviews.api.ts:39` | `DELETE /reviews/{id}` + `Idempotency-Key` | `VerifiedReviewController.java:57` | `CONFORME` |
| Signaler un avis | `reviews.api.ts:40` | `POST /reviews/{id}/report` | `VerifiedReviewController.java:65` | `CONFORME` |
| Modifier un avis | — | — | `PUT /api/v1/reviews/{id}` | **`NON_RACCORDÉ`** |
| Favoris génériques | `generic-interactions.api.ts:28,30,32` | `PUT`/`DELETE /interactions/favorites/{targetType}/{targetId}`, `GET /interactions/favorites` | `interaction-service` | `CONFORME` |
| Intéressé / pas intéressé | `generic-interactions.api.ts:24,26` | `PUT`/`DELETE /interactions/feedback` | `interaction-service` | `CONFORME` |
| Interactions génériques (statut, création, suppression, liste « me ») | `generic-interactions.api.ts:34-44` | `GET/POST/DELETE /interactions/{targetType}/{targetId}/{type}`, `GET /interactions/{targetType}/{type}/me`, `GET …/comments` | `interaction-service` | `CONFORME` |
| Collections | `collections.api.ts:119,124,141,180` | `GET /collections/{id}`, `POST /collections`, `PUT /collections/{id}`, `GET /collections/summaries` | `catalog-service` | `ÉCART_MINEUR` |
| Ajout / retrait d'un lieu d'une collection | — | — | `POST /api/v1/collections/places`, `DELETE /api/v1/collections/{cid}/places/{assetId}`, `PATCH …` | **`NON_RACCORDÉ`** |
| Check-in | — | — | `POST /api/v1/checkins`, `GET /api/v1/checkins/me` | **`NON_RACCORDÉ`** |

**Détail des écarts**

- *Avis* : `ReviewResponse` (`interaction-service/.../ReviewResponse.java:8`) ne contient **ni nom ni avatar de l'auteur**, seulement `userId`. Les listes d'avis du mobile ne peuvent donc pas afficher qui a écrit l'avis sans une résolution d'identité supplémentaire, qu'elles ne font pas. Par ailleurs `reviews.api.ts:32` envoie `sort=createdAt,desc` dans l'URL et `page`/`size` : c'est bien le format `Pageable` de Spring, donc accepté.
- *Collections* : `GET /api/v1/collections` (liste des collections de l'utilisateur) et `GET /api/v1/collections/public` ne sont pas appelés ; le mobile ne lit que `/collections/summaries` et les fiches unitaires.

**Statut de synthèse : FONCTIONNEL pour la découverte et la lecture ; PARTIEL pour les collections (pas d'ajout de lieu) et les avis (auteur non affichable).**

## B6. Sorties : détail, inscription, groupe, billetterie, paiement

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Sorties à venir | `events.api.ts:119` | `GET /events/upcoming` | `event-service` | `CONFORME` |
| Mes sorties organisées | `events.api.ts:122` | `GET /events/organized/me?page&size` | `event-service` | `CONFORME` |
| Fiche sortie | `events.api.ts:128-129` | `GET /events/{id}` + `GET /events/me?limit=100` | `event-service` | `CONFORME` |
| Inscription à une sortie | `events.api.ts:137` | `POST /events/{id}/register` | `event-service` | `CONFORME` |
| Désinscription | `events.api.ts:143` | `DELETE /events/{id}/unregister` | `event-service` | `CONFORME` |
| Inviter à une sortie | `events.api.ts:150` | `POST /events/{id}/invitations` `{userId}` | `EventInvitationRequest` | `CONFORME` |
| Créer une sortie | `events.api.ts:96` | `POST /events` + `Idempotency-Key` | `EventRequest` | `ÉCART_MINEUR` |
| Groupe de discussion de la sortie | `chat.api.ts:247` | `GET /messaging/outings/{outingId}/group` | `MessagingController:11` | `CONFORME` |
| Types de billets publics | `ticketing.api.ts:154` | `GET /tickets/events/{eventId}/types` | `PublicTicketTypeController.java:18` | `CONFORME` |
| Réservation + commande (Mobile Money) | `ticketing.api.ts:170,180,193` | `POST /tickets/hold` + `Idempotency-Key`, `POST /tickets/orders`, `DELETE /tickets/hold/{id}` en compensation | `UserTicketController.java:40,74,67` | `ÉCART_MINEUR` |
| Suivi de commande | `ticketing.api.ts:163` | `GET /tickets/orders/{orderId}` | `UserTicketController.java:104` | `CONFORME` |
| Mes billets | `ticketing.api.ts:205` | `GET /tickets/my-tickets?status` | `UserTicketController.java:147` | `CONFORME` |
| Fiche billet et QR | `ticketing.api.ts:209,212` | `GET /tickets/{id}`, `GET /tickets/{id}/qr` | `UserTicketController.java:168,178` | `CONFORME` |
| Mes commandes de billets | — | — | `GET /api/v1/tickets/my-orders` | **`NON_RACCORDÉ`** |
| Participants d'une sortie | — | — | `GET /api/v1/events/{id}/participants`, `GET /api/v1/events/{id}/invitations`, `DELETE /api/v1/events/{id}/invitations/{userId}` | **`NON_RACCORDÉ`** |
| Paiement hors billetterie | — | — | `GET /api/v1/payments/mine`, `/{id}`, `/{id}/refunds`, `POST /{id}/refunds` | **`NON_RACCORDÉ`** — aucun écran mobile n'appelle payment-service |

**Détail des écarts**

- *Mobile Money* : `POST /tickets/orders` exige `operator` conforme à `mtn|orange|moov|airtel|mpesa|wave|free|tmoney|afrimoney` et `phoneNumber` en E.164 (`UserTicketController.java:215-216`). Côté mobile, la liste des opérateurs est **entièrement pilotée par la variable de build `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG`** (`features/payments/cash-in.ts:14-21`) ; en son absence, `cashInOperatorsForCountry()` renvoie un tableau vide et **aucun opérateur n'est sélectionnable**. Cette variable n'est pas déclarée dans `eas.json` (voir C2) : en l'état, l'achat de billet est impossible dans un build de production.
- *Jeton sans pays* : `UserTicketController.countryClaim()` (`:219-227`) lève `TokenRefreshRequiredException` si le JWT ne porte pas la revendication `country`. Le code d'erreur `TOKEN_REFRESH_REQUIRED` **n'est pas traduit** dans `errors.ts`, et le mobile ne déclenche pas de rafraîchissement sur ce code : l'utilisateur voit un message générique et reste bloqué.
- *Création de sortie* : le mobile exige un `placeId` et une capacité avant l'envoi (`add-event-step4.tsx:40`), alors que `EventRequest` accepte un lieu libre (`locationName`, `locationAddress`, `locationLatitude`, `locationLongitude`) ; il n'envoie ni `virtual`, ni `accessibleCountries`, ni les champs géographiques, ni `socialDistribution` (dont la réponse est pourtant lue par `mapEvent`, `events.api.ts:88-95`).

**Statut de synthèse : FONCTIONNEL pour l'inscription et la consultation ; PARTIEL pour la billetterie (dépendance de configuration non satisfaite) ; ABSENT pour l'historique de paiements et les remboursements.**

## B7. Réservations (booking-service)

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Liste des activités | `places.api.ts:238` | `GET /activities` | `booking-service` | `CONFORME` |
| Fiche d'activité | `places.api.ts:243` | `GET /activities/{activityId}` | **aucun endpoint** — `booking-service` n'expose que `GET /api/v1/activities` et `GET /api/v1/activities/{activityId}/availability` | **`ENDPOINT_ABSENT`** |
| Fiche de réservation | `places.api.ts:246` | `GET /bookings/{bookingId}` | `booking-service` | `CONFORME` |
| Créer une réservation | `places.api.ts:249` | `POST /bookings` | `booking-service` | `CONFORME` |
| Mes réservations | `profile.api.ts:232` → `useProfile.ts:69` | `GET /bookings/me?page&size` | `booking-service` | `CONFORME` |
| Annuler une réservation | `profile.api.ts:237` → `useProfile.ts:81` | `POST /bookings/{id}/cancel` `{reason}` + `Idempotency-Key` | `booking-service` | `CONFORME` |
| Mes avis déposés | `profile.api.ts:247` → `useProfile.ts:96` | `GET /interactions/users/{authUserId}/reviews` | `interaction-service` | `ÉCART_MINEUR` |
| Terminer une réservation, historique | — | — | `POST /api/v1/bookings/{id}/complete`, `GET /api/v1/bookings/{id}/history` | **`NON_RACCORDÉ`** |
| Disponibilités d'une activité | — | — | `GET /api/v1/activities/{activityId}/availability` | **`NON_RACCORDÉ`** |

*Écart mineur* : `getUserReviews` lit `/interactions/users/{userId}/reviews` avec le `USER_ID` du stockage sécurisé, qui vaut `AuthResponse.user.id`, c'est-à-dire l'`authUserId` — identifiant correct, puisque `ReviewEntity.userId` est alimenté par `authentication.getName()`. En revanche le mappage fabrique `helpful_count: 0` et un lieu vide (`emptyPlace(review.placeId, 'Lieu non renseigné')`) : le nom du lieu évalué n'est jamais résolu.

**Statut de synthèse : PARTIEL.** La création, la liste et l'annulation fonctionnent ; les disponibilités (donc le choix d'un créneau avant de réserver), l'achèvement et l'historique ne sont pas raccordés, et la fiche d'activité appelle un chemin inexistant.

## B8. Messagerie (REST et WebSocket)

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Boîte de réception | `chat.api.ts:199` | `GET /messaging/conversations` | `MessagingController:8` → `List<ConversationSummary>` | `CONFORME` |
| Historique d'une conversation | `chat.api.ts:220` | `GET /messaging/conversations/{id}/messages?limit=50&before&beforeId` | `MessagingController:16` → `MessageSlice` | `CONFORME` |
| Envoi d'un message | `chat.api.ts:268` | `POST /messaging/conversations/{id}/messages` `{clientMessageId, type, body, attachmentIds, replyToMessageId}` | `MessagingController:15` | `ÉCART_MINEUR` |
| Accusé de lecture | `chat.api.ts:290` | `POST /messaging/conversations/{id}/read/{messageId}` | `MessagingController:19` | `CONFORME` |
| Conversation directe | `chat.api.ts:296` | `POST /messaging/conversations` `{type:'DIRECT', title:null, participantIds:[…]}` | `MessagingController:5` | `CONFORME` |
| Contacter un partenaire | `chat.api.ts:307` | `POST /messaging/conversations/partner/{partnerId}` | `MessagingController:6` | `CONFORME` |
| Groupe de sortie | `chat.api.ts:247` | `GET /messaging/outings/{outingId}/group` | `MessagingController:11` | `CONFORME` |
| Temps réel | `services/socket/reverb.client.ts:71,116` | WS `ws(s)://…/ws/messaging`, STOMP `CONNECT` avec `Authorization: Bearer`, `SUBSCRIBE /user/queue/messaging` | `WebSocketConfig.java:31,34,37` ; émission par `convertAndSendToUser(recipient,"/queue/messaging",…)` (`KafkaWebSocketEventAdapter.java:6`) ; enveloppe `RealtimeEvent(eventId, eventType, eventVersion, occurredAt, correlationId, payload)` lue comme `{eventType, payload}` | `CONFORME` |
| Contacter un artisan | — | — | `POST /api/v1/messaging/conversations/artisan/{artisanId}` | **`NON_RACCORDÉ`** |
| Modifier / supprimer un message | — | — | `PATCH /api/v1/messaging/messages/{id}`, `DELETE /api/v1/messaging/messages/{id}` | **`NON_RACCORDÉ`** |
| Gestion des membres d'un groupe | — | — | `POST /api/v1/messaging/conversations/{id}/members`, `DELETE …/members/{userId}`, `POST …/leave` | **`NON_RACCORDÉ`** |
| Boîte de réception paginée | — | — | `GET /api/v1/messaging/conversations/page` | **`NON_RACCORDÉ`** |

**Détail des écarts**

- *Pièces jointes* : `chat.api.ts:271` envoie toujours `attachmentIds: []`. Le type `MEDIA` est donc envoyable sans pièce jointe, et aucun écran ne permet d'attacher un média à un message, alors que `mapBackendMessage` sait afficher les pièces jointes reçues (`chat.api.ts:104-110`).
- *Champs ignorés* : `MessageView.editedAt` et `ConversationView.ownerId`/`members[].role` sont renvoyés mais non exploités par la boîte de réception.
- *WebSocket, point de configuration* : la valeur par défaut de `MESSAGING_WS_URL` cible **le port 8104 du service de messagerie en direct**, et non la Gateway (`src/config/env.ts:16-21`). En production, `assertProductionUrl` impose `wss://api.yeyamo.com/ws/messaging` (`env.ts:42`), ce qui correspond bien à `routes[72]` (`Path=/ws/messaging`, `uri=lb:ws://messaging-service`) et au chemin public de la Gateway (`SecurityConfig.java:78-82`). Le garde-fou de production est donc correct.

**Statut de synthèse : FONCTIONNEL pour la conversation à deux et le temps réel ; PARTIEL pour les groupes (aucune gestion de membres) et les pièces jointes.**

## B9. Notifications

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Liste | `notifications.api.ts:107` | `GET /notifications` | `NotificationController` → `NotificationSlice` | `ÉCART_MINEUR` |
| Non lues | `notifications.api.ts:115` | `GET /notifications/unread` | idem | `ÉCART_MINEUR` |
| Compteur | `notifications.api.ts:144` | `GET /notifications/unread/count` | `UnreadCountResponse(count)` | `CONFORME` |
| Marquer lue | `notifications.api.ts:122` | `POST /notifications/{id}/read` | `NotificationController` | `CONFORME` |
| Tout marquer lu | `notifications.api.ts:129` | `POST /notifications/read-all` | `ReadAllResponse(updated)` | `CONFORME` |
| Supprimer | `notifications.api.ts:136` | `DELETE /notifications/{id}` | `NotificationController` | `CONFORME` |
| Préférences (lecture / écriture) | `notifications.api.ts:148,152` | `GET`/`PUT /notifications/preferences` | `PreferenceRequest` | `CONFORME` |
| Enregistrement du jeton push | `push.service.ts:85` → `notifications.api.ts:155` | `POST /notifications/devices/push-token` `{token, platform, deviceId, appVersion}` | `PushTokenRequest` | `CONFORME` |
| Retrait du jeton push | `push.service.ts:97` → `notifications.api.ts:158` | `DELETE /notifications/devices/push-token/{deviceId}` | `NotificationController` | `CONFORME` |

*Écart mineur* : `getNotifications()` et `getUnreadNotifications()` n'envoient ni `page` ni `size`. Le backend applique ses valeurs par défaut (`page=0`, `size=20`) : la liste est **plafonnée à 20 notifications** et la pagination du `NotificationSlice` reçu n'est jamais utilisée.

La chaîne push est complète de bout en bout : jeton Expo obtenu avec le `projectId` EAS (`push.service.ts:75`), huit canaux Android déclarés (`push.service.ts:38-47`), envoi serveur par `infrastructure/channel/PushChannelSender.java` et relecture des accusés par `PushReceiptScheduler.java`.

**Statut de synthèse : FONCTIONNEL.**

## B10. Profil, graphe social, passeport

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Mon profil | `settings.api.ts:48` | `GET /users/me` | `UserProfileController.java:41` | `ÉCART_MINEUR` |
| Modifier mon profil | `settings.api.ts:49` | `PUT /users/me` `{displayName, avatarUrl, bio, language, visibility}` | `UpdateProfileRequest` | `CONFORME` |
| Mes publications | `profile.api.ts:141` | `GET /posts/me` | `PostController.java:26` | `CONFORME` |
| Mes « j'aime » | `profile.api.ts:148,152` | `GET /interactions/me/likes` puis `GET /posts/batch?ids=…` | `interaction-service`, `PostController.java:24` | `CONFORME` |
| Mes enregistrements | `profile.api.ts:158,162` | `GET /saves` puis `GET /posts/batch?ids=…` | `interaction-service`, `content-service` | `CONFORME` |
| Publications d'un auteur | `profile.api.ts:169` | `GET /posts/authors/{authorId}` | `PostController.java:25` | `CONFORME` |
| Mes sorties | `profile.api.ts:192` | `GET /events/me` | `event-service` | `CONFORME` |
| Statistiques sociales | `profile.api.ts:261` | `GET /users/social/stats` | `SocialGraphController` | `CONFORME` |
| Profil public | `social.api.ts:105` | `GET /users/social/profiles/{profileId}` | `SocialGraphController.java:73` | `CONFORME` |
| Recherche d'utilisateurs | `social.api.ts:132` | `GET /users/social/search?query&page&size` | `SocialGraphController` | `CONFORME` |
| Abonnés / abonnements (moi et autrui) | `social.api.ts:136,145` | `GET /users/social/[{userId}/]{followers,following}` | `SocialGraphController.java:109,…` | `CONFORME` |
| Suivre / ne plus suivre | `social.api.ts:170,174` | `POST`/`DELETE /users/social/{profileId}/follow` | `SocialGraphController.java:88,98` | `CONFORME` |
| Retirer un abonné | `social.api.ts:178` | `DELETE /users/social/followers/{userId}` | `SocialGraphController` | `CONFORME` |
| Bloquer / débloquer | `social.api.ts:200,204` | `POST`/`DELETE /users/social/{profileId}/block` | `SocialGraphController` | `CONFORME` |
| Mettre en sourdine / retirer | `social.api.ts:190,194` | `PUT`/`DELETE /users/social/{profileId}/mute` | `SocialGraphController` | `CONFORME` |
| Listes « masqués » / « bloqués » | `social.api.ts:185,190` | `GET /users/social/muted`, `/blocked` | `SocialGraphController` | `CONFORME` |
| Suggestions | `social.api.ts:154` | `GET /users/social/suggestions` | `SocialGraphController` | `ÉCART_MINEUR` |
| Activité du réseau | `social.api.ts:162` | `GET /users/social/activity` | `SocialGraphController` | `ÉCART_MINEUR` |
| Réglages sociaux | `social.api.ts:211,216` | `GET`/`PUT /users/social/settings` | `SocialGraphController` | `CONFORME` |
| Identités de messagerie | `social.api.ts:123` | `GET /users/social/messaging-identities` | `SocialGraphController.java:65` | `CONFORME` |
| Passeport, badges, XP, récompenses, missions, classement | `passport.api.ts:42-49` | `GET /me/passport/summary`, `/me/badges`, `/me/passport`, `/me/rewards`, `/me/missions`, `/me/xp/history?size=20`, `/me/leaderboard?limit=50`, `POST /me/rewards/{id}/claim` | `gamification-service`, `mission-reward-service` | `CONFORME` |
| Badges et XP (second module) | `badges.api.ts:42,59` | `GET /me/badges`, `GET /me/xp` | `gamification-service` | `ÉCART_MINEUR` |
| Catalogue de badges, séries, parrainages | — | — | `GET /api/v1/me/badges/catalog`, `/me/badges/stats`, `/me/streaks`, `/api/v1/me/referrals/*`, `POST /api/v1/referrals/*` | **`NON_RACCORDÉ`** (6 lignes regroupées) |
| Niveau de confiance | — | — | `GET /api/v1/trust`, `/trust/{subjectId}` | **`NON_RACCORDÉ`** |

**Détail des écarts**

- *`GET /users/me`* : `MyProfileResponse` expose 27 champs ; `BackendUserProfile` du mobile en déclare 25 et ignore `interestCodes`, `interestsOnboardingCompleted`, `lastLoginAt`, `lastActiveAt`. Deux modules lisent le même endpoint avec deux types partiels différents (`settings.api.ts:3` et `interests.api.ts:3`), ce qui rend l'incohérence invisible au compilateur.
- *Suggestions et activité* : les deux fonctions attendent des tableaux nus (`BackendProfileSummary[]`, `BackendActivity[]`) ; `mutual_friends_count` et le type d'activité sont fabriqués côté client (`mutual_friends_count: 0`, `type: 'follow'`, `reason: 'Suggestion Yeyamo'`) alors que `BackendActivity.activityType` est reçu et ignoré.
- *Badges* : `badges.api.ts:14-30` fabrique en dur `icon_url: ''`, `category: 'community'`, `rarity: 'common'`, `current_level: 1`, `max_level: 1`, `current_xp: 1`, `next_level_xp: 1`, `total_xp: 1`, `is_unlocked: true`. Le catalogue réel (`GET /api/v1/me/badges/catalog`) n'est jamais lu.

**Statut de synthèse : FONCTIONNEL.** C'est le domaine le mieux raccordé du mobile, et la distinction `authUserId` / `profileId` y est correctement respectée : `social.api.ts` renvoie `id = profile.id` (UUID) et `content_author_id = profile.authUserId` (`social.api.ts:57-59`), et `VerticalFeedList.tsx:146-151` résout explicitement le `profileId` de l'auteur avant d'appeler `follow`/`unfollow`, conformément au type `UUID` du chemin `/users/social/{userId}/follow`.

## B11. Culture et créateurs

| Fonction | Mobile (`culture.api.ts`) | Appel | Classe |
|---|---|---|---|
| Contenus, traductions, mot du jour, « daily », tendances, catégories | `:11,13,16,17,18,19` | `GET /culture/contents`, `/culture/contents/{id}/translations`, `/culture/daily-word`, `/culture/daily`, `/culture/trending`, `/culture/categories` | `CONFORME` (6 lignes) |
| Langues, fiche de langue, contenus et leçons d'une langue | `:20,21,22,23` | `GET /culture/languages`, `/culture/languages/{code}`, `/culture/languages/{code}/content`, `/culture/languages/{code}/lessons` | `CONFORME` (4 lignes) |
| Leçon : fiche, démarrage, tentative, achèvement | `:24,25,26,27` | `GET /culture/language-lessons/{id}`, `POST …/start`, `POST …/attempts`, `POST …/complete` | `CONFORME` (4 lignes) |
| Progression linguistique | `:28` | `GET /culture/language-progress/me[/{languageCode}]` | `CONFORME` |
| Challenges : liste, fiche, miens | `:29,30,60` | `GET /culture/challenges`, `/culture/challenges/{id}`, `/culture/challenges/me` | `CONFORME` (3 lignes) |
| Contributions : créer, modifier, soumettre, miennes | `:36,50,58,59` | `POST /culture/contributions`, `PUT /culture/contributions/{id}`, `POST …/submit`, `GET /culture/contributions/me` | `CONFORME` (4 lignes) |
| Graphe culturel | `:61,62,63` | `GET /culture-graph/cultures/{id}/explore`, `/culture-graph/languages/{code}/related`, `/culture-graph/discover` | `CONFORME` (3 lignes) |
| Rejoindre un challenge, y participer | — | `POST /api/v1/culture/challenges/{id}/join`, `POST …/submissions`, `GET …/submissions`, `DELETE /api/v1/culture/challenge-submissions/{id}` | **`NON_RACCORDÉ`** (4 lignes) |
| Supprimer une contribution, lire une contribution | — | `DELETE /api/v1/culture/contributions/{id}`, `GET /api/v1/culture/contributions/{id}`, `GET /api/v1/culture/contents/{id}` | **`NON_RACCORDÉ`** (3 lignes) |
| Médias culturels avec droits et consentement | `media.api.ts:76` | `POST /media/culture?usageType=…` (+ `copyrightOwner`, `licenseType`, `usagePermission`, `attributionRequired`, `consentStatus`, `consentRecordId`) | `CONFORME` |

**Statut de synthèse : FONCTIONNEL en lecture et en contribution ; PARTIEL pour les challenges (on peut les lire, pas y participer).**

## B12. Artisanat et commerce d'œuvres

| Fonction | Mobile | Appel | Classe |
|---|---|---|---|
| Liste et fiche d'artisan, spécialités | `artisans.api.ts:10,11,12` | `GET /artisans`, `/artisans/{id}/profile`, `/artisan-specialties` | `ÉCART_MINEUR` (3 lignes) |
| Mon profil artisan (lecture, création) | `artisans.api.ts:13,14` | `GET`/`POST /partners/me/artisan-profile` | `ÉCART_MINEUR` (2 lignes) |
| Œuvres : liste, fiche, historique, médias, apparentées, par artisan | `artworks.api.ts:9-14` | `GET /artworks`, `/artworks/{id}`, `/artworks/{id}/history`, `/artworks/{id}/media`, `/artworks/{id}/related`, `/artisans/{id}/artworks` | `CONFORME` (6 lignes) |
| Créer une œuvre, créer une offre, lire les offres | `artworks.api.ts:19,29,15` | `POST /artworks`, `POST /artwork-offers`, `GET /artwork-offers/{artworkId}` | `CONFORME` (3 lignes) |
| Commandes d'œuvres : fiche, création, annulation | `artwork-orders.api.ts:5,6,7` | `GET /artwork-orders/{id}`, `POST /artwork-orders`, `POST /artwork-orders/{id}/cancel` | `CONFORME` (3 lignes) |
| Commandes côté artisan : fiche, changement de statut | `artwork-orders.api.ts:8,9` | `GET /artisan/orders/{id}`, `PATCH /artisan/orders/{id}/status` | `CONFORME` (2 lignes) |
| Mes commandes d'œuvres (liste) | — | `GET /api/v1/artwork-orders/me` | **`NON_RACCORDÉ`** |
| Liste des commandes reçues par l'artisan | — | `GET /api/v1/artisan/orders` | **`NON_RACCORDÉ`** |
| Mes œuvres (vue partenaire) | — | `GET /api/v1/artworks/partner/me` | **`NON_RACCORDÉ`** |
| Modifier / supprimer une œuvre, disponibilité | — | `PUT /api/v1/artworks/{id}`, `DELETE /api/v1/artworks/{id}`, `PATCH /api/v1/artworks/{id}/availability` | **`NON_RACCORDÉ`** (3 lignes) |
| Matériaux et techniques | — | `GET /api/v1/artwork-materials`, `/artwork-techniques` (+ `/{id}/translations`) | **`NON_RACCORDÉ`** (2 lignes) |
| Mettre à jour mon profil artisan | — | `PUT /api/v1/partners/me/artisan-profile` | **`NON_RACCORDÉ`** |
| Commandes commerce génériques | — | `GET /api/v1/commerce/orders/me`, `POST /api/v1/commerce/orders`, `POST …/{orderId}/refunds` | **`NON_RACCORDÉ`** (3 lignes) |

*Écarts mineurs* : `ArtisanFilters.verified` est envoyé en paramètre de requête (`artisans.api.ts:10`) mais `ArtisanController.search` (`:2`) ne déclare pas ce paramètre — le filtre est silencieusement ignoré. `mapArtisan` lit `avatarUrl` et `coverImageUrl` (`artisans.mappers.ts:22-23,47-48`), absents de `PublicResponse` et de `Response` : l'avatar d'un artisan est toujours vide. `artisansApi.myProfile()` type la réponse `Response` du backend directement en `Artisan` sans passer par `mapArtisan`, ce qui fonctionne par coïncidence de nommage (`partnerId` est présent des deux côtés) mais contourne le garde-fou `ARTISAN_CONTRACT_MISSING_ID`.

**Statut de synthèse : PARTIEL.** La consultation et la création fonctionnent ; l'édition, les listes paginées et le référentiel matériaux/techniques ne sont pas raccordés.

## B13. Paramètres, confidentialité, suppression de compte

| Fonction | Mobile | Appel | Backend | Classe |
|---|---|---|---|---|
| Lecture et modification du profil | `settings.api.ts:48,49` | `GET`/`PUT /users/me` | `UserProfileController.java:41,54` | voir B10 |
| Localisation | `settings.api.ts:56` | `PATCH /users/me/location` | `UserProfileController.java:85` | `CONFORME` |
| Confidentialité sociale | `social.api.ts:216` | `PUT /users/social/settings` | `SocialGraphController` | `CONFORME` |
| Préférences de notification | `notifications.api.ts:152` | `PUT /notifications/preferences` | `NotificationController` | `CONFORME` |
| **Suppression du compte** | `(profile)/delete-account.tsx:13` | **aucun** | `DELETE /api/v1/users/me` (`UserProfileController.java:119`) et `POST /api/v1/auth/account/deactivate` (`AuthController.java:120`) | **`NON_RACCORDÉ` — bloquant stores** |

**La suppression de compte n'existe pas de bout en bout.** L'écran `(profile)/delete-account.tsx` est un panneau d'information : son commentaire d'en-tête indique « *Intentionally non-destructive until the account-owner explicitly authorizes wiring the irreversible server calls in this client build* », et le corps affiche « Action protégée », sans aucun bouton d'action. `settingsApi.deleteAccount()` (`settings.api.ts:58`) et `authApi.deactivateAccount()` (`auth.api.ts:73`) existent et pointent vers des endpoints réels, mais **ne sont appelés par aucun composant**.

Les deux endpoints existent côté serveur, mais ils ne couvrent pas le même périmètre :
- `DELETE /api/v1/users/me` supprime le **profil social** (user-service) ;
- `POST /api/v1/auth/account/deactivate` désactive le **compte d'authentification** (auth-service) et exige `currentPassword` — ce qui ne peut pas fonctionner pour un compte créé par Google ou Apple, qui n'a pas de mot de passe.

Aucun endpoint n'orchestre la suppression complète (authentification + profil + contenus + partenaire). C'est une exigence formelle de l'App Store (Guideline 5.1.1(v), suppression initiable depuis l'application) et du Play Store (politique de suppression des données du compte) : **sans cette fonction, la publication sera refusée.**

**Statut de synthèse : ABSENT.**

## B14. Création de contenu (récapitulatif)

| Flux | Écran | Appels | Classe |
|---|---|---|---|
| Publication | `(create)/*`, `(partner)/publication.tsx` | `POST /media`, `POST /posts`, `POST /posts/{id}/publish` | voir B4 |
| Story | `(story)/*`, `(partner)/story.tsx` | `POST /media`, `POST /stories` | voir B4 |
| Sortie | `(create)/*`, `(partner)/add-event-step1…4` | `POST /media`, `POST /events` | voir B6 |
| Suggestion de lieu | `(places)/*` | `POST /place-suggestions`, `POST /place-suggestions/check-duplicates`, `DELETE /media/{id}` | `CONFORME` |
| Contribution culturelle | `(profile)/culture-contributions.tsx`, `(create)/*` | `POST /culture/contributions`, `PUT`, `POST …/submit`, `POST /media/culture` | voir B11 |
| Œuvre d'artisan | `(create)/artwork/*` | `POST /media/culture?usageType=ARTWORK_*`, `POST /artworks`, `POST /artwork-offers` | voir B12 |
| Avis | `(profile)/create-review/[targetType]` | `GET /reviews/eligibility`, `POST /reviews` | voir B5 |

**Point commun à tous les flux de création** : aucun n'envoie les champs géographiques pourtant acceptés par les DTO (`countryCode`, `cityId`, `latitude`, `longitude`, `languageCode`). Pour un produit multi-pays dont la découverte est géolocalisée, c'est l'écart mineur le plus coûteux à l'échelle, puisqu'il dégrade la pertinence de `feed-service`, `discovery-service` et `recommendation-service` pour tout contenu créé depuis le mobile.

---

# PARTIE C — ENSEMBLE DU MOBILE ET PRÉPARATION À LA PRODUCTION

## C1. Score

Tous les chiffres de cette partie sont calculés à partir de `RAPPORT_16_annexe_appels_api.csv` (340 lignes), par la formule du §4 de la méthode : *somme des points / nombre de lignes × 100*, arrondie à l'unité. Le **taux de conformité stricte** est la part des seules lignes `CONFORME`.

### C1.1 Répartition par classe

| Classe | Points unitaires | Lignes | Part |
|---|---|---|---|
| `CONFORME` | 1 | **229** | 67,4 % |
| `ÉCART_MINEUR` | 0,5 | **41** | 12,1 % |
| `ÉCART_BLOQUANT` | 0 | **10** | 2,9 % |
| `ROUTE_ABSENTE` | 0 | **0** | 0,0 % |
| `ENDPOINT_ABSENT` | 0 | **8** | 2,4 % |
| `MOCK` | 0 | **0** | 0,0 % |
| `NON_RACCORDÉ` | 0 | **52** | 15,3 % |
| **Total** | — | **340** | 100 % |

Total des points : **249,5 / 340**.

> *Note sur l'absence de lignes `MOCK`* : les jeux de données fictives du mobile sont systématiquement conditionnés par `sessionMode?.startsWith('demo-')` (vérifié dans `usePlaces.ts:9`, `useEvents.ts:8`, `useExplore.ts:7`, `useCollections.ts`, `useFeed.ts`, `useStory.ts`, `useChat.ts`, `useProfile.ts`, `useSocial.ts`, `useNotifications.ts`, `usePost.ts`, `useSettings.ts`, `campaigns.service.ts`, `usePartnerDashboard.ts:9`, `partner-places.hooks.ts:8`, `(explore)/experiences.tsx:12`, `(experiences)/[id].tsx:23`). Le mode démo est donc **assumé** au sens du §2 de la méthode, et aucun appel réel n'est court-circuité hors de ce mode. Les trois exceptions — `settingsSections`, `trafficSources`, `recentActivities` du tableau de bord partenaire — sont comptées en `NON_RACCORDÉ`, puisque l'écran reste vide ou figé pour un vrai partenaire.

### C1.2 Pourcentage par parcours

| Parcours | Lignes | Points | **Raccordement** | **Conformité stricte** | `CONF` | `MIN` | `BLOQ` | `ENDP` | `N.R.` |
|---|---|---|---|---|---|---|---|---|---|
| **Partenaire** | 87 | 38,0 | **44 %** | **38 %** | 33 | 8 | 10 | 6 | 30 |
| **Explorateur** | 215 | 176,5 | **82 %** | **75 %** | 162 | 29 | 0 | 2 | 22 |
| **Commun** (authentification, pays, médias) | 38 | 35,0 | **92 %** | **89 %** | 34 | 2 | 2 | 0 | 0 |
| **ENSEMBLE DU MOBILE** | **340** | **249,5** | **73 %** | **67 %** | 229 | 41 | 10 | 8 | 52 |

### C1.3 Pourcentage par domaine fonctionnel

| Domaine | Lignes | Raccordement | Conformité stricte |
|---|---|---|---|
| Explorer (recherche, tendances, itinéraires, plans d'aventure) | 18 | **100 %** | 100 % |
| Interactions génériques | 10 | **100 %** | 100 % |
| Médias | 5 | **100 %** | 100 % |
| Pays et configuration | 15 | **97 %** | 93 % |
| Graphe social | 21 | **95 %** | 90 % |
| Profil | 18 | **94 %** | 89 % |
| Notifications | 10 | **90 %** | 80 % |
| Promotions | 5 | **90 %** | 80 % |
| Culture | 27 | **87 %** | 81 % |
| Création de contenu | 7 | **86 %** | 71 % |
| Authentification | 19 | **82 %** | 79 % |
| Campagnes | 11 | **82 %** | 82 % |
| Passeport et gamification | 11 | **82 %** | 73 % |
| Lieux | 12 | **79 %** | 75 % |
| Feed | 19 | **79 %** | 79 % |
| Avis | 7 | **71 %** | 57 % |
| Collections | 5 | **70 %** | 60 % |
| Sorties | 11 | **68 %** | 64 % |
| Œuvres (artwork) | 12 | **67 %** | 58 % |
| Messagerie | 12 | **62 %** | 58 % |
| Réservation | 8 | **62 %** | 62 % |
| Artisanat | 6 | **58 %** | 33 % |
| Staff et collaborateurs | 7 | **57 %** | 57 % |
| Billetterie | 19 | **53 %** | 53 % |
| Commerce (commandes d'œuvres) | 6 | **42 %** | 0 % |
| Paiement | 4 | **38 %** | 25 % |
| Publicité servie | 4 | **38 %** | 0 % |
| Finance partenaire | 5 | **30 %** | 0 % |
| Modération et signalement | 2 | **25 %** | 0 % |
| **Tableau de bord partenaire** | 14 | **14 %** | 14 % |
| **Inscription partenaire** | 7 | **7 %** | 0 % |
| Offres partenaire | 1 | **0 %** | 0 % |
| **Paramètres (dont suppression de compte)** | 2 | **0 %** | 0 % |

Croisements notables parcours × domaine : billetterie **86 %** côté explorateur contre **33 %** côté partenaire ; lieux **89 %** côté explorateur contre **50 %** côté partenaire ; sorties **81 %** contre **33 %**.

### C1.4 Les 15 écarts bloquants les plus graves, classés par impact utilisateur

| # | Écart | Impact | Preuve |
|---|---|---|---|
| **1** | **Suppression de compte inexistante de bout en bout.** L'écran est volontairement inerte ; `settingsApi.deleteAccount()` et `authApi.deactivateAccount()` ne sont appelés par aucun composant. | **Refus de publication certain** sur l'App Store (5.1.1(v)) et le Play Store. Aucun contournement possible. | `(profile)/delete-account.tsx:7-13`, `settings.api.ts:58`, `auth.api.ts:73`, `UserProfileController.java:119` |
| **2** | **Le dossier partenaire ne peut jamais être soumis.** Aucun écran de dépôt de document, `registrationNumber` absent du formulaire, `partnerApi.submit()` jamais appelé. | **Tout le parcours partenaire est mort** : sans `partner.approved`, le rôle `PARTNER` n'est jamais accordé, donc ni lieu, ni statistiques, ni annuaire public. | `Partner.java:18`, `DefaultKycPolicy.java:3`, `PartnerController.java:73,92`, `register-partner.tsx:79-85` |
| **3** | **La Gateway réserve `/api/v1/analytics/**` aux rôles `ADMIN`, `SUPER_ADMIN` et `MODERATOR`.** Seule exception : `/api/v1/analytics/artisans/me` (`PARTNER`). | **403 sur 3 appels partenaire** : tableau de bord, analytique billetterie, analytique de campagne. Les écrans Statistiques, Tickets et Campagne restent vides. | `api-gateway/.../SecurityConfig.java:59,62-63` contre `partner.api.ts:67`, `ticketing.api.ts:138`, `campaigns.api.ts:236` |
| **4** | **Clés Google Maps non injectées par `eas.json`.** `env.ts:46` lève `Clé Google Maps … absente` dès que `APP_ENV !== 'development'`, au chargement du module. | **L'application de production ne démarre pas** si les clés ne sont pas fournies autrement (variables d'environnement ou secrets EAS). `eas.json` n'injecte que 3 des 13 variables documentées dans `.env.production.example`. | `src/config/env.ts:45-46`, `eas.json:27-37`, `.env.production.example` |
| **5** | **`EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` n'est déclarée nulle part** — ni dans `eas.json`, ni dans `.env.production.example`. Sans elle, `cashInOperatorsForCountry()` renvoie `[]`. | **Aucun opérateur Mobile Money sélectionnable : l'achat de billet et la commande d'œuvre sont impossibles en production.** | `features/payments/cash-in.ts:14-21`, `eas.json`, `.env.production.example` |
| **6** | **Connexion Microsoft : 401 à la Gateway.** `/api/v1/auth/oauth/microsoft` est absent de `PUBLIC_AUTH_PATHS` alors que l'endpoint existe et que le mobile le traite comme public. | Le bouton Microsoft échoue sur les trois écrans qui le proposent. | `api-gateway/.../SecurityConfig.java:34-43` contre `AuthController.java:67` et `client.ts:119` |
| **7** | **Le nom saisi à l'inscription est perdu.** `displayName` est validé par le DTO mais jamais affecté à l'entité `User` ni émis dans `user.created` ; `username` n'existe pas dans le DTO. | **Tout nouveau compte porte son adresse e-mail comme nom affiché** dans le Feed, les commentaires, la messagerie et les profils. | `AuthService.java:145-165`, `AuthEventOutbox.java:21-33`, `UserProfileController.java:44`, `register.tsx:56-60`, `register-partner.tsx:74` |
| **8** | **Énumération de statut inexistante côté mobile.** Les écrans testent `status === 'VERIFIED'` ; `PartnerStatus` ne contient que `APPROVED`. | Le badge « partenaire vérifié » ne s'affiche jamais, même pour un dossier approuvé. `reviewComment` n'est lu nulle part : un partenaire refusé n'en est jamais informé. | `PartnerProfileDashboard.tsx:82`, `settings.tsx:34` contre `PartnerStatus.java:2` |
| **9** | **`supports_ticketing: false` codé en dur** dans la liste des événements partenaire. | La condition d'affichage du bouton « billetterie » est toujours fausse : **la billetterie partenaire n'est accessible par aucune navigation**, uniquement par URL directe. | `(partner-dashboard)/events.tsx:34,50` |
| **10** | **Invitation de staff inopérante.** `PartnerStaffService.invite()` exige un `roleId` existant du partenaire ; aucun écran n'appelle `POST /partners/{id}/staff/roles`. | Aucun collaborateur ne peut être invité, donc aucun contrôle d'accès par QR ne peut être délégué le jour de l'événement. | `PartnerStaffService.java:9`, `partner-staff.api.ts:21` |
| **11** | **Collections non alimentables.** `POST /collections/places`, `DELETE` et `PATCH` d'un lieu dans une collection ne sont appelés par aucun écran. | Un utilisateur peut créer une collection vide et ne peut rien y mettre. | `collections.api.ts` contre `GET/POST /api/v1/collections/places` |
| **12** | **Réservations partenaire en données fictives.** Liste vide hors démo alors que 6 endpoints existent. | Un partenaire ne voit aucune de ses réservations : fonction annoncée, inexploitable. | `(partner-dashboard)/reservations.tsx:20`, `GET /api/v1/bookings/partner/me` |
| **13** | **Avis partenaire en données fictives, et réponse purement locale.** La réponse rédigée n'est écrite que dans l'état React ; aucun endpoint de réponse partenaire n'existe côté backend. | Un partenaire croit répondre publiquement à un client ; rien n'est envoyé. **Perte de confiance directe.** | `(partner-dashboard)/reviews.tsx:5` |
| **14** | **Identifiants OAuth Google et Microsoft non injectés par `eas.json`.** | Dans un build de production sans variables EAS, seule la connexion Apple reste opérationnelle, alors que trois boutons sont affichés. | `eas.json:27-37`, `useGoogleIdToken.ts`, `useMicrosoftIdToken.ts:27` |
| **15** | **Erreurs non normalisées sur 4 services.** `commerce-service`, `feed-service`, `graph-service` et `ads-delivery-service` n'ont **aucun** `@ControllerAdvice` ; `PartnerFinanceController.allow()` lève une `SecurityException` nue. | Un refus d'accès aux finances sort en **500** au lieu de 403, et aucune erreur de ces services ne porte de champ `code` : `errors.ts` ne peut afficher qu'un message générique. | `PartnerFinanceController.java:87-94`, absence de `ControllerAdvice` vérifiée service par service |

Écarts bloquants complémentaires relevés dans l'inventaire : `GET /activities/{activityId}` appelé par `placesApi.getActivity` n'existe pas (`places.api.ts:243`) ; les écrans `ticket-orders.tsx` et `analytics.tsx` sont des maquettes sans appel ; `usePromotion(id)` emprunte le chemin administrateur faute de `partnerId` (`usePromotions.ts:27`) ; `authApi.oauthGoogle` n'envoie pas `accountType` et crée donc toujours un compte `EXPLORER`.

### C1.5 Endpoints backend non utilisés par le mobile (information seulement)

Comptage automatique : sur **480** couples (verbe, chemin) exposés par les contrôleurs hors `/api/v1/admin/**`, hors `/docs/**`, hors `/internal/**`, hors contrôleurs annotés `@Profile("legacy-ticket-api")` et hors consoles de gestion (`/mission-management/**`, `/moderation/culture/**`), **216 ne sont appelés par aucun appel raccordé du mobile**. Ces lignes n'entrent pas dans le calcul des pourcentages.

| Service | Nombre | Exemples significatifs pour le produit |
|---|---|---|
| catalog-service | 31 | `GET /artwork-materials`, `/artwork-techniques`, `GET /artworks/partner/me`, `PUT`/`DELETE /artworks/{id}`, `PATCH /artworks/{id}/availability`, `POST /collections/places`, `GET /collections`, `GET /collections/public`, `GET /catalog/assets/nearby` |
| place-service | 22 | `PUT /places/{id}`, `GET /places`, `GET /regions/{slug}`, `/regions/{slug}/places`, `GET /cities/{id}/places`, `GET /districts/city/{cityId}` *(le reste est de l'administration de référentiel)* |
| analytics-service | 21 | `GET /analytics/places/popular`, `/analytics/places/{id}/popularity`, `/analytics/culture/trending`, `/analytics/countries/{code}/*` — tout le socle analytique territorial et culturel |
| partner-service | 17 | `GET`/`POST`/`DELETE /partners/me/documents`, `POST /partners/me/submit`*, `GET /partners/onboarding/requirements`, `PUT /partners/me/artisan-profile`, `GET /partners`, `GET /partners/{id}`, les 3 endpoints `operations/*`, les 5 endpoints `staff/*` |
| booking-service | 12 | `GET /activities/{id}/availability`, `GET /bookings/partner/me`, `POST /bookings/{id}/complete`, `GET /bookings/{id}/history`, les 6 endpoints `booking-management/*` |
| moderation-trust-service | 11 | `GET /moderation/reports/me`, `GET /trust`, `/trust/{subjectId}`, `/trust/{subjectId}/history` |
| country-config-service | 10 | `GET /countries/{code}/administrative-labels`, les variantes `…/paged`, `GET /localities/{id}`, `GET /administrative-areas/{id}/children` |
| interaction-service | 10 | `POST /checkins`, `GET /checkins/me`, `PUT`/`DELETE /interactions/comments/{id}`, `PUT /reviews/{id}`, `GET /interactions/comments/{id}/likes` |
| referral-service | 9 | la totalité du parrainage : `POST /referrals/codes`, `/referrals/invitations`, `/referrals/redeem`, `GET /me/referrals/*` |
| culture-service | 8 | `POST /culture/challenges/{id}/join`, `POST`/`GET …/submissions`, `GET /culture/contents/{id}`, `GET`/`DELETE /culture/contributions/{id}` |
| messaging-service | 8 | `POST /messaging/conversations/artisan/{id}`, `GET /messaging/conversations/page`, `PATCH`/`DELETE /messaging/messages/{id}`, gestion des membres |
| commerce-service | 7 | `GET /artisan/orders`, `GET /artwork-orders/me`, `PUT`/`PATCH /artwork-offers/{id}`, `GET /commerce/orders/me`, `POST /commerce/orders`, `POST …/refunds` |
| content-service | 7 | `PUT /posts/{id}`, `PATCH /posts/{id}/visibility`, `POST /posts/{id}/archive`, `DELETE /stories/{id}`, `GET /posts/hashtags/{tag}`, `GET /posts/catalog/{assetId}` |
| event-service | 7 | `PUT /events/{id}`, `PATCH /events/{id}/status`, `GET /events/{id}/participants`, `/invitations`, `GET /events`, `GET /places/{placeId}/events` |
| ingestion-service | 6 | l'import de catalogue, entièrement réservé à l'administration |
| payment-service | 5 | `GET /payments/mine`, `/payments/{id}`, `/payments/{id}/refunds`, `POST /payments/{id}/refunds` |
| gamification-service | 4 | `GET /me/badges/catalog`, `/me/badges/catalog/{code}`, `/me/badges/stats`, `/me/streaks` |
| user-service | 4 | `GET /users`, `GET /users/{id}`, `GET /users/social/{userId}/stats`, `GET /users/social/following/content-author-ids` |
| graph-service | 3 | `GET /culture-graph/artisans/{id}/related`, `/artworks/{id}/related`, `/places/{id}/culture` |
| media-service | 3 | `POST /media/{id}/signed-url` *(réellement inutilisé)* ; `GET /media/{id}/content` et `/thumbnail` sont **faux positifs** : le mobile les consomme par URL construite (`contracts.ts:70,84`) et non par un appel typé |
| ticket-service | 3 | `GET /tickets/my-orders`, `GET /tickets/scans/stats/{eventId}`, `DELETE /partners/{pid}/tickets/staff/{id}` |
| campaign-service | 2 | `POST /campaigns/{id}/activate`, `/complete` *(transitions pilotées côté administration)* |
| mission-reward-service | 2 | `GET /missions`, `GET /me/mission-rewards` |
| feed-service | 2 | `GET /public/feed`, `GET /public/feed/users/{userId}/posts` — **le feed invité, pourtant ouvert publiquement par la Gateway, n'est jamais utilisé** |
| discovery-service | 1 | `GET /public/search` — idem, recherche invitée inutilisée |
| ads-delivery-service | 1 | `POST /ads/select` |

*(\* `POST /partners/me/submit` figure ici parce que la fonction mobile correspondante n'est appelée par aucun écran.)*

Deux constats de produit ressortent de cette liste : le **mode invité** est entièrement construit côté backend (`/public/feed`, `/public/feed/users/{id}/posts`, `/public/search`, ouverts sans jeton par `SecurityConfig.java:86-89`) et **totalement inexploité** par le mobile ; et le **parrainage** (9 endpoints, un service entier) n'a aucune interface.

---

## C2. Contrôles transverses, statiques

### C2.1 Configuration de production

**Chaîne de résolution.** `src/config/env.ts` lit exclusivement des variables `EXPO_PUBLIC_*`. `API_BASE_URL` et `MESSAGING_WS_URL` retombent sinon sur l'hôte Metro ou `10.0.2.2` / `127.0.0.1` (`env.ts:4-12`). `app.config.ts` réinjecte les clés Google Maps dans `android.config.googleMaps.apiKey` et `ios.config.googleMapsApiKey` au moment du build.

**Garde-fous existants, et ils sont bons.** `assertProductionUrl` (`env.ts:50-59`) impose, quand `APP_ENV === 'production'`, `https://api.yeyamo.com` pour l'API et `wss://api.yeyamo.com/ws/messaging` pour le WebSocket — hôte, protocole et chemin vérifiés. Un build de production ne peut donc pas partir sur une adresse IP locale ni sur `localhost`. Le profil `production` d'`eas.json` renseigne exactement ces deux valeurs.

**Ce qui manque.**

| Variable | Documentée dans `.env.production.example` | Injectée par `eas.json` (profil `production`) | Conséquence si absente du build |
|---|---|---|---|
| `EXPO_PUBLIC_APP_ENV` | oui | **oui** | — |
| `EXPO_PUBLIC_API_BASE_URL` | oui | **oui** | — |
| `EXPO_PUBLIC_MESSAGING_WS_URL` | oui | **oui** | — |
| `EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY` | oui | **non** | **l'application lève une exception au chargement** (`env.ts:46`) |
| `EXPO_PUBLIC_GOOGLE_MAPS_IOS_API_KEY` | oui | **non** | idem sur iOS |
| `EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID` / `_IOS_` / `_ANDROID_` | oui | **non** | bouton Google inopérant |
| `EXPO_PUBLIC_MICROSOFT_CLIENT_ID` / `_TENANT_ID` | oui | **non** | bouton Microsoft inopérant (en plus du 401 Gateway) |
| `EXPO_PUBLIC_TURNSTILE_ENABLED` / `_SITE_KEY` | oui | **non** | anti-robot désactivé côté client |
| `EXPO_PUBLIC_DEV_FORCE_CLEAN_SESSION` | oui | **non** | sans effet (défaut `false`), donc sans risque |
| **`EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG`** | **non** | **non** | **aucun opérateur Mobile Money : achat de billet et commande d'œuvre impossibles** |
| `EXPO_PUBLIC_CAMPAIGNS_ENABLED`, `TICKETING_`, `EVENT_STAFF_`, `PROMOTIONS_`, `PARTNER_FINANCE_`, `ADS_DELIVERY_` | non | non | sans effet : `flag()` retourne `true` par défaut (`featureFlags.ts:9`) |

Ces variables peuvent être fournies comme variables d'environnement ou secrets EAS, ce qu'un audit statique du dépôt ne peut pas vérifier. Le constat est donc : **le contrat est documenté à 13 variables dans `.env.production.example`, `eas.json` n'en injecte que 3, et la 14e — celle qui conditionne tout le paiement — n'est documentée nulle part.**

**Valeurs de développement qui ne partent pas en production** : `DEV_FORCE_CLEAN_SESSION` est inerte par défaut ; les traces de développement (`traceMediaRuntime`, `traceSocialRuntime`, `traceMessageRuntime`, `traceStoryRuntime`, `traceCreateRuntime`, `traceInteractionRuntime`, `traceFeedRuntime`) sont toutes gardées par `if (!devEnabled()) return` avec `devEnabled() = typeof __DEV__ !== 'undefined' && __DEV__` (`media.runtime-trace.ts:22-33`), donc éliminées d'un build de production. Le mode démo est piloté par `sessionMode` et non par une variable de build : un utilisateur réel ne peut pas y basculer par configuration.

**Points résiduels** : `app.json` porte `"name": "yeyamo-mobile"` et `"slug": "yeyamo-mobile"` — un nom technique, pas un nom commercial ; `google-services.json` est présent dans le dépôt (fichier de configuration Firebase, non secret, mais il fixe le projet Android pour tous les builds).

### C2.2 Contrat d'erreur

`normalizeApiError` (`errors.ts:299-348`) est volontairement tolérant : il lit le code dans `code`, `errorCode`, `scanResult` **ou** `title` ; le message dans `message` **ou** `detail` ; les erreurs de champ dans `fieldErrors`, `errors` **ou** `details[]`. Il classe ensuite par transport (`timeout`, `network`, `service_unavailable`, `server`, `client`) et lit l'en-tête de repli de la Gateway. C'est une implémentation robuste.

| Format | Services | Compatible `errors.ts` |
|---|---|---|
`{code, message, details[], timestamp, correlationId}` | auth, event, place, partner, user, catalog, discovery, recommendation, analytics, notification, messaging, gamification, moderation-trust, country-config, culture, booking, payment, ticket, support | **oui** |
| `{code, message, details[], timestamp, correlationId}` avec la clé `errors` au lieu de `details` | admin | **oui** (la clé `errors` est lue) |
| `{...details, code, message, timestamp}` | media | **oui** |
| **RFC 7807 `ProblemDetail`** `{type, title, status, detail, instance}` | **campaign** | **oui**, par la lecture de `title` et `detail` |
| **Format Spring par défaut** `{timestamp, status, error, path}`, **sans champ `code`** | **commerce**, **feed**, **graph**, **ads-delivery** | **non** — aucun code métier, message générique seulement |

**Services divergents : 4** (`commerce-service`, `feed-service`, `graph-service`, `ads-delivery-service`), aucun n'ayant de `@ControllerAdvice`. Deux aggravations dans `commerce-service` : `PartnerFinanceController.allow()` lève `new SecurityException(...)` (`:92`) → **500** au lieu de 403, et `transaction()` fait `findById().orElseThrow()` nu (`:72`) → **500** au lieu de 404.

**Couverture des codes métier.** `errors.ts` traduit **205** codes. Une extraction des `new …Exception("CODE", …)` du backend en recense **287**, dont **143 ne sont pas traduits**. Les constructions par fonction d'aide (`PartnerService.error(...)`) échappent à cette extraction, ce qui ajoute notamment `PARTNER_ALREADY_EXISTS`, `INVALID_PARTNER_STATE`, `PARTNER_NOT_EDITABLE`, `PARTNER_NOT_ACCESSIBLE`, `DOCUMENT_SIZE_INVALID`, `DOCUMENT_TYPE_INVALID` — **tous les codes du parcours d'inscription partenaire sont absents**. Les plus coûteux côté utilisateur :

| Domaine | Codes non traduits |
|---|---|
| Partenaire / KYC | `PARTNER_ALREADY_EXISTS`, `INVALID_PARTNER_STATE`, `PARTNER_NOT_EDITABLE`, `PARTNER_NOT_ACCESSIBLE`, `KYC_DOCUMENT_MISSING`, `DOCUMENT_SIZE_INVALID`, `DOCUMENT_TYPE_INVALID`, `DOCUMENT_CONTENT_INVALID`, `DOCUMENT_NOT_FOUND`, `PARTNER_TYPE_REQUIRED`, `PARTNER_NOT_ACTIVE`, `PARTNER_ACCESS_DENIED` |
| Paiement | `PAYMENT_NOT_FOUND`, `PAYMENT_AMOUNT_MISMATCH`, `PAYMENT_CURRENCY_MISMATCH`, `PAYMENT_COUNTRY_REQUIRED`, `PAYMENT_OPERATOR_REQUIRED`, `PAYMENT_PHONE_REQUIRED`, `PAYMENT_DETAILS_REQUIRED`, `PAYMENT_GATEWAY_ERROR`, `PAYMENT_REFERENCE_MISMATCH`, `INVALID_PAYMENT_TRANSITION`, `INVALID_REFUND_AMOUNT`, `INVALID_REFUND_TRANSITION` |
| Session | **`TOKEN_REFRESH_REQUIRED`** (levé par `UserTicketController.countryClaim()` quand le JWT n'a pas de revendication `country` : l'achat de billet échoue sans explication et sans rafraîchissement automatique), `TOKEN_RENEWAL_FAILED` |
| Artisanat | `ARTISAN_PROFILE_EXISTS`, `ARTISAN_PROFILE_NOT_FOUND`, `ARTISAN_SPECIALTY_INVALID`, `ARTISAN_TYPE_INVALID`, `ARTISAN_KYC_INCOMPLETE`, `ARTWORK_NOT_FOUND` |
| Réservation et expérience | `SLOT_UNAVAILABLE`, `INVALID_SLOT`, `BOOKING_FORBIDDEN`, `INVALID_BOOKING_TRANSITION`, `ACTIVITY_NOT_ENDED`, `EXPERIENCE_NOT_AVAILABLE`, `EXPERIENCE_NOT_BOOKABLE`, `EXPERIENCE_CAPACITY_EXCEEDED` |
| Divers | `COLLECTION_NOT_FOUND`, `ADVENTURE_PLAN_NOT_FOUND`, `CAMPAIGN_NOT_FOUND`, `REPORT_ALREADY_OPEN`, `REPORT_TARGET_NOT_FOUND`, `REPORT_NOT_FOUND`, `MAPS_PROVIDER_UNAVAILABLE`, `MAPS_RATE_LIMITED`, `IDEMPOTENCY_CONFLICT` |

### C2.3 Pagination

Cinq formats coexistent côté backend, et le mobile les gère tous, mais avec des adaptateurs séparés :

| Format | Forme | Services et endpoints | Adaptateur mobile |
|---|---|---|---|
| Spring `Page` | `{content, number, size, totalElements, totalPages, first, last}` | partner, user (social), place (`/places/me`, `/place-suggestions/me`), interaction (`/reviews/…`), commerce (promotions, finance), campaign, catalog, event (`/events/organized/me`), culture, artisans, artworks | `SpringPage<T>` + `fromSpringPage` (`contracts.ts:6,54`) |
| Page « maison » | `{page, size, hasNext, items[]}` | feed (`FeedPage`), discovery, recommendation | lecture directe + `toPaginatedResponse` |
| Tranche à curseur | `{items[], nextBefore, nextBeforeId, hasNext}` | messaging (`MessageSlice`) | `chat.api.ts:220-250`, curseur composite `"timestamp\|id"` |
| Tranche simple | `{items[], …}` | notification (`NotificationSlice`) | `notifications.api.ts:107` — **pagination ignorée** |
| Liste complète, bornée par `limit` | `List<T>` avec `@RequestParam limit` (1 à 100) | content (`/posts/me`, `/posts/batch`, `/posts/authors/{id}`, `/posts/hashtags/{tag}`), event (`/events/me`, `/events/upcoming`), story (`/stories`), interaction (`/interactions/posts/{id}/comments`), social (`/suggestions`, `/muted`, `/blocked`, `/activity`) | lecture directe, aucune pagination |

**Incohérences réelles** : les notifications sont plafonnées à 20 sans défilement ; les commentaires d'une publication sont plafonnés à `limit=50` sans « charger plus » ; `GET /events/me?limit=100` sert à savoir si l'utilisateur est inscrit à une sortie — au 101ᵉ événement, le drapeau `is_participating` devient faux à tort (`events.api.ts:129`) ; la boîte de réception utilise la variante non paginée alors que `GET /messaging/conversations/page` existe. Les paramètres `page`/`size` sont nommés de façon homogène partout, et `sort` est transmis au format Spring (`createdAt,desc`) là où il est utilisé.

### C2.4 Dates et fuseaux horaires

Le backend utilise `java.time.Instant` dans la quasi-totalité des DTO sortants, sérialisé par Jackson en ISO-8601 UTC (`2026-11-14T09:12:33.123Z`), ce que `new Date(...)` interprète correctement côté mobile.

**Trois services dérogent** : `auth-service`, `admin-service` et `analytics-service` utilisent `java.time.LocalDateTime`, sérialisé **sans indicateur de fuseau** (`2026-11-14T09:12:33.123`). `Date.parse` l'interprète alors dans le **fuseau de l'appareil**. L'incohérence est visible à l'intérieur d'un même DTO :

```java
// auth-service/.../dto/UserResponse.java:74-75
LocalDateTime createdAt,     // "2026-11-14T09:12:33.123"   → lu en heure locale
Instant       emailVerifiedAt // "2026-11-14T09:12:33.123Z" → lu en UTC
```

Le mobile transporte `createdAt` tel quel (`auth.service.ts:35`) jusqu'à l'affichage. Pour un utilisateur à `Africa/Douala` (UTC+1) le décalage est d'une heure ; il atteint 12 heures pour un utilisateur de la diaspora. `SessionResponse.expiresAt` et `revokedAt` sont également des `LocalDateTime`, ce qui fausse le calcul « session expirée » de l'écran de sécurité.

**Côté requêtes**, le mobile envoie toujours de l'ISO-8601 UTC : `new Date(...).toISOString()` pour les créations de sortie (`add-event-step4.tsx:22`), les promotions (`promotions.mapper.ts:21-22`) et les filtres de finance (`useFinance.ts:17`) ; les filtres d'analytique passent un `timezone` explicite, par défaut `'UTC'` (`ticketing.api.ts:143`, `campaigns.api.ts:242`). Le fuseau de l'utilisateur est bien collecté à l'inscription (`configuration.data.defaultTimezone`, `register.tsx:67`) et stocké, mais **aucun écran ne l'utilise pour formater une date** : tous les affichages passent par `toLocaleDateString('fr-FR')` / `toLocaleTimeString('fr-FR')` sur le fuseau de l'appareil (`events.api.ts:76-77`, `(partner-dashboard)/events.tsx:25-26`).

### C2.5 Sécurité côté mobile

| Point | État |
|---|---|
| Stockage des jetons | **`expo-secure-store` exclusivement** (Keychain iOS / Keystore Android). Aucun `AsyncStorage`, aucun `localStorage` pour les secrets (`services/storage/secure-store.ts:1-47`) |
| Purge de session | `clearAuthSession()` efface jeton, jeton de rafraîchissement, identifiant, profil, mode de session et jeton push (`secure-store.ts:36-45`) |
| Rotation du jeton de rafraîchissement | Promesse unique partagée, génération invalidable, détection de réutilisation côté serveur (`client.ts:286-312`, code `REFRESH_TOKEN_REUSE_DETECTED` traduit) |
| Échec d'authentification terminal | Session effacée et redirection unique, non rejouable (`client.ts:150-158`) |
| Données sensibles dans les traces | **Aucune.** `errors.ts` filtre les messages serveur par une expression `unsafe` avant tout affichage ; `media.runtime-trace.ts:1-8` documente explicitement l'exclusion des jetons, cookies, URI d'appareil, données binaires, légendes et corps de réponse ; seul `X-Correlation-ID` est tracé |
| Corrélation | `X-Correlation-ID` généré pour **chaque** requête (`client.ts:188-190`) et exposé par la Gateway |
| URL signées des médias privés | **Non utilisées.** `POST /api/v1/media/{id}/signed-url` n'est jamais appelé, et `mediaContentUrl()` construit une URL nue sans `expires` ni `sig` (`contracts.ts:70`). Sans conséquence aujourd'hui, puisque le mobile n'affiche aucun média `DOCUMENT` ou `CERTIFICATE` — mais la fonction est indisponible le jour où il devra en afficher un |
| Protocole en développement | `API_BASE_URL` par défaut en `http://` sur le réseau local : acceptable en développement, et impossible en production grâce à `assertProductionUrl` |
| Brouillon d'inscription partenaire | Conservé dans `SecureStore` 24 h, avec contrôle de l'adresse e-mail à la relecture (`partner-registration-draft.ts:21-38`). Non effacé par `clearAuthSession`, mais le contrôle d'e-mail empêche sa reprise par un autre compte |

### C2.6 Exigences des stores vérifiables dans le code et la configuration

| Exigence | État | Référence |
|---|---|---|
| `ios.bundleIdentifier` | **OK** — `com.yeyamo.mobile` | `app.json:12` |
| `android.package` | **OK** — `com.yeyamo.mobile` | `app.json:29` |
| Version et numéro de build | **OK** — `version: "1.0.0"`, `appVersionSource: "remote"` et `autoIncrement: true` sur le profil `production` | `app.json:5`, `eas.json:4,28` |
| Textes d'autorisation iOS | **OK sur le fond, à corriger sur la forme** — `NSLocationWhenInUseUsageDescription`, `NSCameraUsageDescription`, `NSMicrophoneUsageDescription`, `NSPhotoLibraryUsageDescription` sont présents, **mais rédigés en anglais** alors que l'application est intégralement en français. Apple attend des textes dans la ou les langues de l'application | `app.json:14-20` |
| `ITSAppUsesNonExemptEncryption` | **OK** — `false` | `app.json:19` |
| Manifeste de confidentialité iOS | **ABSENT** — aucun `ios.privacyManifests` dans `app.json`, aucun `PrivacyInfo.xcprivacy` dans le dépôt. Expo en génère un pour ses propres modules, mais les API à motif requis utilisées par l'application (`expo-secure-store` → `UserDefaults`, `expo-file-system` → horodatage de fichier) doivent être déclarées. **À vérifier sur un build EAS avant soumission** | `app.json`, recherche `privacyManifest` sans résultat |
| **Suppression du compte** | **ABSENTE** — voir B13 et C1.4 #1. **Blocage certain** | `(profile)/delete-account.tsx:7-13` |
| Connexion Apple obligatoire sur iOS dès qu'une connexion tierce est proposée | **OK** — `usesAppleSignIn: true`, greffon `expo-apple-authentication`, bouton Apple présent sur les trois écrans d'authentification | `app.json:13,47`, `register.tsx:112` |
| Schéma d'URL | **OK** — `scheme: "yeyamo"`, utilisé par `AuthSession.makeRedirectUri({scheme:'yeyamo', path:'oauth/microsoft'})` | `app.json:9`, `useMicrosoftIdToken.ts:8` |
| Liens profonds universels | **ABSENTS** — aucun `ios.associatedDomains`, aucun `android.intentFilters`. Les liens `https://yeyamo.com/...` que l'application elle-même partage (`(experiences)/[id].tsx:25`) **n'ouvriront pas l'application** : tout partage renvoie vers le web | `app.json` |
| Notifications push | **OK** — greffon `expo-notifications` avec icône et couleur, 8 canaux Android, jeton Expo obtenu avec le `projectId` EAS et envoyé au backend, retrait du jeton à la déconnexion, émission serveur par `PushChannelSender` | `app.json:68-74`, `push.service.ts:36-97` |
| Permissions Android | **OK et minimales** — `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `CAMERA`, `RECORD_AUDIO` | `app.json:33-38` |
| Dépendances incompatibles avec un build natif EAS | **Aucune détectée.** Expo SDK 58 / React Native 0.88.0 ; tous les modules natifs utilisés sont des paquets `expo-*` déclarés comme greffons ; `expo-notifications` est chargé dynamiquement et désactivé dans Expo Go (`push.service.ts:16-18`), ce qui évite l'erreur de runtime dans le client de développement | `package.json`, `app.json:44-93` |
| `supportsTablet` | `false` — cohérent avec une soumission téléphone seulement, mais à confirmer avec la fiche App Store | `app.json:11` |

---

## C3. Manquements et chemin vers la production

### C3.1 Liste des manquements

Effort : **S** < ½ journée, **M** 1 à 3 jours, **L** > 3 jours. Classement **V1** = bloquant pour la mise en production, **V1.1** = reportable.

| # | Manquement | Côté | Fichiers | Effort | V1 / V1.1 |
|---|---|---|---|---|---|
| 1 | Suppression de compte de bout en bout : écran avec confirmation forte, appel réel, et endpoint serveur qui orchestre authentification + profil + contenus + dossier partenaire | **les deux** | `(profile)/delete-account.tsx`, `settings.api.ts:58`, `auth.api.ts:73`, `UserProfileController.java:119`, `AuthController.java:120` | **L** | **V1** |
| 2 | Clés Google Maps dans le profil `production` d'`eas.json` ou en variables EAS, et vérification que le démarrage ne lève plus | mobile | `eas.json:29-33`, `src/config/env.ts:45` | **S** | **V1** |
| 3 | `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` : documenter dans `.env.production.example` et injecter la valeur contractuelle du fournisseur | mobile | `eas.json`, `.env.production.example`, `features/payments/cash-in.ts` | **S** | **V1** |
| 4 | Ajouter `/api/v1/auth/oauth/microsoft` à `PUBLIC_AUTH_PATHS` (ou retirer le bouton Microsoft) | backend | `api-gateway/.../SecurityConfig.java:34-43` | **S** | **V1** |
| 5 | Ouvrir `/api/v1/analytics/partners/**` au rôle `PARTNER` à la Gateway, avec contrôle de propriété côté analytics-service | backend | `api-gateway/.../SecurityConfig.java:59-63`, `analytics-service` | **M** | **V1** |
| 6 | Persister `displayName` à l'inscription et l'émettre dans `user.created` ; décider du sort de `username` (champ réel ou retrait du formulaire) | **les deux** | `AuthService.java:145`, `AuthEventOutbox.java:21`, `UserProfileController.java:44`, `register.tsx:56`, `validation.ts:15` | **M** | **V1** |
| 7 | Formulaire d'inscription partenaire refondu : `registrationNumber`, `taxId`, `websiteUrl`, sélecteur de pays issu de `GET /countries/available`, téléphone E.164 construit depuis l'indicatif | mobile | `(auth)/register-partner.tsx`, `features/partner/partner.api.ts` | **M** | **V1** |
| 8 | Écran de dépôt des documents KYC (sélection du type, téléversement, liste, suppression) sur `/partners/me/documents` | mobile | nouvel écran, `features/partner/*` | **M** | **V1** |
| 9 | Écran de suivi et de soumission du dossier : statut traduit, `reviewComment`, bouton « Soumettre » sur `/partners/me/submit`, édition sur `PUT /partners/me` | mobile | nouvel écran, `partner-dashboard/partner.api.ts:64-65` | **M** | **V1** |
| 10 | Corriger `status === 'VERIFIED'` → `'APPROVED'` et afficher les 9 statuts de `PartnerStatus` | mobile | `PartnerProfileDashboard.tsx:82`, `(partner-dashboard)/settings.tsx:34` | **S** | **V1** |
| 11 | Unifier les deux modules `partnerApi` en un seul client aligné sur `PartnerRequest` (11 champs) et `PartnerResponse` (19 champs) | mobile | `features/partner/partner.api.ts`, `features/partner-dashboard/partner.api.ts` | **S** | **V1** |
| 12 | Traduire les codes d'erreur du parcours partenaire et de paiement dans `errors.ts` (~40 codes prioritaires sur les 143 manquants) | mobile | `src/services/api/errors.ts` | **S** | **V1** |
| 13 | `@ControllerAdvice` pour `commerce-service`, `feed-service`, `graph-service`, `ads-delivery-service` ; remplacer les `SecurityException` nues par un 403 et les `orElseThrow()` nus par un 404 | backend | `PartnerFinanceController.java:72,92`, 4 services | **M** | **V1** |
| 14 | Déclencher un rafraîchissement de jeton sur `TOKEN_REFRESH_REQUIRED` et traduire le code | mobile | `client.ts`, `errors.ts` | **S** | **V1** |
| 15 | Manifeste de confidentialité iOS : vérifier le fichier généré par EAS et déclarer les API à motif requis manquantes | mobile | `app.json` | **S** | **V1** |
| 16 | Traduire les textes d'autorisation iOS en français | mobile | `app.json:14-20` | **S** | **V1** |
| 17 | `supports_ticketing` : lire une vraie valeur serveur au lieu du `false` codé en dur | **les deux** | `(partner-dashboard)/events.tsx:34`, `event-service` ou `ticket-service` | **M** | **V1** |
| 18 | Réservations partenaire réelles sur `GET /bookings/partner/me` (+ annulation, achèvement) | mobile | `(partner-dashboard)/reservations.tsx` | **M** | **V1** |
| 19 | Avis partenaire réels en lecture ; **la réponse du partenaire exige un endpoint qui n'existe pas** | **les deux** | `(partner-dashboard)/reviews.tsx`, `interaction-service` | **L** | **V1** (lecture) / **V1.1** (réponse) |
| 20 | Rôles de staff : écran de création de rôle, sinon l'invitation échoue | mobile | `features/partner-staff/*`, `POST /partners/{id}/staff/roles` | **M** | **V1** |
| 21 | Ajout et retrait d'un lieu dans une collection | mobile | `features/collections/*`, `POST /collections/places` | **S** | **V1** |
| 22 | `GET /activities/{activityId}` : créer l'endpoint ou remplacer l'appel par `/activities` + filtrage | **les deux** | `places.api.ts:243`, `booking-service` | **S** | **V1** |
| 23 | Liens profonds universels (`associatedDomains`, `intentFilters`) pour que les liens partagés ouvrent l'application | mobile | `app.json` | **M** | **V1** |
| 24 | Normaliser les dates : remplacer `LocalDateTime` par `Instant` dans `UserResponse` et `SessionResponse` | backend | `auth-service/dto/UserResponse.java:74`, `SessionResponse.java:7-8` | **S** | **V1** |
| 25 | Alimenter `country_kyc_requirements` pour le Cameroun et appeler `GET /partners/onboarding/requirements` depuis le formulaire | **les deux** | migration `partner-service`, nouvel écran | **M** | **V1.1** |
| 26 | Envoyer la géographie dans les créations (publication, story, sortie, lieu) | mobile | `post.api.ts:47`, `story.api.ts:118`, `events.api.ts:96`, `places.api.ts:158` | **M** | **V1.1** |
| 27 | Pagination des notifications et des commentaires, boîte de réception paginée, `GET /events/me` sans `limit=100` | mobile | `notifications.api.ts:107`, `feed.api.ts:295`, `chat.api.ts:199`, `events.api.ts:129` | **M** | **V1.1** |
| 28 | Édition de contenu : modifier une publication, archiver, changer la visibilité, supprimer une story, modifier ou supprimer un commentaire, modifier un avis | mobile | `post.api.ts`, `story.api.ts`, `feed.api.ts`, `reviews.api.ts` | **M** | **V1.1** |
| 29 | Messagerie : pièces jointes, modification et suppression de message, gestion des membres d'un groupe, contacter un artisan | mobile | `chat.api.ts` | **L** | **V1.1** |
| 30 | Participation aux challenges culturels (`join`, `submissions`) | mobile | `culture.api.ts` | **M** | **V1.1** |
| 31 | Édition des œuvres, mes œuvres, référentiel matériaux et techniques, liste des commandes artisan | mobile | `artworks.api.ts`, `artwork-orders.api.ts` | **M** | **V1.1** |
| 32 | Modification du profil artisan (`PUT /partners/me/artisan-profile`) et des lieux (`PUT /places/{id}`), modification et statut d'un événement | mobile | `artisans.api.ts`, `places.api.ts`, `events.api.ts` | **M** | **V1.1** |
| 33 | Historique de paiement et remboursements (`/payments/mine`, `/payments/{id}/refunds`) | mobile | nouveau module | **M** | **V1.1** |
| 34 | Mode invité : exploiter `/public/feed`, `/public/feed/users/{id}/posts`, `/public/search` déjà ouverts par la Gateway | mobile | `feed.api.ts`, `discovery.api.ts` | **M** | **V1.1** |
| 35 | Parrainage : 9 endpoints, aucune interface | mobile | nouveau module | **L** | **V1.1** |
| 36 | Catalogue de badges, séries, niveau de confiance, suivi de mes signalements, check-in | mobile | `badges.api.ts`, nouveaux modules | **M** | **V1.1** |
| 37 | Nom affiché et avatar des auteurs d'avis : ajouter les champs au DTO `ReviewResponse` | backend | `interaction-service/.../ReviewResponse.java:8` | **S** | **V1.1** |
| 38 | Logo, catégories et horaires du partenaire : champs absents de `PartnerRequest`, à créer des deux côtés | **les deux** | `PartnerRequest.java`, migration, écran | **L** | **V1.1** |
| 39 | Versement Mobile Money au partenaire : aucun endpoint de *payout* n'existe | backend | `payment-service` | **L** | **V1.1** |
| 40 | Préférences de facturation, statistiques commerciales, crédits publicitaires : 3 endpoints exposés sans interface | mobile | `features/partner-dashboard/*` | **M** | **V1.1** |
| 41 | Écrans maquettes à supprimer ou raccorder : `ticket-orders.tsx`, `analytics.tsx`, `(partner)/offer.tsx`, `register-partner-multistep.tsx`, `sponsored-feed.api.ts`, `partnerRegisterSchema` inutilisé | mobile | voir fichiers cités | **S** | **V1** *(retrait)* |
| 42 | Sections de réglages partenaire issues de `mockData` rendues sans condition de démo | mobile | `(partner-dashboard)/settings.tsx:6,36` | **S** | **V1** |

### C3.2 Plan d'étapes ordonné

**Lot 0 — Déblocage de la mise en production (2 à 3 jours, aucune dépendance)**
Manquements 2, 3, 4, 10, 11, 12, 14, 15, 16, 41, 42.
*Sans ce lot, l'application de production ne démarre pas (clé Maps), ne peut pas vendre de billet (opérateurs), et expose un bouton Microsoft en échec.* Lot purement correctif, à faire en premier.
**Effort : 3 j.**

**Lot 1 — Conformité stores (5 à 7 jours ; dépend du lot 0 pour le build)**
Manquements 1 (suppression de compte, **L**), 23 (liens profonds, **M**).
*Le manquement 1 est le seul blocage certain de publication. Il demande une décision produit sur le périmètre de la suppression (anonymisation ou effacement) et un endpoint d'orchestration côté backend : à lancer en parallèle du lot 0.*
**Effort : 7 j.**

**Lot 2 — Parcours partenaire opérationnel (10 à 13 jours ; dépend du lot 0 pour les corrections 10-11)**
Manquements 7 (formulaire), 8 (documents), 9 (suivi et soumission), 5 (analytique à la Gateway), 6 (nom affiché), 17 (`supports_ticketing`), 20 (rôles de staff), 13 (contrat d'erreur des 4 services).
*C'est le cœur du rapport : aujourd'hui un partenaire ne peut pas exister. Dépendance interne : 7 → 8 → 9 dans cet ordre ; 5 et 13 sont indépendants et peuvent démarrer tout de suite côté backend.*
**Effort : 13 j.**

**Lot 3 — Combler les promesses visibles de l'interface (6 à 8 jours ; dépend du lot 2 pour 18 et 19)**
Manquements 18 (réservations partenaire), 19 (avis partenaire en lecture), 21 (collections), 22 (fiche d'activité), 24 (dates).
*Ce lot supprime les écrans qui affichent une liste vide ou figée alors que la fonction est annoncée.*
**Effort : 8 j.**

**Lot 4 — V1.1 (après publication)**
Manquements 25 à 40. À planifier par valeur produit, en commençant par 26 (géographie des contenus, qui améliore la pertinence de trois services), 27 (pagination) et 28 (édition de contenu).

**Total du périmètre V1 : 31 jours-personne**, soit environ **6 semaines pour un développeur**, ou **3 semaines avec un développeur mobile et un développeur backend travaillant en parallèle** (les lots 0, 1 et 2 contiennent des travaux backend séparables : 4, 5, 6, 13, 24).

**Comparaison à l'échéance.** Nous sommes le **15 novembre 2026** et l'échéance est **fin novembre 2026** : il reste **environ 2 semaines**. Le périmètre V1 tel qu'établi ci-dessus ne tient pas dans ce délai, même à deux développeurs, et il faut encore y ajouter la revue des stores (7 jours ouvrés pour Apple dans le pire cas, plus les allers-retours). Trois arbitrages sont possibles :

1. **Décaler la publication à mi-janvier 2027.** C'est la seule option qui livre le parcours partenaire.
2. **Publier fin novembre un périmètre explorateur seul** : lots 0 et 1 uniquement (10 jours, tenable), en retirant du mobile toutes les entrées du parcours partenaire. Le score du parcours explorateur est déjà de 82 %, celui du socle commun de 92 % ; le risque de refus se limite alors à la suppression de compte, qui est traitée par le lot 1. Le parcours partenaire part en V1.1.
3. **Publier fin novembre avec le parcours partenaire en « liste d'attente »** : formulaire d'inscription réduit à une déclaration d'intérêt, validation hors application, et ouverture du tableau de bord au fil de l'eau. Coût : lot 0 + lot 1 + 2 jours (10 à 12 jours). C'est le compromis qui préserve l'acquisition partenaire sans livrer un parcours cassé.

**Recommandation : l'option 2.** Le parcours explorateur est mesurablement prêt ; le parcours partenaire, à 44 % de raccordement et 38 % de conformité stricte, ne l'est pas, et aucun raccourci ne rend soumissible un dossier dont l'interface de dépôt de documents n'existe pas.

### C3.3 Proposition de refonte du formulaire d'inscription partenaire

*Proposition de conception, non implémentée.*

**Principe directeur.** Séparer ce que le backend exige **à la création** (`POST /partners`) de ce qu'il exige **à la soumission** (`POST /partners/me/submit`). Le formulaire actuel échoue parce qu'il traite l'inscription comme un acte unique, alors que le modèle serveur est un dossier à constituer en plusieurs passages.

**Étape 1 — Compte d'authentification** *(inchangée sauf le téléphone et le pays)*

| Libellé français | Champ backend | Validation (identique mobile et serveur) |
|---|---|---|
| Nom et prénom du responsable | `RegisterRequest.displayName` | obligatoire, 2 à 80 caractères, `^[\p{L}\p{N} .'-]*$` |
| Adresse e-mail professionnelle | `RegisterRequest.email` | obligatoire, format e-mail, 254 caractères maximum |
| Mot de passe | `RegisterRequest.password` | 12 à 128 caractères |
| Confirmer le mot de passe | *(client seulement)* | égalité stricte |
| Pays | `RegisterRequest.countryCode` | **liste déroulante alimentée par `GET /countries/available`**, 2 lettres majuscules, `features.registrationEnabled` vrai |
| Ville | `RegisterRequest.cityId` | liste déroulante `GET /countries/{code}/cities`, UUID |
| Téléphone professionnel | `RegisterRequest.phone` | **indicatif issu de `configuration.callingCode` + numéro local sans zéro initial**, résultat `^\+[1-9]\d{1,14}$` |
| *(automatique)* | `preferredLanguageCode`, `timezone` | repris de `GET /countries/{code}/configuration` |
| *(automatique)* | `accountType` | littéral `'PARTNER'` |

*Retirer* `username` et `password_confirmation` du corps envoyé : ni l'un ni l'autre n'existe dans `RegisterRequest`.
**Le backend doit s'aligner ici** : `displayName` doit être persisté et émis dans `user.created`, faute de quoi aucune correction du formulaire ne sauvera le nom du responsable (manquement 6).

**Étape 2 — Identité légale de la structure**

| Libellé français | Champ backend | Validation |
|---|---|---|
| Raison sociale | `PartnerRequest.legalName` | obligatoire, 160 caractères maximum |
| Nom commercial *(facultatif)* | `PartnerRequest.tradeName` | 160 caractères maximum |
| Forme juridique / activité principale | `PartnerRequest.businessType` | obligatoire, une des 11 valeurs de `BusinessType` |
| **Numéro de registre de commerce (RCCM)** | `PartnerRequest.registrationNumber` | **obligatoire dès l'étape 2**, 100 caractères maximum |
| **Numéro d'identifiant fiscal (NIU)** | `PartnerRequest.taxId` | facultatif en V1, 100 caractères maximum |
| Site web *(facultatif)* | `PartnerRequest.websiteUrl` | 2048 caractères maximum, URL `http(s)` |
| E-mail de contact public | `PartnerRequest.contactEmail` | obligatoire, format e-mail — **pré-rempli avec l'e-mail de connexion mais modifiable** |
| Téléphone de contact public | `PartnerRequest.contactPhone` | 40 caractères maximum, même format E.164 que l'étape 1 |
| Pays principal | `PartnerRequest.primaryCountryCode` | pré-rempli depuis l'étape 1, modifiable par liste |
| Pays d'exercice | `PartnerRequest.operatingCountries` | **choix multiple** sur `GET /countries/available`, contient au moins le pays principal |
| Présentation de l'activité *(facultatif)* | `PartnerRequest.description` | **1000 caractères maximum, avec compteur** |

`registrationNumber` est rendu obligatoire **à l'étape 2** plutôt qu'à la soumission : c'est le seul moyen d'empêcher la création d'un dossier structurellement non soumissible. **Le backend devrait s'aligner** en déplaçant cette contrainte dans `PartnerRequest` (`@NotBlank`), pour que la règle soit la même des deux côtés.

**Étape 3 — Documents justificatifs** *(nouvelle, et c'est la pièce manquante)*

Au chargement : `GET /api/v1/partners/onboarding/requirements?countryCode={pays}&partnerType={businessType}` pour obtenir la liste des `rules`. Tant que la table `country_kyc_requirements` n'est pas alimentée, se replier sur la règle en dur de `DefaultKycPolicy`.

| Document | Type backend | Obligatoire | Contrainte affichée |
|---|---|---|---|
| Pièce d'identité du responsable | `OWNER_IDENTITY` | **toujours** | PDF, JPEG ou PNG, 10 Mio maximum |
| Registre de commerce | `BUSINESS_REGISTRATION` | **si `businessType = COMPANY`** | idem |
| Attestation fiscale | `TAX_CERTIFICATE` | facultatif | idem |
| Justificatif d'adresse | `ADDRESS_PROOF` | facultatif | idem |
| Portfolio / preuve d'atelier | `PORTFOLIO`, `PROOF_OF_WORKSHOP` | facultatif, suggéré pour `ARTISAN` et `ARTIST` | idem |

Chaque dépôt : `POST /api/v1/partners/me/documents?type={DocumentType}` en `multipart/form-data`, partie `file`. Liste par `GET /api/v1/partners/me/documents`, retrait par `DELETE /api/v1/partners/me/documents/{id}`.

**Étape 4 — Récapitulatif et soumission**

Récapitulatif des étapes 1 à 3, mention explicite « votre dossier sera examiné par notre équipe », puis `POST /api/v1/partners/me/submit`. Le bouton reste désactivé tant que `registrationNumber` est vide ou qu'aucun `OWNER_IDENTITY` n'est présent — la condition exacte de `Partner.submit()` et de `DefaultKycPolicy`, évaluée côté client.

**Écran de suivi, après soumission** *(indispensable et aujourd'hui absent)*

| Statut serveur | Libellé français | Action proposée |
|---|---|---|
| `DRAFT` | Brouillon | « Compléter mon dossier » |
| `SUBMITTED` | Dossier envoyé, en attente d'examen | lecture seule |
| `UNDER_REVIEW` | En cours d'examen | lecture seule |
| `NEEDS_INFO` | Informations complémentaires demandées | affiche `reviewComment`, « Compléter » (`PUT /partners/me`) |
| `REQUIRES_CHANGES` | Corrections demandées | affiche `reviewComment`, « Corriger et renvoyer » |
| `APPROVED` | Partenaire vérifié | accès complet au tableau de bord |
| `REJECTED` | Dossier refusé | affiche `reviewComment`, « Reprendre mon dossier » |
| `SUSPENDED` | Compte suspendu | « Contacter le support » |
| `DELETED` | Dossier supprimé | — |

**Interfaces TypeScript exactes, alignées sur les DTO**

```ts
// ─── Étape 1 : POST /api/v1/auth/register  (auth-service RegisterRequest) ───
export type AccountType = 'EXPLORER' | 'PARTNER';

export interface RegisterPartnerAccountRequest {
  /** @Email @Size(max=254) */
  email: string;
  /** @Pattern("\\+[1-9]\\d{1,14}") — E.164, construit depuis callingCode */
  phone: string | null;
  /** @Size(min=12, max=128) */
  password: string;
  /** @Size(max=80) @Pattern("[\\p{L}\\p{N} .'-]*") */
  displayName: string;
  /** @Size(max=4096) */
  turnstileToken?: string;
  /** @Pattern("[A-Z]{2}") — majuscules imposées par le serveur */
  countryCode: string;
  /** UUID de country-config-service, null si non renseignée */
  cityId: string | null;
  /** @Size(max=10) */
  preferredLanguageCode: string | null;
  /** @Size(max=50) — IANA, ex. "Africa/Douala" */
  timezone: string | null;
  accountType: AccountType;
}

// auth-service AuthResponse + UserResponse
export type UserStatus = 'PENDING' | 'ACTIVE' | 'INACTIVE' | 'SUSPENDED' | 'DELETED';

export interface AuthUserResponse {
  id: number;                      // Long — authUserId, sujet du JWT
  email: string | null;
  phone: string | null;
  status: UserStatus;
  roles: string[];
  permissions: string[];
  scopes: string[];
  /** LocalDateTime : chaîne SANS fuseau ("2026-11-14T09:12:33.123").
   *  À remplacer par Instant côté backend (manquement 24). */
  createdAt: string;
  /** Instant : chaîne UTC avec Z, ou null */
  emailVerifiedAt: string | null;
  accountType: AccountType;
}

export interface RegisterPartnerAccountResponse {
  accessToken: string | null;      // null quand verificationRequired
  refreshToken: string | null;
  tokenType: 'Bearer';
  expiresIn: number;               // secondes
  user: AuthUserResponse;
  verificationRequired: boolean;   // true dès qu'un e-mail est fourni
}

// ─── Étape 2 : POST /api/v1/partners  (partner-service PartnerRequest) ───
export type BusinessType =
  | 'INDIVIDUAL' | 'COMPANY' | 'ASSOCIATION' | 'PUBLIC_ORGANIZATION'
  | 'BUSINESS' | 'ARTISAN' | 'ARTIST' | 'CULTURAL_ASSOCIATION'
  | 'MUSEUM' | 'CULTURAL_EXPERT' | 'TOURISM_OPERATOR';

export interface CreatePartnerRequest {
  /** @NotBlank @Size(max=160) */
  legalName: string;
  /** @Size(max=160) */
  tradeName: string | null;
  /** @NotNull */
  businessType: BusinessType;
  /** @Size(max=100) — exigé par Partner.submit(), donc obligatoire dès ici */
  registrationNumber: string;
  /** @Size(max=100) */
  taxId: string | null;
  /** @NotBlank @Email */
  contactEmail: string;
  /** @Size(max=40) — aucun format serveur ; E.164 imposé côté client */
  contactPhone: string | null;
  /** @Size(max=2048) */
  websiteUrl: string | null;
  /** @Size(max=1000) */
  description: string | null;
  /** @Pattern("^[A-Za-z]{2}$") */
  primaryCountryCode: string;
  /** Set<@Pattern("^[A-Za-z]{2}$")> — contient primaryCountryCode */
  operatingCountries: string[];
}

// partner-service PartnerResponse — les 19 champs, aucun omis
export type PartnerStatus =
  | 'DRAFT' | 'SUBMITTED' | 'UNDER_REVIEW' | 'NEEDS_INFO' | 'REQUIRES_CHANGES'
  | 'APPROVED' | 'REJECTED' | 'SUSPENDED' | 'DELETED';

export interface PartnerResponse {
  id: string;                      // UUID — partnerId
  legalName: string;
  tradeName: string | null;
  businessType: BusinessType;
  registrationNumber: string | null;
  taxId: string | null;
  contactEmail: string;
  contactPhone: string | null;
  websiteUrl: string | null;
  description: string | null;
  primaryCountryCode: string | null;
  operatingCountries: string[];    // Set<String> sérialisé en tableau
  status: PartnerStatus;           // jamais 'VERIFIED'
  reviewComment: string | null;    // motif de refus ou demande de complément
  riskScore: number | null;        // Integer
  submittedAt: string | null;      // Instant
  verifiedAt: string | null;       // Instant
  createdAt: string;               // Instant
  updatedAt: string;               // Instant
}

// ─── Étape 3 : documents  (partner-service DocumentResponse) ───
export type PartnerDocumentType =
  | 'BUSINESS_REGISTRATION' | 'TAX_CERTIFICATE' | 'OWNER_IDENTITY'
  | 'ADDRESS_PROOF' | 'ARTISAN_ASSOCIATION_MEMBERSHIP' | 'PROOF_OF_WORKSHOP'
  | 'PORTFOLIO' | 'CERTIFICATION' | 'OTHER';

export interface PartnerDocumentResponse {
  id: string;                      // UUID
  type: PartnerDocumentType;
  filename: string;                // nom assaini par DocumentUploadPolicy
  contentType: 'application/pdf' | 'image/jpeg' | 'image/png';
  sizeBytes: number;               // long, 1 à 10 485 760
  uploadedAt: string;              // Instant
}

// GET /api/v1/partners/onboarding/requirements?countryCode&partnerType
export interface PartnerOnboardingRequirements {
  countryCode: string;
  partnerType: string;             // businessType en majuscules
  configurationVersion: number;    // 0 tant que la table n'est pas alimentée
  rules: {
    documentType: string;
    required: boolean;
    validityPeriodDays: number | null;
    description: string | null;
  }[];
  receivedDocuments: string[];
  missingDocuments: string[];
}
```

**Où le backend devrait s'aligner plutôt que le mobile**

1. **`registrationNumber`** : la contrainte vit dans `Partner.submit()` (`domain/model/Partner.java:18`) et pas dans `PartnerRequest`. Résultat : le DTO accepte un dossier que le domaine refusera plus tard. Ajouter `@NotBlank` au DTO rend la règle lisible et testable côté client.
2. **`displayName`** : accepté, validé, jamais persisté. C'est un défaut backend que le mobile ne peut pas contourner.
3. **`contactPhone`** : `@Size(max=40)` sans format, alors que `RegisterRequest.phone` impose E.164. Aligner sur `@Pattern("\\+[1-9]\\d{1,14}")` pour que le même numéro soit accepté partout.
4. **`PartnerStatus`** : ajouter la transition qui produit `SUSPENDED`, ou retirer la valeur de l'énumération — aujourd'hui aucune transition ne la produit, et le mobile doit pourtant la gérer.
5. **Décision partenaire** : exposer un endpoint REST d'administration (`POST /api/v1/admin/partners/{id}/decision`) en plus du consommateur Kafka, pour que le statut soit pilotable et testable sans passer par un bus.
6. **`country_kyc_requirements`** : la table existe depuis la migration V6 mais aucune donnée n'y est insérée. Tant que ce n'est pas fait, l'endpoint d'exigences par pays est une coquille vide et toute promesse de KYC adapté au Cameroun est fictive.
7. **`/api/v1/analytics/partners/**`** : la restriction de la Gateway aux rôles d'administration rend inaccessible l'endpoint que le tableau de bord partenaire est censé consommer. C'est une règle de routage à corriger, pas un défaut mobile.

---

## Questions bloquantes pour le propriétaire du produit

1. **Suppression de compte — périmètre exact.** Faut-il un effacement définitif (profil, publications, stories, avis, messages, dossier partenaire) ou une anonymisation conservant les contenus ? Quel délai de grâce ? Et pour un compte créé par Google ou Apple, qui n'a pas de mot de passe, quelle preuve d'intention exiger, puisque `POST /auth/account/deactivate` impose `currentPassword` ? *Cette réponse conditionne le lot 1, seul blocage certain de publication.*
2. **Documents légaux obligatoires en V1 pour un partenaire camerounais.** Le code n'exige aujourd'hui que la pièce d'identité du responsable, plus le registre de commerce pour une `COMPANY`. Faut-il rendre obligatoires le RCCM pour toutes les formes, le NIU, le justificatif d'adresse ? Faut-il alimenter `country_kyc_requirements` dès la V1 ou s'en tenir à la règle en dur ?
3. **Validation des partenaires : manuelle ou automatique ?** Aujourd'hui elle est manuelle, asynchrone et passe exclusivement par Kafka depuis la console d'administration. Qui la fait, sous quel délai annoncé, et faut-il un palier intermédiaire (« partenaire non vérifié » autorisé à préparer ses lieux et sorties sans les publier) ?
4. **Un compte peut-il être à la fois utilisateur et partenaire ?** Le modèle le permet — les rôles s'accumulent, `USER` n'est jamais retiré — mais aucune interface ne permet de basculer entre les deux parcours. Faut-il un sélecteur de contexte, ou deux comptes distincts ?
5. **Connexions tierces conservées en V1 ?** Microsoft est actuellement inopérante (401 Gateway) et Google et Microsoft dépendent de variables de build non injectées. Faut-il corriger les trois, ou ne garder qu'Apple et Google pour la V1 et retirer le bouton Microsoft ?
6. **Fournisseur Mobile Money et périmètre pays.** `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` n'est documentée nulle part et conditionne tout l'encaissement. Quels couples pays/opérateur sont contractuellement confirmés pour la V1 ? Sans cette réponse, la billetterie et le commerce d'œuvres ne sont pas livrables.
7. **Versements aux partenaires.** Aucun endpoint de *payout* n'existe dans `payment-service`. Comment les partenaires sont-ils réglés en V1 : hors application, par virement manuel depuis le grand livre, ou faut-il construire la fonction ?
8. **Réponse du partenaire à un avis.** La fenêtre existe dans l'interface mais aucun endpoint ne la reçoit. Fonction V1 — et il faut alors la construire côté backend — ou retrait de l'interface ?
9. **Mode invité.** `/public/feed`, `/public/feed/users/{id}/posts` et `/public/search` sont ouverts sans jeton et totalement inexploités. Faut-il une découverte avant inscription en V1 ? C'est un levier d'acquisition déjà payé côté backend.
10. **Arbitrage de calendrier.** Compte tenu des 31 jours-personne du périmètre V1 et des deux semaines restantes, laquelle des trois options du §C3.2 retenez-vous : décaler à mi-janvier 2027, publier le parcours explorateur seul, ou publier avec un parcours partenaire en liste d'attente ?
