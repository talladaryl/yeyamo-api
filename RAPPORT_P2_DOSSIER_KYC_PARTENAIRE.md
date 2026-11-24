# P2 — Dossier KYC partenaire : pièce d'identité au choix

Branche `fix/local-stack-bootstrap`. Aucun `git commit`, aucune image construite, aucun conteneur
redémarré : les commandes sont à la fin. Aucun `.env` lu ni affiché ; ce rapport ne contient que des
**noms** de variables.

---

## Étape 0 — Lecture préalable

Chaque constat porte un fichier:ligne. Je distingue ce qui est **vérifié dans le code** de ce qui est
**déduit**.

### 1. Modèle des pièces

| Élément | Constat | Référence |
|---|---|---|
| Entité | `PartnerDocumentEntity`, table `partner_documents` | `partner-service/src/main/java/.../infrastructure/persistence/PartnerDocumentEntity.java:3` |
| Colonnes avant P2 | `id`, `partner_id`, `document_type`, `storage_key` (unique), `original_filename` **NOT NULL**, `content_type`, `size_bytes`, `uploaded_at` | `partner-service/src/main/resources/db/migration/V1__create_partner_schema.sql:12-16` |
| Statut par pièce | **Aucun.** Le modèle ne porte pas de cycle de vie par pièce | `.../domain/model/PartnerDocument.java:4-5` (avant P2) |
| Type de pièce / face | **Aucun champ adapté.** `DocumentType` ne distingue ni le type de papier ni la face | `.../domain/model/DocumentType.java:2` |
| Lien au partenaire | `partner_id` avec clé étrangère vers `partners(id)`, index `idx_partner_documents_partner` | `V1__create_partner_schema.sql:13,17` |
| Métadonnées libres | **Aucune.** Pas de colonne JSON ni de libellé | `PartnerDocumentEntity.java:3` |

**Conséquence** : les deux colonnes demandées par le prompt étaient bien nécessaires.

### 2. Stockage et relecture par l'administrateur

- Le contenu est écrit **dans partner-service**, sur le système de fichiers, pas dans media-service :
  `FilesystemDocumentStorageAdapter`, racine `yeyamo.documents.storage-root`
  (`.../infrastructure/storage/FilesystemDocumentStorageAdapter.java:3`). Le nom du fichier sur le
  disque est déjà un UUID ; seule la colonne `original_filename` conservait le nom choisi par la
  personne.
- La route administrateur **sert un flux**, sans URL signée ni redirection :
  `AdminPartnerService.open()` rend un `InputStream`
  (`.../application/AdminPartnerService.java:28`), et le contrôleur l'enveloppe dans un
  `InputStreamResource` (`.../interfaces/rest/AdminPartnerController.java:32`, avant P2).
- En-têtes posés **avant P2** : `Content-Type` réel, `Content-Length`, `Cache-Control: no-store`,
  et `Content-Disposition: attachment; filename="<nom d'origine>"`. Donc : **pas** de `Pragma`,
  **pas** de `X-Content-Type-Options`, `attachment` au lieu de `inline`, et **le nom de fichier
  d'origine dans l'en-tête**.

### 3. Téléversement

- Paramètres attendus : `type` (`DocumentType`) en requête et `file` en multipart
  (`PartnerController.java:73-83`, avant P2).
- Types acceptés : `application/pdf`, `image/jpeg`, `image/png`, **vérifiés sur les octets magiques**
  — la vérification existait déjà (`DocumentUploadPolicy.java:34-45`, avant P2). Elle était toutefois
  **doublée** d'un contrôle par `Content-Type` seul dans le service
  (`PartnerService.java:90`, avant P2).
- Taille : `yeyamo.documents.max-size-bytes`, défaut 10 485 760 (10 Mo) ; limites multipart
  `10MB` / `11MB` (`cloud-conf-yeyamo/partner-service.properties:29-30`).
- Nom de fichier : assaini mais **conservé** (`DocumentUploadPolicy.safeFilename`, avant P2).

### 4. Règles de soumission et source des exigences

- `POST /me/submit` passait par `DefaultKycPolicy` : `OWNER_IDENTITY` obligatoire pour tous, plus
  `BUSINESS_REGISTRATION` pour `BusinessType.COMPANY` (`.../application/DefaultKycPolicy.java:3`,
  avant P2).
- **Et surtout** : `Partner.submit(int)` exigeait `registrationNumber != null`
  (`.../domain/model/Partner.java:18`, avant P2). **C'est I11 confirmé** : le RCCM était obligatoire
  côté serveur alors qu'aucune surface ne le renseignait.
- `onboarding/requirements` lit la table `country_kyc_requirements`
  (`CountryKycRequirementsService.java:5`, avant P2 ; table créée par
  `V6__country_kyc_requirements.sql:1-16`). **Aucune ligne n'y est insérée par aucune migration** :
  l'endpoint renvoyait donc une liste de règles **vide** pour tout le monde — l'annonce des pièces
  exigées et la validation à la soumission ne disaient pas la même chose.
- Il n'existait **aucun** champ pouvant porter `acceptedKinds` (`Rule` n'avait que `documentType`,
  `required`, `validityPeriodDays`, `description`).

### 5. États où les pièces peuvent être ajoutées ou retirées

`Partner.EDITABLE = {DRAFT, NEEDS_INFO, REQUIRES_CHANGES, REJECTED}`, et `canEditDocuments()`
réutilisait ce même ensemble (`Partner.java:8,20`, avant P2) — donc **REJECTED** y figurait, ce que
le prompt n'inclut pas.

### 6. Mobile — parcours existant

- `src/app/(auth)/register-partner.tsx` : 4 étapes (identité, structure, activité, finalisation).
  Il crée le **compte** puis le dossier partenaire. Il ne collectait **ni RCCM ni NIU** : la
  requête envoyée (`register-partner.tsx:78-84`, avant P2) ne porte pas ces clés.
- `src/app/(auth)/register-partner-multistep.tsx` : 5 lignes, une simple redirection.
- `features/partner-dashboard/partner.api.ts` : `CreatePartnerInput` **portait** `registrationNumber`
  et `taxId` (lignes 54-55, avant P2).
- `usePartnerDashboard.ts:22-23` (cité par le prompt) : ces deux lignes sont dans le **profil de
  démonstration**, pas dans un envoi. Elles valaient `registrationNumber: null, taxId: null`, et le
  statut factice valait `'VERIFIED'` — une valeur que le serveur ne renvoie jamais.
- `partner.api.ts:65` : `submit: () => apiPost('/partners/me/submit')` existait bien.
- **Aucun écran de statut de dossier, aucune entrée « Espace partenaire »** : la recherche de cette
  chaîne dans tout `src/` ne rend rien. Et **aucun** appel à `/partners/me/documents` nulle part :
  **B1 confirmé**.
- Dépendances déjà installées : `expo-camera ~58.0.14` (`package.json:19`),
  `expo-image-manipulator ~58.0.16` (`package.json:29`), `expo-image-picker ~58.0.10`
  (`package.json:30`). Le client API sait déjà porter un multipart
  (`src/services/api/client.ts:10,182-208`).

### 7. Console partenaire

- `features/partner-portal/api.ts` : **5 opérations** avant P2 (statut, création, mise à jour,
  soumission, réservations). Aucune pièce.
- `app/api/user/partner/` : `artworks`, `bookings`, `profile`, `status`, `submit`. Pas de `documents`.
- CSRF : jeton par cookie plus en-tête `X-CSRF-Token`, vérifié par `validateUserMutation`
  (`lib/user-auth/csrf.ts:15-25`), appelé par `rejectInvalidMutation`
  (`lib/user-auth/route-utils.ts:5-9`).
- **`userBackendFetch` sait transmettre un multipart et recevoir un binaire** : il passe `options`
  tel quel à `fetch` et ne force que `Accept` et `X-Correlation-Id`
  (`lib/user-auth/backend.ts:9-22`). Son délai de 10 s était en revanche trop court pour une photo.
- **`userAuthFetch` ne sait pas** : il pose `Content-Type: application/json` dès qu'il y a un corps
  (`lib/user-auth/client.ts:38`), ce qui rendrait tout multipart illisible. D'où le nouveau
  `userAuthUpload`.
- Le message « La soumission nécessite les documents KYC exigés par le Backend. »
  (`partner-portal.tsx:27`, avant P2) était la seule mention des pièces — **B1 et I7 confirmés**.

### 8. Console administrateur

- `features/partners/` : liste (`partners-page.tsx`), détail à 10 onglets
  (`partner-detail.tsx`), dialogue de décision (`partner-review-dialog.tsx`).
- L'onglet KYC affichait, pour chaque type de pièce : « *URL sensible non affichée dans le
  navigateur.* » (`partner-detail.tsx:3`, avant P2). **B2 confirmé** : aucune pièce n'était
  ouvrable.
- **Le proxy transmet déjà un corps binaire intact** : il passe `upstream.body` en flux et recopie
  le `Content-Type` amont (`app/api/backend/[...path]/route.ts:30-34`, avant P2). Il imposait
  cependant `Accept: application/json` (ligne 16) et laissait tomber `Cache-Control`, `Pragma`,
  `Content-Disposition` et `X-Content-Type-Options`.
- Le motif était **déjà obligatoire** pour toute décision :
  `reviewComment: z.string().trim().min(3, "Le commentaire est obligatoire")`
  (`features/partners/schemas/partner-review-schema.ts:1`), et le `<textarea>` porte `required`
  (`partner-review-dialog.tsx:75`, avant P2). Rien à ajouter sur ce point.

### 9. Notification du partenaire à la décision — *rapport seulement*

- `admin-service` publie `partner.approved` / `partner.rejected` / `partner.needs_info` /
  `partner.requires_changes` sur `admin.events`
  (`admin-service/src/main/java/.../service/ValidationService.java`).
- `partner-service` les consomme pour mettre le statut à jour
  (`.../infrastructure/messaging/PartnerDecisionConsumer.java:3`).
- `auth-service` consomme `partner.approved` pour accorder le rôle
  (`.../event/PartnerApprovedConsumer.java`).
- `notification-service` **connaît** ces types d'événements et exige `ownerUserId` dans leur charge
  utile (`.../infrastructure/messaging/EventNotificationPolicy.java:104-105,135`).

**Déduit, non vérifié** : je n'ai pas suivi le chemin complet de `EventNotificationPolicy` jusqu'à
l'envoi effectif d'un courriel ou d'une notification poussée. Le partenaire voit la décision en
rouvrant son dossier ; qu'il soit **prévenu** sans l'ouvrir reste à confirmer. Le mobile et la
console annoncent « Vous serez prévenu de la décision », conformément au prompt — si la chaîne de
notification n'aboutit pas, c'est cette phrase qui devient fausse, pas le dossier.

---

## Partie 1 — Serveur (partner-service)

### Migration

`partner-service/src/main/resources/db/migration/V7__partner_identity_documents.sql` — compatible
H2 (`ALTER TABLE ADD COLUMN`, `CHECK`, `CREATE INDEX`, `CURRENT_TIMESTAMP`, aucun type propre à
PostgreSQL) :

- `partner_documents.identity_document_kind VARCHAR(20)` + `ck_partner_document_kind` ;
- `partner_documents.document_side VARCHAR(10)` + `ck_partner_document_side` ;
- index `idx_partner_documents_identity (partner_id, document_type, identity_document_kind, document_side)` ;
- `country_kyc_requirements.accepted_kinds VARCHAR(200)` ;
- **une** ligne d'exigence, pays `**` et type `*`, document `OWNER_IDENTITY`,
  `accepted_kinds = 'NATIONAL_ID_CARD:FRONT,BACK|PASSPORT:FRONT'`.

### Type de pièce et face

- `IdentityDocumentKind {NATIONAL_ID_CARD, PASSPORT}` et `DocumentSide {FRONT, BACK}`, nouveaux
  (`domain/model/`). `IdentityDocumentKind.requiredSides()` porte la règle « la carte a deux faces,
  le passeport une ».
- `PartnerDocument` et `PartnerDocumentEntity` portent les deux champs ; `JpaPartnerAdapter` les
  transporte dans les deux sens.
- `POST /me/documents` accepte `identityKind` et `side`
  (`interfaces/rest/PartnerController.java:75-87`) et refuse : `PARTNER_DOCUMENT_KIND_REQUIRED` (400),
  `PARTNER_DOCUMENT_SIDE_REQUIRED` (400), `PARTNER_DOCUMENT_SIDE_INVALID` (400)
  (`application/PartnerService.java`, `addDocument`).
- **Remplacement et changement de type** sont faits dans la même transaction par
  `PartnerService.discardSupersededIdentity()` : la face redéposée et **toutes** les pièces de
  l'autre type sont retirées, base et contenu. Invariant tenu : les pièces d'identité actives d'un
  dossier ont toujours le même type.
- `GET /me/documents` rend `id`, `type`, `identityKind`, `side`, `status`, `uploadedAt`,
  `sizeBytes`, `contentType` — **ni contenu, ni URL, ni nom de fichier**
  (`interfaces/rest/DocumentResponse.java`). Le modèle ne portant aucun cycle de vie par pièce
  (étape 0, point 1), `status` vaut `UPLOADED` pour toute pièce présente ; je ne lui ai pas inventé
  de stockage.

### Validation du fichier

`interfaces/rest/DocumentUploadPolicy.java`, réécrit :

- `image/jpeg` et `image/png` seulement, **et le type déclaré doit correspondre aux octets lus**
  (`FF D8 FF`, `89 50 4E 47`) — un PDF déguisé en `image/jpeg` est refusé :
  `PARTNER_DOCUMENT_TYPE_UNSUPPORTED` (400) ;
- au-delà de 8 Mio : `PARTNER_DOCUMENT_TOO_LARGE` (**413**) ;
- `generatedFilename()` remplace `safeFilename()` : le nom stocké est `piece-<uuid>.jpg`, le nom
  d'origine n'est **ni stocké ni journalisé**.

**Limites de taille** : `yeyamo.documents.max-size-bytes` passe de `10485760` à `8388608`
(`cloud-conf-yeyamo/partner-service.properties:28`). Les limites multipart restent `10MB` / `11MB`
(lignes 29-30) : 8 Mio = 8 388 608 octets < 10 Mo, **elles laissent donc passer** et je ne les ai pas
touchées. La Gateway n'impose **aucune** limite de corps : `grep -i "size|multipart|codec"` sur
`cloud-conf-yeyamo/api-gateway.properties` ne rend qu'un paramètre de disjoncteur (ligne 665).
Rien à corriger, donc **pas besoin de reconstruire `api-gateway`**.

Un dépassement de la limite multipart de Spring sortait en 500 ; `MaxUploadSizeExceededException`
est désormais traduit en 413 `PARTNER_DOCUMENT_TOO_LARGE` (`GlobalExceptionHandler.java`).

### Verrouillage

`Partner.DOCUMENTS_EDITABLE = {DRAFT, NEEDS_INFO, REQUIRES_CHANGES}`, distinct de `EDITABLE`
(`domain/model/Partner.java:8-10`, `canEditDocuments()` ligne 22). Ajout, remplacement et retrait hors de ces états renvoient
**409 `PARTNER_DOSSIER_LOCKED`**.

**Écart assumé** : `REJECTED` reste dans `EDITABLE`, donc un dossier refusé peut encore être
**modifié** (ce qui le repasse en `DRAFT`, `Partner.update()`), mais plus recevoir de pièce
directement. Le prompt ne liste que trois états pour les pièces ; je n'ai pas élargi `EDITABLE`, qui
gouverne les informations et n'était pas dans le périmètre.

### Exigences et soumission

- `CountryKycRequirementsService` réécrit : les lignes du **joker** (`**` / `*`) valent pour tous les
  pays et tous les types, et une ligne propre à un pays et à un type les remplace **document par
  document**. `acceptedKinds` est décodé depuis `accepted_kinds` ; une valeur illisible retombe sur
  la configuration par défaut plutôt que de bloquer une soumission.
- `Rule` gagne `acceptedKinds` **sans perdre** `documentType`, `required`, `validityPeriodDays` ni
  `description`, comme le prompt l'autorise.
- **Décision à signaler** : si la table ne décrit pas `OWNER_IDENTITY`, le service **synthétise**
  l'exigence par défaut (`defaultIdentityRule()`). Sans cela, l'endpoint annonçait « aucune pièce
  exigée » alors que `DefaultKycPolicy` en exige une — l'incohérence relevée à l'étape 0, point 4.
  Le revers est qu'un exploitant ne peut pas supprimer cette exigence par configuration. C'est
  exactement la décision 1 de la V1 ; je le signale parce que c'est une contrainte, pas un détail.
- `registrationNumber` et `taxId` : **plus aucune validation de présence**.
  `Partner.submit(int)` devient `Partner.submit()` et ne vérifie plus que l'état.
  `PartnerRequest` les garde facultatifs (`@Size(max=100)` seulement), pour que les clients qui les
  envoient encore ne cassent pas.
- `POST /me/submit` refuse avec **422 `PARTNER_DOCUMENTS_MISSING`** et `details.missing` :
  `["OWNER_IDENTITY"]` si aucune pièce, `["OWNER_IDENTITY:NATIONAL_ID_CARD:BACK"]` si le verso
  manque (`application/DefaultKycPolicy.java`).
  Pour porter cet objet, `ErrorResponse.details` passe de `List<FieldError>` à `Object`, et
  `PartnerException` accepte un `Map<String,Object>`. La forme JSON des erreurs de validation
  (`details: [{field, message}]`) est **inchangée**.
- `submittedAt` existait déjà en base (`V1__create_partner_schema.sql:6`) ; aucune migration
  nécessaire. Il est maintenant exposé dans `GET /me` (il l'était déjà) **et** dans
  `AdminPartnerResponse.Summary` et `Document`.

### Accès administrateur aux pièces

`interfaces/rest/AdminPartnerController.java`, route `/{partnerId}/kyc/documents/{documentId}` :

- `@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")` — **vérifié** : SUPPORT n'y a pas accès ;
- la pièce doit appartenir au partenaire, sinon 404 (`findByIdAndPartnerId`,
  `AdminPartnerService.java:28`) ;
- en-têtes : `Content-Type` réel, `Cache-Control: no-store`, `Pragma: no-cache`,
  `Content-Disposition: inline; filename="<id de la pièce>.jpg"` (plus le nom d'origine),
  `X-Content-Type-Options: nosniff` ;
- **audit** : `event=PARTNER_KYC_DOCUMENT_VIEWED adminId=… partnerId=… documentId=…`, sur le
  journal `yeyamo.audit.partner`. Rien d'autre n'y figure.
  Le journal d'audit d'admin-service est alimenté par **appel REST**, pas par événement : je n'ai
  trouvé aucun consommateur qui écrirait `/api/v1/admin/audit-logs` depuis un message. La ligne de
  journal est donc la trace, comme le prompt l'autorise.
- `GET /{id}/kyc` expose `identityKind`, `side` et `submittedAt`.

### Un défaut trouvé au passage, hors périmètre annoncé

`GlobalExceptionHandler` attrapait `Exception` sans traiter `AccessDeniedException` : **tout refus
de `@PreAuthorize` sortait en 500 au lieu de 403**, dans tout partner-service. Mon test
`supportCannotOpenIdentityDocuments` l'a mis au jour. Corrigé par un handler dédié
(`GlobalExceptionHandler.java`, `denied`).

### Tests — `PartnerIdentityDocumentTests`, 19 tests

Les 14 scénarios demandés, plus cinq que j'ai ajoutés (type et face obligatoires, dossier sans
aucune pièce, 8 Mio pile accepté, la liste du partenaire ne porte ni contenu ni URL, les exigences
annoncent les deux types acceptés).

| Scénario demandé | Test |
|---|---|
| carte : recto puis verso, soumission acceptée | `nationalIdCardWithBothSidesCanBeSubmitted` |
| passeport : page seule, soumission acceptée | `passportWithIdentityPageCanBeSubmitted` |
| passeport avec `side=BACK` → 400 | `passportRejectsBackSide` |
| carte sans verso → 422 avec `missing` | `missingBackSideIsReported` |
| passage carte → passeport retire les deux faces | `switchingKindDiscardsTheOtherKind` |
| remplacement d'un recto | `uploadingTheSameSideReplacesIt` |
| mauvais octets magiques | `wrongMagicBytesAreRejected` |
| 8 Mio + 1 octet | `oversizedPhotoIsRejected` |
| dossier verrouillé | `submittedDossierIsLocked` |
| un partenaire ne voit ni ne retire les pièces d'un autre | `documentsAreScopedToTheirOwner` |
| un SUPPORT reçoit 403 | `supportCannotOpenIdentityDocuments` |
| un administrateur ne peut pas ouvrir sous un autre partenaire | `documentMustBelongToThePartner` |
| en-têtes `no-store` présents | `openingADocumentIsPrivateAndAudited` |
| aucune donnée de pièce dans les journaux | `originalFilenameIsNeverKept` (capture Logback) |

`src/test/resources/application.properties` reçoit les limites multipart `10MB` / `11MB` : sans
elles, le défaut Spring de 1 Mo faisait échouer les envois de test bien avant la règle des 8 Mio.

---

## Partie 2 — Mobile

### Nouveau parcours, en trois étapes

`src/app/(partner-dashboard)/dossier.tsx` (route déclarée dans `src/app/_layout.tsx:562`).

Le parcours en trois étapes est celui du **dossier**, pour un compte déjà connecté — pas celui de
l'inscription. C'est ce que décrit le test 1 du prompt (« avec un compte explorateur, rejoindre
l'Espace partenaire »), et c'est la seule lecture possible : l'étape 2 téléverse des pièces, ce qui
exige un jeton, donc un compte existant. `register-partner.tsx` reste l'inscription, inchangée dans
sa structure.

1. **Informations** — raison sociale, nom commercial, activité, téléphone, pays, description.
   **Ni RCCM ni NIU**, ni dans le formulaire ni dans `CreatePartnerInput`
   (`features/partner-dashboard/partner.api.ts`).
2. **Pièce d'identité** — `components/partner-dashboard/IdentityDocumentStep.tsx` :
   deux tuiles (rayon 12, fond uni, bordure 1 px neutre → 2 px `colors.primary` et icône Feather
   `check` à la sélection, `accessibilityRole="radio"`), icônes `credit-card` et `book` ;
   consignes et ratios d'aperçu **1,586** (carte) et **1,42** (passeport) ; par face, « Prendre une
   photo » (`camera`, appareil arrière) et « Choisir dans la galerie » (`image`) ; aperçu
   `contentFit="cover"` rayon 12, « Envoi… » avec pourcentage, puis « Envoyé » et « Reprendre ».
   Changer de type alors que des photos existent ouvre la confirmation « Les photos déjà envoyées
   pour l'autre pièce seront supprimées. » — et, à la confirmation, les pièces de l'autre type sont
   **effectivement supprimées tout de suite** (`changeKind`), sans attendre le prochain envoi.
   « Continuer » ne s'active que quand toutes les faces du type choisi sont envoyées.
3. **Vérification et envoi** — récapitulatif, vignettes par face, « Votre dossier sera examiné sous
   24 heures. Vous serez prévenu de la décision. », puis `POST /me/submit`. Sur
   `PARTNER_DOCUMENTS_MISSING`, retour à l'étape 2 avec la face manquante bordée en
   `colors.danger`.

### Traitement de l'image

`features/partner-dashboard/identity-photo.ts` : `expo-image-manipulator`, plus grand côté à
**2000 px**, **JPEG 0,85**.

**Sur l'EXIF — ce que j'ai vérifié et ce que je déduis.** Vérifié : le flux demande
`exif: false` à `expo-image-picker`, puis `manipulateAsync(..., {format: SaveFormat.JPEG})`
réencode systématiquement. Déduit, non exécuté sur appareil : ce réencodage reconstruit le fichier
à partir des seuls pixels décodés et n'écrit donc pas de bloc EXIF, position GPS comprise. Je ne l'ai
pas confirmé en relisant les octets d'un fichier produit sur iPhone — c'est le test 1 ci-dessous qui
le tranchera si vous voulez une preuve.

L'envoi est un multipart (`file`, `type=OWNER_IDENTITY`, `identityKind`, `side`) avec progression via
`onUploadProgress` et **une** nouvelle tentative automatique sur erreur réseau
(`usePartnerDossier.ts`, `isNetworkError`). Il part **dès que la photo est choisie**. Le fichier
temporaire est supprimé après l'envoi réussi, via `expo-file-system` — module **déjà présent**
(`node_modules/expo-file-system@58.0.14`, déclaré par `node_modules/expo/package.json`), donc
**aucune dépendance nouvelle** ; la suppression est dans un `try/catch` et un échec n'interrompt
rien. Autorisations demandées au clic ; en cas de refus, message explicatif et bouton « Ouvrir les
Réglages » (`Linking.openSettings()`).

### Reprise et statut

- `components/partner-dashboard/PartnerProfileDashboard.tsx` porte une carte **« Espace
  partenaire »** avec l'état du dossier et « Compléter mon dossier » (bouton de 44 px minimum) vers
  la première étape incomplète. Elle n'existait pas : un partenaire au dossier incomplet voyait un
  tableau de bord vide sans savoir ce qui lui manquait.
- L'écran de statut couvre `DRAFT`, `SUBMITTED` / `UNDER_REVIEW` (date d'envoi + « Réponse sous
  24 heures »), `NEEDS_INFO` / `REQUIRES_CHANGES` (motif + reprise), `REJECTED` (motif),
  `APPROVED`.
- `src/config/features.ts` et le badge `VERIFIED` sont **intacts**, comme demandé.

**Un écart à signaler.** J'avais d'abord typé `PartnerProfile.status` sur l'union des neuf statuts
du serveur. Cela a fait apparaître **deux erreurs `tsc`** — `settings.tsx:34` et
`PartnerProfileDashboard.tsx:81` comparent encore ce champ à `'VERIFIED'`, que le serveur ne renvoie
pas. Le prompt réserve ce badge à P3 ; j'ai donc laissé `status: string` et ajouté
`partnerStatusOf()` qui rend l'état réel ou `undefined`. Le défaut reste visible pour P3, et le
dossier n'en dépend pas.

### Messages d'erreur

Six codes ajoutés à `src/services/api/server-error-codes.ts` et traduits dans
`src/services/api/errors.ts`, exactement aux phrases du prompt. Le **contrat de compilation**
(`Record<TranslatedErrorCode, string>`) garantit qu'un code sans traduction fait échouer `tsc`.
`AppApiError` gagne `missingDocuments`, rempli depuis `details.missing` pour un 422
`PARTNER_DOCUMENTS_MISSING`.

---

## Partie 3 — Console partenaire

- Routes Next, sur le modèle de `/api/user/partner/*` (CSRF + `userBackendFetch`) :
  - `GET` et `POST /api/user/partner/documents` — le POST relit le corps pour vérifier type et
    taille **avant** de l'envoyer (un fichier qui sera refusé ne traverse pas la Gateway), accepte
    8 Mio, et porte le délai à 60 s ;
  - `DELETE /api/user/partner/documents/[id]` ;
  - `GET /api/user/partner/requirements`.
- `userAuthUpload` ajouté à `lib/user-auth/client.ts` : `userAuthFetch` imposait
  `Content-Type: application/json` (étape 0, point 7) et aurait rendu le multipart illisible.
- Formulaire : RCCM et NIU retirés de l'interface **et** de `PartnerInput`. Le mapper Zod les
  **lit toujours**, à `null` (`features/partner-portal/mapper.ts:5`), comme demandé.
- Section **« Pièce d'identité »** (`features/partner-portal/components/identity-documents.tsx`) :
  mêmes libellés et consignes que le mobile, tuiles `role="radio"` avec `IdCard` et `BookOpen`
  (Lucide), `<input type="file" accept="image/jpeg,image/png" capture="environment">`, même
  confirmation au changement de type, aperçu par `URL.createObjectURL` **révoqué au démontage et à
  chaque remplacement**, progression, « Reprendre », verrouillage selon le statut.
- Redimensionnement navigateur : `features/partner-portal/lib/resize-identity-photo.ts`, 2000 px et
  JPEG 0,85 par `canvas` — le dessin ne recopie que les pixels, donc les métadonnées ne survivent
  pas. Test `tests/resize-identity-photo.test.ts` : **3 tests verts**, sur les dimensions produites,
  le type `image/jpeg` et la qualité.
- Les types acceptés et leurs faces viennent de `requirements.acceptedKinds`, avec un repli local
  seulement si le serveur ne les annonce pas (`mapper.ts`, `expectedSides`).
- « Envoyer mon dossier » n'est actif que quand le jeu de pièces est complet, et le message
  `partner-portal.tsx:27` est remplacé par la mention des 24 heures.
- **360 px** : `styles/partner-identity.css` passe les tuiles en une colonne et le bouton en pleine
  largeur sous 420 px ; boutons à `min-height: 44px` ; rayons `--yy-radius-md` (16 px) et
  `--yy-radius-sm` (10 px)... **à une exception près** : `--yy-radius-sm` vaut 10 px, sous le
  minimum de 12 px demandé. Je ne l'utilise donc que pour le badge « En retard » ; tout le reste de
  ce que je crée est en `--yy-radius-md`. Si vous voulez 12 px partout, c'est `--yy-radius-sm` qu'il
  faut changer dans `styles/tokens.css`, ce qui touche toute la console — je ne l'ai pas fait de ma
  propre initiative.

---

## Partie 4 — Console administrateur

- `features/partners/components/kyc-documents.tsx` : libellé du type de pièce, vignettes des faces
  attendues chargées **en `blob`** par le proxy, visionneuse plein écran avec zoom (molette,
  `ZoomIn`, `ZoomOut`), rotation de 90° (`RotateCw`), passage d'une face à l'autre
  (`ChevronLeft` / `ChevronRight`, flèches du clavier), fermeture par `Échap`.
  **Aucun bouton de téléchargement.** Chaque URL d'objet est révoquée au démontage. Une face
  attendue absente affiche « Non fournie ».
- Le proxy transmettait déjà le binaire (étape 0, point 8). Deux corrections ciblées, sans toucher
  au traitement JSON : l'`Accept` de l'appelant est transmis (défaut `application/json` conservé),
  et `Cache-Control`, `Pragma`, `Content-Disposition`, `X-Content-Type-Options` de la réponse amont
  sont recopiés — sans cela, les en-têtes de confidentialité posés par le serveur disparaissaient au
  passage du proxy.
- `apiFetchBlob` ajouté à `lib/api/client.ts` : `apiFetch` parse du JSON.
- **Garde de décision** : `features/partners/lib/viewed-documents.ts` tient, en mémoire pour la
  durée de la session de navigation, les pièces réellement **ouvertes dans la visionneuse**.
  « Approuver » est désactivé — l'option **et** le bouton de confirmation — tant qu'elles ne l'ont
  pas toutes été, avec l'infobulle « Ouvrez toutes les photos de la pièce avant d'approuver. ».
  Rien n'est écrit sur le disque : un rechargement remet le compteur à zéro. La garde vaut dans la
  file **et** dans le détail, et un administrateur qui a ouvert les photos dans le détail peut
  décider depuis la file, dans la même session.
- **Motif obligatoire** : déjà le cas avant P2 pour les quatre décisions
  (`schemas/partner-review-schema.ts:1`, `min(3)`). Les trois décisions non positives le disent
  maintenant explicitement dans leur description.
- **24 heures** : `features/partners/lib/review-deadline.ts`. « Soumis le … — à traiter avant le … »
  en heure locale, badge **« En retard »** en `--yy-danger` au-delà, dans la file et dans le détail.
  La file place les dossiers `SUBMITTED` et `UNDER_REVIEW` devant, **du plus ancien envoi au plus
  récent** ; un dossier sans date d'envoi passe en dernier.
- Au passage, deux colonnes qui affichaient « Non exposé » montrent la donnée réelle : le
  responsable (`ownerUserId`) et la date de création. C'est un identifiant, pas un nom — mais il est
  exposé, donc l'afficher est exact.

---

## Vérifications exécutées

| Vérification | Résultat |
|---|---|
| `mvn -o test` partner-service | **36 tests, 0 échec, BUILD SUCCESS** |
| Mobile `tsc` (`--max-old-space-size=1200 --max-semi-space-size=8`) | **17 erreurs, soit la base exacte, aucune nouvelle** |
| Mobile ESLint (9 fichiers touchés) | **0 problème** |
| Console `npx tsc --noEmit` | **0 erreur** |
| Console `npx eslint .` | **0 erreur, 14 avertissements** — la base exacte |
| Console `npx vitest run` | **93 réussis, 2 échecs** |

**Sur les deux échecs `vitest`** : ils sont dans `tests/hero-video-background.test.tsx` et **ne
viennent pas de P2**. Je l'ai vérifié plutôt que supposé : avec toutes mes modifications mises de
côté (`git stash --include-untracked`), ce fichier échoue à l'identique. Les 23 fichiers ont été
restaurés ensuite, et `tsconfig.tsbuildinfo`, réécrit par `tsc`, a été remis à son état d'origine.

Aucun autre service que partner-service n'est touché. `api-gateway` n'a pas changé : sa
configuration n'impose aucune limite de taille de corps (voir Partie 1).

---

## Commandes PowerShell

À lancer depuis `E:\Daryl\yeyamo-api`. **Rien n'a été exécuté** : ni construction, ni redémarrage.

### 1. Arrêt

```powershell
docker compose stop partner-service
```

### 2. Construction

```powershell
# Seul partner-service a changé côté serveur.
cd E:\Daryl\yeyamo-api\partner-service
mvn -o -DskipTests package
cd E:\Daryl\yeyamo-api
docker compose build partner-service
```

### 3. Redémarrage par paliers

```powershell
# Palier 1 — l'infrastructure doit être debout avant la migration.
docker compose up -d postgres redpanda
Start-Sleep -Seconds 20
docker compose ps postgres redpanda

# Palier 2 — configuration et annuaire.
docker compose up -d config-server registry-service
Start-Sleep -Seconds 30
docker compose ps config-server registry-service

# Palier 3 — partner-service, qui joue Flyway au démarrage.
docker compose up -d partner-service
Start-Sleep -Seconds 40
docker compose logs --tail 80 partner-service

# Palier 4 — la Gateway, inchangée, reprend la route.
docker compose up -d api-gateway
Start-Sleep -Seconds 20
docker compose ps
```

### 4. Vérification Flyway

```powershell
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;"

# Les deux colonnes et leurs contraintes.
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT column_name, data_type, character_maximum_length FROM information_schema.columns WHERE table_name='partner_documents' AND column_name IN ('identity_document_kind','document_side');"

# L'exigence unique, avec ses types de pièce acceptés.
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT country_code, partner_type, document_type, required, accepted_kinds FROM country_kyc_requirements;"
```

### 5. Console en local

```powershell
cd E:\Daryl\yeyamo-api\yeyamo-admin
npm run dev
# Pour l'essai depuis un téléphone (test 4), écouter sur toutes les interfaces :
#   npm run dev -- --hostname 0.0.0.0
# puis ouvrir http://<adresse-ip-locale-de-la-machine>:3000
```

---

## Tests à faire passer

### 1. iPhone, Expo Go, carte d'identité

Avec un compte explorateur, ouvrir le profil puis l'**Espace partenaire** → « Compléter mon
dossier ». Vérifier que l'étape 1 ne demande **ni RCCM ni NIU**. Étape 2 : choisir « Carte nationale
d'identité », prendre le **recto** à l'appareil photo, choisir le **verso** dans la galerie, vérifier
« Envoyé » sur les deux. Fermer complètement l'application, la relancer : « Compléter mon dossier »
doit ramener à l'**étape 3**. Envoyer : l'écran de statut doit afficher « Dossier en cours
d'examen », la date d'envoi et « Réponse sous 24 heures ».

### 2. iPhone, passeport et changement de type

Second compte : choisir « Passeport » → **une seule** carte « Page d'identité ». Envoyer après une
photo. Troisième compte : envoyer un **recto de carte**, puis passer à « Passeport » → la
confirmation s'affiche, et après acceptation le recto est retiré (vérifiable par la requête SQL du
test 7).

### 3. Refus de l'appareil photo

Réglages iOS → refuser l'appareil photo à YeYamo, puis « Prendre une photo » : message explicatif et
bouton « Ouvrir les Réglages » qui ouvre bien la fiche de l'application.

### 4. Console partenaire depuis un téléphone

Avec un autre compte, sur `http://<adresse-ip-locale>:3000/partner/profile` : le même parcours.
Toucher une zone de photo doit **ouvrir l'appareil photo** (`capture="environment"`). Vérifier
qu'il n'y a **aucun défilement horizontal** à 360 px de large et que chaque bouton fait au moins
44 px de haut.

### 5. Console administrateur sur ordinateur

Se connecter en ADMIN, ouvrir **Partenaires** : les dossiers en attente doivent apparaître **du plus
ancien au plus récent**, avec « Soumis le … — à traiter avant le … ». Ouvrir un dossier, onglet
**KYC** : « Approuver » doit être **désactivé**. Ouvrir chaque photo dans la visionneuse (molette
pour zoomer, `RotateCw` pour tourner, `Échap` pour fermer), puis rouvrir « Décider KYC » :
« Approuver » doit être **actif**. Approuver, puis actualiser le mobile du partenaire : il doit voir
`APPROVED`.

### 6. Demande de compléments

Sur un autre dossier, choisir « Demander des compléments » avec un motif. Sur le mobile du
partenaire, le motif doit s'afficher en haut du dossier. Remplacer une photo, renvoyer, vérifier le
retour en « en cours d'examen ».

### 7. SQL en lecture seule

```powershell
# Pièces actives par dossier, avec le type de pièce et la face.
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT p.legal_name, p.status, p.submitted_at, d.document_type, d.identity_document_kind, d.document_side, d.size_bytes, d.original_filename FROM partners p LEFT JOIN partner_documents d ON d.partner_id = p.id ORDER BY p.submitted_at NULLS LAST, d.document_side;"

# Après un remplacement ou un changement de type : une seule ligne par face,
# et un seul identity_document_kind par dossier.
docker compose exec -T postgres psql -U postgres -d yeyamo_partner -c `
  "SELECT partner_id, count(DISTINCT identity_document_kind) AS types, count(*) AS pieces FROM partner_documents WHERE document_type='OWNER_IDENTITY' GROUP BY partner_id HAVING count(DISTINCT identity_document_kind) > 1;"
# Cette dernière requête doit ne renvoyer AUCUNE ligne.
```

Vérifier aussi qu'`original_filename` commence toujours par `piece-` : aucun nom de fichier choisi
par une personne ne doit s'y trouver.

### 8. Journaux

```powershell
# Une ligne par ouverture de pièce, et rien d'autre.
docker compose logs partner-service | Select-String "PARTNER_KYC_DOCUMENT_VIEWED"

# Aucun nom de fichier d'origine, aucun contenu de pièce.
docker compose logs partner-service | Select-String -Pattern "\.jpg|\.jpeg|\.png" | Select-Object -First 20
# Les seuls noms attendus sont de la forme piece-<uuid>.jpg.
```

---

## Ce qui reste ouvert

1. **La notification de la décision** n'est pas prouvée (étape 0, point 9). Le mobile et la console
   promettent « Vous serez prévenu de la décision ». Si la chaîne `admin.events` →
   notification-service → courriel ou notification poussée n'aboutit pas, c'est cette phrase qu'il
   faut corriger, ou la chaîne.
2. **L'effacement de l'EXIF** est déduit du réencodage, pas constaté sur un fichier produit par un
   appareil. Le test 1 le confirmera.
3. **`REJECTED` reste modifiable** pour les informations, pas pour les pièces (Partie 1,
   « Verrouillage »).
4. **`--yy-radius-sm` vaut 10 px** dans `styles/tokens.css`, sous le minimum de 12 px. Je ne m'en
   sers que pour un badge et je n'ai pas modifié le jeton, qui gouverne toute la console.
5. **L'exigence `OWNER_IDENTITY` ne peut pas être retirée par configuration** : elle est
   synthétisée quand la table ne la décrit pas, pour que l'annonce et la validation concordent.
6. **`tests/hero-video-background.test.tsx` échoue**, avant comme après P2. Ce n'est pas P2, mais
   c'est deux tests rouges dans la console.
