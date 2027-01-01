# T4 et corrections complémentaires de T3

Le starter partagé a été modifié pour consulter la langue du destinataire et rendre le gabarit de courriel en anglais. Aucune migration, nouvelle dépendance ou modification de `docker-compose.production.yml`. Aucune modification des règles de paiement ou des routes de la passerelle. Aucun ajout à l’index, commit, push ou déploiement.

## Corrections T3

Le bouton du fil appelait la fonction partagée sans lui fournir la langue active. La carte d’association avait une seconde source de texte français. Les deux affichages et leurs libellés d’accessibilité suivent maintenant la langue sélectionnée. Les types proposés lors de l’association d’une publication sont également traduits.

Le compteur construisait directement sa phrase française dans un module situé hors du périmètre du garde des écrans. Il conserve le calcul des commentaires visibles, réponses comprises, puis traduit les cas zéro, singulier et pluriel. Les textes anglais sont « No comments », « 1 comment » et « 5 comments ».

Le premier test ciblé a reproduit quatre vérifications en échec. Les assertions vérifient désormais les fonctions de présentation et leur branchement aux composants réactifs. Les tests de mise en page existants lisent les textes rendus par les dictionnaires.

```text
FAUX : compteur anglais
FAUX : carte anglaise
FAUX : abonnement du fil
FAUX : abonnement de la carte
Bilan : 4 verification(s) en echec.
```

## Traitement serveur

- La langue d’interface vient de `user_profiles.language`, par l’identifiant d’authentification du destinataire. La lecture ne crée pas de profil et ne consulte pas sa langue de contenu culturel. La route interne exige le mécanisme de jeton de service existant et reste absente de la passerelle.
- Le client HTTP applique un délai de connexion d’une seconde et un délai de requête de deux secondes, sans redirection. Il ne journalise ni identifiant ni en-tête. Si la consultation du profil échoue, les notifications utilisent la préférence du destinataire, puis le français. Pour l’authentification sans profil disponible, le repli utilise `Accept-Language`, puis le français.
- Les notifications choisissent les modèles avec la langue du destinataire. Les données de l’émetteur ne décident pas de cette langue. Le résumé hebdomadaire et le nom générique « Someone » ont aussi leur version anglaise. Le modèle générique est recherché dans la même langue. Les préférences d’envoi et les types de courriels autorisés restent applicables.
- Les modèles anglais de réservation existent dans V16. V19 fournit notamment le billet confirmé, le changement de mot de passe, l’invitation du personnel et le résumé. Aucun modèle supplémentaire en base n’a été ajouté. Trois textes anglais manquants ont été écrits côté authentification pour la vérification d’inscription, la réinitialisation du mot de passe et la suppression du compte.
- Avant qu’un profil soit disponible, la négociation lit `Accept-Language` sur la requête. Elle tient compte des priorités et des exclusions. Un en-tête invalide, absent ou sans langue prise en charge conduit au français. Pour un compte ayant un profil, ce dernier prime aussi lors du renvoi d’un code de vérification.
- Les courriels ont un objet, un corps HTML, un corps texte et un pied de page dans la langue choisie. Les codes à usage unique restent dans le corps. Les courriels de billet indiquent où ouvrir le billet dans l’application. Aucun QR, image de QR ou charge utile de billet n’est joint.
- Les erreurs serveur gardent leurs codes. Côté mobile, les codes reconnus donnent leur traduction. Une erreur inconnue reçoit le message générique localisé. Les tests comparent les 497 codes aux deux dictionnaires et vérifient qu’un message brut inconnu n’est pas exposé.

## Conservation du texte pendant les reprises

L’expéditeur différé rechargeait le titre et le corps de la notification dans l’application, perdant le rendu propre au courriel et au push. Les textes rendus sont maintenant conservés avec la langue choisie dans un corps persistant portant un marqueur de version. Il s’agit de textes de livraison, sans stockage de modèles supplémentaires. Le champ public `data_json` garde sa liste de champs autorisés. Le rendu privé est exclu de la sérialisation de l’API. Les anciens corps simples restent lisibles.

Le test a révélé que l’opération « marquer comme lu » perdait aussi le rendu de livraison. La copie conserve maintenant ces données. Un test distinct vérifie la conservation après encodage et décodage et l’absence des textes privés dans le JSON public.

Ce choix de persistance demande une précaution de déploiement. Les anciennes instances de notification-service ne savent pas lire le nouveau format de corps. Éviter la coexistence des versions et prévoir ce point avant tout retour arrière. Les notifications déjà rendues avant cette livraison ne sont pas retraduites rétroactivement.

## Repères dans les fichiers

- `yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx:257`
- `yeyamo-mobile-expo58/src/components/feed/CommentsSheet.tsx:282`
- `yeyamo-mobile-expo58/src/features/comments/comment-count.ts:27`
- `yeyamo-mobile-expo58/src/features/post/post-reference.ts:164`
- `yeyamo-mobile-expo58/src/components/post/AssociatePicker.tsx:100`
- `yeyamo-mobile-expo58/src/services/api/errors.ts:107`
- `user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/UserProfileService.java:429`
- `user-service/src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/InternalUserActivityController.java:13`
- `security-hardening-starter/src/main/java/com/yeyamo/security/hardening/mail/RecipientLanguageClient.java:20`
- `security-hardening-starter/src/main/java/com/yeyamo/security/hardening/mail/YeyamoEmail.java:146`
- `auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/service/EmailService.java:42`
- `auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/service/EmailService.java:66`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/application/NotificationApplicationService.java:19`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/application/ReengagementDigestService.java:121`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/template/JpaTemplateAdapter.java:3`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/domain/Notification.java:5`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/persistence/JpaNotificationAdapter.java:10`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/EmailChannelSender.java:69`
- `notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/PushChannelSender.java:35`
- `notification-service/src/main/resources/db/migration/V19__english_templates_and_ticket_confirmed.sql:89`

## Tests locaux

Les 14 harnais mobiles exécutés passent, soit 104 scénarios. Le garde du code d’interface, les crochets de traduction et le compteur passent. ESLint ne relève aucune erreur sur les six fichiers TypeScript modifiés. TypeScript conserve les 16 erreurs déjà recensées dans T3, sans nouveau diagnostic après correction de l’import du sélecteur d’association.

| Script dans `scripts/tests/` | Scénarios réussis |
| --- | --- |
| `_test_comment_count.js` | 6 |
| `_test_post_reference_card.js` | 7 |
| `_test_event_auto_post_action.js` | 8 |
| `_test_event_lifecycle_and_invitations.js` | 9 |
| `_test_feed_activity_button.js` | 12 |
| `_test_outing_group_access.js` | 5 |
| `_test_outing_group_membership.js` | 6 |
| `_test_outing_versus_event.js` | 10 |
| `_test_post_action_button.js` | 8 |
| `_test_translation_dictionaries_complete.js` | 7 |
| `_test_server_error_codes_translated.js` | 3 |
| `_test_error_messages.js` | 8 |
| `_test_no_hardcoded_ui_strings.js` | 9 |
| `_test_glossary_respected.js` | 6 |

Sorties finales des contrôles mobiles complémentaires.

```text
eslint 0
OK : chaque composant declare ce qu il emploie
0 TOTAL
11 lignes exemptees (i18n-exempt)
```

Commande et diagnostics TypeScript conservés pour comparaison avec T3.

```text
node node_modules/typescript/bin/tsc --noEmit --incremental false --pretty false
src/app/(partner-dashboard)/campaigns.tsx(71,75): error TS2769: No overload matches this call.
src/app/(partner-dashboard)/campaigns.tsx(83,11): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/app/(profile)/favorites.tsx(30,1174): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/app/(profile)/place-suggestions.tsx(26,519): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/app/(profile)/reservations.tsx(30,1031): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/app/(profile)/search.tsx(34,259): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/app/(tabs)/chats.tsx(102,17): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/app/_layout.tsx(632,14): error TS2322: Type '{ children: Element[]; initialRouteName: string; screenOptions: { headerShown: false; animation: "fade"; contentStyle: { backgroundColor: "#F1F5F9" | "#0B1420"; }; }; }' is not assignable to type 'IntrinsicAttributes & Omit<Omit<StandardUseNavigationBuilderOptions<StackNavigationState<ParamListBase>, NativeStackNavigationOptions, StandardNativeStackEventMap>, "initialRouteName"> & Omit<...> & Omit<...> & { ...; }, "children"> & Partial<...> & RefAttributes<...>'.
src/components/auth/CodeInput.tsx(36,39): error TS2339: Property 'focus' does not exist on type 'TextInputType'.
src/components/auth/CodeInput.tsx(43,37): error TS2339: Property 'focus' does not exist on type 'TextInputType'.
src/components/auth/CodeInput.tsx(54,15): error TS2322: Type '_TextInputInstance | null' is not assignable to type 'TextInputType | null'.
src/components/feed/FeedList.tsx(4,8): error TS2305: Module '"react-native"' has no exported member 'ViewToken'.
src/components/feed/FeedList.tsx(61,7): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/components/feed/VerticalFeedList.tsx(6,35): error TS2305: Module '"react-native"' has no exported member 'ViewToken'.
src/components/feed/VerticalFeedList.tsx(757,11): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
src/features/culture/components/CatalogListScreen.tsx(35,1119): error TS2322: Type 'Element | null' is not assignable to type 'Element | ComponentType<any> | undefined'.
```

Le premier passage Maven a échoué sur une résolution de `YeyamoEmail.Content`. Un passage suivant a reproduit une perte de `DeliveryText` après lecture, corrigée dans `Notification.read`. La dernière relance confirme le correctif et termine sans échec ni erreur dans les quatre modules modifiés.

Commande Maven locale et sortie finale du réacteur. Dans l’ordre, les bilans portent sur shared-lib, le starter, auth-service, user-service et notification-service. Les deux tests ignorés sont les FlywaySchemaValidationTest existants de auth-service et user-service. Le filtrage des sorties par PowerShell a terminé avec le code 1, alors que le réacteur Maven indique `BUILD SUCCESS`. Les rapports Surefire sont contrôlés séparément.

```text
mvn -o -pl security-hardening-starter,user-service,auth-service,notification-service -am test -fae -Dstyle.color=never
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 203, Failures: 0, Errors: 0, Skipped: 1
[INFO] Tests run: 126, Failures: 0, Errors: 0, Skipped: 1
[INFO] Tests run: 156, Failures: 0, Errors: 0, Skipped: 0
[INFO] security-hardening-starter 1.0.0-SNAPSHOT .......... SUCCESS [02:28 min]
[INFO] auth-service 0.0.1-SNAPSHOT ........................ SUCCESS [03:22 min]
[INFO] user-service 0.0.1-SNAPSHOT ........................ SUCCESS [01:03 min]
[INFO] notification-service 0.0.1-SNAPSHOT ................ SUCCESS [ 45.053 s]
[INFO] BUILD SUCCESS
```


Tests Java dédiés à la langue et à la conservation des textes.

- `auth-service/src/test/java/com/yeyamo_mobile/api/auth_service/service/EmailUsesRecipientLanguageTest.java:21`
- `user-service/src/test/java/com/yeyamo_mobile/api/user_service/application/ProfileInterfaceLanguageTest.java:11`
- `notification-service/src/test/java/com/yeyamo_mobile/api/notification_service/application/NotificationUsesRecipientLanguageTest.java:12`
- `notification-service/src/test/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/TicketEmailLanguageTest.java:15`
- `notification-service/src/test/java/com/yeyamo_mobile/api/notification_service/infrastructure/persistence/DeliveryLanguagePersistenceTest.java:10`

## Quatre profils et vérifications sur appareil

Ces attentes viennent du code et des tests locaux. Aucune session réelle sur appareil n’a été utilisée pendant ces travaux.

| Profil | Français | English |
| --- | --- | --- |
| Partenaire auth 5 | Messages de publication, de personnel et confirmations selon la langue du profil | Partner notifications, staff invitations and confirmations in English |
| Explorateur auth 4 | Voir l’événement, décompte des commentaires et confirmation du billet | View event, comment count and ticket confirmation |
| Bloqueur auth 55 | Restrictions et messages autorisés selon les règles existantes | Same restrictions, permitted messages in English |
| Sans profil auth 1 | Code en français pour fr ou en-tête absent | English code for en, notification preference fallback where applicable |

Vérifier dans les deux langues le bouton du fil, la carte d’association, le détail et la feuille de commentaires avec zéro, un et plusieurs commentaires, réponses comprises. Basculer aussi pendant que ces surfaces sont ouvertes. Vérifier les libellés TalkBack ou VoiceOver.

Tester les notifications avec un émetteur francophone et un destinataire anglophone, puis inverser leurs langues. Vérifier l’objet et les versions HTML et texte des e-mails, l’absence de QR, la reprise d’envoi après lecture, les préférences de canal et les erreurs réseau dans les deux langues.

## STRIDE

- S — `Accept-Language` n’établit aucune identité. L’appel interne exige le jeton de service existant.
- T — La résolution accepte fr et en. La route existante de mise à jour conserve les deux valeurs d’énumération FRENCH et ENGLISH. Aucun contrat de langue supplémentaire.
- R — Aucun nouvel enregistrement d’un en-tête de langue associé à un identifiant. Les journaux d’envoi modifiés ne contiennent ni adresse ni objet.
- I — Le client interne transmet l’identifiant nécessaire à la consultation, sans adresse ni contenu de message. Les textes de livraison privés restent exclus du JSON public.
- D — La consultation est bornée en temps. Le repli local et la vérification des doublons sont conservés.
- E — Aucun droit ou rôle n’est déduit de la langue. La passerelle n’expose aucune nouvelle route interne.

## Services à reconstruire et contrôles après déploiement

Reconstruire le starter partagé puis user-service, auth-service et notification-service avec cette version. Déployer d’abord la lecture interne de langue. Vérifier l’URL interne de user-service et la configuration du jeton sans en imprimer la valeur. Pour notification-service, éviter la coexistence avec une ancienne instance lisant le nouveau format. Aucun déploiement n’a été exécuté.

Contrôles proposés sur chaque base concernée, uniquement en lecture. Ils ne sélectionnent aucune adresse ni contenu de message.

```sql
SELECT language, COUNT(*) FROM user_profiles GROUP BY language;
SELECT event_type, channel, locale, active
FROM notification_templates
WHERE event_type IN ('BOOKING_CONFIRMED', 'TICKET_CONFIRMED', 'user.password_changed',
                     'REENGAGEMENT_DIGEST', 'EVENT_STAFF_INVITATION_PENDING')
AND locale IN ('fr', 'en')
ORDER BY event_type, channel, locale;
```

Depuis la passerelle avec une session de test autorisée, vérifier les réponses du profil et des notifications. La dernière requête ne doit pas donner accès à la route interne. Ces commandes sont proposées sans exécution.

```sh
curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TEST_TOKEN" "$GATEWAY/api/v1/users/me"
curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TEST_TOKEN" "$GATEWAY/api/v1/notifications"
curl -sS -o /dev/null -w '%{http_code}' "$GATEWAY/internal/users/interface-language"
```

## Inventaires Git

Commandes proposées, sans exécution. La racine suit aussi les fichiers mobiles.

### yeyamo-mobile-expo58 · 17 fichiers selon git status

```powershell
git add -- ':(literal)scripts/tests/_test_comment_count.js'
git add -- ':(literal)scripts/tests/_test_event_auto_post_action.js'
git add -- ':(literal)scripts/tests/_test_feed_activity_button.js'
git add -- ':(literal)scripts/tests/_test_outing_group_access.js'
git add -- ':(literal)scripts/tests/_test_outing_group_membership.js'
git add -- ':(literal)scripts/tests/_test_outing_versus_event.js'
git add -- ':(literal)scripts/tests/_test_post_action_button.js'
git add -- ':(literal)scripts/tests/_test_post_reference_card.js'
git add -- ':(literal)src/components/feed/CommentsSheet.tsx'
git add -- ':(literal)src/components/feed/VerticalFeedItem.tsx'
git add -- ':(literal)src/components/post/AssociatePicker.tsx'
git add -- ':(literal)src/components/post/PostReferenceCard.tsx'
git add -- ':(literal)src/features/comments/comment-count.ts'
git add -- ':(literal)src/features/post/post-reference.ts'
git add -- ':(literal)src/i18n/locales/en.json'
git add -- ':(literal)src/i18n/locales/fr.json'
git add -- ':(literal)docs/i18n/review-T4.md'
```

### yeyamo-api · 34 fichiers selon git status

```powershell
git add -- ':(literal)auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/service/EmailService.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/application/NotificationApplicationService.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/application/ReengagementDigestService.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/domain/Notification.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/EmailChannelSender.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/PushChannelSender.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/persistence/JpaNotificationAdapter.java'
git add -- ':(literal)notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/template/JpaTemplateAdapter.java'
git add -- ':(literal)security-hardening-starter/src/main/java/com/yeyamo/security/hardening/mail/YeyamoEmail.java'
git add -- ':(literal)user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/UserProfileService.java'
git add -- ':(literal)user-service/src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/InternalUserActivityController.java'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_comment_count.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_event_auto_post_action.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_feed_activity_button.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_outing_group_access.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_outing_group_membership.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_outing_versus_event.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_post_action_button.js'
git add -- ':(literal)yeyamo-mobile-expo58/scripts/tests/_test_post_reference_card.js'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/CommentsSheet.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/feed/VerticalFeedItem.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/post/AssociatePicker.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/components/post/PostReferenceCard.tsx'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/comments/comment-count.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/features/post/post-reference.ts'
git add -- ':(literal)yeyamo-mobile-expo58/src/i18n/locales/en.json'
git add -- ':(literal)yeyamo-mobile-expo58/src/i18n/locales/fr.json'
git add -- ':(literal)auth-service/src/test/java/com/yeyamo_mobile/api/auth_service/service/EmailUsesRecipientLanguageTest.java'
git add -- ':(literal)notification-service/src/test/java/com/yeyamo_mobile/api/notification_service/application/NotificationUsesRecipientLanguageTest.java'
git add -- ':(literal)notification-service/src/test/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/TicketEmailLanguageTest.java'
git add -- ':(literal)notification-service/src/test/java/com/yeyamo_mobile/api/notification_service/infrastructure/persistence/DeliveryLanguagePersistenceTest.java'
git add -- ':(literal)security-hardening-starter/src/main/java/com/yeyamo/security/hardening/mail/RecipientLanguageClient.java'
git add -- ':(literal)user-service/src/test/java/com/yeyamo_mobile/api/user_service/application/ProfileInterfaceLanguageTest.java'
git add -- ':(literal)yeyamo-mobile-expo58/docs/i18n/review-T4.md'
```

Rappel demandé depuis la racine, sans exécution

```powershell
git reset -- .env yeyamo-mobile-expo58/.env yeyamo-admin/.env
```
