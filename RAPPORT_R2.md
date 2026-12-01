# R2 — Recette globale avant déploiement

Branche `fix/local-stack-bootstrap`. Aucun `.env` lu ni affiché. Aucun `git commit`, aucune
image construite, aucun conteneur démarré.

---

# Verdict final de R2

| # | Objet | Verdict | Ce qui l'accompagne |
|---|---|---|---|
| **1** | **Déploiement du backend et de `yeyamo-admin`** | **GO** | aucun identifiant bloquant. **Trois conditions**, toutes sur le VPS : `COMPOSE_PROFILES=core,discovery,social,experience` posée, `./scripts/check-production-env.sh` à **0**, et `cloud-conf-yeyamo` **poussé avant** les images |
| **2** | **Build `preview`** | **GO** | aucun identifiant bloquant. **Quatre variables EAS** à créer dans le profil `preview` : `GOOGLE_SERVICES_JSON` (type **`file`**), `EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY`, `EXPO_PUBLIC_PAYMENTS_ENABLED=false`, et les deux adresses de l'API en `https`/`wss`. Sans elles, le build **s'arrête tôt en les nommant** |
| **3** | **Build `production` et soumission en test fermé** | **GO** | aucun identifiant bloquant. **Quatre conditions** : les deux pages Google **en ligne** avant l'envoi, les deux comptes d'examen créés avec le **partenaire déjà approuvé**, **aucune capture montrant un écran de paiement**, et `docs/RECETTE_R2.md` **verte en colonne production** |

**Aucun des 39 constats de R2 ne bloque l'une des trois lignes.** Les deux seuls qui restent
hors code sont à la charge de Daryl et sont nommés dans `deploy/ACTIONS_DARYL.md` :
**R2-009** (`BOOKING_QR_SECRET` à renseigner — et à ne **jamais** changer après le
lancement) et **R2-017** (la redirection `www.yeyamo.com` → `yeyamo.com`, à régler dans le
domaine Dokploy). Tous les autres sont REPORTABLE, triés par importance en [D.2](#d2--les-constats-reportable-tris-par-importance).

**Les trois conditions de la ligne 1 ne sont pas des réserves sur le travail livré** : ce
sont des actions qui ne peuvent se faire que sur le serveur. La première est la plus
silencieuse — sans `COMPOSE_PROFILES`, `docker compose up -d` ne démarre **aucun**
conteneur, et n'affiche aucune erreur.

## Les quatre défauts de R2 qui auraient arrêté la journée d'ouverture

| # | Défaut | Comment il a été trouvé |
|---|---|---|
| 1 | **`admin-service` n'était que dans le profil `advanced`** : aucun partenaire ne pouvait être approuvé | en calculant la somme mémoire — `docker compose config --services` ne renvoyait que 28 des 41 services |
| 2 | **`/actuator/metrics` et `/actuator/prometheus` lisibles par tout compte connecté** à travers la Gateway | en écrivant le test qui devait confirmer qu'ils étaient fermés |
| 3 | **`AccessDeniedException` rendue en 500** dans cinq services : le client lisait « erreur interne » au lieu d'« accès refusé », et chaque tentative non autorisée était journalisée comme une panne | en écrivant les tests de 403 du palier 1.A |
| 4 | **le rôle `PARTNER` n'atteignait pas le mobile** pendant 30 minutes après l'approbation : l'espace partenaire restait fermé | en traçant la chaîne de validation, service par service (0.D.2) |

Un cinquième mérite d'être cité, parce qu'il a été introduit **pendant** R2 et retiré
aussitôt : le garde `@RequiresPayments` posé sur `POST /payments/admin/reconciliation`
faisait passer un refus d'autorisation de **403 à 409**. Un test de sécurité existant l'a
signalé, l'annotation a été retirée, et la règle est écrite dans la javadoc de
l'annotation — un drapeau métier ne doit jamais masquer un refus d'autorisation.

## Les chiffres finaux, mesurés sur les rapports XML de Surefire

| Module | Tests | Échecs | Erreurs | Ignorés |
|---|---|---|---|---|
| admin-service | 26 | 0 | 0 | 0 |
| api-gateway | 60 | 0 | 0 | 0 |
| auth-service | 130 | 0 | 0 | 1 |
| booking-service | 153 | 0 | 0 | 1 |
| commerce-service | 37 | 0 | 0 | 0 |
| config-server | 4 | 0 | 0 | 0 |
| country-config-service | 36 | 0 | 0 | 1 |
| event-service | 103 | 0 | 0 | 1 |
| partner-service | 63 | 0 | 0 | 1 |
| payment-service | 92 | 0 | 0 | 0 |
| place-service | 55 | 0 | 0 | 0 |
| security-hardening-starter | 32 | 0 | 0 | 0 |
| ticket-service | 79 | 0 | 0 | 0 |
| user-service | 50 | 0 | 0 | 1 |
| **total, 14 modules touchés** | **920** | **0** | **0** | **6** |

Les **six ignorés** sont les six `FlywaySchemaValidationTest`, `@Disabled` avec la syntaxe
PostgreSQL qu'H2 ne sait pas lire nommée dans la javadoc de chacun. **Aucune migration
n'a été modifiée** pour plaire à H2 ; la preuve vient de
`scripts/fresh-stack-rehearsal.ps1`, sur un PostgreSQL réel.

| Hors Maven | Résultat |
|---|---|
| `yeyamo-admin` — vitest | **117 tests, 115 verts, 2 échecs** (R2-020, préexistants) |
| `yeyamo-admin` — `tsc --noEmit` | **0 erreur** |
| `yeyamo-admin` — ESLint | **0 erreur**, 14 avertissements préexistants |
| `yeyamo-admin` — `next build` | **succès**, 140 pages, `/suppression-compte` construite |
| mobile — `tsc --noEmit` | **17 erreurs**, les mêmes depuis le début de R2 |
| mobile — ESLint | **0 erreur**, 1 avertissement préexistant |
| mobile — `payments.test.mts` | **PASS**, 10 vérifications |
| mobile — `partner-role.test.mts` | **PASS**, 14 assertions |
| `expo config`, 3 cas | **1 refus attendu, 2 succès** |
| `docker compose config`, base et base + production | **exit 0** |

**Aucune dépendance nouvelle** dans les 40 modules Maven, ni dans le mobile, ni dans le web.

## Les documents produits par R2

| Document | Pour |
|---|---|
| `deploy/DEPLOIEMENT.md` | les 8 étapes du déploiement, dans l'ordre |
| `deploy/ACTIONS_DARYL.md` | les 7 étapes qui ne peuvent pas se faire depuis ce poste |
| `deploy/ADMIN_BOOTSTRAP.md` | créer le premier administrateur |
| `deploy/required-env.txt` | les 36 variables obligatoires, et les facultatives avec leur raison |
| `deploy/YEYAMO_ADMIN_ENV.md` | les variables de `yeyamo-admin` |
| `docs/RECETTE_R2.md` | la liste à cocher, 13 familles de cas |
| `docs/store/FICHE_PLAY.md` | la fiche du Play Store |
| `docs/store/SECURITE_DES_DONNEES.md` | le formulaire « Sécurité des données » |
| `docs/store/DECLARATIONS_PLAY.md` | les déclarations de la Play Console |
| `docs/store/ACCES_APPLICATION.md` | les instructions pour les examinateurs |
| `scripts/check-production-env.sh` | avant de construire les images |
| `scripts/smoke-test.sh` / `.ps1` | après le déploiement |
| `scripts/fresh-stack-rehearsal.ps1` | la répétition générale, sur un PostgreSQL réel |

**R2 est terminé.**

---

Palier 0 : [RAPPORT_R2_PALIER_0.md](RAPPORT_R2_PALIER_0.md) · Variables :
[ENV_INVENTORY.md](ENV_INVENTORY.md) · Admin web :
[deploy/YEYAMO_ADMIN_ENV.md](deploy/YEYAMO_ADMIN_ENV.md)

| Palier | Objet | État |
|---|---|---|
| **0** | Audit en lecture seule | **LIVRÉ** |
| **0.D.2** | Seconde passe : tracé de la validation | **LIVRÉ** |
| **1.A** | Validation des partenaires | **LIVRÉ** |
| **1.B** | Base vide | **LIVRÉ** |
| **Lot A** | Les 13 points bloquants pour le déploiement | **LIVRÉ** — verdict **GO** |
| **Lot B.1** | Paiements : masquer sur le mobile, refuser au serveur | **LIVRÉ** |
| **Lot B.2** | Mobile : réglages natifs | **LIVRÉ** |
| **Lot C** | Ce qui bloque la soumission sur Google Play | **LIVRÉ** — verdict **GO** |
| **Lot D** | Recette et clôture | **LIVRÉ** |

Verdict du lot A : [GO pour le déploiement](#go-pour-le-déploiement), avec trois conditions
qui ne peuvent se faire que sur le VPS.
Verdict du lot B : [GO pour le build `preview`](#go-pour-le-build-preview), avec quatre
variables à poser dans le profil EAS.
Verdict du lot C : [GO pour la soumission](#go-pour-la-soumission), avec quatre conditions
dans la Play Console.

Les commandes à lancer sont rassemblées à la fin : [Les commandes à lancer, dans
l'ordre](#les-commandes-à-lancer-dans-lordre). **Aucune n'a été exécutée.**

Documents de déploiement produits par le lot A :
[deploy/DEPLOIEMENT.md](deploy/DEPLOIEMENT.md) ·
[deploy/ADMIN_BOOTSTRAP.md](deploy/ADMIN_BOOTSTRAP.md) ·
[deploy/required-env.txt](deploy/required-env.txt)

## Fichiers modifiés depuis le début de R2

| Fichier | Palier | Changement |
|---|---|---|
| `.gitignore` | 0 | exclusion de `yeyamo-admin/`, raison écrite dans le fichier |
| `deploy/YEYAMO_ADMIN_ENV.md` | 0 | **créé** |
| `ENV_INVENTORY.md` | 0 | **créé** : 375 variables |
| `RAPPORT_R2_PALIER_0.md` | 0 | **créé** |
| `RAPPORT_R2.md` | 0.D.2 | **créé** : ce fichier |
| `cloud-conf-yeyamo/application.properties` | 1.C | `yeyamo.payments.enabled=${PAYMENTS_ENABLED:false}` |
| `partner-service/…/AdminPartnerSecurityTest.java` | 1.A | **créé** : 10 cas sur les lectures de l'administration |
| `admin-service/…/ValidationSecurityTest.java` | 1.A | **créé** : 8 cas sur la décision |
| `admin-service/src/test/resources/application.properties` | 1.A | **créé** : le service n'en avait aucun, tout `@SpringBootTest` y échouait |
| `admin-service/pom.xml` | 1.A | `h2` en `<scope>test</scope>` — 28 des 40 modules la déclaraient déjà |
| `admin-service/…/GlobalExceptionHandler.java` | 1.A | **correction d'un défaut** : `AccessDeniedException` → 403, et non 500 |
| `partner-service/…/PartnerValidationCycleTests.java` | 1.A | **créé** : 10 cas sur le cycle et l'enveloppe |
| `yeyamo-mobile-expo58/src/features/auth/partner-role.ts` | 1.A | **créé** : logique pure, sans aucun import |
| `yeyamo-mobile-expo58/src/features/auth/partner-role.sync.ts` | 1.A | **créé** : le câblage, qui partage le verrou du client HTTP |
| `yeyamo-mobile-expo58/src/features/auth/usePartnerRoleSync.ts` | 1.A | **créé** : les trois déclencheurs |
| `yeyamo-mobile-expo58/src/features/auth/partner-role.test.mts` | 1.A | **créé** : 14 assertions, PASS sous `node` |
| `yeyamo-mobile-expo58/src/services/api/client.ts` | 1.A | `refreshAccessTokenNow()` exporté — partage le verrou existant |
| `yeyamo-mobile-expo58/src/components/partner-dashboard/PartnerProfileDashboard.tsx` | 1.A | hook câblé |
| `yeyamo-mobile-expo58/src/app/_layout.tsx` | 1.A | troisième déclencheur : invalidation à la réception d'une notification |
| `yeyamo-admin/features/partners/lib/await-status-change.ts` | 1.A | **créé** : relecture chez partner-service |
| `yeyamo-admin/features/partners/components/partner-review-dialog.tsx` | 1.A | « mise à jour en cours », et aucune fermeture avant confirmation |
| `yeyamo-admin/features/partners/components/partner-detail.tsx` | 1.A | passe le statut d'avant la décision |
| `auth-service`, `event-service`, `place-service`, `user-service` `/…/GlobalExceptionHandler.java` | 1.A | **correction R2-024** : `AccessDeniedException` → 403 |
| `auth-service`, `event-service`, `place-service` `/…/AccessDeniedContractTest.java` | 1.A | **créés** : 2 cas chacun |
| `event-service/pom.xml`, `place-service/pom.xml` | 1.B | `…-oauth2-resource-server-test` en `<scope>test</scope>` — forme de 12 des 40 modules |
| 6 × `…/FlywaySchemaValidationTest.java` | 1.B | **créés** : auth, user, partner, country-config, event, booking — `@Disabled` avec la cause exacte |
| `scripts/fresh-stack-rehearsal.ps1` | 1.B | **créé** : répétition générale sur PostgreSQL réel, non exécutée |
| `api-gateway/…/config/SecurityConfig.java` | Lot A 2 | **correction d'une brèche** : Actuator réservé à l'administration |
| `api-gateway/…/GatewayExposureTest.java` | Lot A 2 | **créé** : 11 cas sur ce qui reste joignable et ce qui est fermé |
| `docker-compose.yml` | Lot A 4, 7, 8 | `ANALYTICS_SERVICE_URL` et `CATALOG_SERVICE_URL` ; **35 sujets** dans `kafka-init` ; `admin-service` n'est plus derrière un profil |
| `docker-compose.production.yml` | Lot A 6, 8 | mémoire de media-service et ancre JVM ; **`admin-service` rejoint `experience`** |
| `yeyamo-admin/lib/server/backend-url.ts` | Lot A 9 | **créé** : refuse `localhost` et l'absence de configuration en production |
| `yeyamo-admin/lib/server/backend.ts` | Lot A 9 | `backendBaseUrl()` délègue au validateur |
| `yeyamo-admin/lib/app-url.ts` | Lot A 9 | **créé** : défaut `https://yeyamo.com` |
| `yeyamo-admin/instrumentation.ts` | Lot A 9 | **créé** : le conteneur refuse de démarrer sans URL d'API |
| `yeyamo-admin/app/layout.tsx` | Lot A 9 | `metadataBase`, qui était absent |
| `yeyamo-admin/tests/production-env.test.ts` | Lot A 9 | **créé** : 12 cas |
| `yeyamo-admin/.env.example`, `.env.production.example` | Lot A 9, 10 | réécrits ; noms obsolètes marqués |
| `yeyamo-mobile-expo58/.env.example` | Lot A 10 | **12 variables** que le code lit et qui n'y étaient pas |
| `.env.example` (racine) | Lot A 10 | **48 variables** ajoutées ; `PAYMENTS_ENABLED`, `YEYAMO_BOOTSTRAP_ADMIN_*`, avertissement sur `BOOKING_QR_SECRET` |
| `deploy/required-env.txt` | Lot A 10 | **créé** : 36 noms, aucune valeur |
| `scripts/check-production-env.sh` | Lot A 10 | **créé** : sort en 1, ne lit aucune valeur à voix haute |
| `config-server/…/RequiredEnvTemplateTest.java` | Lot A 10 | **créé** : 3 cas, casse la construction si le modèle se périme |
| `auth-service/…/config/LocalAdminBootstrap.java` | Lot A 11 | **javadoc R2-006 seule**, aucun changement de comportement |
| `deploy/ADMIN_BOOTSTRAP.md` | Lot A 11 | **créé** |
| `scripts/smoke-test.sh`, `scripts/smoke-test.ps1` | Lot A 12 | **créés** : lecture seule, non exécutés |
| `deploy/DEPLOIEMENT.md` | Lot A 13 | **créé** : les 8 étapes dans l'ordre |
| `lib/public/account-deletion-content.ts` (web) | Lot C 2 | **créé** : 7 rubriques × 2 langues |
| `app/suppression-compte/page.tsx` (web) | Lot C 2 | **créé** : la route publique |
| `components/landing/resource-page.tsx` (web) | Lot C 2 | accueille un troisième `kind` |
| `components/landing/footer.tsx` (web) | Lot C 2, 4 | le lien, deux fois ; adresse corrigée |
| `middleware.ts` (web) | Lot C 2 | `/suppression-compte` dans le `matcher` |
| `lib/public/resource-content.ts` (web) | Lot C 3, 4 | les **7 écarts** de confidentialité, et 10 adresses |
| `lib/public/translations.ts`, `components/landing/data.ts`, `docs/public-pages.md` (web) | Lot C 4 | adresses corrigées |
| `tests/public-pages.test.tsx` (web) | Lot C 2, 4 | `/suppression-compte` attendue ; adresses |
| `src/config/legal-links.ts` (mobile) | Lot C | **créé** : source unique des adresses publiques |
| `src/app/(profile)/privacy-policy.tsx` (mobile) | Lot C | les deux liens canoniques |
| `src/app/(profile)/support.tsx` (mobile) | Lot C 4 | adresse forcée en minuscules |
| `deploy/required-env.txt` | Lot C, 0.G | `GOOGLE_MAPS_SERVER_API_KEY` : la vraie raison ; section FACULTATIVES |
| `scripts/smoke-test.sh`, `scripts/smoke-test.ps1` | Lot C 2 | 3 contrôles de plus, dont les versions anglaises |
| `docs/store/SECURITE_DES_DONNEES.md` | Lot C 5 | **créé** |
| `docs/store/ACCES_APPLICATION.md` | Lot C 5 | **créé** |
| `docs/store/DECLARATIONS_PLAY.md` | Lot C 5 | **créé** |
| `docs/store/FICHE_PLAY.md` | Lot C 5 | **créé** |
| `docs/RECETTE_R2.md` | Lot D 1 | **créé** : 13 familles de cas |
| `deploy/ACTIONS_DARYL.md` | Lot D 3 | **créé** : 7 étapes |

---

# 0.D.2 — Le parcours de validation, tracé

## Ce que j'avais supposé, et qui est faux

J'attendais une route `POST /api/v1/admin/partners/{id}/approve` sur partner-service.
**Elle n'existe pas.** `AdminPartnerController` ne porte que des lectures — liste, détail,
KYC, historique, établissements, document — et **aucune** écriture
([AdminPartnerController.java:30-99](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/interfaces/rest/AdminPartnerController.java#L30)).

La décision n'arrive pas par HTTP sur partner-service : elle arrive **par Kafka**, depuis
admin-service. C'est une séparation volontaire — partner-service détient l'état, admin-service
détient la décision — et elle change la façon de lire tout le parcours.

## La chaîne complète

```
 ┌─ yeyamo-admin ────────────────────────────────────────────────────────────┐
 │ /admin/partners          liste des dossiers                              │
 │ /admin/partners/[id]     dossier + pièces d'identité                     │
 │        │                                                                 │
 │        └─> relais Next.js  /api/backend/[...path]   (cookie HttpOnly)    │
 └────────────────────────────────┬─────────────────────────────────────────┘
                                  ▼
                    Gateway  /api/v1/admin/**  →  admin-service
                                  ▼
 ┌─ admin-service ──────────────────────────────────────────────────────────┐
 │ PATCH /api/v1/admin/validations/partners/{id}/review                     │
 │   @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")                     │
 │   ValidationService.reviewPartner(...)                                   │
 │   émet  partner.approved | partner.rejected | partner.needs_info |       │
 │         partner.requires_changes | partner.under_review |                │
 │         partner.suspended | partner.reinstated       →  admin.events     │
 └────────────────────────────────┬─────────────────────────────────────────┘
                                  ▼  topic  admin.events
 ┌─ partner-service ────────────────────────────────────────────────────────┐
 │ PartnerDecisionConsumer  (idempotent : partner_processed_events)         │
 │   → PartnerService.applyDecision(id, APPROVED, comment, risk, corr)     │
 │       Partner.review(...)  : SUBMITTED|UNDER_REVIEW → APPROVED          │
 │                              verifiedAt = now                           │
 │   → émet  partner.approved        ─┐                                    │
 │   → émet  partner.status_changed  ─┴→  topic  partner-events            │
 │   → PartnerValidationHistoryEntity (traçabilité de la décision)         │
 └──────────┬──────────────────────────────────┬───────────────────────────┘
            ▼ partner.approved                 ▼ partner.status_changed
 ┌─ auth-service ───────────────┐   ┌─ 5 projections de statut ───────────┐
 │ PartnerApprovedConsumer      │   │ event-service    PartnerStatusConsumer│
 │  accountType = PARTNER       │   │ ticket-service   PartnerStatusConsumer│
 │  roles += PARTNER            │   │ booking-service  PartnerStatusConsumer│
 │  outbox.roleAdded(...)       │   │ catalog-service  PartnerStatusConsumer│
 └──────────────────────────────┘   │ commerce-service PartnerStatusConsumer│
                                    └───────────────────────────────────────┘
            ▼ partner.approved
 ┌─ notification-service ───────────────────────────────────────────────────┐
 │ EventNotificationPolicy:104-140  → notification au partenaire            │
 └──────────────────────────────────────────────────────────────────────────┘
```

## Étape par étape, avec les rôles et les tests

| # | Étape | Où | Rôle exigé | Test |
|---|---|---|---|---|
| 1 | Le mobile soumet le dossier | `POST /api/v1/partners/me/submit` (PartnerOnboardingController) | authentifié | — |
| 2 | L'administrateur voit la liste | `GET /api/v1/admin/partners` | `SUPPORT`, `ADMIN`, `SUPER_ADMIN` | — |
| 3 | Il ouvre le dossier | `GET /api/v1/admin/partners/{id}` + `/kyc` | détail : `SUPPORT`+ ; **KYC : `ADMIN`, `SUPER_ADMIN` seulement** | — |
| 4 | Il voit les pièces d'identité | `GET /api/v1/admin/partners/{id}/kyc/documents/{documentId}` | `ADMIN`, `SUPER_ADMIN` | — |
| 5 | Il approuve | `PATCH /api/v1/admin/validations/partners/{id}/review` | `ADMIN`, `SUPER_ADMIN` | `AdminDecisionContractTests` |
| 6 | partner-service applique | `PartnerDecisionConsumer` → `applyDecision` | — (Kafka) | `PartnerApprovalContractTests`, `PartnerStatusTransitionTests` |
| 7 | auth-service ajoute le rôle | `PartnerApprovedConsumer` | — (Kafka) | `PartnerApprovedConsumerTests` |
| 8 | Les 5 projections passent à `APPROVED` | `PartnerStatusConsumer` ×5 | — (Kafka) | `PartnerStatusProjectionTests` **dans les cinq services** : event 10 cas, ticket 12, booking 12, catalog 12, commerce 12 |
| 9 | Le partenaire est notifié | `EventNotificationPolicy` | — (Kafka) | — |
| 10 | Il crée un événement gratuit | `PartnerStatusGuard.requireWritable` | `PARTNER` + statut `APPROVED` | `PartnerEventTests` |

**Les pièces d'identité sont bien servies en `no-store`** — et avec trois en-têtes, non un :

```java
.header(HttpHeaders.CACHE_CONTROL, "no-store")
.header(HttpHeaders.PRAGMA, "no-cache")
.header("X-Content-Type-Options", "nosniff")
```
([AdminPartnerController.java:91-93](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/interfaces/rest/AdminPartnerController.java#L91))

Chaque consultation est journalisée : `event=PARTNER_KYC_DOCUMENT_VIEWED adminId=… partnerId=…
documentId=…` ([:84](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/interfaces/rest/AdminPartnerController.java#L84)) — l'identifiant de l'administrateur, pas le contenu du
document.

### Les étapes sans aucun test

| Étape | Ce qui n'est pas couvert |
|---|---|
| 1 | la soumission du dossier depuis le mobile |
| 2, 3, 4 | les lectures de l'administration, **y compris le refus 403 d'un compte sans rôle** |
| 9 | la notification au partenaire |

**Correction de mon audit du palier 0.** J'y ai écrit que « seul event-service a un test de
projection ; ticket, booking, catalog et commerce n'en ont pas ». **C'est faux.** Les cinq
projections sont testées, pour **58 cas** au total, et les quatre autres sont même plus
complètes que celle d'event-service — elles couvrent en plus le dossier encore en examen et
le refus d'un achat chez un partenaire suspendu. Mon relevé initial était une recherche trop
étroite, pas une absence.

**Conséquence** : les priorités 3 et 4 de 1.A — les projections de ticket, booking, catalog et
commerce — **n'ont pas lieu d'être**. Rien à écrire là.

Ce que 1.A doit réellement combler : les lectures de l'administration et la décision
(priorités 1 et 2, **faites**), la soumission du dossier, et la notification.

## Point 6 — Le rôle `PARTNER` dans le jeton

C'est le point le plus susceptible de casser le parcours, et la réponse est en trois temps.

### D'où vient le rôle

De **auth-service**, et de nulle part ailleurs :

```java
@KafkaListener(topics = "${yeyamo.kafka.topics.partner-events:partner-events}", …)
public void consume(String raw) {
    if (!"partner.approved".equals(text(event, "eventType"))) return;
    …
    user.setAccountType(AccountType.PARTNER);
    boolean roleAdded = user.getRoles().add(role);          // Roles.PARTNER
    users.save(user);
    if (roleAdded) outbox.roleAdded(user, Roles.PARTNER.name(), …);
}
```
([PartnerApprovedConsumer.java:36-52](auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/event/PartnerApprovedConsumer.java#L36))

### À l'approbation, pas à la soumission

`partner.approved` n'est émis que par `applyDecision` quand la décision est `APPROVED`
([PartnerService.java:171](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/application/PartnerService.java#L171)). Une soumission émet
`partner.submitted`, que `PartnerApprovedConsumer` **ignore** (son premier `if` filtre sur le
type). Le rôle n'est donc **jamais** accordé avant l'approbation.

Et il n'est **jamais retiré** — le code le dit :

> « Suspension : le partenaire ne peut plus rien publier et ses offres sont masquees.
> **Le role PARTNER n'est pas retire — le statut est la seule barriere.** »
> — [PartnerService.java:177-179](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/application/PartnerService.java#L177)

C'est exactement la décision de P3, et elle est cohérente : `PartnerStatusGuard` interroge la
projection de statut, pas le jeton.

### Ce que voit le mobile juste après l'approbation : **rien, pendant 30 minutes**

C'est le défaut à corriger.

| Fait | Ligne |
|---|---|
| Un rafraîchissement **relit les rôles en base** : `rotate()` rend un `User` frais, puis `generateAccessToken(user)` pose la revendication `roles` depuis `user.getRoles()` | [AuthService.java:305-310](auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/service/AuthService.java#L305), [JwtService.java:64,84](auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/security/JwtService.java#L64) |
| Donc **une reconnexion n'est pas nécessaire** : un simple rafraîchissement suffit | — |
| Mais le mobile ne rafraîchit **que sur une réponse 401** | `src/services/api/client.ts:252` |
| Et le jeton d'accès vit **1 800 000 ms, soit 30 minutes** | [cloud-conf-yeyamo/auth-service.properties:37](cloud-conf-yeyamo/auth-service.properties#L37) |
| `auth.store.ts` ne contient **aucun** `AppState` ni appel à `useAppIsActive` | le hook existe (`src/hooks/useAppIsActive.ts`) mais l'authentification ne s'en sert pas |

**Conséquence concrète** : un partenaire approuvé pendant qu'il utilise l'application garde un
jeton sans rôle `PARTNER` jusqu'à l'expiration de celui-ci — **jusqu'à une demi-heure** — ou
jusqu'à ce qu'un appel réponde 401. Il voit la notification « dossier approuvé », ouvre son
espace partenaire, et se fait refuser. **R2-022 — BLOQUANT**, à corriger en 1.A point 4.

### Le mécanisme de correction existe déjà

Je n'ai pas à l'inventer. `TOKEN_REFRESH_REQUIRED` est un **signal serveur de
rafraîchissement**, déjà compris par le client HTTP du mobile :

```
// `TOKEN_REFRESH_REQUIRED` arrive en 401 avec un jeton qui n'est pas
// expire : booking-service et ticket-service le renvoient quand le jeton
// est valide mais porte des revendications perimees […]
// Il faut donc un rafraichissement, pas une deconnexion.
const staleClaims = readErrorCode(error.response?.data) === 'TOKEN_REFRESH_REQUIRED';
```
([client.ts:244-250](yeyamo-mobile-expo58/src/services/api/client.ts#L244))

Il est déjà émis par booking-service, ticket-service et commerce-service pour une revendication
`country` périmée. **Le rôle `PARTNER` périmé est le même problème.** Deux corrections
possibles, et je retiens la seconde :

| Option | Pourquoi |
|---|---|
| Faire renvoyer `TOKEN_REFRESH_REQUIRED` par chaque service qui voit un statut `APPROVED` sans rôle `PARTNER` | réactif : il faut d'abord un appel qui échoue, donc la personne voit une erreur avant que ça se répare |
| **Rafraîchir à l'ouverture de l'espace partenaire** quand le profil dit `APPROVED` et que le jeton stocké ne porte pas `PARTNER` | **préventif** : aucune erreur n'est montrée. C'est ce que demande 1.A point 4 |

## Variantes : refus, suspension, réintégration

| Variante | Transition autorisée | Motif | Ce que voit le partenaire |
|---|---|---|---|
| Refus | `SUBMITTED`/`UNDER_REVIEW` → `REJECTED` | `reviewComment` → `statusReason` | le motif, via `statusReason` |
| Informations manquantes | → `NEEDS_INFO`, `REQUIRES_CHANGES` | idem | le motif, et `canEditDocuments()` autorise la correction |
| Suspension | **`APPROVED` seul** → `SUSPENDED` | **motif obligatoire** : `IllegalArgumentException` si vide | `SuspensionBanner` côté web ; le rôle est conservé |
| Réintégration | **`SUSPENDED` seul** → `APPROVED` | motif obligatoire | `verifiedAt` est préservé, les offres redeviennent visibles **sans republication** |

`Partner.review()` refuse toute décision depuis un autre état que `SUBMITTED` ou
`UNDER_REVIEW` : « Partner is not reviewable »
([Partner.java:22](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/domain/model/Partner.java#L22)). C'est la
réponse métier claire que 1.A point 2 demande de tester.

**`DOCUMENTS_EDITABLE`** gouverne la correction d'un dossier refusé
([Partner.java:30](partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/domain/model/Partner.java#L30)) : c'est ce qui
permet la « nouvelle soumission » après un refus.

## Un constat de plus, tiré du tracé

**R2-023 — AVANT DÉPLOIEMENT.** La chaîne traverse **quatre** topics Kafka — `admin.events`,
`partner-events`, et les outbox de chaque service — et `partner-events` figure bien dans
`kafka-init`, mais **`admin.events` aussi**. Les deux sont créés
([docker-compose.yml:1188-1190](docker-compose.yml#L1188)). En revanche, la chaîne dépend de
**sept consommateurs Kafka** répartis sur sept services : si l'un d'eux ne démarre pas, la
validation s'arrête **en silence**, sans erreur visible dans la console d'administration, qui
a déjà répondu 200. C'est le risque principal de ce parcours en production, et c'est
précisément ce que `scripts/fresh-stack-rehearsal.ps1` doit rendre visible.

---

# Palier 1.A — Validation des partenaires

## Vérifications

| Module | Avant | Après | Échecs |
|---|---|---|---|
| partner-service | 42 | **52** | 0 |
| admin-service | 18 | **26** | 0 |
| auth-service | 127 | **129** | 0 |
| event-service | 100 | **102** | 0 |
| place-service | 53 | **55** | 0 |
| user-service | 49 | **49** | 0 |
| `yeyamo-admin` | 95 (2 échecs) | **95 (2 échecs)** | les mêmes, R2-020 |
| mobile `tsc` | 17 | **17** | — |
| mobile ESLint | 0 erreur | **0 erreur** | — |
| `partner-role.test.mts` | — | **PASS** (14 assertions) | — |

## R2-024 — Un refus d'autorisation rendu en 500

Un `@ExceptionHandler(Exception.class)` dans un `@RestControllerAdvice` **avale**
`AccessDeniedException`. Deux conséquences, et les deux comptent : le client lit « erreur
interne » là où il devrait lire « accès refusé », et chaque tentative d'accès non autorisé
est journalisée comme une panne du service — ce qui noie les vraies pannes.

Le balayage demandé, sur les 40 modules :

| Service | Générique | Refus | Action |
|---|---|---|---|
| admin-service | oui | **NON** | **corrigé** (code `ADMIN_ACCESS_DENIED`) |
| auth-service | oui | **NON** | **corrigé** (`ACCESS_DENIED`) |
| event-service | oui | **NON** | **corrigé** |
| place-service | oui | **NON** | **corrigé** |
| user-service | oui | **NON** | **corrigé**, sans test — voir ci-dessous |
| ads-delivery, commerce, feed, graph, partner | oui | oui | rien à faire |
| les 30 autres | **aucun générique** | — | `AccessDeniedException` remonte au traitement par défaut de Spring, qui rend 403 |

**La liste REPORTABLE que vous attendiez est vide** : les cinq services concernés étaient
tous sur le parcours critique.

**user-service est corrigé mais sans test de 403**, et c'est volontaire : il n'a **aucun**
`@PreAuthorize`, et sa configuration s'arrête à `anyRequest().authenticated()`
(`SecurityConfig.java:33`). Aucune route ne peut produire un refus d'autorisation
aujourd'hui. Le gestionnaire protège le jour où une restriction y sera posée ; fabriquer un
test contre une route inexistante n'aurait rien prouvé.

### Un 401 que j'attendais, et qui est un 403

`auth-service` rend **403** à un visiteur anonyme sur `/api/v1/admin/platform-users`, pas
401. Constaté, non supposé : mon test attendait 401 et a échoué. Le refus vient de
`@PreAuthorize`, atteint parce que la route n'est pas derrière un point d'entrée
d'authentification qui court-circuiterait la requête. Pour le client le résultat est le
même, et changer ce statut serait une modification de la configuration de sécurité, hors du
périmètre. **J'ai corrigé le test, pas le produit** : il affirme que l'anonyme est refusé et
ne reçoit jamais 500.

## R2-022 — Le rôle `PARTNER`, rafraîchi aux trois déclencheurs

| Fichier | Rôle |
|---|---|
| `src/features/auth/partner-role.ts` | `rolesFromToken`, `tokenHasPartnerRole`, `refreshIfPartnerRoleStale` — **aucun import** |
| `src/features/auth/partner-role.sync.ts` | le câblage : magasin sécurisé + `refreshAccessTokenNow()` |
| `src/features/auth/usePartnerRoleSync.ts` | les trois déclencheurs |

**Pourquoi deux fichiers.** `partner-role.ts` n'importe **rien** — ni axios, ni magasin
sécurisé, ni React. C'est ce qui permet à son test de tourner sous `node` seul :

```
node --experimental-strip-types src/features/auth/partner-role.test.mts
-> partner role refresh (R2-022): PASS
```

| # | Déclencheur | Où |
|---|---|---|
| 1 | ouverture de l'espace partenaire | le hook est monté par `PartnerProfileDashboard` ; son premier effet suffit |
| 2 | retour au premier plan | `useAppIsActive`, qui existait déjà et que l'authentification n'utilisait pas |
| 3 | réception d'une notification | `_layout.tsx` invalide `['partner','backend','profile']` |

**Le déclencheur 3 est volontairement large** : il agit à **chaque** notification et non sur
le seul type « décision partenaire ». La charge poussée ne garantit aucune chaîne de type
pour ces notifications, et se tromper de chaîne signifierait **ne jamais déclencher**. Le
coût est nul quand la requête n'est pas montée — `invalidateQueries` la marque périmée sans
rien appeler. Le changement de statut qui s'ensuit réveille alors le hook.

| Règle demandée | Mise en œuvre |
|---|---|
| Un seul rafraîchissement à la fois | `refreshAccessTokenNow()` passe par `getRefreshPromise()`, **le verrou existant** du nouvel essai sur 401. Aucun second verrou |
| Invalidation du profil et du statut après coup | `['partner','backend','profile']` et `['partner','backend','status']`, et rien d'autre |
| Aucune boucle | `attempted` retient les couples statut × premier-plan déjà tentés |
| Test unitaire | 7 scénarios, dont : jeton avec rôle → aucun appel ; `SUBMITTED` → aucun appel ; échec → `failed` sans jeter |

`SUSPENDED` déclenche aussi, et c'est voulu : la suspension **conserve** le rôle `PARTNER`.

## R2-023 — Une validation qui ne s'arrête plus en silence

### Dans la console

La réponse 200 de la décision signifie « événement émis », **pas** « décision appliquée ».
`await-status-change.ts` relit `GET /api/v1/admin/partners/{id}` **toutes les 3 secondes,
10 fois au plus** — 30 secondes — jusqu'à ce que le statut change. Pendant : « Décision
enregistrée, mise à jour en cours… ». Au-delà, le dialogue **ne se ferme pas** et affiche le
message prévu, qui nomme la cause probable : un service arrêté.

**Aucune décision n'est renvoyée automatiquement** : seule la lecture est répétée.

Le statut d'avant est celui du **partenaire** (`partner.data?.status`, partner-service), et
non celui de la *validation* (`validation.status`, admin-service) : c'est le changement du
premier, et de lui seul, qui prouve la traversée de Kafka.

### Les groupes de consommateurs, relevés dans le code

Pour `scripts/fresh-stack-rehearsal.ps1` (1.B) puis `scripts/smoke-test.sh` (palier 5).
**Noms réels, lus un par un, aucun supposé** — tous surchargeables par
`KAFKA_CONSUMER_GROUP` :

| Service | Topic | Groupe |
|---|---|---|
| partner-service | `admin.events` | `partner-service` |
| auth-service | `partner-events` | `auth-service` |
| event-service | `partner-events` | `event-service-partner-status` |
| ticket-service | `partner-events` | `ticket-service-partner-status` |
| booking-service | `partner-events` | `booking-service-partner-status` |
| catalog-service | `partner-events` | `catalog-service-partner-status` |
| commerce-service | `partner-events` | `commerce-service-partner-status` |
| notification-service | motif incluant `partner-events` | `notification-service-admin` |

**R2-025 — REPORTABLE** : ticket-service **ne surcharge pas**
`spring.kafka.consumer.group-id` dans `cloud-conf-yeyamo`. Il retombe sur le défaut du code,
qui donne le même nom — mais c'est un écart avec les sept autres, et `KAFKA_CONSUMER_GROUP`
n'agirait pas sur lui.

## Le motif de refus sur le mobile : déjà correct

Vérifié, aucune correction nécessaire. Alignement exact :

| | Serveur | Mobile |
|---|---|---|
| États modifiables | `DOCUMENTS_EDITABLE = {DRAFT, NEEDS_INFO, REQUIRES_CHANGES}` (`Partner.java:10`) | `EDITABLE` à `dossier.tsx:33`, mêmes trois valeurs |
| Motif, état modifiable | `statusReason` / `reviewComment` | bandeau « Retour de la vérification » (`:159-164`) |
| Motif, état figé | idem | `DossierStatus` (`:285-287`), « Dossier refusé » pour `REJECTED` |

**Non bloquant.**

## Ce que 1.A ne couvre pas

| Priorité | État |
|---|---|
| 5 — la soumission du dossier | **non faite** |
| 6 — la notification | **non faite** |

Les priorités 3 et 4 étaient **sans objet** : les cinq projections sont déjà testées, 58 cas
au total, et mon audit du palier 0 se trompait en affirmant le contraire.

---

# Palier 1.B — Démarrage sur une base vide

## Deux chiffres que j'avais annoncés à tort

Dans la section 1.A j'ai écrit « event-service 102 » et « place-service 55 ». **C'était
faux pour event-service** : son `AccessDeniedContractTest` **ne compilait pas** —
`spring-boot-starter-security-oauth2-resource-server-test` n'était pas à son classpath de
test, ni à celui de place-service. J'avais lu l'absence d'erreur dans un `grep` qui ne
cherchait pas les erreurs de compilation, et j'ai additionné `+2` sans l'avoir vérifié.

Corrigé : la dépendance est ajoutée aux deux modules, en `<scope>test</scope>`, **dans la
forme exacte qu'emploient déjà 12 des 40 modules**. Les deux tests passent maintenant
réellement.

## Vérifications, mesurées une par une

| Module | Avant R2 | Après | Échecs | Ignorés |
|---|---|---|---|---|
| auth-service | 127 | **130** | 0 | 1 |
| user-service | 49 | **50** | 0 | 1 |
| partner-service | 42 | **63** | 0 | 1 |
| country-config-service | 35 | **36** | 0 | 1 |
| event-service | 100 | **103** | 0 | 1 |
| booking-service | 146 | **147** | 0 | 1 |
| place-service | 53 | **55** | 0 | 0 |
| admin-service | 18 | **26** | 0 | 0 |

Les six « ignorés » sont les six `FlywaySchemaValidationTest`, désactivés pour la raison
expliquée ci-dessous.

## R2-003 — Les tests de migration des sept services

Écrits pour les six qui en manquaient ; ticket-service avait déjà le sien.

**Les six échouent sous H2, et aucun pour un défaut des migrations.** Chaque cause est une
syntaxe que PostgreSQL accepte et qu'H2 ne parse pas, même en `MODE=PostgreSQL` :

| Service | Ce qui bloque | Où |
|---|---|---|
| auth-service | **index partiel** `… ON auth_outbox_events(occurred_at) WHERE published_at IS NULL` | `V1__create_auth_schema.sql:19` |
| event-service | **index partiel** `idx_event_outbox_pending` | même famille |
| user-service | **index fonctionnel** `… ON user_profiles(LOWER(display_name))` | H2 refuse une expression dans un index |
| partner-service | **index fonctionnel** `… ON partners(LOWER(trade_name))` | idem |
| country-config-service | **`gen_random_uuid()`** en valeur par défaut de clé primaire | `V1__create_country_schema.sql`, lignes 7, 52, 70, 91 |
| booking-service | **fonction plpgsql** `CREATE OR REPLACE FUNCTION prevent_booking_history_mutation() RETURNS trigger` | H2 n'a pas de plpgsql |

**Aucune migration n'a été modifiée**, conformément à votre consigne. Le schéma livré reste
exactement celui qui part en production.

Les six tests sont donc **`@Disabled`, avec la cause exacte nommée dans la javadoc** et un
renvoi vers la répétition générale. Un test désactivé ne prouve rien par lui-même — il
documente l'obstacle à l'endroit où on le chercherait, et il devient exécutable le jour où
Testcontainers sera autorisé, ce que R2 ne permet pas.

**R2-021 résolu au passage** : l'`FlywaySchemaValidationTest` d'event-service qui avait été
**supprimé** parce qu'il échouait est remis, avec sa cause écrite. Supprimer un test qui dit
quelque chose de vrai sur le code revient à effacer l'information.

## `scripts/fresh-stack-rehearsal.ps1`

Syntaxe validée par l'analyseur PowerShell ; **non exécuté**. C'est lui, et non les tests
H2, qui prouve R2-003 — sur un **PostgreSQL réel**.

### Il refuse de démarrer si votre pile tourne

```powershell
$running = @(docker compose ps --status running -q)
if ($running.Count -gt 0) { … exit 1 }
```

Message exact, et rien d'autre n'est fait :

> « La pile locale tourne. Arrêtez-la d'abord avec `docker compose stop` (sans `down -v`,
> pour garder vos données), puis relancez ce script. »

**Il n'arrête jamais lui-même la pile habituelle et ne touche jamais à ses volumes.** Le
projet de répétition s'appelle `yeyamo-fresh`, ce qui lui donne des volumes entièrement
distincts : vos données locales ne sont ni lues ni écrites.

### Les quatre étapes

| # | Étape | Détail |
|---|---|---|
| 1 | Pile habituelle arrêtée | sinon, arrêt immédiat |
| 2 | `docker compose -p yeyamo-fresh up -d` | attente **jusqu'à 10 minutes**, état affiché **toutes les 30 secondes** avec le compte prêts / restants et les secondes avant abandon. Les services non sains sont **nommés**, avec la commande de leurs journaux |
| 3 | `flyway_schema_history` de **chaque** base | `SELECT` uniquement. Tableau : base, migrations, échecs, dernière version. Une migration en échec est **nommée** (version et description) — « une migration a échoué » sans dire laquelle ne sert à rien |
| 4 | Les **huit** groupes de consommateurs | `rpk group describe`, **lecture seule** : il ne consomme rien et ne déplace aucun décalage. Membres actifs et retard. **`ÉCHEC` si un groupe n'a aucun membre actif** |

La liste des bases n'est **pas codée en dur** : elle est extraite du compose résolu, par les
`jdbc:postgresql://postgres:5432/<base>`. Une liste figée se périmerait au premier service
ajouté.

### Les huit groupes, et pourquoi ils comptent

La décision d'approbation répond **200 dès qu'admin-service a émis son événement**.
L'application effective traverse ces huit consommateurs. Si l'un n'a aucun membre actif, la
validation s'arrête **en silence** — la console a déjà annoncé le succès. C'est R2-023, et
c'est le risque principal de ce parcours en production.

| Groupe | Topic | Rôle dans la chaîne |
|---|---|---|
| `partner-service` | `admin.events` | applique la décision |
| `auth-service` | `partner-events` | ajoute le rôle `PARTNER` |
| `event-service-partner-status` | `partner-events` | projection événements |
| `ticket-service-partner-status` | `partner-events` | projection billetterie |
| `booking-service-partner-status` | `partner-events` | projection réservations |
| `catalog-service-partner-status` | `partner-events` | projection catalogue |
| `commerce-service-partner-status` | `partner-events` | projection commerce |
| `notification-service-admin` | `partner-events` | notifie le partenaire |

### Il appelle `smoke-test.ps1` s'il existe

Le script du palier 5 n'existe pas encore : l'étape est **passée avec un avertissement**,
pas en échec. Elle s'activera d'elle-même quand le fichier sera livré.

### Les deux commandes de fin, dans l'ordre, non exécutées

```powershell
# 1. Supprimer la pile de repetition, elle seule, avec ses volumes
docker compose -p yeyamo-fresh down -v

# 2. Redemarrer votre pile habituelle, dont les donnees sont intactes
docker compose up -d
```

## Ce que 1.B ne fait pas

Les **données de référence** de 0.C.2 n'ont demandé **aucune migration nouvelle** : pays,
régions, villes, localités, catégories de lieux, langues, types d'entreprise et types de
pièce d'identité sont tous déjà créés — par une migration, par un chargeur au démarrage, ou
par une constante mobile. Le seul manque, les catégories d'événements, est **REPORTABLE**
(R2-004) parce que la création d'un événement par un partenaire n'en exige aucune.

L'amorçage de l'administrateur (1.B.3) était déjà sain : voir 0.D.1. Reste à écrire
`deploy/ADMIN_BOOTSTRAP.md` (1.B.4) et la javadoc de R2-006.

---

# Lot A — Déploiement

Les treize points, dans l'ordre que vous avez fixé. Les points 1 à 6 ont été traités avant
ce bloc ; les voici rappelés en une ligne chacune, puis les points 7 à 13 en détail.

| # | Objet | État |
|---|---|---|
| 1 | PostgreSQL 16 + PostGIS | **LIVRÉ** — rien à corriger : `postgis/postgis:16-3.4`, pas bloquant |
| 2 | Ce que la passerelle expose | **LIVRÉ** — **brèche trouvée et fermée** |
| 3 | `ddl-auto` | **LIVRÉ** — 24 `validate`, 2 `none`, aucun `update` ni `create` |
| 4 | R2-010, URL entre services | **LIVRÉ** — 2 variables à corriger sur la liste entière |
| 5 | Pièces d'identité des partenaires | **LIVRÉ** — volume déjà correct |
| 6 | Mémoire de media-service | **LIVRÉ** — 384 Mio de tas, 768 Mio de conteneur, 1 CPU |
| 7 | R2-005, les sujets des outbox | **LIVRÉ** — 18 → **35 sujets** |
| 8 | Somme mémoire | **LIVRÉ** — **BLOQUANT trouvé et corrigé** |
| 9 | R2-007 et R2-008, `yeyamo-admin` | **LIVRÉ** |
| 10 | Les trois `.env.example`, `required-env.txt`, le script | **LIVRÉ** |
| 11 | `ADMIN_BOOTSTRAP.md` et la javadoc R2-006 | **LIVRÉ** |
| 12 | Les deux `smoke-test` | **LIVRÉ** |
| 13 | `DEPLOIEMENT.md` | **LIVRÉ** |

## Les deux défauts du lot A qui auraient arrêté la journée d'ouverture

**1. `admin-service` n'était que dans le profil `advanced`** (point 8). La validation d'un
partenaire n'a qu'une route, servie par lui. Déployer les quatre profils du parcours V1
aurait donné une plateforme où la console s'affiche normalement et **aucun partenaire ne
peut être approuvé**. Je ne l'ai pas trouvé en cherchant ce défaut : je l'ai trouvé parce
que `docker compose config --services` ne renvoyait que 28 des 41 services pendant le
calcul mémoire.

**2. `/actuator/metrics` et `/actuator/prometheus` étaient lisibles par n'importe quel
compte connecté** (point 2). Un `anyRequest().authenticated()` en fin de chaîne donne
l'impression que tout est couvert ; en réalité il **ouvre** à tout compte connecté ce qui
n'a pas été restreint avant lui. Un explorateur ordinaire pouvait lire le nom de chaque
service en aval et le détail de chaque route.
## Lot A — 7. R2-005 : les sujets Kafka

**35 sujets créés** au lieu de 18. `kafka-init` n'en déclarait que 18, dont 11 files de
rebut : **17 sujets d'outbox n'étaient créés par personne**. Redpanda les fabrique à la
demande, donc la pile fonctionnait — par accident. Le jour où `auto_create_topics_enabled`
passerait à `false`, chaque outbox non listée tomberait **en silence**.

Ni `-p`, ni `-r`, ni rétention : les sujets déjà présents n'en précisaient aucun, et mêler
deux conventions serait pire que d'en suivre une seule.

### Cinq sujets que la configuration ne connaît pas

Chercher seulement dans `cloud-conf-yeyamo/*.properties` donne 30 noms. **Cinq de plus sont
écrits en dur dans le code des producteurs**, donc invisibles pour la configuration :

| Sujet | Producteur | Preuve |
|---|---|---|
| `ad-events` | ads-delivery-service | `AdsOutboxPublisher.java:19` |
| `country-events` | country-config-service | `CountryEventPublisher.java:22` — `private static final String TOPIC` |
| `graph.commands` | graph-service | `GraphRebuildService.java:3` — `kafka.send("graph.commands", …)` |
| `post-events` | feed-service | `feed-service.properties:33` (absent de mon premier relevé) |
| `ticket.scan.events` | ticket-service | `OutboxPublisher.java:65` |

Un seul fichier modifié : `docker-compose.yml`. La production **hérite** par
`extends: { file: docker-compose.yml, service: kafka-init }`, vérifié sur la configuration
résolue — les cinq sujets du code y sont bien présents.

### Ce que je laisse en place

`user.events` figurait déjà dans la liste d'origine et **aucun producteur ne l'émet** (seul
`user-events`, avec un tiret, est réel). Créer un sujet vide est inoffensif ; le retirer
sortirait du périmètre d'un lot qui doit débloquer un déploiement. **REPORTABLE (R2-028).**

---

## Lot A — 8. La somme mémoire, et un BLOQUANT trouvé en la calculant

### Ce que le calcul a révélé

`docker compose config --services` ne renvoie que 28 des 41 services de
`docker-compose.yml`. La cause : **13 services sont derrière un profil `advanced`** et ne
démarrent jamais sans `COMPOSE_PROFILES`. En production, c'est plus net encore —
`docker-compose.production.yml` donne un profil à **chacun des 41 services** : sans
`COMPOSE_PROFILES`, `docker compose up -d` ne démarre **rien**.

| Profil | Services |
|---|---|
| `core` | 10 — passerelle, auth, user, config, registry, postgres(+init), redis, kafka(+init) |
| `discovery` | 13 — catalog, country-config, discovery, media, place, opensearch + infra |
| `social` | 12 — content, feed, interaction, messaging, notification + infra |
| `experience` | 14 — partner, event, ticket, booking, commerce, payment, culture + infra |
| `advanced` | 21 — admin, ads-delivery, analytics, campaign, gamification, graph, ingestion, mission-reward, moderation-trust, neo4j, recommendation, referral, support + infra |

### Le BLOQUANT : `admin-service` n'était que dans `advanced`

La validation d'un partenaire n'a **qu'une** route :
`PATCH /api/v1/admin/validations/partners/{id}/review`
(`yeyamo-admin/features/partners/api/partners-api.ts:19`), servie par **admin-service**
(`api-gateway.properties:55`, `routes[4].uri=lb://admin-service`).

Donc : déployer les quatre profils du parcours V1 → **aucun partenaire ne peut être
approuvé**. C'est exactement le critère BLOQUANT que vous avez fixé. Et prendre `advanced`
pour aller chercher admin-service traîne 12 services facultatifs plus neo4j.

**Correction, qui ne retire rien** : `admin-service` rejoint `experience` — le profil où
vivent déjà partner-service, event-service, ticket-service et booking-service.
`advanced` est **conservé** dans sa liste. Coût : 512 Mio.

La porte `advanced` est aussi retirée dans `docker-compose.yml` : derrière un profil,
admin-service ne démarrait ni en local ni pendant la répétition générale, donc le parcours
d'approbation n'était **pas testable**.

### Les chiffres, mesurés sur la configuration résolue

| Profils | Conteneurs | Somme des limites | admin-service |
|---|---|---|---|
| `core` | 10 | 4 992 Mio — **4,88 Gio** | non |
| `core,experience` | 18 | 9 088 Mio — **8,88 Gio** | **oui** |
| **`core,discovery,social,experience`** | **29** | **15 232 Mio — 14,88 Gio** | **oui** |
| les cinq profils | 41 | 21 632 Mio — **21,12 Gio** | oui |

**Le jeu V1 recommandé tient à 14,88 Gio sur 24 Go**, admin-service compris — il reste
9 Gio pour l'hôte, le démon Docker, Dokploy et Traefik.

### Les cinq profils dépassent 21 Gio : la liste des services à sauter

21,12 Gio > 21 Gio. Conformément à votre consigne, **rien n'est retiré** ; voici les 12
services à ne pas démarrer, avec la preuve que le parcours V1 n'en dépend pas.

| Service | Mio | Preuve qu'il est sautable |
|---|---|---|
| neo4j | 768 | utilisé par graph-service seul |
| graph-service | 512 | produit et consomme `graph.commands` — personne d'autre ne le lit |
| analytics-service | 512 | **consommateur pur** : il ne produit aucun sujet |
| ads-delivery-service | 512 | voir ci-dessous |
| campaign-service | 512 | `campaign-events` lu par ads-delivery seul |
| gamification-service | 512 | `gamification.events` lu par mission-reward seul |
| mission-reward-service | 512 | `mission.events` lu par referral seul |
| referral-service | 512 | `referral.events` lu par lui seul |
| recommendation-service | 512 | `recommendation.events` lu par lui seul |
| support-service | 512 | aucun sujet, aucun appel entrant d'un service V1 |
| moderation-trust-service | 512 | voir ci-dessous |
| ingestion-service | 512 | voir ci-dessous |
| **total** | **6 400 Mio — 6,25 Gio** | |

**Trois liens entre profils, vérifiés un par un :**

1. **`ads-delivery-service` ← discovery-service et feed-service.** Les deux déclarent
   `ADS_DELIVERY_SERVICE_URL`. Mais `yeyamo.ads.enabled=${ADS_ENABLED:false}` dans les deux
   configurations, et `NoOpAdsDeliveryClient` est annoté
   `@ConditionalOnProperty(… havingValue = "false", matchIfMissing = true)` : c'est le
   client **à vide** qui est câblé, donc **aucun appel HTTP n'est émis**. Même si le drapeau
   passait à `true`, `ResilientAdsDeliveryClient` a un disjoncteur à 5 échecs, 500 ms de
   délai et un repli `Optional.empty()` — le fil se charge sans publicité, il ne casse pas.
2. **`moderation.events` → notification-service** (profil `social`, V1). Sans
   moderation-trust, l'écouteur reste inactif : aucun échec, il n'y a simplement rien à
   lire.
3. **`catalog.ingestion.events` → catalog-service** (profil `discovery`, V1). Même
   raisonnement : l'écouteur attend, il ne tombe pas.

### Au passage : une propriété morte

`yeyamo.http.analytics-base-url` (`admin-service.properties:49`) **n'est lue par aucune
ligne de Java** — vérifié sur les 40 modules. admin-service n'appelle donc pas
analytics-service. La variable `ANALYTICS_SERVICE_URL` que j'ai ajoutée au point 4 reste
juste par hygiène (elle évite un `localhost` dans un conteneur si le code vient à la lire),
mais je corrige ce que j'en avais dit : elle ne réparait **aucun appel réel**.
**REPORTABLE (R2-029)** : propriété déclarée et jamais consommée.
## Lot A — 9. R2-007 et R2-008 : la console ne démarre plus en mentant

### R2-007 — l'URL du backend

`backendBaseUrl()` retombait en silence sur `http://localhost:8083`. C'est le pire des
comportements possibles en production : le serveur démarre, la page de connexion s'affiche
normalement, et **chaque** appel part vers un port qui n'existe pas dans le conteneur.
L'administrateur lit « identifiants invalides » et cherche la panne du côté de son mot de
passe.

| Fichier | Rôle |
|---|---|
| `lib/server/backend-url.ts` (créé) | `requireBackendBaseUrl(env)` — **n'importe rien**, donc testable sans serveur |
| `lib/server/backend.ts` | `backendBaseUrl()` délègue ; l'ordre des 4 variables est inchangé |
| `instrumentation.ts` (créé) | `register()` : Next.js l'appelle **une fois par processus**, avant la première requête, et **pas** pendant `next build` |

Hors production, le repli local est conservé tel quel — le développement ne change pas. En
production, deux cas jettent : aucune des quatre variables, ou une valeur en `localhost`,
`127.0.0.1`, `0.0.0.0`, `::1`. Le message **nomme les variables et donne un exemple** ; un
message qui ne dit pas quoi écrire ne sert à rien.

`instrumentation.ts` est aussi chargé pour l'exécution Edge, où `process.env` ne porte pas
les variables serveur : le contrôle est donc borné à `NEXT_RUNTIME === "nodejs"`.

### R2-008 — l'URL publique du site

Deux défauts en un : `NEXT_PUBLIC_APP_URL` valait `https://admin.yeyamo.com` dans
`.env.production.example` — **faux**, `yeyamo-admin` sert tout `yeyamo.com` — et
**aucune ligne de code ne la lisait**, donc personne ne pouvait repérer que la valeur
était fausse.

`lib/app-url.ts` (créé) porte le défaut `https://yeyamo.com` et devient la base de
`metadataBase` dans `app/layout.tsx`, qui était **absent**. Sans lui, Next.js résout les
URL canoniques et les images Open Graph en relatif : un partage de la page d'accueil
n'affiche aucune image.

**Ce que vous m'avez demandé de vérifier, vérifié :**

| Risque | Constat |
|---|---|
| redirection de connexion `/admin` | `middleware.ts:11` construit `new URL("/admin/login", request.url)` — **relative à la requête entrante**, donc indépendante de cette variable |
| témoins de session | `setSessionCookies` pose `path: "/"` **sans `domain`** : ils restent liés à l'hôte qui a répondu |

Aucun des deux ne peut casser. `appBaseUrl()` est volontairement tolérant — une valeur
illisible retombe sur le défaut plutôt que d'empêcher le rendu d'une page publique — mais
`instrumentation.ts` la signale au démarrage, là où quelqu'un lit les journaux.

### Vérifications

| | Avant | Après |
|---|---|---|
| `tests/production-env.test.ts` | — | **12 tests, 12 verts** |
| suite `yeyamo-admin` | 95 (2 échecs) | **107 (105 verts, 2 échecs)** — les mêmes, R2-020 |
| `tsc --noEmit` | 0 erreur | **0 erreur** |
| ESLint | 0 erreur, 14 avertissements | **0 erreur, 14 avertissements** |

---

## Lot A — 10. Les trois modèles, la liste des obligatoires, le script

### Mobile : douze variables que le code lit et que le modèle ne nommait pas

| Variable | Défaut du code |
|---|---|
| `EXPO_PUBLIC_SUPPORT_EMAIL` | retombe sur `support.contactEmail`, déjà `support@yeyamo.com` dans `fr.json` et `en.json` |
| 6 × `featureFlags.ts` (`CAMPAIGNS`, `TICKETING`, `EVENT_STAFF`, `PROMOTIONS`, `PARTNER_FINANCE`, `ADS_DELIVERY`) | **vrai** par défaut (`flag(value, fallback = true)`) |
| 5 × `features.ts` (`FEATURE_PARTNER_*`) | **faux** par défaut (`value?.toLowerCase() === 'true'`) |

Les deux familles sont à l'inverse l'une de l'autre, et c'est volontaire dans le code : un
écran pas encore raccordé reste caché, une fonctionnalité raccordée reste ouverte. Le
modèle le dit maintenant, parce que mélanger les deux en les lisant serait facile.

`EXPO_PUBLIC_ADS_DELIVERY_ENABLED` est posé à `false` : ads-delivery-service est dans le
profil `advanced`, donc absent du déploiement V1.

**Vérifié** : plus aucun `EXPO_PUBLIC_*` lu par le code n'est absent du modèle.

### Racine : 48 variables ajoutées

Toutes celles que les trois fichiers compose interpolent et que le modèle ne nommait pas.
**Vérifié** : la différence est maintenant vide.

Les points que vous avez demandés nommément :

- **`PAYMENTS_ENABLED=false`** en tête du bloc, avec la raison ;
- **`YEYAMO_BOOTSTRAP_ADMIN_ENABLED` / `_EMAIL` / `_PASSWORD`** — déjà câblées dans le bloc
  auth-service du compose, donc aucune modification de configuration nécessaire ; le modèle
  avertit que chaque démarrage avec `ENABLED=true` **écrase** le mot de passe du compte ;
- **`BOOKING_QR_SECRET`** : « NE JAMAIS LA CHANGER APRÈS LE LANCEMENT », avec la
  conséquence écrite — tous les QR en circulation deviennent invalides d'un coup, et il n'y
  a pas de rattrapage puisque la signature est recalculée, pas stockée ;
- **`MAIL_DELIVERY_ENABLED`** et les vraies variables SMTP, avec le fait que
  `SmtpConfigurationValidator` fait **échouer le démarrage** si `MAIL_HOST`,
  `MAIL_USERNAME` ou `MAIL_PASSWORD` manque quand le drapeau vaut `true`.

### `deploy/required-env.txt` — 36 noms, aucune valeur

Format `NOM | raison`. Un fait contre-intuitif y est écrit avec sa preuve :
**l'interpolation de Compose a lieu avant la sélection des profils**, donc
`NEO4J_PASSWORD` doit être renseignée même si neo4j n'est jamais démarré.

```
$ COMPOSE_PROFILES=core NEO4J_PASSWORD= docker compose … config
error while interpolating services.neo4j.environment.NEO4J_AUTH:
required variable NEO4J_PASSWORD is missing a value
```

Les six variables de paiement y figurent : la V1 ne prend aucun paiement, mais les composes
les exigent par `${VAR:?}` — le conteneur ne démarre pas sans elles. Le lot B rend
payment-service capable de démarrer sans les vraies valeurs.

### `scripts/check-production-env.sh`

Sort en **1** dès le premier problème bloquant, et nomme chacun. Il **ne lit jamais une
valeur à voix haute** : il dit si une variable est posée, pas ce qu'elle contient. Les seules
valeurs affichées sont celles qui ne sont pas des secrets.

Il n'emploie pas `source` : un `.env` est un fichier de données, pas un script, et le
`source`r exécuterait tout ce qu'il contient.

| Contrôle | Ce qu'il attrape |
|---|---|
| les 36 noms obligatoires | absent ou vide, avec la raison |
| chaque nom obligatoire est dans `.env.example` | un modèle qui se périme |
| `PAYMENTS_ENABLED` | ≠ `false` → bloquant |
| `COMPOSE_PROFILES` | **vide → aucun conteneur ne démarrerait** ; `experience` manquant → aucun partenaire approuvable ; `advanced` présent → alerte mémoire |
| `MAIL_DELIVERY_ENABLED` | ≠ `true` → bloquant ; à `true`, les 4 variables SMTP |
| `YEYAMO_BOOTSTRAP_ADMIN_*` | mot de passe < 12 → auth-service refuserait de démarrer |
| longueurs minimales | `JWT_SECRET`, `BOOKING_QR_SECRET`, `ADS_TOKEN_SECRET` ≥ 32, etc. |
| adresses | `localhost` dans `CORS_ALLOWED_ORIGINS`, `CONFIG_GIT_URI`, `R2_PUBLIC_BASE_URL` |
| `CORS_ALLOWED_ORIGINS` | **`*`** → n'importe quel site appellerait l'API avec les témoins de vos utilisateurs |
| les deux seaux R2 | **le même nom des deux côtés** → les pièces d'identité servies publiquement |
| `CHANGE_ME`, `TODO`, `password`… | valeurs de remplissage oubliées |

Syntaxe validée (`bash -n`), puis **essayé sur un `.env` factice** écrit pour l'occasion :
37 problèmes détectés, sortie 1. Le vrai `.env` n'a pas été lu.

### Le test qui garde le modèle honnête

`config-server/src/test/java/.../RequiredEnvTemplateTest.java` — **3 tests, 3 verts**.

Le script ne se lance que sur le VPS, au moment du déploiement, donc trop tard pour
empêcher l'écart d'exister. Le test, lui, casse la construction. Il ne lit **jamais**
`.env` : seulement `.env.example` et `required-env.txt`, qui ne contiennent que des noms.

Il vérifie aussi que `required-env.txt` ne porte **aucune valeur** — ce fichier est suivi
par Git, une valeur y serait une fuite — et que les quatre décisions de la V1
(`PAYMENTS_ENABLED`, `MAIL_DELIVERY_ENABLED`, `BOOKING_QR_SECRET`, `COMPOSE_PROFILES`) y
figurent.

Placé dans config-server parce que c'est le module de la configuration de déploiement ; le
sujet n'appartient à aucun service métier. La racine du dépôt est **trouvée en remontant**,
pas codée en `../`, pour que Maven et un IDE le lancent tous les deux.
## Lot A — 11. `deploy/ADMIN_BOOTSTRAP.md` et la javadoc R2-006

`deploy/ADMIN_BOOTSTRAP.md` (créé) décrit le seul chemin pour créer le premier
`SUPER_ADMIN` : il n'existe aucune inscription publique pour ce rôle, et c'est voulu.
Cinq étapes, dont la cinquième n'est pas optionnelle — refermer la porte.

Le document dit aussi quoi lire dans le journal quand ça ne marche pas, avec les trois
causes réelles :

| Symptôme | Cause |
|---|---|
| rien, et le service démarre | `YEYAMO_BOOTSTRAP_ADMIN_ENABLED` ne vaut pas exactement `true` |
| `requires an email and a password of at least 12 characters` | adresse vide ou mot de passe trop court |
| `Required role is missing: SUPER_ADMIN` | migrations ou `RoleSeeder` n'ont pas abouti |

**R2-006 — javadoc, aucun changement de comportement.** `LocalAdminBootstrap` reçoit sa
javadoc de classe, plus un commentaire à l'endroit exact où la surprise se produit
(`users.findByEmail(…).orElseGet(User::new)`).

Le point documenté, en gras dans le fichier : **tant que le drapeau vaut `true`, le mot de
passe du compte est écrasé à chaque démarrage d'`auth-service`.** Ce n'est pas un défaut —
c'est la seule reprise en main prévue quand le mot de passe est perdu. Mais la conséquence
est réelle : un mot de passe changé depuis la console ne survit pas au prochain
redéploiement.

Les cinq autres choix sont documentés avec leur raison, pas seulement leur effet : les 12
caractères minimum (mieux vaut un conteneur rouge dans Dokploy qu'un `SUPER_ADMIN` protégé
par `admin`), la normalisation de l'adresse (sinon `Daryl@Yeyamo.com ` créerait un second
compte), `emailVerifiedAt` posé (au premier démarrage `MAIL_DELIVERY_ENABLED` vaut encore
`false`), les rôles ajoutés et jamais retirés, et `@Order(10)` après le `RoleSeeder` en
`@Order(0)`.

**auth-service : 130 tests, 0 échec, 1 ignoré** — inchangé par rapport à 1.B.

---

## Lot A — 12. `scripts/smoke-test.sh` et `scripts/smoke-test.ps1`

Lecture seule, sans exception : `GET` en HTTP, `SELECT` en SQL, `rpk group describe` pour
Kafka — qui ne consomme rien et ne déplace aucun décalage. Aucun compte créé, aucun
courriel envoyé, aucun agrégateur de paiement appelé, aucun redémarrage.

| # | Contrôle | Ce qu'il attrape |
|---|---|---|
| 1 | conteneurs | `admin-service` absent → **aucune validation possible** ; 0 conteneur → `COMPOSE_PROFILES` oubliée |
| 2 | passerelle | `/actuator/metrics` lisible par un **anonyme** → la correction de sécurité du lot A n'est pas déployée ; OpenAPI et Swagger publics ; `/internal/**` qui aboutit |
| 3 | routage, 11 services | un `503` au lieu d'un `401` → le service manque au registre Eureka |
| 4 | `flyway_schema_history` de chaque base | une migration en échec, **nommée** (version et description) |
| 5 | les **8** groupes de consommateurs | un groupe sans membre actif |
| 6 | sujets Kafka | `kafka-init` n'a pas abouti (35 attendus) |
| 7 | pages publiques | `/confidentialite` absente → **motif de rejet Google Play** |

**Pourquoi un 401 compte comme un succès au point 3** : il prouve que la passerelle a
trouvé le service en aval et que celui-ci a répondu. C'est un `503` ou un `504` qu'on
cherche — il signifie que le service manque au registre. Un test de fumée qui exigerait
`200` partout obligerait à créer un compte et à se connecter, donc à écrire dans la base.

**Le point 5 est le risque principal de ce parcours.** La décision d'approbation répond
`200` dès qu'`admin-service` a émis son événement ; l'application effective traverse huit
consommateurs. Si l'un dort, la validation s'arrête **en silence** — la console a déjà
annoncé le succès.

La liste des bases n'est pas codée en dur : elle est extraite de la configuration résolue,
par les `jdbc:postgresql://postgres:5432/<base>`. Une liste figée se périmerait au premier
service ajouté.

### Deux défauts trouvés en vérifiant les scripts

1. **`fresh-stack-rehearsal.ps1` appelait `-BaseUrl`**, un paramètre que `smoke-test.ps1`
   ne porte pas : l'appel aurait échoué. Aligné sur `-ApiUrl`, avec
   `-ComposeProject 'yeyamo-fresh' -LocalStack` en plus — sans `-LocalStack`, le test
   aurait chargé la surcharge de production, qui donne un profil aux 41 services, et aurait
   conclu qu'aucun conteneur ne tourne.
2. **Les caractères non-ASCII cassaient l'analyse du script.** Windows PowerShell 5.1 lit
   un `.ps1` sans BOM comme de l'**ANSI**, donc chaque tiret cadratin devenait trois
   caractères dont un guillemet : l'analyseur signalait « terminateur `"` manquant » à la
   ligne 313, à 230 lignes de la cause. Les deux scripts PowerShell sont désormais en
   **ASCII pur**, vérifié ; `fresh-stack-rehearsal.ps1` en portait deux, latents.

Les drapeaux `psql` sont aussi séparés (`-t -A -F '|'` au lieu de `-tAF'|'`) : collé, le
`|` pouvait être pris pour un opérateur de canal.

Syntaxe validée pour les deux (`bash -n`, analyseur PowerShell). **Non exécutés** : ils
exigent une pile démarrée.

---

## Lot A — 13. `deploy/DEPLOIEMENT.md`

Les huit étapes, dans l'ordre, avec ce qui casse si on les prend à l'envers. Deux
dépendances d'ordre méritent d'être nommées :

- **L'étape 2 avant tout le reste.** Le Config Server ne lit pas des fichiers locaux : il
  lit un dépôt Git. Une modification de `cloud-conf-yeyamo` restée dans la copie de travail
  n'existe pas pour les services déployés. Le symptôme trompe : les services démarrent, se
  déclarent sains, et appliquent l'**ancienne** configuration — on cherche alors la panne
  dans le code.
- **L'étape 4 avant l'étape 5.** Un `up -d` global lance plus de vingt JVM d'un coup ; le
  Config Server répond lentement pendant le pic et les services tombent en
  `ConfigClientFailFastException`, en cascade de `Exited (255)`. Cela ressemble à une panne
  de configuration alors que c'est une panne de rythme.

Le guide dit aussi ce qu'il faut **ne pas** faire : `down -v` sur la production supprime les
volumes, donc les 25 bases et les médias locaux. `stop` suffit et conserve tout. Et un
retour arrière du schéma n'est pas prévu — Flyway avance, il ne recule pas ; la réponse à
une migration fautive est une migration suivante.

---

# Lot A — Vérifications et verdict

## Ce qui a été mesuré

| Module ou outil | Résultat |
|---|---|
| `api-gateway` | **60 tests, 0 échec** (dont `GatewayExposureTest`, 11 cas) |
| `auth-service` | **130 tests, 0 échec**, 1 ignoré |
| `config-server` | **4 tests, 0 échec** (dont `RequiredEnvTemplateTest`, 3 cas) |
| `yeyamo-admin` — vitest | **107 tests, 105 verts, 2 échecs** — les mêmes qu'avant R2 (R2-020) |
| `yeyamo-admin` — `tsc --noEmit` | **0 erreur** |
| `yeyamo-admin` — ESLint | **0 erreur**, 14 avertissements préexistants |
| `docker compose config` (base) | **exit 0**, 29 services |
| *(correction)* | j'avais d'abord annoncé 53 pour `api-gateway` : je comptais les fichiers `.txt` de Surefire, qui **n'incluent pas** les tests des classes `@Nested`. Les chiffres de ce rapport viennent désormais des rapports XML. |
| `docker compose config` (base + production) | **exit 0** |
| `scripts/check-production-env.sh` | `bash -n` OK ; essayé sur un `.env` factice → 37 problèmes, sortie 1 |
| `scripts/smoke-test.sh` | `bash -n` OK |
| `scripts/smoke-test.ps1` | analyseur PowerShell OK, ASCII pur |
| `scripts/fresh-stack-rehearsal.ps1` | analyseur PowerShell OK, ASCII pur |

Le mobile n'a pas été touché par le lot A (ses deux points sont dans le lot B), donc ses
17 erreurs `tsc` et ses 0 erreurs ESLint sont inchangées par construction.

## Nouvelles entrées REPORTABLE, trouvées pendant le lot A

| # | Constat | Pourquoi reportable |
|---|---|---|
| R2-028 | le sujet `user.events` est créé et **aucun producteur ne l'émet** (seul `user-events`, avec un tiret, est réel) | un sujet vide est inoffensif ; le retirer sortirait du périmètre d'un lot qui débloque un déploiement |
| R2-029 | `yeyamo.http.analytics-base-url` (`admin-service.properties:49`) n'est lue par **aucune ligne de Java** | propriété morte, sans effet |
| R2-030 | `yeyamo-admin/tsconfig.tsbuildinfo` est **suivi par Git** | artefact de construction ; une ligne de `.gitignore` le réglerait, hors périmètre |
| R2-031 | `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_API_BASE_URL` et `API_URL` sont des noms obsolètes, conservés comme replis | marqués OBSOLÈTE dans les deux modèles ; les retirer casserait un déploiement existant |
| R2-032 | aucun `app/sitemap.ts` ni `app/robots.ts` dans `yeyamo-admin` | référencement, pas un blocage de déploiement ni un motif de rejet Google Play |

## Verdict du lot A

# GO pour le déploiement

Les treize points sont livrés. Les deux défauts qui auraient arrêté la journée d'ouverture —
`admin-service` hors des profils du parcours V1, et Actuator lisible par tout compte
connecté — sont corrigés, et chacun est maintenant tenu par un test ou par un contrôle du
script de fumée.

**Trois conditions attachées à ce GO.** Ce ne sont pas des réserves sur le travail livré :
ce sont des actions qui ne peuvent se faire que sur le VPS, et sans lesquelles le
déploiement échouerait.

1. **`COMPOSE_PROFILES=core,discovery,social,experience`** doit être posée. Sans elle,
   `docker compose up -d` ne démarre **aucun** conteneur, sans erreur visible.
   `check-production-env.sh` le refuse, mais il faut le lancer.
2. **`./scripts/check-production-env.sh` doit sortir en 0** avant l'étape 3 de
   `deploy/DEPLOIEMENT.md`. Les 36 variables obligatoires y sont nommées, avec la raison de
   chacune.
3. **`cloud-conf-yeyamo` doit être poussé avant les images** (étape 2). Une modification
   restée en local n'existe pas pour les services déployés, et le symptôme trompe : tout
   démarre et se déclare sain en appliquant l'ancienne configuration.

**Ce que ce GO ne couvre pas**, et qui est le lot B : les paiements ne sont pas encore
**refusés** côté serveur — le drapeau `yeyamo.payments.enabled` est posé, mais aucune route
ne le lit. Et les réglages natifs du mobile ne sont pas vérifiés. Le lot B commence
maintenant, sans attendre de réponse, comme vous l'avez demandé.

---

---

# Lot B — Build

## B.1 — Les paiements : masqués sur le mobile, refusés au serveur

### La seconde passe 0.E : où le mobile touche au paiement

**Cinq endroits, pas plus.** Tous rendent `MobileMoneyForm` ; c'est le seul composant qui
demande un numéro Mobile Money, et rien d'autre dans l'application n'initie un
encaissement.

| Écran | Ce que la V1 fait à la place |
|---|---|
| `(offers)/[id]/book.tsx` | **réservation sans acompte** — le parcours gratuit qui existait déjà |
| `(offers)/[id].tsx` | la fiche n'annonce plus un acompte qui ne sera pas demandé |
| `(bookings)/activity/[id].tsx` | réservation sans paiement, bouton « Confirmer la réservation » |
| `(bookings)/experience/[id].tsx` | idem |
| `(events)/[id]/checkout.tsx` | **le billet payant ne se vend pas** — voir ci-dessous |
| `(profile)/artwork-orders.tsx` | création **fermée**, la liste des commandes passées reste consultable |

### Pourquoi les billets ne suivent pas la même règle que les offres

Une offre payante se réserve **sans acompte** : le client règle sur place. Un billet
payant, lui, ne se vend **pas du tout**. Le proposer gratuitement ne serait pas une
dégradation, ce serait **donner le billet**.

C'est aussi pourquoi les deux refus n'ont pas le même code :

| | Code | Statut | Raison du statut |
|---|---|---|---|
| encaissement | `PAYMENTS_DISABLED` | **409** | le parcours continue autrement ; « pas dans cet état-là » |
| billet payant | `PAID_TICKETS_DISABLED` | **422** | la demande elle-même est irrecevable, aucun remplacement |

Rendre les deux en 409 obligerait le mobile à lire le code pour savoir s'il peut proposer
autre chose. Le statut porte déjà l'information.

**Les billets gratuits restent ouverts**, avec le plafond existant de 10 par compte et par
événement — inchangé.

### Le drapeau côté mobile

`EXPO_PUBLIC_PAYMENTS_ENABLED`, **faux par défaut**. Un oubli de variable ferme le paiement
au lieu de l'ouvrir : un parcours manquant se voit, un encaissement qu'on ne peut pas
honorer ne se voit qu'après.

`src/features/payments/payments.ts` **n'importe rien** — ni `ENV`, ni React, ni le client
HTTP. C'est ce qui permet à son test de tourner sous `node` seul, comme `partner-role.ts` :

```
node --experimental-strip-types src/features/payments/payments.test.mts
-> paiements fermes en V1 (R2 lot B): PASS (10 verifications)
```

Un des dix cas mérite d'être cité : **aucun message ne promet de date.** « bientôt » tient,
« en janvier » engage. Le test l'affirme par une expression régulière sur les noms de mois
et les années.

### Le garde serveur : `@RequiresPayments`, route par route

`security-hardening-starter`, dont dépendent **35 des 40 modules**. Un
`HandlerInterceptor` et non un filtre : un filtre ne voit qu'un chemin, l'intercepteur
reçoit le `HandlerMethod` déjà résolu, donc il lit l'annotation **sur la route elle-même**.

**Pourquoi pas un filtre global**, que vous avez explicitement exclu et qui était en effet
le mauvais choix : un filtre qui refuserait tout chemin contenant `/payment` ou `/orders`
fermerait aussi les **lectures** — consulter une commande passée, l'historique d'un
partenaire, l'état d'une réservation. Fermer le paiement ne doit pas effacer le passé. Et
il se tromperait dans l'autre sens : une route d'encaissement dont le chemin ne contient
aucun de ces mots passerait à travers.

**L'invariant demandé est tenu par un test** : `RequiresPaymentsInterceptorTests` affirme
qu'une route **non annotée n'est jamais refusée**, y compris quand son chemin ressemble à
un paiement (`/api/v1/payments/transactions/42`). C'est ce qui rend le mécanisme sans
danger : son pire défaut possible est un oubli d'annotation — un paiement qui passe, ce qui
se voit — et jamais une route fermée par surprise.

**12 cas, tous verts** : route non annotée (3 cas), encaissement refusé en 409 (3),
billet payant refusé en 422 (1), annotation de classe contre annotation de méthode (2),
cible qui n'est pas un contrôleur (1), contrat des deux codes avec le mobile (2).

Pas d'AOP : cela aurait demandé `spring-boot-starter-aop` aux 35 modules, pour un besoin
que Spring MVC couvre déjà. **Aucune dépendance nouvelle.**

### Un défaut de sécurité que le garde a introduit, et que j'ai retiré

**`AdminPaymentSecurityTest.regularAdminCannotStartReconciliation` est passé de 403 à
409.** L'intercepteur s'exécute **avant** la sécurité de méthode : un `ADMIN` ordinaire
recevait `409 PAYMENTS_DISABLED` là où il doit recevoir `403`.

Ce n'est pas un détail de statut. Un drapeau métier qui masque un refus d'autorisation
change ce que des tests de sécurité vérifient, et apprend à un appelant non autorisé
quelque chose sur l'état du système.

Trois corrections en ont découlé, et la règle est écrite dans la javadoc de
`@RequiresPayments`, là où quelqu'un la lira avant d'annoter :

| Route | Où le refus est posé, et pourquoi |
|---|---|
| `POST /api/v1/payments/admin/reconciliation` | **annotation retirée**. Admin seul, et il n'y a rien à reconcilier : les deux tâches planifiées qui alimentaient la file ne sont même pas créées |
| `POST /api/v1/payments/{id}/refunds` | **dans la méthode**, après `if(!admin(auth))` |
| `POST /api/v1/artwork-offers` | **dans la méthode**, après `partner(jwt)` qui lève une `SecurityException` |
| `POST /api/v1/tickets/orders` | **dans `OrderService`**, là où le total est connu — voir ci-dessous |

### Le cas des billets : l'annotation aurait fermé la billetterie gratuite

`POST /api/v1/tickets/orders` sert **les deux** cas, et seul le total distingue le second.
L'annotation sur le contrôleur aurait refusé les billets gratuits avec les payants — le
contraire exact de la décision produit.

Le refus est donc à la ligne où `boolean free = total.signum() == 0` est calculé, **avant
toute écriture** : aucune commande créée, aucun stock consommé, aucun événement émis. Le
code rendu est le même, `422 PAID_TICKETS_DISABLED`, pour que le mobile n'ait qu'une phrase
à connaître.

Le **second** contrôleur de commande, derrière `@Profile("legacy-ticket-api")` donc inactif
en production, porte bien l'annotation : cette API ancienne n'a pas de parcours gratuit
distinct à préserver.

### `amountFor()` ramené à zéro : deux sources, pas une

`BookableOfferEntity.amountFor(partySize)` reste **inchangé** — c'est le montant **brut**,
et le partenaire doit continuer à le voir dans son éditeur et son aperçu. La décision vit
dans `PaymentsPolicy`, un composant de booking-service.

**Pourquoi pas dans l'entité**, au-delà du fait qu'une entité JPA n'a pas accès à la
configuration : il y a **deux** sources de montant. L'offre quand le créneau en a une, et
le prix unitaire du créneau sinon — les créneaux d'avant P5 n'ont pas d'offre. Mettre la
décision dans l'entité n'aurait couvert que la première. `PaymentsPolicy` est le seul point
que les deux traversent, et `PaymentsClosedBookingTests` le vérifie explicitement.

`PaymentsClosedBookingTests` : **6 cas**, dont un garde-fou (`theTwoPoliciesDiffer`) contre
un test qui passerait pour la mauvaise raison, et deux qui affirment que le prix brut de
l'offre et son taux d'acompte **ne sont pas effacés** — ils resserviront en V1.1.

### Les tâches planifiées, inertes

| Tâche | Avant | Après |
|---|---|---|
| `PaymentStatusReconciliation` | cron chaque minute | **bean non créé** (`@ConditionalOnProperty`) |
| `ReconciliationScheduler` | toutes les 30 s | **bean non créé** |
| `PaymentOutboxPublisher` | chaque seconde | **inchangé** : il publie des événements, il n'appelle pas l'agrégateur. Sans paiement, la table est vide |

Le bean n'existe pas, donc la tâche ne se déclenche pas du tout — plutôt que de tourner
chaque minute pour lire une table vide. Sur un VPS qui porte 29 conteneurs, une tâche
inutile de moins compte.

### payment-service démarre sans les variables HR-Skills : déjà vrai, et consolidé

**Déjà vrai avant R2**, vérifié : `AggregatorModeGuard` n'exige les clés que si
`PAYMENT_AGGREGATOR_MODE=live`, et le défaut est `sandbox`. Toutes les propriétés de
`payment-service.properties` ont un défaut vide.

**Un cas restait ouvert et je l'ai fermé** : `PAYMENT_AGGREGATOR_MODE=live` peut très bien
rester posé dans l'environnement de production — c'est une variable qu'on oublie, pas
qu'on retire. Le service aurait alors refusé de démarrer pour réclamer des clés dont il n'a
aucun usage, et la pile entière serait restée rouge. Le garde sort maintenant
immédiatement quand `yeyamo.payments.enabled` est faux, sans exiger ni clé ni avertir sur
des clés `live` en bac à sable.

### Côté web

| Fichier | Rôle |
|---|---|
| `lib/payments-flag.ts` (créé) | `paymentsEnabled()`, `carriesPaymentDetails()`, le corps de refus et le bandeau |
| `app/api/user/bookings/route.ts` | refuse **409** si la requête porte des coordonnées de paiement |
| `components/admin/payments-closed-banner.tsx` (créé) | composant **serveur** : `PAYMENTS_ENABLED` est lue côté serveur |
| `app/(dashboard)/admin/payments/page.tsx`, `.../reservations/page.tsx` | montent le bandeau |

**Constat de la passe web** : les relais `/api/user/payments/**` sont **en lecture seule**
(`GET` uniquement). Le seul relais qui peut initier un paiement est `POST
/api/user/bookings`.

Et il sert **les deux** cas. Le refuser en bloc aurait fermé la réservation sur le web —
le contraire de la décision V1. Seule la présence de coordonnées de paiement
(`operator`, `phoneNumber`, `countryCode`) distingue une tentative payante ; un champ
vide ou blanc ne compte pas, parce que certains formulaires envoient la clé avec une
chaîne vide et refuser serait abusif. **10 cas, tous verts.**

Le bandeau explique pourquoi une liste de paiements reste vide. Sans lui, un administrateur
qui ouvre `/admin/payments` voit un tableau vide et ne peut pas distinguer « aucun
paiement » de « la page est cassée ».

### Le contrat d'erreur du mobile, et comment il s'est fait respecter

J'ai ajouté les deux codes à `server-error-codes.ts`, et `tsc` a **immédiatement échoué** :

```
error TS2739: Type '{ … }' is missing the following properties from type
'Record<TranslatedErrorCode, string>': PAYMENTS_DISABLED, PAID_TICKETS_DISABLED
```

C'est exactement ce que ce contrat de compilation est là pour faire. Les deux phrases
ajoutées, `tsc` est revenu à **17 erreurs, les mêmes**.

**Ces deux codes ne devraient jamais atteindre l'utilisateur** : le mobile masque les
parcours avant d'appeler. Ils arrivent si les deux drapeaux divergent — une variable EAS
oubliée, un build plus ancien que le déploiement. La phrase dit donc ce qui est possible,
pas seulement ce qui a échoué.

---

## B.2 — Les réglages natifs du mobile

### R2-011 — La clé Google Maps, et pourquoi son absence est invisible

`app.config.ts:158` posait `apiKey: process.env.EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY`
**sans aucun contrôle**. Sans cette clé, `react-native-maps` affiche sur Android une carte
**grise** : pas de message, pas de trace, pas d'échec de build. L'application s'ouvre, la
carte est vide, et rien ne dit qu'une variable manque.

### R2-014 — Le fichier que le nuage n'a pas

`app.json` déclare `"googleServicesFile": "./google-services.json"`, et ce fichier est dans
`.gitignore` — ce qui est **correct**, il ne doit pas être commité. Mais un build EAS dans
le nuage ne l'a donc pas : il doit arriver par la variable EAS de type **`file`** nommée
`GOOGLE_SERVICES_JSON`, que `app.config.ts` ne lisait pas. Gradle aurait échoué tard, sur
un message parlant de plugin Google et non de variable absente.

### Les deux contrôles, et la preuve qu'ils marchent

`assertReleaseNativeConfig()` s'exécute pendant l'évaluation de la configuration, donc
`eas build` s'arrête en **citant la variable manquante**. Rien n'est vérifié en
`development` : un build local n'a besoin ni de la clé ni du fichier.

Vérifié sur les trois cas, avec `EXPO_NO_DOTENV=1` et une valeur **factice** — aucune clé
réelle n'a été lue ni affichée :

| Cas | Résultat |
|---|---|
| `preview` sans les variables | **exit 1**, « Configuration native incomplete pour un build "preview" », les deux variables nommées |
| `preview` avec des valeurs factices | **exit 0** |
| `development` sans rien | **exit 0** |

### R2-013 — Une autorisation de position que l'application ne demande jamais

Le greffon `expo-location` portait `locationAlwaysAndWhenInUsePermission`. Or
`src/hooks/useLocation.ts` n'appelle **que** `requestForegroundPermissionsAsync` — jamais
la version d'arrière-plan. L'application déclarait donc un besoin de position **permanente**
qu'elle n'utilise pas, ce sur quoi Apple interroge et ce qui déclenche la procédure
d'autorisation sensible de Google Play.

Remplacé par `locationWhenInUsePermission`, avec `isIosBackgroundLocationEnabled`,
`isAndroidBackgroundLocationEnabled` et `isAndroidForegroundServiceEnabled` à **faux** —
explicitement, pour que personne ne les réactive par inadvertance.

**Vérifié sur la configuration résolue** (`expo config --type prebuild`), pas supposé :

```
permissions Android : ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, CAMERA,
                      RECORD_AUDIO, READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE,
                      INTERNET
cles NSLocation*    : NSLocationWhenInUseUsageDescription   <- et elle seule
googleServicesFile  : resolu depuis la variable
```

`NSLocationAlwaysAndWhenInUseUsageDescription` a disparu. Ni `ACCESS_BACKGROUND_LOCATION`
ni `FOREGROUND_SERVICE_LOCATION`.

**Ce que ce relevé ne montre pas, et je le dis plutôt que de le laisser croire** :
`POST_NOTIFICATIONS` n'y figure pas, parce que `expo config` ne liste que les
autorisations de **configuration**. Celle-là est déclarée par le manifeste du module
`expo-notifications` lui-même
(`node_modules/expo-notifications/android/src/main/AndroidManifest.xml`, vérifié) et
fusionne au moment de Gradle. Elle n'est donc pas manquante — mais je ne l'ai pas vue dans
un manifeste assemblé, et l'affirmer autrement serait inexact.

### Les liens vers les réglages : un bouton qui ne faisait rien

`useLocation` affichait « Autorisation de localisation refusée. **Activez-la dans les
réglages.** » et proposait un bouton **« Réessayer »**. Quand `canAskAgain` est faux,
`requestForegroundPermissionsAsync` ne présentera plus jamais de boîte de dialogue : ce
bouton ne fait **rien du tout**, et le message demande de trouver seul une page enfouie à
quatre écrans.

Le hook expose maintenant `settingsRequired` et `openSettings`. Les deux écrans qui
affichaient le message mènent aux réglages dans ce cas précis — `(explore)/map.tsx` et
`(explore)/search.tsx`. `IdentityDocumentStep.tsx:172` le faisait déjà correctement ; ce
hook était le seul endroit à ne pas le faire.

### Seconde passe 0.G — géocodage et itinéraires

| Besoin | Constat |
|---|---|
| **itinéraire** | aucune clé. `src/features/maps/directions.ts` délègue à l'application de cartes du téléphone, avec schéma natif puis repli web. Zéro appel facturé |
| **géocodage** | côté **serveur** seulement. `GOOGLE_MAPS_SERVER_API_KEY` est déjà dans `deploy/required-env.txt` |
| `ORS_API_KEY` | défaut vide, place-service démarre sans elle |

Un point à connaître : `discovery-service.properties:52` écrit
`google.maps.api-key=${GOOGLE_MAPS_SERVER_API_KEY}` **sans valeur par défaut**. La variable
absente, le substituant reste non résolu et discovery-service — profil `discovery`, donc
dans le jeu V1 — **ne démarre pas**. Elle figure bien dans `required-env.txt` et
`check-production-env.sh` la réclame, mais la conséquence valait d'être écrite.

## Fichiers du lot B

### Serveur

| Fichier | Changement |
|---|---|
| `security-hardening-starter/.../payments/RequiresPayments.java` | **créé** : l'annotation, et la règle de là où il ne faut **pas** la poser |
| `security-hardening-starter/.../payments/PaymentFeature.java` | **créé** : les deux refus, 409 et 422, avec la raison du statut |
| `security-hardening-starter/.../payments/RequiresPaymentsInterceptor.java` | **créé** : lit l'annotation sur le `HandlerMethod`, jamais un motif d'URL |
| `security-hardening-starter/.../payments/PaymentsGuardAutoConfiguration.java` | **créé** : branché dans les 35 modules |
| `security-hardening-starter/.../AutoConfiguration.imports` | la nouvelle auto-configuration |
| `security-hardening-starter/.../payments/RequiresPaymentsInterceptorTests.java` | **créé** : 12 cas, dont l'invariant « non annotée = jamais refusée » |
| `booking-service/.../application/PaymentsPolicy.java` | **créé** : le seul point que les **deux** sources de montant traversent |
| `booking-service/.../application/BookingApplicationService.java` | les deux calculs de montant, plus une surcharge de compatibilité |
| `booking-service/.../application/OfferBookingService.java` | idem |
| `booking-service/.../application/PaymentsClosedBookingTests.java` | **créé** : 6 cas |
| `ticket-service/.../application/OrderService.java` | refus **au calcul du total**, pour ne pas fermer les billets gratuits |
| `ticket-service/.../interfaces/rest/TicketBusinessExceptionHandler.java` | `PAID_TICKETS_DISABLED` → 422 |
| `ticket-service/.../presentation/controller/UserTicketController.java` | l'API ancienne, annotée (profil `legacy-ticket-api`) |
| `commerce-service/.../interfaces/CommerceController.java` | `POST /orders` et `POST /orders/{id}/refunds` annotées |
| `commerce-service/.../interfaces/ArtworkCommerceController.java` | `POST /artwork-orders` annotée ; `POST /artwork-offers` refusée **après** `partner(jwt)` |
| `payment-service/.../web/PaymentController.java` | refus **après** `admin(auth)` |
| `payment-service/.../web/AdminPaymentController.java` | **annotation retirée** : elle masquait un 403 |
| `payment-service/.../application/PaymentStatusReconciliation.java` | bean non créé quand les paiements sont fermés |
| `payment-service/.../application/ReconciliationScheduler.java` | idem |
| `payment-service/.../aggregator/AggregatorModeGuard.java` | n'exige plus de clés quand les paiements sont fermés |

### Mobile

| Fichier | Changement |
|---|---|
| `src/features/payments/payments.ts` | **créé** : logique pure, **aucun import** |
| `src/features/payments/payments.test.mts` | **créé** : 10 vérifications sous `node` seul |
| `src/config/env.ts` | `PAYMENTS_ENABLED`, faux par défaut |
| `src/app/(offers)/[id].tsx`, `(offers)/[id]/book.tsx` | montant à zéro, message qui dit ce qui reste possible |
| `src/app/(bookings)/activity/[id].tsx`, `(bookings)/experience/[id].tsx` | réservation sans paiement |
| `src/app/(events)/[id]/checkout.tsx` | billet payant indisponible, billets gratuits ouverts |
| `src/app/(profile)/artwork-orders.tsx` | création fermée, historique conservé |
| `src/services/api/server-error-codes.ts` | les deux codes — et `tsc` a aussitôt exigé leurs phrases |
| `src/services/api/errors.ts` | les deux phrases françaises |
| `app.config.ts` | **R2-011 et R2-014** : un build de sortie échoue tôt si une variable native manque |
| `app.json` | **R2-013** : position en premier plan seulement |
| `src/hooks/useLocation.ts` | `settingsRequired` et `openSettings` |
| `src/app/(explore)/map.tsx`, `(explore)/search.tsx` | le bouton mène aux réglages quand « Réessayer » ne ferait rien |
| `.env.example` | `EXPO_PUBLIC_PAYMENTS_ENABLED` |

### Web (`yeyamo-admin`, dépôt séparé)

| Fichier | Changement |
|---|---|
| `lib/payments-flag.ts` | **créé** |
| `app/api/user/bookings/route.ts` | 409 si la requête porte des coordonnées de paiement |
| `components/admin/payments-closed-banner.tsx` | **créé** : composant serveur |
| `app/(dashboard)/admin/payments/page.tsx`, `.../reservations/page.tsx` | montent le bandeau |
| `tests/payments-flag.test.ts` | **créé** : 10 cas |

---

# Lot B — Vérifications et verdict

## Ce qui a été mesuré

| Module ou outil | Avant lot B | Après | Échecs |
|---|---|---|---|
| `security-hardening-starter` | 20 | **32** | 0 |
| `booking-service` | 147 | **153** | 0 (1 ignoré, le `FlywaySchemaValidationTest`) |
| `ticket-service` | 79 | **79** | 0 |
| `commerce-service` | 37 | **37** | 0 |
| `payment-service` | 92 | **92** | 0 |
| `yeyamo-admin` — vitest | 107 | **117** | 2, les mêmes qu'avant R2 (R2-020) |
| `yeyamo-admin` — `tsc` | 0 erreur | **0 erreur** | — |
| `yeyamo-admin` — ESLint | 0 erreur | **0 erreur**, 14 avertissements préexistants | — |
| mobile — `tsc` | 17 | **17**, les mêmes | — |
| mobile — ESLint | 0 erreur, 1 avertissement | **0 erreur, 1 avertissement** (`partner.api.ts:50`) | — |
| `payments.test.mts` | — | **PASS**, 10 vérifications | — |
| `partner-role.test.mts` | PASS | **PASS** | — |
| `expo config` — 3 cas | — | **1 refus attendu, 2 succès** | — |

**Aucune dépendance nouvelle**, ni côté mobile, ni côté web, ni dans les 40 modules Maven :
`git diff --stat` sur `package.json` et `package-lock.json` est vide, et le garde serveur
emploie Spring MVC plutôt que d'ajouter `spring-boot-starter-aop` aux 35 modules qui
dépendent du starter.

## Nouvelles entrées REPORTABLE, trouvées pendant le lot B

| # | Constat | Pourquoi reportable |
|---|---|---|
| R2-033 | `READ_EXTERNAL_STORAGE` et `WRITE_EXTERNAL_STORAGE` sont ajoutées par les greffons `expo-image-picker` et `expo-camera` | avec le `targetSdkVersion` actuel, Android les cantonne automatiquement ; les retirer demanderait `android.blockedPermissions` et un essai réel sur appareil |
| R2-034 | `discovery-service.properties:52` écrit `${GOOGLE_MAPS_SERVER_API_KEY}` **sans valeur par défaut** : la variable absente empêche le démarrage | la variable est déjà obligatoire dans `required-env.txt` et réclamée par `check-production-env.sh` ; ajouter un défaut vide ne ferait que déplacer la panne plus loin |
| R2-035 | un artisan ne peut pas constituer son catalogue d'œuvres tant que les paiements sont fermés | conséquence directe d'une consigne explicite ; trois lignes à retirer dans `ArtworkCommerceController.createOffer` si vous préférez l'autoriser |
| R2-036 | les écrans de paiement restent atteignables par navigation directe (`router.push`) même masqués | ils n'affichent plus de formulaire et le serveur refuse ; seule l'entrée visible a été retirée |

## Verdict du lot B

# GO pour le build `preview`

Les deux parties sont livrées. Les paiements sont fermés des deux côtés, par deux barrières
indépendantes, et les trois réglages natifs qui auraient fait échouer ou abîmer le build
sont corrigés et vérifiés.

**Ce que ce GO suppose, et qui se fait dans EAS, pas ici :**

1. **`GOOGLE_SERVICES_JSON`** doit être créée dans le profil `preview` comme variable EAS de
   type **`file`**, avec votre `google-services.json`. Sans elle, `eas build` s'arrête
   maintenant **tôt**, en la nommant — c'est le but. Avant, Gradle échouait tard sur un
   message trompeur.
2. **`EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY`** doit être posée dans le même profil, et
   **restreinte** dans Google Cloud Console à l'empreinte SHA-1 du certificat de signature
   et au paquet `com.yeyamo.mobile`. Une clé Android non restreinte est utilisable par
   n'importe qui.
3. **`EXPO_PUBLIC_PAYMENTS_ENABLED=false`** doit être posée explicitement. Le défaut du code
   est déjà `false`, mais l'écrire évite qu'un futur profil l'ouvre par héritage.
4. **`EXPO_PUBLIC_API_BASE_URL` et `EXPO_PUBLIC_MESSAGING_WS_URL`** doivent cibler
   `api.yeyamo.com` en `https`/`wss` : `src/config/env.ts` refuse de démarrer autrement en
   `preview`. C'est antérieur à R2 et reste vrai.

**Ce que je n'ai pas pu vérifier**, et qui demande un appareil réel — je le dis plutôt que
de l'affirmer :

- qu'un **manifeste Android assemblé** porte bien `POST_NOTIFICATIONS`. Le module
  `expo-notifications` le déclare dans son propre manifeste, vérifié dans
  `node_modules`, et la fusion Gradle est le comportement standard ; mais je n'ai pas vu le
  manifeste final.
- que la carte Android **s'affiche** avec une clé réelle. Le contrôle garantit que la clé
  est présente, pas qu'elle est valide ni correctement restreinte.
- qu'une **notification poussée arrive**. Cela demande un build installé et
  `PUSH_PROVIDER_ACCESS_TOKEN` posée côté serveur.

Ces trois points sont exactement ce que le premier build `preview` installé sur un
téléphone mettra en évidence, et aucun ne peut être tranché depuis ce poste.

**La soumission en test fermé sur Google Play** demande en plus la page de
confidentialité, qui existe (`https://yeyamo.com/confidentialite`, vérifiée par
`scripts/smoke-test.sh`), et la déclaration de sécurité des données du formulaire Play —
que les `NSPrivacyCollectedDataTypes` d'`app.config.ts` documentent déjà pour Apple et qui
sert de base pour remplir celui de Google.

---

# Les commandes à lancer, dans l'ordre

Rien de ce qui suit n'a été exécuté : aucun `git commit`, aucune image construite, aucun
conteneur démarré, aucun `.env` lu.

## 1. Détacher `yeyamo-admin` de l'index de `yeyamo-api`

`yeyamo-admin` est un **dépôt Git séparé**, déployé comme sa propre application Dokploy.
Il apparaît aujourd'hui comme une entrée de l'index de `yeyamo-api` sans être un
sous-module, ce qui donne un `git status` trompeur.

```bash
cd E:/Daryl/yeyamo-api
# Retire l'entree de l'index SANS toucher aux fichiers sur le disque.
git rm --cached yeyamo-admin
# `.gitignore` porte deja `yeyamo-admin/`, avec la raison ecrite dans le fichier.
# Aucune entree n'est ajoutee a .gitmodules : ce n'est pas un sous-module.
git status --short
```

## 2. Les trois commits, dans cet ordre

### 2.a — `cloud-conf-yeyamo` d'abord

Le Config Server lit un **dépôt Git**. Une modification restée locale n'existe pas pour
les services déployés, et le symptôme trompe : tout démarre et se déclare sain en
appliquant l'ancienne configuration.

```bash
cd E:/Daryl/yeyamo-api/cloud-conf-yeyamo
git add application.properties
git commit -m "R2 : drapeau yeyamo.payments.enabled, ferme par defaut

La V1 ne prend aucun paiement : l'agregateur HR-Skills Pay n'est pas
utilisable. Le drapeau est lu par @RequiresPayments dans les 35 modules qui
dependent de security-hardening-starter, par PaymentsPolicy de
booking-service, par OrderService de ticket-service, et il conditionne les
deux taches planifiees de payment-service.

Defaut false : une variable oubliee ferme le paiement au lieu de l'ouvrir."
git push origin HEAD
cd ..
```

### 2.b — `yeyamo-api`

```bash
cd E:/Daryl/yeyamo-api
git add .gitignore .env.example \
        docker-compose.yml docker-compose.production.yml \
        deploy/ scripts/ \
        api-gateway/ auth-service/ admin-service/ booking-service/ \
        commerce-service/ config-server/ country-config-service/ \
        event-service/ partner-service/ payment-service/ place-service/ \
        security-hardening-starter/ ticket-service/ user-service/ \
        yeyamo-mobile-expo58/ \
        ENV_INVENTORY.md RAPPORT_R2.md RAPPORT_R2_PALIER_0.md
git commit -m "R2 : recette avant deploiement, lots A et B

Lot A -- deux defauts qui auraient arrete la journee d'ouverture :
  - admin-service n'etait que dans le profil compose `advanced`, donc absent
    du jeu V1 : aucun partenaire ne pouvait etre approuve. Il rejoint
    `experience` ; `advanced` est conserve, rien n'est retire.
  - /actuator/metrics et /actuator/prometheus etaient lisibles par tout
    compte connecte a travers la Gateway. Ferme, et tenu par
    GatewayExposureTest (11 cas).

Egalement : 35 sujets Kafka crees au lieu de 18 ; yeyamo-admin refuse de
demarrer sans URL d'API ou avec localhost ; les trois .env.example completes ;
deploy/required-env.txt (36 noms, aucune valeur) ; check-production-env.sh ;
smoke-test.sh et .ps1 ; DEPLOIEMENT.md et ADMIN_BOOTSTRAP.md.

Lot B -- les paiements fermes en V1, par deux barrieres independantes :
  - mobile : les cinq ecrans qui demandaient un numero Mobile Money offrent
    le parcours sans acompte ; les billets payants ne se vendent pas, les
    gratuits restent ouverts avec leur plafond de 10.
  - serveur : @RequiresPayments, route par route et non par filtre global.
    Une route non annotee n'est JAMAIS refusee, ce qu'un test affirme.
    amountFor() reste le montant brut ; PaymentsPolicy ramene a zero ce que
    l'acheteur avance, pour les deux sources de montant.

Trois reglages natifs corriges : la cle Google Maps Android et
GOOGLE_SERVICES_JSON font maintenant echouer un build de sortie si elles
manquent, au lieu de donner une carte grise ou un echec Gradle tardif ;
l'autorisation de position permanente, jamais demandee par le code, est
retiree.

Aucune dependance nouvelle. Aucune migration modifiee."
```

### 2.c — `yeyamo-admin`, dans son propre dépôt

```bash
cd E:/Daryl/yeyamo-admin   # ou le chemin ou vous l'avez clone
git add lib/ app/ components/ features/ tests/ instrumentation.ts \
        .env.example .env.production.example
git commit -m "R2 : refus de demarrer sans URL d'API, et paiements fermes

R2-007. backendBaseUrl() retombait en silence sur http://localhost:8083. En
production, c'est le pire des comportements : le serveur demarre, la page de
connexion s'affiche, et chaque appel part vers un port qui n'existe pas dans
le conteneur. L'administrateur lit \"identifiants invalides\" et cherche la
panne du cote de son mot de passe. instrumentation.ts fait maintenant
echouer le demarrage, en nommant la variable manquante.

R2-008. NEXT_PUBLIC_APP_URL valait admin.yeyamo.com -- faux, cette
application sert tout yeyamo.com -- et aucune ligne de code ne la lisait.
Defaut https://yeyamo.com, et elle alimente metadataBase, qui etait absent :
sans lui, un partage de la page d'accueil n'affiche aucune image.

Lot B : le relais POST /api/user/bookings refuse 409 si la requete porte des
coordonnees de paiement, et laisse passer la reservation sans acompte. Un
bandeau explique pourquoi la liste des paiements reste vide.

tsconfig.tsbuildinfo n'est pas commite ici : c'est un artefact de
construction, voir R2-030."
```

## 3. Déployer — rien d'autre n'a été fait

Suivre **`deploy/DEPLOIEMENT.md`**, les huit étapes dans l'ordre. Le résumé des commandes,
pour mémoire :

```bash
# 1. Verifier l'environnement (36 variables obligatoires)
./scripts/check-production-env.sh

# 2. Pousser cloud-conf-yeyamo -- deja fait a l'etape 2.a

# 3. Construire les images
docker compose -f docker-compose.yml -f docker-compose.production.yml build

# 4. L'infrastructure seule, puis ATTENDRE que les sondes passent au vert
docker compose -f docker-compose.yml -f docker-compose.production.yml \
  up -d postgres postgres-init redis kafka kafka-init config-server registry-service
docker compose -f docker-compose.yml -f docker-compose.production.yml ps

# 5. Les services applicatifs -- 29 conteneurs, 14,88 Gio
COMPOSE_PROFILES=core,discovery,social,experience \
docker compose -f docker-compose.yml -f docker-compose.production.yml up -d

# 6. Le premier administrateur : voir deploy/ADMIN_BOOTSTRAP.md

# 7. Le test de fumee
./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com

# 8. Deployer yeyamo-admin : voir deploy/YEYAMO_ADMIN_ENV.md
```

## 4. Répétition générale, si vous préférez l'essayer d'abord en local

```powershell
# Il REFUSE de demarrer si votre pile habituelle tourne, et ne l'arrete jamais
# lui-meme. Projet `yeyamo-fresh`, volumes entierement distincts.
./scripts/fresh-stack-rehearsal.ps1
```

## 5. Le build `preview`

**Avant** de lancer : poser les quatre variables du profil `preview` listées dans le verdict
du lot B — `GOOGLE_SERVICES_JSON` (type **`file`**),
`EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY`, `EXPO_PUBLIC_PAYMENTS_ENABLED=false`, et les
deux adresses de l'API en `https`/`wss`.

```bash
cd E:/Daryl/yeyamo-api/yeyamo-mobile-expo58
eas build --profile preview --platform android
```

Si une variable native manque, le build s'arrête **tôt** en la nommant. C'est voulu.

---

# Lot C — Ce qui bloque la soumission sur Google Play

## C.1.a — La suppression de compte, service par service

**Source unique** des pages `/suppression-compte` et `/confidentialite`. Relevé dans le
code, service par service ; aucune durée n'est inventée.

### Le déroulement

| Étape | Ce qui se passe | Où |
|---|---|---|
| demande | code envoyé par e-mail, compte passé en `PENDING_DELETION`, jetons de rafraîchissement révoqués | `AccountDeletionService.java:174-191` |
| délai de grâce | **30 jours** (`P30D`) | `cloud-conf-yeyamo/auth-service.properties:116` ; défaut du code `Duration.ofDays(30)`, `AccountDeletionProperties.java:27` |
| annulation | **se reconnecter suffit**. Un lien d'annulation est aussi proposé depuis l'écran de connexion | `delete-account.tsx:345` ; `reactivationTokens` |
| effacement | au terme des 30 jours, par balayage ; `user.deleted` est émis sur `user-events` | `AccountDeletionService.purge():259-284` |

Les jetons d'accès déjà émis **restent valides jusqu'à leur expiration naturelle**, soit
30 minutes (`auth-service.properties:37`, `jwt.access-token-expiration=1800000`). C'est
écrit dans le code à la ligne 181 et ce n'est pas un oubli : révoquer un jeton signé
demanderait une liste de révocation que la V1 n'a pas.

### Ce que l'effacement fait, service par service

| Service | Supprimé | Anonymisé / conservé | Raison de la conservation |
|---|---|---|---|
| **auth-service** | comptes OAuth, codes à usage unique, jetons de réactivation, jetons de rafraîchissement, mot de passe (`passwordHash = null`), téléphone | la **ligne du compte** reste, statut `DELETED`, adresse remplacée par `deleted-<uuid>@deleted.invalid` | la colonne d'adresse porte une contrainte d'unicité, et la personne doit pouvoir se réinscrire avec la même adresse |
| **user-service** | abonnements, blocages, sourdines (dans les deux sens) | profil conservé, statut `DELETED`, `displayName` remplacé, avatar et bio vidés, tous les réglages de visibilité à faux | c'est **ce profil** qui rend « Compte supprimé » partout ailleurs : le détruire laisserait des commentaires sans auteur lisible |
| **content-service** | les publications passent en `DELETED` | — | — |
| **media-service** | photos et vidéos : statut `DELETED` **et objet supprimé du stockage R2**, vignette comprise | les médias de type `CERTIFICATE_DOCUMENT` sont **conservés** | ce sont les preuves d'authenticité d'une œuvre, référencées par `authenticity_evidence` ; les détruire effacerait la preuve pour **l'acheteur**, pas seulement pour le vendeur |
| **messaging-service** | appartenance aux conversations, clés d'idempotence d'envoi | **les messages restent**, affichés sous « Compte supprimé » | les supprimer détruirait la conversation de tous les autres participants. `outing_group_links` reste aussi : il lie une sortie à son groupe |
| **interaction-service** | « j'aime », favoris, partages, « j'aime » de commentaires, passages, reçus de commande | **commentaires et avis restent**, sous « Compte supprimé » | un geste n'est lu par personne ; un commentaire fait partie d'une conversation |
| **feed-service** | l'auteur est effacé du fil ; les compteurs `feed_metrics` sont décrémentés par les événements `interaction.like.removed` | — | — |
| **event-service** | participations aux sorties à venir, invitations, clés d'idempotence | sorties **à venir annulées** par le chemin normal, qui **prévient les participants** ; sorties **passées anonymisées** | une sortie passée reste lisible pour ceux qui y étaient |
| **culture-service** | participations, tentatives de langue, révisions de recette **en cours** | soumissions passées en `WITHDRAWN` ; révisions **approuvées ou rejetées** conservées | une recette publiée descend d'une révision approuvée : l'effacer effacerait la provenance d'un contenu que d'autres lisent |
| **notification-service** | **jetons de notification dès la demande**, puis préférences, notifications reçues, état des relances | rien n'est conservé | une notification n'appartient qu'à son destinataire. Les jetons partent tout de suite pour qu'un compte désactivé cesse de sonner ; l'application en réenregistre un à la reconnexion |
| gamification, mission-reward, referral, recommendation, ads-delivery | les données propres au compte | — | — |

### Le partenaire : la suppression est **refusée**

`assertNotPartner()` lève **409 `PARTNER_ACCOUNT_ACTIVE`** — « Ce compte est rattaché à un
espace partenaire. » (`AccountDeletionService.java:300-306`).

La raison est écrite dans le code : « Un compte partenaire porte des engagements envers des
tiers — réservations, billets, paiements — que la V1 ne sait pas dénouer. Le refus est
explicite plutôt que partiel. »

**Conséquence, et c'est elle qui compte pour Google Play** : un partenaire ne peut pas
supprimer son compte depuis l'application. La page `/suppression-compte` doit donc lui
donner un chemin réel — une demande à `support@yeyamo.com` — plutôt que de le laisser
devant un refus.

Et donc : ses **événements**, ses **offres**, ses **billets vendus** et les **réservations**
de ses clients ne sont **pas** touchés par la suppression de compte, puisqu'elle n'a pas
lieu.

### Les pièces d'identité des partenaires : aucune purge automatique

| Fait | Preuve |
|---|---|
| stockées sur un volume du serveur, hors base | `PARTNER_DOCUMENT_ROOT: /app/data/partner-documents`, volume `partner-documents` (`docker-compose.production.yml:274-276`) |
| servies en `no-store`, `Pragma: no-cache`, `X-Content-Type-Options: nosniff` | `AdminPartnerController.java:91-93` |
| chaque consultation est journalisée | `event=PARTNER_KYC_DOCUMENT_VIEWED adminId=…` |
| accès réservé : `ADMIN` et `SUPER_ADMIN`. **`SUPPORT` est refusé** | `AdminPartnerSecurityTest`, 10 cas (palier 1.A) |
| **aucune règle de purge, aucune durée configurée** | aucun `retention` ni `purge` dans partner-service ni dans sa configuration |

Je ne peux donc **pas** écrire une durée de conservation pour ces pièces : il n'en existe
aucune dans le code. Les pages diront le fait — conservées tant que le compte partenaire
existe, supprimées sur demande à `support@yeyamo.com` — plutôt qu'un chiffre inventé.
**REPORTABLE (R2-037)** : définir et implémenter une durée.

---

## C.1.b — `/confidentialite` comparé à ce que l'application collecte

Comparaison ligne à ligne des 14 sections avec le code. **Sept écarts.**

| # | Section | Écart | Correction |
|---|---|---|---|
| 1 | 2. Nous contacter | « Ne transmettez jamais … une **pièce d'identité** sans demande justifiée » — or l'inscription partenaire **exige** une pièce d'identité | phrase retirée ; la vérification partenaire est décrite à sa place |
| 2 | 3. Les catégories | les **pièces d'identité des partenaires** ne figurent pas dans la liste des catégories | catégorie ajoutée, avec finalité, accès et conservation |
| 3 | 8 et 11. Destinataires / Services externes | **aucun tiers n'est nommé** : le texte parle de « prestataires » en général | Google, Cloudflare R2, Expo, Cloudflare Turnstile et le relais d'e-mail nommés, avec les données et la finalité de chacun |
| 4 | 10. Sécurité | le **chiffrement en transit** n'est pas mentionné | HTTPS/TLS nommé, avec le fait que `src/config/env.ts` refuse de démarrer sur une adresse non `https` |
| 5 | 9. Conservation et suppression | ni le **délai de 30 jours**, ni la façon d'annuler, ni de renvoi vers une page de suppression | durées de C.1.a et renvoi vers `/suppression-compte` |
| 6 | 3 et 4 | le **jeton de notification poussée** n'est pas mentionné | ajouté, avec le fait qu'il part dès la demande de suppression |
| 7 | — | un **prestataire de paiement** serait sous-entendu par « numéro de carte bancaire » | la V1 n'encaisse rien : dit explicitement |

Aucun **numéro de carte bancaire** n'est jamais collecté, dans aucune version : le parcours
prévu était Mobile Money, et il est fermé en V1 (lot B). La phrase qui le mentionne reste,
parce qu'elle sert à prévenir l'hameçonnage, mais le texte précise désormais que YeYamo
n'en demande aucun.


## Confirmation du lot B — seconde passe 0.G, géocodage et itinéraires

### place-service et OpenRouteService

| Point | Constat |
|---|---|
| variable de la clé | `ORS_API_KEY` (`place-service.properties:47`) |
| dans `required-env.txt` | **non, et c'est volontaire** — ajoutée dans une section « FACULTATIVES », avec la raison écrite |
| délai | **10 s** (`ORS_TIMEOUT`, défaut `10s`) |
| cache | **5 min**, en mémoire, `ConcurrentHashMap` (`ORS_CACHE_TTL`) |
| si la clé manque | place-service **démarre normalement** (défaut vide). Seule la route `GET /api/v1/places/directions` répond indisponible — `DirectionsService.java:36-37` lève `unavailable()` avant tout appel réseau |

**Aucun client n'appelle cette route en V1.** Le mobile délègue à l'application de cartes du
téléphone (`src/features/maps/directions.ts`, qui le documente : « Remplace le calcul
d'itinéraire côté serveur, qui passait par une API payante »), et le site construit un lien
`google.com/maps/dir/` (`detail-pages.tsx:10`). La clé est donc réellement facultative, et
l'ajouter à `required-env.txt` aurait fait échouer `check-production-env.sh` pour une
fonctionnalité que personne n'utilise.

### discovery-service, Google Maps et Routes

| Point | Constat |
|---|---|
| variable de la clé | `GOOGLE_MAPS_SERVER_API_KEY` (`discovery-service.properties:52`) |
| dans `required-env.txt` | **oui**, et la raison exacte y est maintenant écrite |
| délai | **5 s** à la connexion, **10 s** à la lecture (`GoogleMapsAdapter.factory()`) |
| reprise | 3 tentatives sur 429 et sur 5xx |
| cache | **aucun.** `spring.cache.type=redis` et un TTL de 600 000 ms sont configurés, mais **aucune méthode n'est annotée `@Cacheable`** dans tout discovery-service : chaque géocodage part chez Google |
| si la clé manque | **discovery-service refuse de démarrer.** `GoogleMapsProperties` est un `record` dont le constructeur jette `IllegalStateException("GOOGLE_MAPS_SERVER_API_KEY is required")`, et la propriété est écrite **sans valeur par défaut** |
| si la clé est invalide | `REQUEST_DENIED` → **403 `MAPS_PROVIDER_FORBIDDEN`**, « Service cartographique non autorisé » |
| si le quota est dépassé | `OVER_QUERY_LIMIT` → **429 `MAPS_RATE_LIMITED`** |

**J'ai corrigé `required-env.txt`** : la ligne disait « géocodage et recherche de lieux côté
serveur », ce qui laissait croire à une variable de confort. Elle dit maintenant que
discovery-service **refuse de démarrer** sans elle, avec le fichier et la classe en preuve.

### Verdict : **OUI**, sous une condition déjà couverte

> **Le géocodage et les itinéraires fonctionneront en production.**

- **Itinéraires : OUI, sans aucune clé serveur.** Les deux clients délèguent au téléphone
  ou construisent un lien. Rien ne peut manquer.
- **Géocodage : OUI si `GOOGLE_MAPS_SERVER_API_KEY` est posée** — et son absence ne se
  manifeste pas par un géocodage muet, mais par un **conteneur qui refuse de démarrer**,
  ce que le point 1 du test de fumée voit tout de suite. L'erreur est donc du bon côté.

**Un constat au passage, qui ne bloque rien** : aucun client n'appelle les routes de
géocodage en V1 non plus. `geography-api.ts` **déclare** `reverseGeocode`, mais aucun
composant ne l'appelle. La clé reste néanmoins obligatoire, parce que le service refuse de
démarrer sans elle.

### Le cache absent — **REPORTABLE (R2-038)**

`spring.cache.type=redis` avec un TTL de 10 minutes est configuré dans
`discovery-service.properties:17-18`, et **aucune méthode ne porte `@Cacheable`**. Le cache
est donc câblé et inutilisé : chaque géocodage est facturé par Google. Sans appelant en V1,
la facture est nulle ; dès qu'un écran l'utilisera, elle ne le sera plus.

---

## Confirmation du lot B — les liens des réglages du mobile

| Lien | État | Fichier et ligne |
|---|---|---|
| **Supprimer mon compte** | **présent, deux fois** | `src/app/(profile)/settings.tsx:93` → `/(profile)/delete-account` ; et `src/app/(profile)/security.tsx:28`, avec le délai de 30 jours expliqué dans le sous-titre |
| **Nous contacter** | **présent** | `src/app/(profile)/settings.tsx:83` → `/(profile)/support`, qui ouvre `mailto:` sur `support@yeyamo.com` (`support.tsx:16`) |
| **Politique de confidentialité** | **présent, mais incomplet** — voir ci-dessous | `src/app/(profile)/settings.tsx:85` → `/(profile)/privacy-policy` |

**Ce qui manquait.** L'écran `privacy-policy.tsx` affichait le texte embarqué dans les
traductions, et **ne liait pas** `https://yeyamo.com/confidentialite`. Or Google Play exige
une politique accessible **par URL**, et c'est la page web qui porte le texte complet,
celui que l'éditeur met à jour.

**Corrigé** : l'écran garde sa version lisible hors connexion — utile — et porte désormais
deux liens, vers la politique canonique et vers la page de suppression de compte. Les
adresses vivent dans un seul fichier, `src/config/legal-links.ts` (créé), plutôt que
répétées dans chaque écran.

**Une adresse normalisée au passage** : `support.tsx` composait l'adresse à partir d'une
variable et d'une traduction, sans normaliser la casse. Elle est maintenant forcée en
minuscules, avec `SUPPORT_EMAIL` comme dernier repli.

**Un constat, REPORTABLE (R2-039)** : `settings.tsx:84`, « Conditions d'utilisation »
ouvre un `Alert.alert('CGU', 'Conditions d\'utilisation')` — un bouchon. Google n'exige pas
de conditions d'utilisation, seulement une politique de confidentialité, donc ce n'est pas
bloquant ; mais un bouton qui affiche son propre titre est visible par n'importe quel
examinateur.

---

## C.2 — La page `/suppression-compte`

| Fichier | Rôle |
|---|---|
| `lib/public/account-deletion-content.ts` (créé) | le contenu, **7 rubriques × 2 langues** |
| `app/suppression-compte/page.tsx` (créé) | la route, même mécanisme que `/confidentialite` |
| `components/landing/resource-page.tsx` | accueille un troisième `kind` |
| `components/landing/footer.tsx` | le lien, **deux fois** : colonne « Ressources » et bas de page |
| `lib/public/translations.ts` | « Supprimer mon compte » → « Delete my account » |
| `middleware.ts` | `/suppression-compte` dans le `matcher` |
| `tests/public-pages.test.tsx` | `/suppression-compte` rejoint les destinations internes attendues |

Les six points exigés par Google, et où ils sont :

| Exigé | Où |
|---|---|
| nom de l'application et de l'éditeur, en tête | l'`intro` : « YeYamo est édité par YeYamo, Yaoundé, Cameroun » |
| depuis l'application, le **chemin exact** | rubrique 1, cinq étapes numérotées, avec les deux chemins possibles |
| sans l'application : e-mail, objet, délai | rubrique 2 : `support@yeyamo.com`, **depuis l'adresse du compte**, objet « Suppression de compte », accusé sous 7 jours, traitement sous 30 jours |
| délai de grâce et annulation | rubrique 3 : 30 jours, et « se reconnecter suffit » |
| tableau des données, avec les durées | rubriques 4 et 5, tirées de C.1.a |
| le cas des partenaires | rubrique 6, en entier |

**Trois choix que j'ai faits, et pourquoi.**

**La rubrique 3 mentionne les 30 minutes du jeton d'accès.** C'est un détail technique, mais
il est **visible** : une session déjà ouverte continue de fonctionner un moment après la
demande. Quelqu'un qui le constate sans explication pense que la suppression n'a pas
marché.

**La rubrique 5 dit pourquoi, pas seulement quoi.** « Vos messages restent » sans raison se
lit comme un aveu ; « les supprimer détruirait la conversation de tous les autres
participants » se lit comme une décision.

**La rubrique 6 donne un chemin, pas un refus.** Un partenaire ne peut pas supprimer son
compte depuis l'application — `assertNotPartner()` répond 409. Le laisser devant ce refus
serait, pour Google Play, une suppression de compte indisponible. La page décrit donc
l'ordre dans lequel nous dénouons les engagements.

### Le test de fumée

`scripts/smoke-test.sh` et `smoke-test.ps1` attendent maintenant **200 sur quatre
adresses** : `/confidentialite`, `/suppression-compte`, et chacune en `?lang=en`. Les
examinateurs de Google ne lisent pas forcément le français.

---

## C.3 — Les corrections de `/confidentialite`

**14 rubriques conservées**, dans les deux langues. Vérifié : 28 sections au total après
modification, soit 14 × 2.

| Écart de C.1.b | Correction |
|---|---|
| 1. « n'envoyez jamais … une pièce d'identité » | **retirée**. Remplacée par deux phrases : nous ne demandons jamais de mot de passe ni de code ; la seule pièce d'identité demandée est celle d'un partenaire, **dans l'écran de vérification** — jamais par e-mail ni par message |
| 2. pièces d'identité absentes des catégories | **ajoutées** en rubrique 3 : finalité unique, jamais publiques, `ADMIN` et `SUPER_ADMIN` seuls — **`SUPPORT` ne peut pas** — chaque consultation enregistrée, servies sans mise en cache, conservées tant que l'espace existe |
| 3. aucun tiers nommé | **8 paragraphes** en rubrique 8 et **7** en rubrique 11 : Google, Apple, Cloudflare R2, Expo, Cloudflare Turnstile, le relais d'e-mail — avec ce que chacun reçoit — et « **aucun prestataire de paiement** » |
| 4. chiffrement en transit absent | **ajouté** en rubrique 10 : HTTPS, et le fait que l'application mobile **refuse de démarrer** si son adresse n'est pas en HTTPS |
| 5. conservation sans durée | **ajoutée** en rubrique 9 : 30 jours, l'annulation par reconnexion, le renvoi vers `yeyamo.com/suppression-compte`, et le cas partenaire |
| 6. jeton de notification absent | **ajouté** en rubrique 3, avec le fait qu'il part **dès la demande** de suppression |
| 7. prestataire de paiement sous-entendu | dit explicitement : la V1 n'encaisse rien, aucune coordonnée bancaire ni numéro Mobile Money n'est transmis |
| — | **date de mise à jour** : rubrique 14, et l'en-tête de la page passe au 1er décembre 2026 |

**Un détail iOS qui mérite d'être dans une politique** : sur iPhone, la carte est celle
d'Apple et **aucune donnée ne part chez Google pour l'afficher**. Une politique qui dirait
« nous utilisons Google Maps » sans cette nuance serait inexacte pour la moitié des
utilisateurs.

**Un défaut que j'ai introduit et corrigé** : mon premier script a produit des virgules
doublées dans quatre tableaux de paragraphes, ce qui donnait des entrées `undefined`.
`tsc` l'a signalé immédiatement — `Type '(string | undefined)[]' is not assignable to type
'string[]'`. Quatre occurrences corrigées, `tsc` revenu à 0.

---

## C.4 — R2-015 : une seule adresse

**21 remplacements**, dans 7 fichiers. Vérifié : plus aucune occurrence de
`hello@yeyamo.cm` ni de `Support@` dans `yeyamo-admin`.

| Fichier | Remplacements |
|---|---|
| `lib/public/resource-content.ts` | 10 |
| `components/landing/data.ts` | 2 |
| `components/landing/footer.tsx` | 2 |
| `lib/public/translations.ts` | 2 |
| `tests/public-pages.test.tsx` | 2 |
| `docs/public-pages.md` | 2 |
| `components/landing/resource-page.tsx` | 1 |

Deux adresses coexistaient : `hello@yeyamo.cm` — un **autre domaine**, `.cm` et non
`.com` — dans la politique de confidentialité et la documentation, et `Support@yeyamo.com`
avec une majuscule dans le pied de page. Une personne qui écrivait à l'adresse de la
politique de confidentialité écrivait à un domaine qui n'est pas le vôtre.

**Mobile** : déjà propre. `fr.json:194` et `en.json:194` portent `support@yeyamo.com`, et
aucune trace de `yeyamo.cm` ni de `Support@` dans `src/`, `app.json` ou `app.config.ts`.
L'adresse est désormais forcée en minuscules à la lecture (`support.tsx`), et
`src/config/legal-links.ts` en est la source unique.

---

## C.5 — Le dossier Play Console

Quatre documents dans `docs/store/`.

| Document | Contenu |
|---|---|
| `SECURITE_DES_DONNEES.md` | les réponses au formulaire, catégorie par catégorie selon la classification de Google, chaque réponse avec sa preuve dans le code |
| `ACCES_APPLICATION.md` | les instructions pour les examinateurs, sept parcours. **Aucun mot de passe** |
| `DECLARATIONS_PLAY.md` | achats intégrés, autorisations avec leur justification, classification, public cible, publicités, les deux liens |
| `FICHE_PLAY.md` | description courte (**76 caractères**), description longue (**~3 500**), et les visuels avec leurs dimensions |

### Les trois vérifications demandées, faites avant d'écrire

**« Aucune information financière n'est collectée en V1 »** — **vérifié, pas supposé.**
Recherche de `cardNumber`, « numéro de carte », « carte bancaire » et `credit card` sur tout
`src/` du mobile : **aucun résultat**. Le seul champ de la famille paiement est le trio
Mobile Money — opérateur, numéro, pays — porté par `MobileMoneyForm.tsx`, et **aucun des
cinq écrans qui le présentaient ne l'affiche** en V1.

**La catégorie Google des pièces d'identité des partenaires** : « Informations
personnelles → **Pièce d'identité officielle** » (*Government ID*), et **non** « Photos ».
Le fichier est techniquement une image, mais Google classe par **nature de
l'information** ; déclarer une carte nationale d'identité comme une simple photo
sous-déclarerait la sensibilité de la collecte — le genre d'écart qui vaut une suspension
après publication, bien plus coûteuse qu'une déclaration franche.

**« Aucune publicité en V1 »** — **vérifié sur trois points indépendants.**
`ads-delivery-service` porte `profiles: ["advanced"]`, et le jeu V1 recommandé est
`core,discovery,social,experience` : le service n'est pas démarré. `yeyamo.ads.enabled`
vaut `false` par défaut dans `feed-service.properties:42` et
`discovery-service.properties:30`, ce qui câble `NoOpAdsDeliveryClient`. Et
`EXPO_PUBLIC_ADS_DELIVERY_ENABLED=false` côté mobile. Aucun SDK publicitaire n'est
installé, donc la permission `AD_ID` n'est pas déclarée et aucun identifiant publicitaire
n'est collecté.

### Deux points que je signale plutôt que de les trancher à votre place

**La classification du contenu.** `DECLARATIONS_PLAY.md` recommande de **déclarer
l'interaction entre utilisateurs** — messagerie, commentaires, publications. Cela fait
monter la classification d'un cran. La sous-déclarer est un motif de suspension **après**
publication, un risque sans commune mesure avec une classification plus haute.

**Le public cible : 18 ans et plus.** L'application permet d'échanger des messages privés,
de publier des photos et d'organiser des rencontres physiques. Déclarer un public plus
jeune activerait les exigences du programme « Conçu pour les familles » — contrôle
parental, modération renforcée, restrictions publicitaires — que la V1 ne remplit pas.

---

## Lot C — Vérifications et verdict

| Vérification | Résultat |
|---|---|
| `yeyamo-admin` — vitest | **117 tests, 115 verts, 2 échecs** — les mêmes qu'avant R2 (R2-020) |
| `yeyamo-admin` — `tsc --noEmit` | **0 erreur** |
| `yeyamo-admin` — ESLint | **0 erreur**, 14 avertissements préexistants |
| `yeyamo-admin` — `next build` | **succès** |
| mobile — `tsc --noEmit` | **17 erreurs**, les mêmes |
| mobile — ESLint | **0 erreur**, 1 avertissement préexistant (`partner.api.ts:50`) |
| `scripts/smoke-test.sh` | `bash -n` OK |
| `scripts/smoke-test.ps1` | analyseur PowerShell OK |
| adresses de contact | **aucune** occurrence de `hello@yeyamo.cm` ni de `Support@` |
| structure de `/confidentialite` | **28 sections**, soit 14 × 2 langues |

**Un échec de test que j'ai causé et corrigé** : `public-pages.test.tsx` affirme qu'un lien
interne d'une page publique mène à une destination connue. Mon lien `/suppression-compte`
dans le pied de page n'y figurait pas, et deux cas sont passés au rouge. J'ai ajouté la
destination à la liste attendue — ce n'est pas affaiblir le test, c'est lui apprendre une
page qui existe désormais. Le test continue de rejeter un lien inattendu.

### Nouvelles entrées REPORTABLE du lot C

| # | Constat |
|---|---|
| R2-037 | aucune durée de conservation définie pour les pièces d'identité des partenaires |
| R2-038 | `spring.cache.type=redis` configuré dans discovery-service, et **aucune méthode annotée `@Cacheable`** : chaque géocodage part chez Google |
| R2-039 | `settings.tsx:84`, « Conditions d'utilisation » ouvre un `Alert.alert` bouchon |

# GO pour la soumission

Les deux pages exigées par Google existent, en français et en anglais, liées depuis le pied
de page, présentes dans le `matcher` du middleware et vérifiées par le test de fumée. Le
dossier Play Console est rédigé à partir des faits du code, et les trois points qui se
vérifient — aucune information financière, catégorie des pièces d'identité, aucune
publicité — l'ont été avant d'être écrits.

**Quatre conditions attachées à ce GO.** Elles ne portent pas sur le travail livré : ce sont
des actions qui ne peuvent se faire que dans la Play Console ou sur le VPS.

1. **Les deux pages doivent être en ligne avant l'envoi.** Un lien qui répond 404 au moment
   de l'examen est un rejet immédiat, et c'est le défaut le plus fréquent de ce formulaire.
   `./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com` le vérifie.
2. **Les deux comptes d'examen doivent exister, et le partenaire être déjà approuvé.** Un
   examinateur qui s'inscrirait lui-même resterait bloqué sur « dossier en cours de
   vérification » et concluerait que l'espace partenaire ne fonctionne pas.
3. **Aucune capture d'écran ne doit montrer un écran de paiement.** Ils n'existent pas dans
   cette version ; une capture qui en montrerait un serait une fonctionnalité annoncée mais
   absente.
4. **La recette de `docs/RECETTE_R2.md` doit être verte en colonne production** avant
   l'envoi du `.aab`. Trois cas ne peuvent se vérifier que sur un build installé : la carte
   s'affiche, la notification arrive, la connexion Google aboutit.

---

# Lot D — Recette et clôture de R2

## D.1 — `docs/RECETTE_R2.md`

Treize familles de cas, dans l'ordre que vous avez fixé, avec préalable, étapes, résultat
attendu et niveau. Deux colonnes de résultat : **local** (iPhone, Expo Go) et
**production** (Android, build `preview`).

Trois cas portent la mention « non vérifiable avant le build », avec la raison :

| Cas | Pourquoi seulement sur un build `preview` |
|---|---|
| 9.1 — la carte s'affiche | Expo Go emploie **sa** clé Google Maps. Une carte qui s'affiche dans Expo Go ne prouve **rien** sur la vôtre |
| 10.3 — la notification arrive | demande `google-services.json` et la clé FCM V1 d'`eas credentials` |
| 3.6 — la connexion Google | demande l'empreinte SHA-1 du certificat de signature |

Le cas 1 est le plus long et c'est voulu : il traverse le mobile, la console web, Kafka et
l'actualisation du jeton. Son étape 1.9 — l'espace partenaire s'ouvre **sans
reconnexion** — est celle qui mérite le plus d'attention, parce que le rôle `PARTNER`
arrive dans un jeton signé et qu'un jeton non rafraîchi l'ignorerait pendant 30 minutes. La
liste dit quoi faire si elle échoue : mettre l'application en arrière-plan puis revenir,
ce qui actionne le deuxième déclencheur et indique que le premier a manqué.

Le cas 8 vérifie une **absence** : il demande d'essayer d'atteindre ce qui ne doit plus
exister, lien profond et notification comprise.

---

## D.2 — Les constats REPORTABLE, triés par importance

Rien de ce qui suit ne bloque le déploiement ni la soumission. L'ordre est celui où je les
traiterais.

### À traiter en V1.1 — ils touchent un utilisateur

| # | Constat | Quand |
|---|---|---|
| **R2-037** | **aucune durée de conservation n'est définie pour les pièces d'identité des partenaires.** Elles sont conservées tant que l'espace existe, et supprimées sur demande. C'est défendable, mais une durée explicite est attendue par le RGPD et par les examinateurs | **V1.1** |
| **R2-016** | `/partenaire` sur le web : absente du `matcher` du middleware, et les cookies d'administration sont en `Path=/`. Une console `/partner` existe déjà, en anglais, à reprendre | **V1.1** |
| **R2-026** | deux parcours de 1.A non couverts par un test : la **soumission du dossier** partenaire et la **notification** de la décision. Le code fonctionne — la recette les couvre — mais aucun test ne les tient | **V1.1** |
| **R2-036** | les écrans de paiement restent atteignables par navigation directe (`router.push`). Ils n'affichent plus de formulaire et le serveur refuse ; seule l'entrée visible a été retirée | **V1.1**, avec les paiements |
| **R2-004** | aucune table de catégories d'événements. La création par un partenaire n'en exige pas, donc rien n'est bloqué | **V1.1** |
| **R2-033** | `READ_EXTERNAL_STORAGE` et `WRITE_EXTERNAL_STORAGE`, ajoutées par les greffons `expo-image-picker` et `expo-camera`. Android les cantonne automatiquement ; les retirer demande `android.blockedPermissions` et un essai sur appareil | **V1.1** |
| **R2-032** | aucun `app/sitemap.ts` ni `app/robots.ts` dans `yeyamo-admin`. Référencement, pas un blocage | **V1.1** |

### Dette technique — aucun utilisateur ne la voit

| # | Constat | Quand |
|---|---|---|
| **R2-020** | `yeyamo-admin`, `hero-video-background.test.tsx` : **2 échecs**, vidéo d'arrière-plan de l'accueil. Les seuls échecs de tout R2, et ils préexistent | **V1.1** |
| **R2-019** | `catalog-service`, `LegacyPlaceEventConsumerTests` : désaccord d'arguments Mockito sur un lieu « legacy » v2 | **V1.1** |
| **R2-018** | les **7** `.test.mts` du mobile ne sont lancés par **aucun** script de son `package.json`. Ils passent, mais il faut les connaître pour les lancer. Une ligne dans `"scripts"` suffirait | **V1.1** |
| **R2-021** | un `FlywaySchemaValidationTest` d'event-service a existé, échouait, et a été **supprimé** plutôt que corrigé. Remis au palier 1.B, `@Disabled` avec sa cause nommée | fait, laissé documenté |
| **R2-003** | les six `FlywaySchemaValidationTest` sont `@Disabled` : H2 ne lit ni index partiel, ni index fonctionnel, ni `gen_random_uuid()`, ni plpgsql. **Aucune migration n'a été modifiée pour plaire à H2**. La preuve vient de `scripts/fresh-stack-rehearsal.ps1`, sur un PostgreSQL réel | **plus tard**, avec Testcontainers |
| **R2-025** | ticket-service ne surcharge pas `spring.kafka.consumer.group-id` dans `cloud-conf-yeyamo`. Il retombe sur le défaut du code, qui donne le même nom — mais `KAFKA_CONSUMER_GROUP` n'agirait pas sur lui | **V1.1** |
| **R2-030** | `yeyamo-admin/tsconfig.tsbuildinfo` est **suivi par Git**. Une ligne de `.gitignore` le réglerait | **V1.1** |
| **R2-002** | `yeyamo-mobile-expo58/.git.worktree-casse` est **suivi par Git** | **V1.1** |
| **R2-001** | le gitlink `yeyamo-admin` n'est pas dans `.gitmodules` — dépôt séparé, le site n'est pas en jeu. `.gitignore` est corrigé ; `git rm --cached` est dans `deploy/ACTIONS_DARYL.md` | à l'étape 1 de Daryl |
| **R2-028** | le sujet Kafka `user.events` est créé et **aucun producteur ne l'émet** : seul `user-events`, avec un tiret, est réel | **V1.1** |
| **R2-029** | `yeyamo.http.analytics-base-url` (`admin-service.properties:49`) n'est lue par **aucune ligne de Java** | **V1.1** |
| **R2-031** | `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_API_BASE_URL` et `API_URL` sont obsolètes, conservées comme replis et marquées comme telles dans les deux modèles | **plus tard** |
| **R2-027** | `auth-service` rend **403** et non 401 à un visiteur anonyme sur `/api/v1/admin/platform-users`. Pour le client le résultat est le même ; changer le statut serait une modification de la configuration de sécurité | **plus tard** |
| **R2-034** | `discovery-service.properties:52` écrit `${GOOGLE_MAPS_SERVER_API_KEY}` **sans valeur par défaut** : la variable absente empêche le démarrage. Elle est obligatoire et réclamée par `check-production-env.sh`, mais la conséquence valait d'être écrite | **plus tard** |
| **R2-035** | un artisan ne peut pas constituer son catalogue d'œuvres tant que les paiements sont fermés. Conséquence directe de votre consigne ; trois lignes à retirer si vous préférez l'autoriser | **V1.1**, avec les paiements |

### À faire par Daryl, hors code

| # | Constat | Où |
|---|---|---|
| **R2-009** | `BOOKING_QR_SECRET` est **toujours vide**. Nommée dans les trois modèles, dans `required-env.txt`, et `check-production-env.sh` exige 32 caractères au moins. **Ne jamais la changer après le lancement** | `deploy/ACTIONS_DARYL.md`, étape 5 |
| **R2-017** | aucune redirection `www.yeyamo.com` → `yeyamo.com`. Deux origines donneraient deux jeux de cookies, donc une session perdue en changeant de forme d'adresse. À régler **dans le domaine Dokploy**, pas dans le code | Dokploy |

### Ce qui revient avec les paiements, en V1.1

Séparé exprès : ce bloc n'a pas de sens avant qu'un nouvel agrégateur soit choisi.

| Sujet | Ce qu'il faudra faire |
|---|---|
| le drapeau | passer `PAYMENTS_ENABLED` et `EXPO_PUBLIC_PAYMENTS_ENABLED` à `true`, **en même temps**. Les deux barrières sont indépendantes : le mobile masque, le serveur refuse |
| l'agrégateur | remplacer HR-Skills Pay. `HrSkillsPayClient`, `HrSkillsPayProperties` et `AggregatorModeGuard` sont le point d'entrée à réécrire ; `payment.commands` et `payment.events` restent les sujets Kafka |
| les annotations | relire les routes portant `@RequiresPayments` — et **relire la javadoc de l'annotation avant d'en ajouter une** : l'intercepteur s'exécute avant la sécurité de méthode, donc il ne doit jamais couvrir une route dont l'autorisation est vérifiée dans le corps |
| le montant | `PaymentsPolicy.amountDue()` de booking-service et `buyerAmountDue()` du mobile sont les deux miroirs à rouvrir ensemble |
| les billets payants | retirer le garde de `OrderService`, à la ligne du calcul du total |
| les tâches planifiées | `PaymentStatusReconciliation` et `ReconciliationScheduler` reviennent d'eux-mêmes : leur `@ConditionalOnProperty` lit le drapeau |
| la Play Console | **redéclarer « Informations financières »** dans le formulaire Sécurité des données avant la mise à jour. La V1 répond « non collecté » ; ce ne sera plus vrai |
| les captures | les captures d'écran du Play Store ne doivent montrer un écran de paiement **qu'à partir du moment où il existe** |
| R2-035, R2-036 | la publication d'offres d'œuvres et les écrans atteignables par lien profond se règlent à ce moment-là |

---

## D.3 — `deploy/ACTIONS_DARYL.md`

Sept étapes, dans l'ordre, chacune avec la commande exacte ou l'écran à ouvrir.

| # | Étape | Le point qui se paie si on l'oublie |
|---|---|---|
| 1 | les trois commits | **`git reset -- .env …` d'abord**, puis `cloud-conf-yeyamo` **avant tout** : le Config Server lit un dépôt Git, pas vos fichiers locaux. Une modification restée locale donne une pile qui démarre, se déclare saine, et applique l'ancienne configuration |
| 2 | Google Cloud | **deux empreintes SHA-1**, pas une : celle d'EAS et celle de Play App Signing. Avec la seule empreinte EAS, la carte s'affiche sur votre APK de test et reste **grise** pour les utilisateurs du Play Store |
| 3 | Firebase | `google-services.json` est dans `.gitignore` — correct, et c'est pour cela qu'il doit arriver par la variable EAS de type `file` |
| 4 | EAS | les commandes `eas env:create` sont écrites, avec `--type file` pour `GOOGLE_SERVICES_JSON` et `--type string --visibility sensitive` pour les clés. Puis `eas credentials` pour FCM V1, sur **`preview` et `production`** |
| 5 | VPS et Dokploy | renvoi vers `deploy/DEPLOIEMENT.md`, avec les **trois conditions du GO du lot A** rappelées en tête |
| 6 | les builds | si une variable native manque, `eas build` s'arrête **tôt** en la nommant. Les trois cas de recette qui ne se vérifient que là sont listés |
| 7 | Play Console | **les 14 jours ne courent qu'à partir du moment où 12 testeurs ont effectivement accepté l'invitation.** Ajouter les adresses ne suffit pas, et c'est là que le temps se perd |

L'étape 2.3 dit aussi ce qu'il **ne faut pas** faire : chercher une clé pour les
itinéraires. Il n'en faut aucune — le mobile ouvre l'application de cartes du téléphone et
le site construit un lien.

