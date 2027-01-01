# T3 — Application mobile en français et en anglais

**Migration, starter, docker-compose.production.yml, dépendance nouvelle** • aucune modification. Aucun changement de passerelle, de droits ou d’activation des paiements. Aucun build, déploiement, ajout à l’index ou commit. T4 reste à faire.

## Périmètre et choix

- La traduction utilise le dictionnaire existant et le crochet réactif de `src/features/language/useT.ts`. Les clés statiques sont typées. Le français et l’anglais partagent la même structure et les mêmes paramètres. Les tableaux de libellés sont recalculés avec la langue, les filtres gardent des valeurs stables.
- Fil, publications, commentaires, stories, profil et messagerie couvrent aussi les actions, les états vides, les confirmations, les signalements et les libellés d’accessibilité. Les noms, le contenu des membres et les marques sont conservés.
- Les notifications de l’application reprennent le texte personnalisé du serveur quand il est lisible. Pour les codes techniques, le type détermine le modèle local. Le cache conserve le texte source pour permettre le changement de langue. Les messages déjà rédigés par le serveur peuvent donc rester dans leur langue d’origine jusqu’à T4.
- Création de contenu et espace partenaire couvrent les formulaires, les tableaux de bord, les offres, le staff, les billets et le contrôle. Les identifiants de catégorie et de porte restent distincts des libellés affichés. Les noms de villes et de régions sont conservés.
- Les messages de transport et les refus métier utilisent les dictionnaires. Le test local compare les codes littéraux Java aux codes mobiles et exige les deux traductions. Cette extraction statique ne prouve pas l’exhaustivité des codes construits dynamiquement.
- Le formatage des dates et des nombres passe par les fonctions de langue, avec le fuseau de Douala et la devise FCFA. L’exécution sous Hermes sur appareil reste à vérifier.

## Repères de lecture

- Dictionnaire français • `src/i18n/locales/fr.json:1002`
- Dictionnaire anglais • `src/i18n/locales/en.json:1002`
- Résolution et interpolation • `src/features/language/translate.ts:25`
- Clés typées et abonnement • `src/features/language/useT.ts:42`
- Temps relatif • `src/features/language/format.ts:335`
- Choix du message de transport ou métier • `src/services/api/errors.ts:107`
- Codes reconnus • `src/services/api/server-error-codes.ts:477`
- Notifications techniques • `src/features/notifications/notification-text.ts:73`
- Relecture dans la langue courante • `src/features/notifications/useNotifications.ts:17`
- Fil et actions • `src/components/feed/VerticalFeedList.tsx:80`
- Commentaires • `src/components/comments/CommentItem.tsx:27`
- Signalement • `src/components/feed/FeedReportSheet.tsx:19`
- Stories • `src/app/(story)/[id].tsx:372`
- Profil • `src/app/(profile)/menu.tsx:49`
- Messagerie • `src/app/(chat)/[id].tsx:52`
- Publication • `src/app/(create)/publication.tsx:55`
- Œuvres • `src/app/(create)/artwork/basic-information.tsx:31`
- Catégories • `src/app/(partner)/add-place-step1.tsx:74`
- Récapitulatif • `src/app/(partner)/add-place-step4.tsx:141`
- Filtres du tableau de bord • `src/components/partner-dashboard/PartnerPage.tsx:44`
- Événements • `src/app/(partner-dashboard)/events/index.tsx:16`
- Offres • `src/app/(partner-dashboard)/offers/index.tsx:16`
- Personnel • `src/app/(partner-dashboard)/event/[id]/staff.tsx:20`
- Billets • `src/app/(profile)/tickets.tsx:23`
- Scan • `src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx:201`
- Accessibilité vidéo • `src/components/media/VideoProgressBar.tsx:190`
- Garde global • `scripts/tests/_test_no_hardcoded_ui_strings.js:413`
- Contrat des erreurs • `scripts/tests/_test_server_error_codes_translated.js:42`

## Vérifications locales

Les quatre compétences demandées ne sont pas disponibles dans cet environnement. Le travail s’appuie sur les instructions fournies et les contrôles locaux du projet.

Les dictionnaires passent de 1 348 à 4 146 entrées chacun. Le test des erreurs a d’abord relevé 40 codes manquants, 497 traductions absentes par langue dans les dictionnaires et un échec de relecture hors ligne. Les 497 codes sont maintenant vérifiés en français et en anglais. Le garde étendu a commencé avec deux vérifications en échec. Les tests métier ont été adaptés pour lire les libellés du dictionnaire quand ils sont appelés par les écrans. Les règles de parité, de paramètres et de glossaire sont conservées.

Le compteur mesurait 2 258 occurrences à la reprise de T3. Les exceptions concernent notamment les noms géographiques, les identifiants techniques et un diagnostic réservé au développement. Ce résultat statique ne valide ni les contenus distants ni le rendu sur appareil.

```text
node scripts/tools/count-fr-strings.js
0 TOTAL
11 lignes exemptees (i18n-exempt)
node scripts/tools/check-translation-hooks.js
OK : chaque composant declare ce qu il emploie
```

Dernière sortie par harnais exécuté, après dédoublonnage des relances (40 scripts, 307 scénarios réussis)

```text
node scripts/tests/_test_accept_language_header.js    Bilan : 5 scenarios, 0 echec.
node scripts/tests/_test_artwork_creation.js    Bilan : 6 scenarios, 0 echec.
node scripts/tests/_test_auth_language_switch_visible.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_auth_screen_choice_wins_over_profile.js    Bilan : 6 scenarios, 0 echec.
node scripts/tests/_test_block_consistency.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_carousel_counter.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_category_label_by_code.js    Bilan : 10 scenarios, 0 echec.
node scripts/tests/_test_date_and_price_format_by_language.js    Bilan : 5 scenarios, 0 echec.
node scripts/tests/_test_error_messages.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_event_carousel_scrolls.js    Bilan : 6 scenarios, 0 echec.
node scripts/tests/_test_event_creation_blockers.js    Bilan : 11 scenarios, 0 echec.
node scripts/tests/_test_event_video_cover.js    Bilan : 11 scenarios, 0 echec.
node scripts/tests/_test_event_video_rejected_before_upload.js    Bilan : 9 scenarios, 0 echec.
node scripts/tests/_test_explore_fab_distinct_and_hides_on_scroll.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_explore_filters.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_free_ticket_journey.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_glossary_respected.js    Bilan : 6 scenarios, 0 echec.
node scripts/tests/_test_language_format_module.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_language_persists_across_logout.js    Bilan : 5 scenarios, 0 echec.
node scripts/tests/_test_language_selector_on_auth_screens.js    Bilan : 6 scenarios, 0 echec.
node scripts/tests/_test_media_display.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_media_frame.js    Bilan : 15 scenarios, 0 echec.
node scripts/tests/_test_no_hardcoded_ui_strings.js    Bilan : 9 scenarios, 0 echec.
node scripts/tests/_test_no_legacy_i18n_t_in_components.js    Bilan : 4 scenarios, 0 echec.
node scripts/tests/_test_notification_no_raw_codes.js    Bilan : 10 scenarios, 0 echec.
node scripts/tests/_test_offer_carousel_swipeable.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_offers_visibility.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_outing_versus_event.js    Bilan : 10 scenarios, 0 echec.
node scripts/tests/_test_partner_identity.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_partner_tickets_offers.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_place_and_event_pickers_share_options.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_place_cover.js    Bilan : 10 scenarios, 0 echec.
node scripts/tests/_test_place_creation_recovery.js    Bilan : 7 scenarios, 0 echec.
node scripts/tests/_test_place_photos.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_place_suggestion_fields.js    Bilan : 9 scenarios, 0 echec.
node scripts/tests/_test_register_validation_message.js    Bilan : 10 scenarios, 0 echec.
node scripts/tests/_test_server_error_codes_translated.js    Bilan : 3 scenarios, 0 echec.
node scripts/tests/_test_suggest_place_location_optional.js    Bilan : 6 scenarios, 0 echec.
node scripts/tests/_test_ticketing_states.js    Bilan : 8 scenarios, 0 echec.
node scripts/tests/_test_translation_dictionaries_complete.js    Bilan : 7 scenarios, 0 echec.
```

Le contrôle TypeScript reste en échec avec les 16 erreurs déjà relevées avant T3. ESLint ne signale aucune erreur et conserve un avertissement préexistant. Les diagnostics sont comparés au bilan T2c. ESLint est exécuté directement avec Node.

```text
node node_modules/typescript/bin/tsc --noEmit --incremental false --pretty false
src/app/(partner-dashboard)/campaigns.tsx(71,75) error TS2769
src/app/(partner-dashboard)/campaigns.tsx(83,11) error TS2322
src/app/(profile)/favorites.tsx(30,1174) error TS2322
src/app/(profile)/place-suggestions.tsx(26,519) error TS2322
src/app/(profile)/reservations.tsx(30,1031) error TS2322
src/app/(profile)/search.tsx(34,259) error TS2322
src/app/(tabs)/chats.tsx(102,17) error TS2322
src/app/_layout.tsx(632,14) error TS2322
src/components/auth/CodeInput.tsx(36,39) error TS2339
src/components/auth/CodeInput.tsx(43,37) error TS2339
src/components/auth/CodeInput.tsx(54,15) error TS2322
src/components/feed/FeedList.tsx(4,8) error TS2305
src/components/feed/FeedList.tsx(61,7) error TS2322
src/components/feed/VerticalFeedList.tsx(6,35) error TS2305
src/components/feed/VerticalFeedList.tsx(757,11) error TS2322
src/features/culture/components/CatalogListScreen.tsx(35,1119) error TS2322

node node_modules/eslint/bin/eslint.js src
src\features\partner-dashboard\partner.api.ts
  74:14  warning  Array type using 'Array<T>' is forbidden. Use 'T[]' instead  @typescript-eslint/array-type

✖ 1 problem (0 errors, 1 warning)
  0 errors and 1 warning potentially fixable with the `--fix` option.
```

## Quatre profils

Comportements attendus d’après le code. Aucun compte réel n’a été utilisé et aucune session sur appareil n’a été simulée.

| Profil | Français | English |
| --- | --- | --- |
| Partenaire, auth 5 | Menu partenaire, offres, billets, staff et résultat du contrôle en français selon les habilitations | Partner dashboard, offers, tickets, staff and check-in results in English |
| Explorateur, auth 4 | Fil, commentaires, favoris, réservations et billets en français | Feed, comments, favorites, bookings and tickets in English |
| Bloqueur, auth 55 | Actions de déblocage et de signalement, conversation indisponible selon les règles existantes | Unblock and report actions, unavailable conversation when restricted |
| Sans profil, auth 1 | Connexion et erreurs dans la langue locale, sans accès partenaire supplémentaire | Sign-in and errors in the local language, no additional partner access |

## STRIDE

- **S** • La langue ne sert jamais de preuve d’identité. Accept-Language ne donne aucun droit.
- **T** • Les deux valeurs de langue restent fr et en. Vérifier le rejet serveur des autres valeurs en T4.
- **R** • Aucun nouveau journal associant un identifiant à Accept-Language.
- **I** • Les erreurs inconnues reçoivent un message générique. Les restrictions de blocage restent applicables.
- **D** • La résolution du texte et des notifications utilise les ressources locales, sans nouvelle requête de traduction.
- **E** • Le choix de langue ne modifie aucun rôle ni aucune permission de publication, paiement ou contrôle.

## Vérification sur appareil

Dans les deux langues, basculer aussi sans quitter l’écran et vérifier les lectures TalkBack ou VoiceOver.

1. Connexion, session expirée, mode hors ligne et erreur inconnue.
2. Fil, commentaire, story, publication, signalement et profil public indisponible.
3. Conversation individuelle et groupe, blocage et déblocage, notification et compteur de non-lus.
4. Création d’œuvre, suggestion de lieu, envoi interrompu, validation et reprise du formulaire.
5. Tableau partenaire, catégories, filtres, campagnes, événements, offres et créneaux. Vérifier la conservation des sélections.
6. Billet actif et passé, QR, personnel, entrée principale et VIP, second scan et accès refusé.
7. Date à proximité de minuit à Douala, prix FCFA et pluriels à 0, 1 et 2. Contrôler les coupures sur petit écran.

Aucun module Maven touché, aucun service à reconstruire en T3. Les contrôles serveur et après déploiement relèvent de T4.

## Inventaires Git

Commandes proposées, aucune exécutée. Les deux dépôts suivent les fichiers mobiles.

### yeyamo-mobile-expo58 · 264 fichiers selon git status

```powershell
git add -- ':(literal)scripts/tests/_i18n_phrase.js'
git add -- ':(literal)scripts/tests/_test_artwork_creation.js'
git add -- ':(literal)scripts/tests/_test_block_consistency.js'
git add -- ':(literal)scripts/tests/_test_event_creation_blockers.js'
git add -- ':(literal)scripts/tests/_test_event_video_rejected_before_upload.js'
git add -- ':(literal)scripts/tests/_test_free_ticket_journey.js'
git add -- ':(literal)scripts/tests/_test_no_hardcoded_ui_strings.js'
git add -- ':(literal)scripts/tests/_test_notification_no_raw_codes.js'
git add -- ':(literal)scripts/tests/_test_outing_versus_event.js'
git add -- ':(literal)scripts/tests/_test_partner_identity.js'
git add -- ':(literal)scripts/tests/_test_partner_tickets_offers.js'
git add -- ':(literal)scripts/tests/_test_place_creation_recovery.js'
git add -- ':(literal)scripts/tests/_test_place_photos.js'
git add -- ':(literal)scripts/tests/_test_place_suggestion_fields.js'
git add -- ':(literal)scripts/tests/_test_register_validation_message.js'
git add -- ':(literal)scripts/tests/_test_suggest_place_location_optional.js'
git add -- ':(literal)scripts/tests/_test_translation_dictionaries_complete.js'
git add -- ':(literal)src/app/(bookings)/activity/[id].tsx'
git add -- ':(literal)src/app/(bookings)/experience/[id].tsx'
git add -- ':(literal)src/app/(bookings)/reservation/[id].tsx'
git add -- ':(literal)src/app/(chat)/[id].tsx'
git add -- ':(literal)src/app/(chat)/info/[id].tsx'
git add -- ':(literal)src/app/(chat)/new.tsx'
git add -- ':(literal)src/app/(chat)/tools/[section].tsx'
git add -- ':(literal)src/app/(collections)/[id].tsx'
git add -- ':(literal)src/app/(collections)/add-to-collection.tsx'
git add -- ':(literal)src/app/(collections)/create.tsx'
git add -- ':(literal)src/app/(collections)/index.tsx'
git add -- ':(literal)src/app/(create)/_layout.tsx'
git add -- ':(literal)src/app/(create)/artwork/availability.tsx'
git add -- ':(literal)src/app/(create)/artwork/basic-information.tsx'
git add -- ':(literal)src/app/(create)/artwork/culture.tsx'
git add -- ':(literal)src/app/(create)/artwork/materials.tsx'
git add -- ':(literal)src/app/(create)/artwork/media.tsx'
git add -- ':(literal)src/app/(create)/artwork/review.tsx'
git add -- ':(literal)src/app/(create)/artwork/story.tsx'
git add -- ':(literal)src/app/(create)/choice.tsx'
git add -- ':(literal)src/app/(create)/culture-contribution.tsx'
git add -- ':(literal)src/app/(create)/event-location.tsx'
git add -- ':(literal)src/app/(create)/event-organization.tsx'
git add -- ':(literal)src/app/(create)/event-review.tsx'
git add -- ':(literal)src/app/(create)/event-settings.tsx'
git add -- ':(literal)src/app/(create)/event.tsx'
git add -- ':(literal)src/app/(create)/publication.tsx'
git add -- ':(literal)src/app/(create)/story.tsx'
git add -- ':(literal)src/app/(create)/suggest-place-details.tsx'
git add -- ':(literal)src/app/(create)/suggest-place-review.tsx'
git add -- ':(literal)src/app/(create)/suggest-place-step1.tsx'
git add -- ':(literal)src/app/(create)/suggest-place-step2.tsx'
git add -- ':(literal)src/app/(explore)/adventure-plan.tsx'
git add -- ':(literal)src/app/(explore)/artisans/[id].tsx'
git add -- ':(literal)src/app/(explore)/map.tsx'
git add -- ':(literal)src/app/(explore)/places.tsx'
git add -- ':(literal)src/app/(explore)/preferences.tsx'
git add -- ':(literal)src/app/(maps)/route.tsx'
git add -- ':(literal)src/app/(onboarding)/step3.tsx'
git add -- ':(literal)src/app/(partner)/_layout.tsx'
git add -- ':(literal)src/app/(partner)/add-place-photos.tsx'
git add -- ':(literal)src/app/(partner)/add-place-step1.tsx'
git add -- ':(literal)src/app/(partner)/add-place-step2.tsx'
git add -- ':(literal)src/app/(partner)/add-place-step3.tsx'
git add -- ':(literal)src/app/(partner)/add-place-step4.tsx'
git add -- ':(literal)src/app/(partner)/choice.tsx'
git add -- ':(literal)src/app/(partner)/edit-place-photos.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/artisan-profile.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/artisan-statistics.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/artwork-orders.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/artwork-orders/[id].tsx'
git add -- ':(literal)src/app/(partner-dashboard)/artworks.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/artworks/[id].tsx'
git add -- ':(literal)src/app/(partner-dashboard)/campaign-create.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/campaign/[id].tsx'
git add -- ':(literal)src/app/(partner-dashboard)/campaigns.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/dossier.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/establishments.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/event/[id]/analytics.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/event/[id]/staff.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/event/[id]/ticket-create.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/event/[id]/ticket-orders.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/event/[id]/tickets.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/events/[id]/edit.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/events/[id]/index.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/events/[id]/staff.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/events/[id]/tickets.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/events/create.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/events/index.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/finance.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/notifications.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/offers/[id]/edit.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/offers/[id]/index.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/offers/[id]/slots.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/offers/[id]/slots/[slotId].tsx'
git add -- ':(literal)src/app/(partner-dashboard)/offers/create.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/offers/index.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/promotion-create.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/promotions.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/reservations.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/reviews.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/settings.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/statistics.tsx'
git add -- ':(literal)src/app/(partner-dashboard)/transaction/[id].tsx'
git add -- ':(literal)src/app/(post)/[id].tsx'
git add -- ':(literal)src/app/(profile)/[username].tsx'
git add -- ':(literal)src/app/(profile)/_layout.tsx'
git add -- ':(literal)src/app/(profile)/activity.tsx'
git add -- ':(literal)src/app/(profile)/archives.tsx'
git add -- ':(literal)src/app/(profile)/artwork-orders.tsx'
git add -- ':(literal)src/app/(profile)/artwork-orders/[id].tsx'
git add -- ':(literal)src/app/(profile)/become-artisan.tsx'
git add -- ':(literal)src/app/(profile)/change-password.tsx'
git add -- ':(literal)src/app/(profile)/create-review/[targetType]/[targetId].tsx'
git add -- ':(literal)src/app/(profile)/culture-challenges.tsx'
git add -- ':(literal)src/app/(profile)/culture-contributions.tsx'
git add -- ':(literal)src/app/(profile)/delete-account.tsx'
git add -- ':(literal)src/app/(profile)/edit-profile.tsx'
git add -- ':(literal)src/app/(profile)/events.tsx'
git add -- ':(literal)src/app/(profile)/favorites.tsx'
git add -- ':(literal)src/app/(profile)/find-friends.tsx'
git add -- ':(literal)src/app/(profile)/followed-artisans.tsx'
git add -- ':(literal)src/app/(profile)/followers.tsx'
git add -- ':(literal)src/app/(profile)/following.tsx'
git add -- ':(literal)src/app/(profile)/language-progress.tsx'
git add -- ':(literal)src/app/(profile)/menu.tsx'
git add -- ':(literal)src/app/(profile)/notification-settings.tsx'
git add -- ':(literal)src/app/(profile)/notifications.tsx'
git add -- ':(literal)src/app/(profile)/place-suggestions.tsx'
git add -- ':(literal)src/app/(profile)/plannings.tsx'
git add -- ':(literal)src/app/(profile)/preferences.tsx'
git add -- ':(literal)src/app/(profile)/privacy-policy.tsx'
git add -- ':(literal)src/app/(profile)/privacy.tsx'
git add -- ':(literal)src/app/(profile)/publications.tsx'
git add -- ':(literal)src/app/(profile)/reservations.tsx'
git add -- ':(literal)src/app/(profile)/reviews.tsx'
git add -- ':(literal)src/app/(profile)/saved-artworks.tsx'
git add -- ':(literal)src/app/(profile)/search.tsx'
git add -- ':(literal)src/app/(profile)/security.tsx'
git add -- ':(literal)src/app/(profile)/settings.tsx'
git add -- ':(literal)src/app/(profile)/social-settings.tsx'
git add -- ':(literal)src/app/(profile)/staff-events.tsx'
git add -- ':(literal)src/app/(profile)/suggestions.tsx'
git add -- ':(literal)src/app/(profile)/terms.tsx'
git add -- ':(literal)src/app/(profile)/ticket/[id].tsx'
git add -- ':(literal)src/app/(profile)/tickets.tsx'
git add -- ':(literal)src/app/(regions)/[id].tsx'
git add -- ':(literal)src/app/(social-graph)/badges.tsx'
git add -- ':(literal)src/app/(social-graph)/badges/[id].tsx'
git add -- ':(literal)src/app/(social-graph)/passport.tsx'
git add -- ':(literal)src/app/(social-graph)/passport/[section].tsx'
git add -- ':(literal)src/app/(story)/[id].tsx'
git add -- ':(literal)src/app/(tabs)/chats.tsx'
git add -- ':(literal)src/app/(tabs)/explore.tsx'
git add -- ':(literal)src/app/(tabs)/index.tsx'
git add -- ':(literal)src/app/(tabs)/profile.tsx'
git add -- ':(literal)src/app/+not-found.tsx'
git add -- ':(literal)src/app/_layout.tsx'
git add -- ':(literal)src/app/interests.tsx'
git add -- ':(literal)src/app/partner-identity.tsx'
git add -- ':(literal)src/components/chat/ChatListItem.tsx'
git add -- ':(literal)src/components/chat/ChatTabs.tsx'
git add -- ':(literal)src/components/chat/ConversationAvatar.tsx'
git add -- ':(literal)src/components/chat/ForwardTargetsSheet.tsx'
git add -- ':(literal)src/components/chat/GroupMemberActionsSheet.tsx'
git add -- ':(literal)src/components/chat/InboxNotifications.tsx'
git add -- ':(literal)src/components/chat/MessageActionsSheet.tsx'
git add -- ':(literal)src/components/chat/MessageBubble.tsx'
git add -- ':(literal)src/components/chat/MessageStories.tsx'
git add -- ':(literal)src/components/chat/PinnedChats.tsx'
git add -- ':(literal)src/components/collections/CollectionCard.tsx'
git add -- ':(literal)src/components/comments/CommentInput.tsx'
git add -- ':(literal)src/components/comments/CommentItem.tsx'
git add -- ':(literal)src/components/comments/CommentsThread.tsx'
git add -- ':(literal)src/components/create/ParticipantItem.tsx'
git add -- ':(literal)src/components/events/EventCard.tsx'
git add -- ':(literal)src/components/events/EventOrganizer.tsx'
git add -- ':(literal)src/components/events/EventParticipants.tsx'
git add -- ':(literal)src/components/experiences/ExperienceCard.tsx'
git add -- ':(literal)src/components/feed/CaptionEditSheet.tsx'
git add -- ':(literal)src/components/feed/CommentsSheet.tsx'
git add -- ':(literal)src/components/feed/ConfirmDeleteSheet.tsx'
git add -- ':(literal)src/components/feed/FeedReportSheet.tsx'
git add -- ':(literal)src/components/feed/FeedShareSheet.tsx'
git add -- ':(literal)src/components/feed/PostActionsSheet.tsx'
git add -- ':(literal)src/components/feed/SponsoredFeedCard.tsx'
git add -- ':(literal)src/components/feed/VerticalFeedItem.tsx'
git add -- ':(literal)src/components/feed/VerticalFeedList.tsx'
git add -- ':(literal)src/components/feed/VideoCard.tsx'
git add -- ':(literal)src/components/feedback/InlineErrorBanner.tsx'
git add -- ':(literal)src/components/forms/YeyamoFormFooter.tsx'
git add -- ':(literal)src/components/forms/YeyamoFormProgress.tsx'
git add -- ':(literal)src/components/location/AddressPicker.tsx'
git add -- ':(literal)src/components/maps/NativeMap.tsx'
git add -- ':(literal)src/components/media/VideoProgressBar.tsx'
git add -- ':(literal)src/components/network/OfflineBanner.tsx'
git add -- ':(literal)src/components/offers/OfferCard.tsx'
git add -- ':(literal)src/components/onboarding/OnboardingLayout.tsx'
git add -- ':(literal)src/components/partner-dashboard/DashboardCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/EstablishmentCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/IdentityDocumentStep.tsx'
git add -- ':(literal)src/components/partner-dashboard/PartnerIndicators.tsx'
git add -- ':(literal)src/components/partner-dashboard/PartnerPage.tsx'
git add -- ':(literal)src/components/partner-dashboard/PartnerProfileDashboard.tsx'
git add -- ':(literal)src/components/partner-dashboard/PartnerStatusScreen.tsx'
git add -- ':(literal)src/components/partner-dashboard/ReservationCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/ReviewCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/campaigns/CampaignCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/finance/TransactionCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/promotions/PromotionCard.tsx'
git add -- ':(literal)src/components/partner-dashboard/staff/StaffInviteSheet.tsx'
git add -- ':(literal)src/components/partner-dashboard/ticketing/TicketTypeCard.tsx'
git add -- ':(literal)src/components/partner-events/EventPreview.tsx'
git add -- ':(literal)src/components/partner-events/EventTeamInvite.tsx'
git add -- ':(literal)src/components/partner-events/PartnerEventCard.tsx'
git add -- ':(literal)src/components/partner-events/TicketTypeSheet.tsx'
git add -- ':(literal)src/components/partner-offers/OfferPreview.tsx'
git add -- ':(literal)src/components/partner-offers/OfferRulesEditor.tsx'
git add -- ':(literal)src/components/partner-offers/PartnerOfferCard.tsx'
git add -- ':(literal)src/components/partner-offers/SlotForm.tsx'
git add -- ':(literal)src/components/partner-shared/PhotosEditor.tsx'
git add -- ':(literal)src/components/partner-shared/PlacePicker.tsx'
git add -- ':(literal)src/components/payment/MobileMoneyForm.tsx'
git add -- ':(literal)src/components/post/AssociatePicker.tsx'
git add -- ':(literal)src/components/post/OwnPostActionsSheet.tsx'
git add -- ':(literal)src/components/profile/EventParticipantItem.tsx'
git add -- ':(literal)src/components/profile/FavoritePlaceCard.tsx'
git add -- ':(literal)src/components/profile/MediaGrid.tsx'
git add -- ':(literal)src/components/profile/NotificationItem.tsx'
git add -- ':(literal)src/components/profile/PersonRow.tsx'
git add -- ':(literal)src/components/profile/ProfileCounters.tsx'
git add -- ':(literal)src/components/profile/ProfileSafetySheet.tsx'
git add -- ':(literal)src/components/profile/PublicationGrid.tsx'
git add -- ':(literal)src/components/profile/ReservationCard.tsx'
git add -- ':(literal)src/components/profile/TicketCard.tsx'
git add -- ':(literal)src/components/profile/UserReviewCard.tsx'
git add -- ':(literal)src/components/security/TurnstileChallenge.tsx'
git add -- ':(literal)src/components/security/TurnstileWidget.tsx'
git add -- ':(literal)src/components/settings/ThemeSelector.tsx'
git add -- ':(literal)src/components/social-graph/BadgeCard.tsx'
git add -- ':(literal)src/components/social-graph/BadgeLevelItem.tsx'
git add -- ':(literal)src/components/social-graph/BadgeProgressBar.tsx'
git add -- ':(literal)src/components/social/ActivityItem.tsx'
git add -- ':(literal)src/components/social/SuggestionCard.tsx'
git add -- ':(literal)src/components/social/UserListItem.tsx'
git add -- ':(literal)src/components/social/UserSearchCard.tsx'
git add -- ':(literal)src/components/story/StoriesList.tsx'
git add -- ':(literal)src/components/story/StoryActionsSheet.tsx'
git add -- ':(literal)src/components/story/StoryRing.tsx'
git add -- ':(literal)src/components/story/StoryViewersSheet.tsx'
git add -- ':(literal)src/components/ui/Avatar.tsx'
git add -- ':(literal)src/components/ui/PartnerRoleTag.tsx'
git add -- ':(literal)src/components/ui/YeyamoModal.tsx'
git add -- ':(literal)src/features/language/format.ts'
git add -- ':(literal)src/features/language/translate.ts'
git add -- ':(literal)src/features/notifications/notification-text.ts'
git add -- ':(literal)src/features/notifications/notifications.api.ts'
git add -- ':(literal)src/features/notifications/types.ts'
git add -- ':(literal)src/features/notifications/useNotifications.ts'
git add -- ':(literal)src/features/partner/types.ts'
git add -- ':(literal)src/i18n/locales/en.json'
git add -- ':(literal)src/i18n/locales/fr.json'
git add -- ':(literal)src/services/api/errors.ts'
git add -- ':(literal)src/services/api/server-error-codes.ts'
git add -- ':(literal)docs/i18n/review-T3.md'
git add -- ':(literal)scripts/tests/_test_server_error_codes_translated.js'
```

### yeyamo-api · 264 fichiers selon git status

```powershell
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_i18n_phrase.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_artwork_creation.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_block_consistency.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_event_creation_blockers.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_event_video_rejected_before_upload.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_free_ticket_journey.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_no_hardcoded_ui_strings.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_notification_no_raw_codes.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_outing_versus_event.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_partner_identity.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_partner_tickets_offers.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_place_creation_recovery.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_place_photos.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_place_suggestion_fields.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_register_validation_message.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_suggest_place_location_optional.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_translation_dictionaries_complete.js'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(bookings)/activity/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(bookings)/experience/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(bookings)/reservation/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(chat)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(chat)/info/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(chat)/new.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(chat)/tools/[section].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(collections)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(collections)/add-to-collection.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(collections)/create.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(collections)/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/_layout.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/availability.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/basic-information.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/culture.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/materials.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/media.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/review.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/artwork/story.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/choice.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/culture-contribution.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/event-location.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/event-organization.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/event-review.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/event-settings.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/event.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/publication.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/story.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/suggest-place-details.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/suggest-place-review.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/suggest-place-step1.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(create)/suggest-place-step2.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(explore)/adventure-plan.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(explore)/artisans/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(explore)/map.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(explore)/places.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(explore)/preferences.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(maps)/route.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(onboarding)/step3.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/_layout.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/add-place-photos.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/add-place-step1.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/add-place-step2.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/add-place-step3.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/add-place-step4.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/choice.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner)/edit-place-photos.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/artisan-profile.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/artisan-statistics.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/artwork-orders.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/artwork-orders/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/artworks.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/artworks/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/campaign-create.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/campaign/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/campaigns.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/dossier.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/establishments.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/analytics.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/staff.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/ticket-create.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/ticket-orders.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/event/[id]/tickets.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/events/[id]/edit.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/events/[id]/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/events/[id]/staff.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/events/[id]/tickets.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/events/create.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/events/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/finance.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/notifications.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/edit.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/slots.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/[id]/slots/[slotId].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/create.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/offers/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/promotion-create.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/promotions.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/reservations.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/reviews.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/settings.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/statistics.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(partner-dashboard)/transaction/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(post)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/[username].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/_layout.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/activity.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/archives.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/artwork-orders.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/artwork-orders/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/become-artisan.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/change-password.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/create-review/[targetType]/[targetId].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/culture-challenges.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/culture-contributions.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/delete-account.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/edit-profile.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/events.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/favorites.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/find-friends.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/followed-artisans.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/followers.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/following.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/language-progress.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/menu.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/notification-settings.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/notifications.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/place-suggestions.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/plannings.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/preferences.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/privacy-policy.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/privacy.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/publications.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/reservations.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/reviews.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/saved-artworks.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/search.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/security.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/settings.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/social-settings.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/staff-events.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/suggestions.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/terms.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/ticket/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(profile)/tickets.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(regions)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(social-graph)/badges.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(social-graph)/badges/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(social-graph)/passport.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(social-graph)/passport/[section].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(story)/[id].tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(tabs)/chats.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(tabs)/explore.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(tabs)/index.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/(tabs)/profile.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/+not-found.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/_layout.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/interests.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/app/partner-identity.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/ChatListItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/ChatTabs.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/ConversationAvatar.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/ForwardTargetsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/GroupMemberActionsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/InboxNotifications.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/MessageActionsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/MessageBubble.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/MessageStories.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/chat/PinnedChats.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/collections/CollectionCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/comments/CommentInput.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/comments/CommentItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/comments/CommentsThread.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/create/ParticipantItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/events/EventCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/events/EventOrganizer.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/events/EventParticipants.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/experiences/ExperienceCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/CaptionEditSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/CommentsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/ConfirmDeleteSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/FeedReportSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/FeedShareSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/PostActionsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/SponsoredFeedCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/VerticalFeedList.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/VideoCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feedback/InlineErrorBanner.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/forms/YeyamoFormFooter.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/forms/YeyamoFormProgress.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/location/AddressPicker.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/maps/NativeMap.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/media/VideoProgressBar.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/network/OfflineBanner.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/offers/OfferCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/onboarding/OnboardingLayout.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/DashboardCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/EstablishmentCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/IdentityDocumentStep.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/PartnerIndicators.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/PartnerPage.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/PartnerProfileDashboard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/PartnerStatusScreen.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/ReservationCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/ReviewCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/campaigns/CampaignCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/finance/TransactionCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/promotions/PromotionCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/staff/StaffInviteSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-dashboard/ticketing/TicketTypeCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-events/EventPreview.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-events/EventTeamInvite.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-events/PartnerEventCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-events/TicketTypeSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-offers/OfferPreview.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-offers/OfferRulesEditor.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-offers/PartnerOfferCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-offers/SlotForm.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-shared/PhotosEditor.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/partner-shared/PlacePicker.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/payment/MobileMoneyForm.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/post/AssociatePicker.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/post/OwnPostActionsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/EventParticipantItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/FavoritePlaceCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/MediaGrid.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/NotificationItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/PersonRow.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/ProfileCounters.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/ProfileSafetySheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/PublicationGrid.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/ReservationCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/TicketCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/profile/UserReviewCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/security/TurnstileChallenge.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/security/TurnstileWidget.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/settings/ThemeSelector.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social-graph/BadgeCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social-graph/BadgeLevelItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social-graph/BadgeProgressBar.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social/ActivityItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social/SuggestionCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social/UserListItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/social/UserSearchCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/story/StoriesList.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/story/StoryActionsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/story/StoryRing.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/story/StoryViewersSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/ui/Avatar.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/ui/PartnerRoleTag.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/ui/YeyamoModal.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/language/format.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/language/translate.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/notifications/notification-text.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/notifications/notifications.api.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/notifications/types.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/notifications/useNotifications.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/partner/types.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/i18n/locales/en.json'
git add -- ':(literal)yeyamo-mobile-expo58/src/i18n/locales/fr.json'
git add -- ':(literal)yeyamo-mobile-expo58/src/services/api/errors.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/services/api/server-error-codes.ts'
git add -- ':(literal)yeyamo-mobile-expo58/docs/i18n/review-T3.md'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_server_error_codes_translated.js'
```

Rappel demandé depuis la racine, sans exécution

```powershell
git reset -- .env yeyamo-mobile-expo58/.env yeyamo-admin/.env
```
