# RAPPORT 16 — Audit du raccordement API du mobile YeYamo au backend

**Dépôt** : `E:\Daryl\yeyamo-api` (backend Spring Boot, microservices, Gateway Spring Cloud **MVC**)
**Mobile** : `E:\Daryl\yeyamo-api\yeyamo-mobile-expo58` (Expo SDK 58)
**Branche** : `fix/local-stack-bootstrap`
**Date** : 14 novembre 2026
**Échéance produit** : publication App Store / Play Store **fin novembre 2026**
**Nature de l'audit** : statique, lecture seule. Aucun service démarré, aucun `curl`, aucune requête SQL, aucun `git commit`.

---

## 0. Note de méthode et état d'avancement

L'inventaire couvre **chaque fonction** des fichiers `src/features/**/*.api.ts`, `*.service.ts`, tout appel direct à `apiGet/apiPost/apiPut/apiPatch/apiDelete`, tout appel direct à `apiClient.*` (axios) et le transport WebSocket STOMP de la messagerie. Chaque ligne est classée `CONFORME` (1 pt), `ÉCART_MINEUR` (0,5), `ÉCART_BLOQUANT` (0), `ROUTE_ABSENTE` (0), `ENDPOINT_ABSENT` (0), `MOCK` (0). Les écrans ou actions qui devraient appeler le backend et ne le font pas forment des lignes `NON_RACCORDÉ` (0).

Référentiels utilisés :
- routes Gateway : `cloud-conf-yeyamo/api-gateway.properties`, lignes 24 à 542 (`spring.cloud.gateway.server.webmvc.routes[n]`) ;
- règles publiques / rôles : `api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/SecurityConfig.java:34-112` ;
- client HTTP mobile : `yeyamo-mobile-expo58/src/services/api/client.ts` (préfixe `` `${API_BASE_URL}/api/v1` ``, ligne 29) ;
- inventaire backend : 691 couples (verbe, chemin) extraits des `@RestController` des 32 services.

Progression de rédaction : **Partie A écrite**. Les parties B, C et l'annexe CSV suivent, puis la synthèse est renseignée avec les chiffres définitifs.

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
