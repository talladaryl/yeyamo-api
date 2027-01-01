# Relecture des traductions anglaises — T2c

## A. Reprise R0 et verdict

**PARTIELLEMENT IMPLÉMENTÉ.** Les écrans identifiés sont corrigés localement. La recette appareil, le découpage officiel et la couverture en production restent ouverts. Aucun feu vert de déploiement.

Au premier relevé, deux dépôts main sur T2b.1 (principal 7b469bed, mobile 5c3737a), chacun avec les mêmes 37 modifications et deux créations non suivies (FAB et son test). Aucun index préparé dans les chemins contrôlés. Pendant R0, le HEAD mobile est passé extérieurement à 62f90e5 « implementation T2c », qui reprend ces travaux. Le principal est resté sur 7b469bed. Aucun commit par cette intervention. Les rapports docs/i18n/review-T2a.md:5, review-T2b.md:5 et review-T2b1.md:5 indiquent respectivement 501, 955 et 978 clés. Le dernier HEAD mobile en contient 1 249 avant reprise.

La pièce jointe contient la mission de reprise. Aucun cahier initial distinct, rapport T0, review-T2c antérieur ou matrice officielle T3 retrouvé dans les chemins autorisés. AGENTS.md:3 renvoie au SDK Expo 56, consulté. Le GLOSSARY.md est sous src/i18n. Aucun CLAUDE.md applicable retrouvé. Les commentaires T2-C et T2-D d'anciens chantiers métier ne constituent pas un plan i18n. La clarification du périmètre a été demandée. La correction se limite aux défauts constatés dans les huit routes du commit mobile, leurs composants et les fonctions qui fournissent leurs libellés. Aucun nouveau parcours T3.

| Phase | Exigences | État réel | Preuves fichier et ligne ou commit | Tests | Travail restant |
|---|---|---|---|---|---|
| G4 | Indicateurs partenaire | IMPLÉMENTÉ MAIS NON VÉRIFIÉ | 43b935c7 et 9c5c0c7 | pas de recette G4 | déploiement annoncé, non vérifié |
| G5, G6, T4 | Lots différés | HORS PÉRIMÈTRE | consigne de reprise | aucun | attendre |
| T0 | Mesure et plan | BLOQUÉ | scripts/tools/count-fr-strings.js:32, src/i18n/GLOSSARY.md:7 | compteur relancé | obtenir découpage officiel |
| T1 | Langue, persistance, priorité, en-tête | TERMINÉ ET VÉRIFIÉ | 6d70224, af862e8, 7a398e8e, src/features/language/language.store.ts:197–243 | harnais T1 ci-dessous | recette réseau réelle distincte |
| T2a | Authentification et navigation | PARTIELLEMENT IMPLÉMENTÉ | 94ea91b, 83765fed, src/app/(tabs)/_layout.tsx:196 | garde antérieur et sélecteur | les cinq libellés ont été corrigés, recette vocale à faire |
| T2b | Explorer et culture | IMPLÉMENTÉ MAIS NON VÉRIFIÉ | 6d98f14, 7f522f3e, scripts/tests/_test_no_hardcoded_ui_strings.js:45–64 | garde, filtres | recette visuelle |
| T2b.1 | Lieux et catégories | IMPLÉMENTÉ MAIS NON VÉRIFIÉ | 5c3737a, 7b469bed, review-T2b1.md:14–33 | catégories, suggestion, FAB | SELECT et appareil |
| T2c | Fiches, offres et billetterie | PARTIELLEMENT IMPLÉMENTÉ | 62f90e5, scripts/tests/_test_no_hardcoded_ui_strings.js:294 et suivantes | voir E | périmètre, appareil et compilation globale |
| T3 | Reprise partenaire | PARTIELLEMENT IMPLÉMENTÉ | section H | harnais photos | validation ultérieure |

## B. Changements sensibles

Zéro dépendance, migration, modification starter, docker-compose.production.yml, serveur, passerelle, contrat HTTP ou protection de paiement. Aucune lecture de fichier d’environnement. Aucun build, commande serveur, déploiement, staging ou push. Le contrôle Git exclut les chemins interdits, y compris l’administration. Aucune autre modification étrangère identifiée dans les chemins contrôlés.

## C. Corrections et architecture

- Langue unique Zustand, src/features/language/language.store.ts:155–254. Persistance du choix et de son origine, préférence de connexion prioritaire puis mise en attente de la synchronisation en cas d’échec. Le logout conserve la langue. src/features/language/useT.ts:20–42 expose le même crochet avec des clés dérivées du JSON français pour les composants migrés. La signature historique reste disponible hors périmètre. Résolution, interpolations et pluriels dans translate.ts:46–70. Aucun nouveau moteur. Le client renseigne Accept-Language dans src/services/api/client.ts:308–309. Les erreurs normalisées restent dépendantes du catalogue existant dans errors.ts:813–816,986–991. Certaines valeurs de secours globales sont françaises.
- Catégories et FAB détaillés dans review-T2b1.md. Les cartes utilisaient déjà categoryLabel. La fiche affichait le code brut, désormais traduit dans src/app/(places)/[id].tsx:135. Les six slugs hotel, restaurant, culture, loisir, commerce et nature sont connus de V9, pas de relevé de production. Le déploiement annoncé de place-service n’est pas prouvé localement. Le bouton utilisait un substitut Material et un déplacement fixe potentiellement trop court. src/app/(tabs)/explore.tsx:184–194,794–846, src/features/explore/fab-visibility.ts:65–106 et src/components/explore/MapPinPlus.tsx:1–29. Source [Lucide ISC](https://lucide.dev/icons/map-pin-plus). Le délai de repos est annulé au changement et au démontage. Les tests exécutent les décisions pures, le reste est contrôlé statiquement.
- Suggestion. src/features/places/place.categories.ts:25–28 garde ID et nom. src/app/(create)/suggest-place-step1.tsx:28–42 stocke item.name. suggest-place-review.tsx:40,99–103,158 retraduit le libellé et soumet le nom. src/features/places/places.api.ts:113,383–386 déclare category facultatif de type string et appelle apiPost dans src/services/api/client.ts:482. Côté serveur, sous place-service/src/main/java/com/yeyamo_mobile/api/place_service/, controller/PlaceSuggestionController.java:22–30 reçoit POST /api/v1/place-suggestions avec @Valid, DTO réel **dto/PlaceSuggestionRequest.java:17** avec @Size(max = 120) String category. service/PlaceSuggestionService.java:84,89 normalise le texte vide et conserve le texte fourni. Le categoryId de la ligne 175 relève de la modération. Aucune résolution par ID ou slug dans la soumission. Le contrat n’impose pas linguistiquement le français. Le nom canonique transmis par le serveur est conservé. Dette T4 pour les homonymes et renommages, qui peuvent rendre la correspondance ambiguë.
- Événements. Les trois composants appelaient t sans l’initialiser. src/app/(events)/[id].tsx:48–51,123–133,242,436–468, [id]/checkout.tsx:23–24,134–144,229 et [id]/tickets.tsx:15–26,48–53. Titres, refus, actions, stocks, partage et nombres suivent la langue. src/features/events/activity-action.ts:119–159 conserve les décisions et src/features/ticketing/ticketing-notice.ts:62–79 les états. src/components/tickets/TicketSelectionSheet.tsx:112–168 garde la devise et la gratuité. Les tests de parcours ont été adaptés pour vérifier la présence des clés, leurs valeurs et les actions.
- Offres. src/app/(offers)/index.tsx:18–30, [id].tsx:74–76,246,366 et [id]/book.tsx:45,134,277,342–353. La sélection utilise le jour de Douala, indépendant du texte affiché. Les échecs sont résolus à l'affichage. Expériences, src/app/(experiences)/[id].tsx:104–146,268,342–355, difficulté, durée, prix, avis. Lieux, src/app/(places)/[id].tsx:135–162,350–353, catégorie, horaires, activités. src/components/collections/CollectionPlaceItem.tsx:40–56, date et note.
- Composants partagés. src/components/media/YeyamoImageFilterEditor.tsx:48–58,129,156,177 conserve une clé et évite l’affichage du journal technique GL. MediaCarousel.tsx:423–436, image indisponible. src/components/places/PlacePhotosEditor.tsx:174,197,225, couverture et retrait. src/components/ui/FormSelect.tsx:79, recherche vide. La liste du garde en D couvre aussi les composants déjà traduits dont seule la signature de traduction a été resserrée.
- Dates et prix centralisés dans src/features/language/format.ts:66–115,208–235. Valeur nulle protégée avant construction de Date. Cas de référence sam. 2 janv. 2027 à 10:00 et Sat, Jan 2, 2027 at 10:00, 7 500 FCFA et 7,500 FCFA. Les compteurs et dates invalides sont vérifiés par les tests de format. Les événements historiques et futurs sont couverts par des données synthétiques.

### Contre-vérification avant T3

Le contrôle étendu des attributs et nœuds JSX a échoué avant correction. Il couvrait notamment cinq libellés d’onglets anglais et les retours français. Les onglets reprennent leurs titres traduits dans src/app/(tabs)/_layout.tsx:156–196. Les boutons, titres, résumés, champs et messages des formulaires sont résolus à l’affichage. Voir src/app/(auth)/register-partner.tsx:162–215, register.tsx:146–182, login.tsx:174–191, forgot-password.tsx:92 et verify-code.tsx:157. Les onze types professionnels utilisent leurs codes inchangés pour l’inscription. Les autres consommateurs de business-types.ts restent hors correction. Les libellés de découverte et les erreurs de liste ont aussi été corrigés dans src/app/(tabs)/explore.tsx:602,687,933,1274, fichier désormais partagé T2b et compléments T2b.1. Le garde et les dictionnaires concernent plusieurs sous-phases de T2.

Exceptions du contrôle étendu, noms propres Google dans src/components/auth/SocialButton.tsx:77, Yeyamo dans src/components/onboarding/StaticYeyamoSplashLogo.tsx:65, lieu dans src/app/(onboarding)/step1.tsx:49, nom fictif et ville dans step2.tsx:51–52. Le masque de téléphone de src/app/(auth)/register.tsx:180 reste identique dans les deux langues. Le contrôle n’établit pas l’absence de tout texte fourni par un service ou une fonction indirecte. Le compteur français ne relevait pas ces libellés. Les champs et les erreurs de validation doivent être testés en changeant de langue pendant la saisie.

## D. Couverture mesurée

Commande T0 retrouvée dans le script, sans preuve du libellé exact du rapport initial. `node scripts/tools/count-fr-strings.js` sur src/app et src/components donne **2 267 → 2 258**, exemptions 8 → 6. Sur les 31 fichiers explicités ci-dessous, **22 → 0** dont 10 dans activity-action, 7 dans ticketing-notice et 5 dans les routes événements avant correction. Mesure initiale ciblée reconstituée avec le même compteur sur les blobs 62f90e5 lus en mémoire. La première mesure élargie incluant trois écrans partenaire et excluant les deux modules métier était de 26, dont 21 côté partenaire. Les bases ne sont pas interchangeables.

```powershell
node scripts/tools/count-fr-strings.js 'src/app/(events)/[id].tsx' 'src/app/(events)/[id]/checkout.tsx' 'src/app/(events)/[id]/tickets.tsx' 'src/app/(experiences)/[id].tsx' 'src/app/(offers)/[id].tsx' 'src/app/(offers)/[id]/book.tsx' 'src/app/(offers)/index.tsx' 'src/app/(places)/[id].tsx' 'src/components/collections/CollectionPlaceItem.tsx' 'src/components/collections/VisibilityPicker.tsx' 'src/components/media/MediaCarousel.tsx' 'src/components/media/MediaImage.tsx' 'src/components/media/VideoPlayBadge.tsx' 'src/components/media/YeyamoImageFilterEditor.tsx' 'src/components/media/useYeyamoMediaPicker.ts' 'src/components/places/PlaceActions.tsx' 'src/components/places/PlaceAmenities.tsx' 'src/components/places/PlacePhotosEditor.tsx' 'src/components/reviews/CreateVerifiedReviewSheet.tsx' 'src/components/tickets/TicketSelectionSheet.tsx' 'src/components/ui/AccessibleImage.tsx' 'src/components/ui/AppErrorScreen.tsx' 'src/components/ui/CertifiedBadge.tsx' 'src/components/ui/DateTimeField.tsx' 'src/components/ui/FormSelect.tsx' 'src/components/ui/MultiSelect.tsx' 'src/components/ui/SearchSelect.tsx' 'src/components/ui/ViewStates.tsx' 'src/features/collections/types.ts' 'src/features/ticketing/ticketing-notice.ts' 'src/features/events/activity-action.ts'
```

Le garde syntaxique TypeScript ajoute au contrôle historique les nœuds JSX, propriétés, objets, alertes et branches conditionnelles en français et anglais. Les cas témoins en anglais et en français sont exécutés. Il reste heuristique pour les valeurs indirectes et les réponses serveur. Exceptions d’unités internationales dans src/app/(experiences)/[id].tsx:115,135 (h, km), devises dans src/app/(events)/[id].tsx:466,663, [id]/tickets.tsx:38, [id]/checkout.tsx:196 et src/components/tickets/TicketSelectionSheet.tsx:163 (FCFA, XAF). Les noms saisis et commentaires restent intacts, par exemple src/app/(events)/[id].tsx:354,600. Les identifiants de shaders, chemins SVG, routes, styles et codes de statut ne sont pas des textes d’interface. Aucun nouveau marqueur i18n-exempt.

1 249 → 1 348 feuilles par langue. Parité, interpolations, formes plurielles et valeurs non vides contrôlées. Douze identités justifiées individuellement dans _test_translation_dictionaries_complete.js (termes communs, Association, Traditions et URL). Les 99 nouvelles feuilles sont recensées en annexe.

## E. Exécution locale

Depuis le dépôt mobile. **32 harnais, 246 scénarios réussis, 0 échec** sur les derniers passages de chaque harnais. Les lignes ci-dessous correspondent aux processus Node réellement lancés depuis PowerShell.

| Commande | Réussis | Échecs | Exécuté |
|---|---:|---:|---|
| `node scripts/tests/_test_accept_language_header.js` | 5 | 0 | oui |
| `node scripts/tests/_test_auth_language_switch_visible.js` | 7 | 0 | oui |
| `node scripts/tests/_test_auth_screen_choice_wins_over_profile.js` | 6 | 0 | oui |
| `node scripts/tests/_test_carousel_counter.js` | 8 | 0 | oui |
| `node scripts/tests/_test_category_label_by_code.js` | 10 | 0 | oui |
| `node scripts/tests/_test_date_and_price_format_by_language.js` | 5 | 0 | oui |
| `node scripts/tests/_test_error_messages.js` | 8 | 0 | oui |
| `node scripts/tests/_test_event_carousel_scrolls.js` | 6 | 0 | oui |
| `node scripts/tests/_test_event_video_cover.js` | 11 | 0 | oui |
| `node scripts/tests/_test_explore_fab_distinct_and_hides_on_scroll.js` | 8 | 0 | oui |
| `node scripts/tests/_test_explore_filters.js` | 8 | 0 | oui |
| `node scripts/tests/_test_free_ticket_journey.js` | 8 | 0 | oui |
| `node scripts/tests/_test_glossary_respected.js` | 6 | 0 | oui |
| `node scripts/tests/_test_language_format_module.js` | 8 | 0 | oui |
| `node scripts/tests/_test_language_persists_across_logout.js` | 5 | 0 | oui |
| `node scripts/tests/_test_language_selector_on_auth_screens.js` | 6 | 0 | oui |
| `node scripts/tests/_test_media_display.js` | 7 | 0 | oui |
| `node scripts/tests/_test_media_frame.js` | 15 | 0 | oui |
| `node scripts/tests/_test_no_hardcoded_ui_strings.js` | 8 | 0 | oui |
| `node scripts/tests/_test_no_legacy_i18n_t_in_components.js` | 4 | 0 | oui |
| `node scripts/tests/_test_offers_visibility.js` | 8 | 0 | oui |
| `node scripts/tests/_test_offer_carousel_swipeable.js` | 7 | 0 | oui |
| `node scripts/tests/_test_outing_versus_event.js` | 10 | 0 | oui |
| `node scripts/tests/_test_partner_tickets_offers.js` | 7 | 0 | oui |
| `node scripts/tests/_test_place_and_event_pickers_share_options.js` | 7 | 0 | oui |
| `node scripts/tests/_test_place_cover.js` | 10 | 0 | oui |
| `node scripts/tests/_test_place_photos.js` | 8 | 0 | oui |
| `node scripts/tests/_test_place_suggestion_fields.js` | 9 | 0 | oui |
| `node scripts/tests/_test_suggest_place_location_optional.js` | 6 | 0 | oui |
| `node scripts/tests/_test_ticketing_states.js` | 8 | 0 | oui |
| `node scripts/tests/_test_translation_dictionaries_complete.js` | 7 | 0 | oui |
| `node scripts/tests/_test_register_validation_message.js` | 10 | 0 | oui |
| `node scripts/tests/_test_server_error_codes_translated.js` | — | — | non, fichier introuvable, aucun fichier supprimé |

R0, les harnais de langue, glossaire, catégories, sélecteur, suggestion, FAB, compteurs et formats étaient verts, mais le garde ne couvrait pas T2c. Échec initial de _test_no_legacy_i18n_t_in_components (1 scénario sur 4) et _test_translation_dictionaries_complete (1 sur 7). Avant le correctif FAB et suggestion, 3 vérifications FAB et 2 de catégorie en échec après renforcement. Les anciens tests free_ticket_journey, offers_visibility, offer_carousel_swipeable, outing_versus_event, place_and_event_pickers_share_options et place_photos ont signalé respectivement 7, 8, 1, 4, 3 et 2 assertions incompatibles lors du premier passage intermédiaire. Le changement de signature de decidePrimaryAction a ensuite nécessité de vérifier aussi l’argument de langue. Les scénarios de décision exécutent la fonction, les contrôles de JSX et de branchement sont statiques.

- `node scripts/tools/check-translation-hooks.js` exécuté, 1 contrôle réussi, 0 échec. Ne prouve pas la réactivité d’une application montée.
- `node node_modules/eslint/bin/eslint.js src` exécuté, 0 erreur, 1 avertissement hors lot dans src/features/partner-dashboard/partner.api.ts:74 (array-type). Le premier passage intermédiaire en signalait 4.
- `node node_modules/typescript/bin/tsc --noEmit --incremental false --pretty false` exécuté, échec global. Premier relevé après les corrections complémentaires, avant correction des écrans, 94 erreurs dont 37 + 37 + 4 appels t non déclarés. Dernier relevé, 16 diagnostics identiques au premier relevé, aucun nouveau. Les essais intermédiaires de typage global ont été remplacés par un typage limité au périmètre migré.

| Emplacement résiduel | Diagnostic |
|---|---|
| `src/app/(partner-dashboard)/campaigns.tsx(68,75)` | TS2769 |
| `src/app/(partner-dashboard)/campaigns.tsx(80,11)` | TS2322 |
| `src/app/(profile)/favorites.tsx(26,1135)` | TS2322 |
| `src/app/(profile)/place-suggestions.tsx(22,508)` | TS2322 |
| `src/app/(profile)/reservations.tsx(28,975)` | TS2322 |
| `src/app/(profile)/search.tsx(32,259)` | TS2322 |
| `src/app/(tabs)/chats.tsx(100,17)` | TS2322 |
| `src/app/_layout.tsx(631,14)` | TS2322 |
| `src/components/auth/CodeInput.tsx(36,39)` | TS2339 |
| `src/components/auth/CodeInput.tsx(43,37)` | TS2339 |
| `src/components/auth/CodeInput.tsx(54,15)` | TS2322 |
| `src/components/feed/FeedList.tsx(4,8)` | TS2305 |
| `src/components/feed/FeedList.tsx(61,7)` | TS2322 |
| `src/components/feed/VerticalFeedList.tsx(5,35)` | TS2305 |
| `src/components/feed/VerticalFeedList.tsx(755,11)` | TS2322 |
| `src/features/culture/components/CatalogListScreen.tsx(35,1119)` | TS2322 |

Aucun test Java, appareil, réseau réel, serveur ou build. Le test error_messages ne remplace pas la couverture exhaustive des codes manquante.

## F. Profils et STRIDE

Les références auth sont celles de la mission. Aucun compte interrogé. Vérification automatique transversale des langues, décisions de billetterie et choix de connexion sur données synthétiques. Lecture de src/app/_layout.tsx:512–554,616–617, src/app/(tabs)/_layout.tsx:172, src/features/partner-dashboard/useCreationAccess.ts:34–82 et src/app/(create)/_layout.tsx:79–81. Aucun de ces tests ne démontre les autorisations serveur d’un compte particulier.

| Profil | Attendu FR / EN | Accès conservé par lecture, recette réelle à faire |
|---|---|---|
| Partenaire auth 5 | Explorer / Explore, Offre / Offer | Onglet création vers partner/choice. Vérifier le statut partenaire et les restrictions en attente, rejet, suspension et profil incomplet. |
| Explorateur auth 4 | Suggérer un lieu / Suggest a place, Billet / Ticket | Parcours create/choice, menu de suggestion, réservation selon état. Aucun rôle partenaire accordé. La traduction intégrale du formulaire reste hors correction catégorie. |
| Bloqueur auth 55 | Groupe indisponible / Group unavailable | Conserver les restrictions de blocage et de visibilité dans les deux sens. Aucun droit déduit de ce nom de profil. Tester les refus 403 et contenus privés avec des comptes de recette. |
| Sans profil auth 1 | Connexion / Sign in, profil indisponible / profile unavailable | Vérifier les gardes session et profil avant accès. Le contrôle partenaire seul ne bloque pas un non-partenaire. Tester séparément absence de session et profil manquant. |

| Risque | Constat et limite |
|---|---|
| S | Authentication.getName() reste la source de l’auteur, jamais Accept-Language. |
| T | src/features/language/language.mapping.ts:10–38 borne fr/en et mappe FRENCH/ENGLISH, seules constantes de user-service/src/main/java/com/yeyamo_mobile/api/user_service/domain/model/Language.java:3–6. ID de créneau et nom serveur indépendants du libellé. |
| R | Aucune modification des traces d’audit ou identifiants métier et aucune nouvelle journalisation. |
| I | Aucun secret ou renseignement personnel ajouté aux traces. L’éditeur ne montre plus les diagnostics GL bruts. Les réponses distantes ne sont pas auditées. |
| D | Translation native, seuil et timer unique nettoyé. Vérifier le coût réel sous inertie. |
| E | Aucune modification des gardes, de @RequiresPayments, du réglage PAYMENTS_ENABLED=false ou des routes /internal/**. Contrôle par diff, sans test de passerelle distante. |

## G. Anomalies et limites

- Critique corrigée. Les appels t non définis pouvaient interrompre le rendu des trois routes événements.
- Majeures corrigées. Textes figés et choix du jour sensible au changement de langue. Les six tests liés aux anciens littéraux sont mis à jour sans retirer leurs contrôles fonctionnels.
- Majeures ouvertes. Périmètre officiel non confirmé, 16 erreurs TypeScript préexistantes, absence de validation sur téléphone et de vérification des parcours serveur réels. Les messages d’erreur serveur ne sont pas garantis bilingues en totalité. Une chaîne indirecte provenant d’un composant hors inventaire peut échapper au garde.
- Mineures ou reportées. Couverture des slugs de production, dette du champ texte de suggestion, titres de création dans src/app/(create)/_layout.tsx:43–46. La suggestion reste traduite uniquement pour la catégorie. Aucun traitement de T4.

## H. Matrice de reprise T3

Attribution provisoire par dépendances et diff 5c3737a..62f90e5. Aucune phase T3 explicitement nommée dans ces diffs. Les trois écrans partenaire sont déjà dans le HEAD mobile. Le dépôt principal présente encore leurs modifications. Aucun de ces écrans n’a été modifié pendant cette intervention.

| Fonctionnalité T3 probable | Fichiers sous src/app/(partner) | Déjà réalisé | Reste à faire | Tests |
|---|---|---|---|---|
| Ajout de photos | add-place-photos.tsx:27,38 | Partiel, useT et PLACE_COVER_REQUIRED_KEY | Navigation, titre, progression, contrôle appareil | place_photos, place_and_event_pickers_share_options |
| Publication | add-place-step4.tsx:26,76 | Partiel, alerte de couverture et photo | Validation, erreurs, confirmation, informations récapitulatives | place_photos, recette partenaire à faire |
| Édition | edit-place-photos.tsx:35,83 | Partiel, clé de couverture | Boutons, alertes de succès, chargement et erreurs | place_photos, recette partenaire à faire |

Intersection exacte connue avec T2c dans src/components/places/PlacePhotosEditor.tsx:19,174,197,225,278 et les deux dictionnaires (places.addCoverPhoto, places.photoNotAdded). Les composants média et formulaires sont réutilisables par T3, sans preuve d’un lot indépendant. src/features/collections/types.ts:57 est explicitement annoté T2c. Conserver les clés et le contrat d’export avant toute reprise. Ne pas indexer isolément le changement de nom de constante côté principal sans vérifier les trois importateurs. La série complète doit être revue ensemble. Aucune extension au parcours partenaire.

## I. Recette manuelle non exécutée

Pour chaque profil de recette, en FR puis EN, thème clair et sombre, petit écran, grande police et lecteur d’écran.

- [ ] Choisir la langue avant connexion, connecter un profil de langue différente, basculer dans les réglages, se déconnecter et relancer. Vérifier priorité et persistance.
- [ ] Explorer, contrôler les deux boutons, le menu et ses deux routes selon disponibilité. Tester le haut, le rebond, les gestes de moins de 24 points, la descente lente, l’inertie, le retour et la pause doigt posé. Toucher « Voir tout » sous le bouton masqué. Vérifier la zone sûre et le focus après retour.
- [ ] Vérifier les six catégories, une catégorie inconnue avec nom serveur, les cartes, la fiche et la collection. Sélectionner Loisir, passer à Leisure, revenir au résumé puis contrôler le nom métier sur une requête simulée sans envoi réel.
- [ ] Tester lieu, photos, galerie vidéo, filtres, avis, sélection vide, formulaire, dates invalides et activités. Vérifier le changement immédiat sans perdre la saisie.
- [ ] Tester offres liste, détail, date et réservation en conservant jour, créneau et quantité. Vérifier les confirmations longues, erreurs et libellés de devise.
- [ ] Tester événement, sortie privée, groupe inaccessible, billets épuisés, vente fermée, quantité, panier gratuit et annulation. Garder les paiements désactivés. Vérifier partage et calendrier près de minuit à Douala.
- [ ] Tester les deux variantes de fiche expérience, difficulté, notes, prix, galerie et messages d’erreur. Vérifier les retours à la ligne et l’absence de troncature des actions.

## J. Services

Aucun service backend à reconstruire. Livraison mobile ultérieure après validation. Aucun déploiement exécuté.

## K. Git

Commandes documentaires PowerShell, jamais exécutées. Les chemins commençant par :(literal) empêchent Git de traiter les crochets de [id] comme une classe de caractères. Les deux dépôts partagent les mêmes fichiers physiques et des index indépendants. Le groupe de revue interactive inclut les intersections possibles et les clés communes. Ne valider que les blocs autorisés. Les changements T2b.1 de dictionnaire et le typage T2c se croisent. Les groupes ne sont pas des commits autonomes.

### Dépôt mobile

`E:\Daryl\yeyamo-api\yeyamo-mobile-expo58` — main, HEAD `62f90e5cce71bfa7770108f3fca56015061eadd4`. 68 chemins visibles (66 modifiés, 2 nouveaux), 0 indexé, git diff --check réussi. Les 3 fichiers partenaire sont déjà dans le HEAD mobile.

**Compléments T2a et T2b (15)**

```powershell
git add -- 'src/app/(auth)/account-type.tsx'
git add -- 'src/app/(auth)/forgot-password.tsx'
git add -- 'src/app/(auth)/login.tsx'
git add -- 'src/app/(auth)/register-partner.tsx'
git add -- 'src/app/(auth)/register.tsx'
git add -- 'src/app/(auth)/verify-code.tsx'
git add -- 'src/app/(explore)/adventure-plan.tsx'
git add -- 'src/app/(explore)/culture.tsx'
git add -- 'src/app/(explore)/map.tsx'
git add -- 'src/app/(explore)/preferences.tsx'
git add -- 'src/app/(explore)/traditions.tsx'
git add -- 'src/app/(onboarding)/splash.tsx'
git add -- 'src/app/(onboarding)/step2.tsx'
git add -- 'src/app/(tabs)/_layout.tsx'
git add -- 'src/components/onboarding/OnboardingLayout.tsx'
```

**T2c seul dans ce diff (40)**

```powershell
git add -- 'scripts/tests/_test_free_ticket_journey.js'
git add -- 'scripts/tests/_test_language_format_module.js'
git add -- 'scripts/tests/_test_no_hardcoded_ui_strings.js'
git add -- 'scripts/tests/_test_offer_carousel_swipeable.js'
git add -- 'scripts/tests/_test_offers_visibility.js'
git add -- 'scripts/tests/_test_outing_versus_event.js'
git add -- 'scripts/tests/_test_ticketing_states.js'
git add -- 'scripts/tests/_test_translation_dictionaries_complete.js'
git add -- ':(literal)src/app/(events)/[id].tsx'
git add -- ':(literal)src/app/(events)/[id]/checkout.tsx'
git add -- ':(literal)src/app/(events)/[id]/tickets.tsx'
git add -- ':(literal)src/app/(experiences)/[id].tsx'
git add -- ':(literal)src/app/(offers)/[id].tsx'
git add -- ':(literal)src/app/(offers)/[id]/book.tsx'
git add -- 'src/app/(offers)/index.tsx'
git add -- ':(literal)src/app/(places)/[id].tsx'
git add -- 'src/components/collections/CollectionPlaceItem.tsx'
git add -- 'src/components/collections/VisibilityPicker.tsx'
git add -- 'src/components/media/MediaCarousel.tsx'
git add -- 'src/components/media/MediaImage.tsx'
git add -- 'src/components/media/VideoPlayBadge.tsx'
git add -- 'src/components/media/YeyamoImageFilterEditor.tsx'
git add -- 'src/components/media/useYeyamoMediaPicker.ts'
git add -- 'src/components/places/PlaceActions.tsx'
git add -- 'src/components/places/PlaceAmenities.tsx'
git add -- 'src/components/reviews/CreateVerifiedReviewSheet.tsx'
git add -- 'src/components/tickets/TicketSelectionSheet.tsx'
git add -- 'src/components/ui/AccessibleImage.tsx'
git add -- 'src/components/ui/AppErrorScreen.tsx'
git add -- 'src/components/ui/CertifiedBadge.tsx'
git add -- 'src/components/ui/DateTimeField.tsx'
git add -- 'src/components/ui/FormSelect.tsx'
git add -- 'src/components/ui/MultiSelect.tsx'
git add -- 'src/components/ui/SearchSelect.tsx'
git add -- 'src/components/ui/ViewStates.tsx'
git add -- 'src/features/events/activity-action.ts'
git add -- 'src/features/language/format.ts'
git add -- 'src/features/language/useT.ts'
git add -- 'src/features/ticketing/ticketing-notice.ts'
git add -- 'docs/i18n/review-T2c.md'
```

**Compléments T2b.1 (8)**

```powershell
git add -- 'docs/i18n/review-T2b1.md'
git add -- 'scripts/tests/_test_category_label_by_code.js'
git add -- 'scripts/tests/_test_explore_fab_distinct_and_hides_on_scroll.js'
git add -- 'src/app/(create)/suggest-place-review.tsx'
git add -- 'src/app/(create)/suggest-place-step1.tsx'
git add -- 'src/app/(tabs)/explore.tsx'
git add -- 'src/features/explore/fab-visibility.ts'
git add -- 'src/components/explore/MapPinPlus.tsx'
```

**Fichiers partagés ou mixtes à revoir bloc par bloc (5)**

```powershell
git add -p -- 'scripts/tests/_test_place_and_event_pickers_share_options.js'
git add -p -- 'scripts/tests/_test_place_photos.js'
git add -p -- 'src/components/places/PlacePhotosEditor.tsx'
git add -p -- 'src/i18n/locales/en.json'
git add -p -- 'src/i18n/locales/fr.json'
```

### Dépôt principal

`E:\Daryl\yeyamo-api` — main, HEAD `7b469bed9234638fc51019981043320067a84802`. 72 chemins visibles (68 modifiés, 4 nouveaux), 0 indexé, git diff --check réussi. Les 3 fichiers partenaire sont exclus des commandes.

**Compléments T2a et T2b (15)**

```powershell
git add -- 'yeyamo-mobile-expo58/src/app/(auth)/account-type.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(auth)/forgot-password.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(auth)/login.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(auth)/register-partner.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(auth)/register.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(auth)/verify-code.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(explore)/adventure-plan.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(explore)/culture.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(explore)/map.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(explore)/preferences.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(explore)/traditions.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(onboarding)/splash.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(onboarding)/step2.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(tabs)/_layout.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/onboarding/OnboardingLayout.tsx'
```

**T2c seul dans ce diff (41)**

```powershell
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_free_ticket_journey.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_language_format_module.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_no_hardcoded_ui_strings.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_offer_carousel_swipeable.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_offers_visibility.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_outing_versus_event.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_ticketing_states.js'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_translation_dictionaries_complete.js'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(events)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(events)/[id]/checkout.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(events)/[id]/tickets.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(experiences)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(offers)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(offers)/[id]/book.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(offers)/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(places)/[id].tsx'
git add -- 'yeyamo-mobile-expo58/src/components/collections/CollectionPlaceItem.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/collections/VisibilityPicker.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/media/MediaCarousel.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/media/MediaImage.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/media/VideoPlayBadge.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/media/YeyamoImageFilterEditor.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/media/useYeyamoMediaPicker.ts'
git add -- 'yeyamo-mobile-expo58/src/components/places/PlaceActions.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/places/PlaceAmenities.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/reviews/CreateVerifiedReviewSheet.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/tickets/TicketSelectionSheet.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/AccessibleImage.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/AppErrorScreen.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/CertifiedBadge.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/DateTimeField.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/FormSelect.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/MultiSelect.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/SearchSelect.tsx'
git add -- 'yeyamo-mobile-expo58/src/components/ui/ViewStates.tsx'
git add -- 'yeyamo-mobile-expo58/src/features/collections/types.ts'
git add -- 'yeyamo-mobile-expo58/src/features/events/activity-action.ts'
git add -- 'yeyamo-mobile-expo58/src/features/language/format.ts'
git add -- 'yeyamo-mobile-expo58/src/features/language/useT.ts'
git add -- 'yeyamo-mobile-expo58/src/features/ticketing/ticketing-notice.ts'
git add -- 'yeyamo-mobile-expo58/docs/i18n/review-T2c.md'
```

**Compléments T2b.1 (8)**

```powershell
git add -- 'yeyamo-mobile-expo58/docs/i18n/review-T2b1.md'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_category_label_by_code.js'
git add -- 'yeyamo-mobile-expo58/src/app/(create)/suggest-place-review.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(create)/suggest-place-step1.tsx'
git add -- 'yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx'
git add -- 'yeyamo-mobile-expo58/scripts/tests/_test_explore_fab_distinct_and_hides_on_scroll.js'
git add -- 'yeyamo-mobile-expo58/src/components/explore/MapPinPlus.tsx'
git add -- 'yeyamo-mobile-expo58/src/features/explore/fab-visibility.ts'
```

**Fichiers partagés ou mixtes à revoir bloc par bloc (5)**

```powershell
git add -p -- 'yeyamo-mobile-expo58/scripts/tests/_test_place_and_event_pickers_share_options.js'
git add -p -- 'yeyamo-mobile-expo58/scripts/tests/_test_place_photos.js'
git add -p -- 'yeyamo-mobile-expo58/src/components/places/PlacePhotosEditor.tsx'
git add -p -- 'yeyamo-mobile-expo58/src/i18n/locales/en.json'
git add -p -- 'yeyamo-mobile-expo58/src/i18n/locales/fr.json'
```

**T3 probable à laisser hors index (3)**

- `yeyamo-mobile-expo58/src/app/(partner)/add-place-photos.tsx`
- `yeyamo-mobile-expo58/src/app/(partner)/add-place-step4.tsx`
- `yeyamo-mobile-expo58/src/app/(partner)/edit-place-photos.tsx`

Rappel de sécurité du cahier des charges pour le dépôt principal uniquement. Commande non exécutée.

```bash
git reset -- .env yeyamo-mobile-expo58/.env yeyamo-admin/.env
```

## Annexe. Nouvelles clés depuis 62f90e5

| Clé | Français | English |
|---|---|---|
| collections.savedOn | Enregistré le {date} | Saved on {date} |
| common.unavailable | Indisponible | Unavailable |
| common.free | Gratuit | Free |
| common.addFavorite | Ajouter aux favoris | Add to favorites |
| common.continue | Continuer | Continue |
| events.notFound | Sortie introuvable | Outing not found |
| events.unavailable | Sortie indisponible | Outing unavailable |
| events.location | Lieu de la sortie | Outing location |
| events.pending | Sortie en attente | Outing pending approval |
| events.awaitingApproval | Cette sortie doit d’abord être publiée par la modération avant de pouvoir accepter des participants. | A moderator must publish this outing before anyone can join. |
| events.joinFailed | Participation impossible | Unable to join |
| events.groupError | Groupe indisponible | Group unavailable |
| events.mustJoin | Votre participation doit être confirmée avant l’accès au groupe. | Your participation must be confirmed before you can access the group. |
| events.groupWait | Le groupe de cette sortie est encore en cours de préparation. Réessayez dans un instant. | The group for this outing is still being set up. Try again shortly. |
| events.calendarFailed | Calendrier indisponible | Calendar unavailable |
| events.calendarBody | L'événement ne peut pas être ouvert dans le calendrier. | This event can’t be opened in your calendar. |
| events.shareOuting | Partager la sortie | Share outing |
| events.organizedBy | Organisé par {name} | Organized by {name} |
| events.route | Voir le trajet vers cette sortie | Get directions to this outing |
| events.confirmed.one | {{count}} inscription confirmée | {{count}} confirmed registration |
| events.confirmed.other | {{count}} inscriptions confirmées | {{count}} confirmed registrations |
| events.leave | Se désinscrire | Leave outing |
| events.joinOuting | Rejoindre la sortie | Join outing |
| events.viewEvent | Voir l'événement | View event |
| experiences.easy | Facile | Easy |
| experiences.moderate | Modérée | Moderate |
| experiences.hard | Difficile | Hard |
| experiences.group | Groupe | Group |
| offers.unavailable | Offre indisponible | Offer unavailable |
| offers.listUnavailable | Offres indisponibles | Offers unavailable |
| offers.confirmationDelayed | Confirmation trop longue | Confirmation delayed |
| offers.offer | Offre | Offer |
| offers.table | Table | Table booking |
| offers.covers | Couverts | Guests |
| offers.people | Personnes | People |
| offers.deposit | Acompte | Deposit |
| offers.availableCovers.one | {{count}} couvert | {{count}} seat |
| offers.availableCovers.other | {{count}} couverts | {{count}} seats |
| places.categoryMissing | Non précisée | Not specified |
| places.loadingCategories | Chargement des catégories… | Loading categories… |
| places.chooseCategory | Choisir une catégorie | Choose a category |
| places.unavailable | Lieu indisponible | Place unavailable |
| places.openHours | Ouvert • {hours} | Open • {hours} |
| places.available.one | {{count}} place disponible | {{count}} spot available |
| places.available.other | {{count}} places disponibles | {{count}} spots available |
| tickets.remaining.one | {{count}} place restante | {{count}} spot left |
| tickets.remaining.other | {{count}} places restantes | {{count}} spots left |
| tickets.soldOut | Épuisé | Sold out |
| tickets.types | Types | Ticket types |
| tickets.placesLeft | Places restantes | Spots left |
| tickets.received.one | Billet obtenu | Ticket received |
| tickets.received.other | Billets obtenus | Tickets received |
| tickets.stockUnavailable | Stock indisponible | No tickets left |
| tickets.orderFailed | Commande impossible | Unable to place order |
| tickets.unavailable | Billet indisponible | Ticket unavailable |
| tickets.checkStopped | Vérification interrompue | Verification interrupted |
| tickets.checkBody | Le statut du paiement n’a pas pu être vérifié. Réessayez dans un instant. | We couldn’t verify your payment status. Try again shortly. |
| tickets.viewAll | Voir mes billets | View my tickets |
| tickets.booked | {quantity} billets réservés | {quantity} tickets booked |
| tickets.classic | Classique | Classic |
| tickets.soldOutBody | Tous les billets de cet événement ont trouvé preneur. | All tickets for this event have been sold. |
| tickets.salesClosed | Ventes terminées | Ticket sales closed |
| tickets.salesClosedBody | La vente des billets est close pour cet événement. | Ticket sales for this event have ended. |
| tickets.notOpen | Ventes pas encore ouvertes | Tickets not yet on sale |
| tickets.notOpenBody | La vente commencera prochainement. Revenez un peu plus tard. | Tickets will go on sale soon. Check back later. |
| tickets.none | Aucun billet proposé | No tickets available |
| tickets.noneBody | L'organisateur n'a pas mis de billet en vente pour cet événement. | The organizer hasn’t listed any tickets for this event. |
| tickets.loading | Chargement des billets… | Loading tickets… |
| tickets.salesUnavailable | Billetterie indisponible | Ticketing unavailable |
| tickets.noAvailable | Aucun billet disponible | No tickets available |
| ui.noMatch | Aucun résultat pour « {search} ». | No results for “{search}”. |
| auth.partnerScreen.structure | Structure | Organization |
| auth.partnerScreen.finalStep | Finalisation | Final steps |
| auth.partnerScreen.tradeName | Nom commercial (facultatif) | Trading name (optional) |
| auth.partnerScreen.publicName | Nom visible | Public name |
| auth.partnerScreen.countryCode | Code pays | Country code |
| auth.partnerScreen.manager | Responsable | Contact person |
| auth.optionalCity | Ville (facultatif) | City (optional) |
| onboarding.startTour | Commencer la présentation | Start the tour |
| onboarding.sampleTime | {city} · il y a 2 h | {city} · 2 hours ago |
| explore.placesUnavailable | Lieux indisponibles | Places unavailable |
| explore.traditions | Traditions | Traditions |
| explore.visitRegion | Explorez {region} | Explore {region} |
| auth.businessTypes.INDIVIDUAL | Particulier | Individual |
| auth.businessTypes.ARTISAN | Artisan | Craftsperson |
| auth.businessTypes.ARTIST | Artiste | Artist |
| auth.businessTypes.CULTURAL_EXPERT | Guide ou expert culturel | Guide or cultural expert |
| auth.businessTypes.COMPANY | Entreprise | Company |
| auth.businessTypes.BUSINESS | Commerce | Retail business |
| auth.businessTypes.TOURISM_OPERATOR | Opérateur touristique | Tour operator |
| auth.businessTypes.ASSOCIATION | Association | Association |
| auth.businessTypes.CULTURAL_ASSOCIATION | Association culturelle | Cultural association |
| auth.businessTypes.MUSEUM | Musée | Museum |
| auth.businessTypes.PUBLIC_ORGANIZATION | Organisme public | Public organization |
| auth.validation.displayName | Entre 2 et 50 caractères, au moins une lettre, et aucun « @ ». | Use 2 to 50 characters, including at least one letter and no “@”. |
| auth.validation.login | Saisissez un e-mail ou un numéro de téléphone valide. | Enter a valid email address or phone number. |
| auth.validation.loginPassword | Le mot de passe doit contenir au moins 8 caractères. | Your password must be at least 8 characters long. |
| auth.validation.code | Saisissez le code à 6 chiffres. | Enter the 6-digit code. |
| auth.validation.phone | Saisissez un numéro de téléphone valide. | Enter a valid phone number. |
