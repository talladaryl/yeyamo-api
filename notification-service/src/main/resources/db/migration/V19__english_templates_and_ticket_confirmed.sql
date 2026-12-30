-- F6.1. L'ANGLAIS des vingt-quatre anciens types, et TICKET_CONFIRMED.
--
-- CE QUE CELA FERME. V16 a donne un modele humain, francais ET anglais, a
-- dix-neuf types. Les vingt-quatre plus anciens -- ceux de V1 a V15 -- n'ont
-- qu'une version FRANCAISE. Pour une personne dont la langue est l'anglais,
-- `JpaTemplateAdapter.render` ne les trouve pas et retombe sur le modele
-- `default`, donc sur « New activity » : le message perd tout son sens, et un
-- rappel de billet ou un changement de mot de passe ne dit plus de quoi il
-- parle. Les quarante-six lignes ci-dessous sont le pendant anglais, canal par
-- canal, de chaque ligne francaise existante -- aucune de plus, aucune de moins.
--
-- TICKET_CONFIRMED. ticket-service publie `ticket.issued` ; la notification
-- s'appelait TICKET_PURCHASED, un nom qui ment pour un billet GRATUIT, et aucun
-- modele ne portait ce nom. Elle devient TICKET_CONFIRMED, deja inscrit dans
-- `EmailPolicy.IMMEDIATE`, avec ses quatre modeles. Le courriel ne porte PAS le
-- QR, et il le dit : un QR dans une boite aux lettres est un billet transferable
-- a qui lit le message.
--
-- LES UUID. Nouvel espace de noms b1000000-0000-4000-8000-*, verifie LIBRE
-- contre tous les modeles de V1 a V18 (espaces 10000000, 70000000, 80000000,
-- a9000000 et d0000000). La migration V13 a casse la production avec un UUID en
-- double : ON CONFLICT DO NOTHING ne protege que la cle primaire et la cle
-- unique (event_type, channel, locale), pas une erreur de frappe sur un UUID
-- deja pris.
--
--
-- UNE ERREUR QUE LES TESTS DU MODULE ONT RATTRAPEE. La premiere version de ce
-- fichier recopiait les textes francais tels que V1 a V11 les avaient ecrits,
-- donc AVEC les identifiants d'expediteur, de signalement et de compte. Or V12
-- (acteurs nommes) et V17 (aucun identifiant a l'ecran) les ont justement
-- retires. `NoRawCodeReachesTheScreenTest` et `NamedActorTemplatesTest` ont
-- refuse le fichier. Les textes anglais ci-dessous suivent l'etat ACTUEL des
-- modeles francais, pas leur etat d'origine.
--
-- Idempotente, sans DELETE, sans TRUNCATE, sans index partiel, et elle n'ecrase
-- AUCUNE valeur existante : ON CONFLICT DO NOTHING laisse intact tout modele
-- deja present, y compris celui qu'un administrateur aurait change.

INSERT INTO notification_templates(id, event_type, channel, locale, subject_template, body_template) VALUES
  ('b1000000-0000-4000-8000-000000000001', 'EVENT_STAFF_INVITATION_PENDING', 'IN_APP', 'en', 'Access control team invitation', 'You are invited to join the access control team for {{eventTitle}} on YeYamo. Create your account with this address to get scanning access.'),
  ('b1000000-0000-4000-8000-000000000002', 'EVENT_STAFF_INVITATION_PENDING', 'PUSH', 'en', 'Access control team invitation', 'You are invited to join the access control team for {{eventTitle}} on YeYamo.'),
  ('b1000000-0000-4000-8000-000000000003', 'EVENT_STAFF_INVITATION_PENDING', 'EMAIL', 'en', 'Access control team invitation', 'You are invited to join the access control team for {{eventTitle}} on YeYamo. Create your account with this address to get scanning access.'),
  ('b1000000-0000-4000-8000-000000000004', 'EVENT_STAFF_INVITED', 'IN_APP', 'en', 'Access control team', 'You have been added to the access control team for "{{eventTitle}}" ({{eventDate}}). You will be able to scan tickets during the event.'),
  ('b1000000-0000-4000-8000-000000000005', 'EVENT_STAFF_INVITED', 'PUSH', 'en', 'Access control team', 'You are checking tickets for "{{eventTitle}}" ({{eventDate}}).'),
  ('b1000000-0000-4000-8000-000000000006', 'EVENT_STAFF_INVITED', 'EMAIL', 'en', 'You are checking tickets for "{{eventTitle}}"', 'You have been added to the access control team for "{{eventTitle}}" ({{eventDate}}). You will be able to scan tickets during the event, from YeYamo, on the "Scan tickets" screen.'),
  ('b1000000-0000-4000-8000-000000000007', 'PLACE_SUGGESTION_APPROVED', 'IN_APP', 'en', 'Place suggestion approved', 'Your suggestion "{{name}}" has been approved.'),
  ('b1000000-0000-4000-8000-000000000008', 'PLACE_SUGGESTION_REJECTED', 'IN_APP', 'en', 'Place suggestion reviewed', 'Your suggestion "{{name}}" was not accepted.'),
  ('b1000000-0000-4000-8000-000000000009', 'REENGAGEMENT_DIGEST', 'IN_APP', 'en', 'While you were away', '{{summary}} are waiting for you on YeYamo.'),
  ('b1000000-0000-4000-8000-000000000010', 'REENGAGEMENT_DIGEST', 'EMAIL', 'en', 'While you were away from YeYamo', 'While you were away: {{summary}}. Come back and see what is waiting for you.'),
  ('b1000000-0000-4000-8000-000000000011', 'TICKET_REMINDER', 'IN_APP', 'en', 'Reminder: {{eventTitle}}', 'Reminder: {{eventTitle}} takes place on {{eventDate}} at {{eventTime}}, {{locationName}}. Your {{category}} ticket is in YeYamo, under My tickets.'),
  ('b1000000-0000-4000-8000-000000000012', 'TICKET_REMINDER', 'EMAIL', 'en', 'Reminder: {{eventTitle}} is in 2 days', 'Reminder: {{eventTitle}} takes place on {{eventDate}} at {{eventTime}}, {{locationName}}. Your {{category}} ticket is in YeYamo, under My tickets.'),
  ('b1000000-0000-4000-8000-000000000013', 'interaction.comment.created', 'IN_APP', 'en', 'New reply', '{{actorName}} replied to your comment'),
  ('b1000000-0000-4000-8000-000000000014', 'interaction.comment.created', 'PUSH', 'en', 'New reply', '{{actorName}} replied to your comment'),
  ('b1000000-0000-4000-8000-000000000015', 'interaction.like.added', 'IN_APP', 'en', 'New like', '{{actorName}} liked your post'),
  ('b1000000-0000-4000-8000-000000000016', 'interaction.like.added', 'PUSH', 'en', 'New like', '{{actorName}} liked your post'),
  ('b1000000-0000-4000-8000-000000000017', 'interaction.post.shared', 'IN_APP', 'en', 'Post shared', '{{actorName}} shared your post'),
  ('b1000000-0000-4000-8000-000000000018', 'interaction.post.shared', 'PUSH', 'en', 'Post shared', '{{actorName}} shared your post'),
  ('b1000000-0000-4000-8000-000000000019', 'messaging.group.message.sent', 'IN_APP', 'en', 'New group message', '{{actorName}} wrote in {{conversationTitle}}'),
  ('b1000000-0000-4000-8000-000000000020', 'messaging.group.message.sent', 'PUSH', 'en', 'New group message', '{{actorName}} wrote in {{conversationTitle}}'),
  ('b1000000-0000-4000-8000-000000000021', 'messaging.group.message.sent', 'EMAIL', 'en', 'New message in {{conversationTitle}}', '{{actorName}} wrote in {{conversationTitle}} on YeYamo.'),
  ('b1000000-0000-4000-8000-000000000022', 'messaging.message.sent', 'IN_APP', 'en', 'New message', '{{actorName}} sent you a message'),
  ('b1000000-0000-4000-8000-000000000023', 'messaging.message.sent', 'PUSH', 'en', 'New YeYamo message', '{{actorName}} sent you a message'),
  ('b1000000-0000-4000-8000-000000000024', 'messaging.message.sent', 'EMAIL', 'en', 'New YeYamo message', '{{actorName}} sent you a message on YeYamo.'),
  ('b1000000-0000-4000-8000-000000000025', 'moderation.report.approved', 'IN_APP', 'en', 'Report reviewed', 'Your report has been reviewed and upheld.'),
  ('b1000000-0000-4000-8000-000000000026', 'moderation.report.rejected', 'IN_APP', 'en', 'Report reviewed', 'Your report has been reviewed and was not upheld.'),
  ('b1000000-0000-4000-8000-000000000027', 'partner.approved', 'IN_APP', 'en', 'Partner approved', 'Your partner account {{legalName}} has been approved.'),
  ('b1000000-0000-4000-8000-000000000028', 'partner.approved', 'PUSH', 'en', 'Application approved', 'Your partner application is approved. You can publish your offers.'),
  ('b1000000-0000-4000-8000-000000000029', 'partner.needs_info', 'IN_APP', 'en', 'Information requested', 'Additional information is needed for your application.'),
  ('b1000000-0000-4000-8000-000000000030', 'partner.needs_info', 'PUSH', 'en', 'Application to complete', 'An administrator is asking for more information.'),
  ('b1000000-0000-4000-8000-000000000031', 'partner.reinstated', 'IN_APP', 'en', 'Partner account reinstated', 'Your partner account is active again. Your offers are visible once more. Reason: {{reason}}.'),
  ('b1000000-0000-4000-8000-000000000032', 'partner.reinstated', 'PUSH', 'en', 'Partner account reinstated', 'Your offers are visible once more.'),
  ('b1000000-0000-4000-8000-000000000033', 'partner.rejected', 'IN_APP', 'en', 'Partner application declined', 'Your partner application needs your attention.'),
  ('b1000000-0000-4000-8000-000000000034', 'partner.rejected', 'PUSH', 'en', 'Application declined', 'Your partner application has been declined.'),
  ('b1000000-0000-4000-8000-000000000035', 'partner.requires_changes', 'IN_APP', 'en', 'Changes requested', 'Your partner application needs to be changed.'),
  ('b1000000-0000-4000-8000-000000000036', 'partner.requires_changes', 'PUSH', 'en', 'Changes requested', 'An administrator is asking for changes.'),
  ('b1000000-0000-4000-8000-000000000037', 'partner.submitted', 'IN_APP', 'en', 'Application sent', 'Your partner application has been sent for review.'),
  ('b1000000-0000-4000-8000-000000000038', 'partner.suspended', 'IN_APP', 'en', 'Partner account suspended', 'Your partner account is suspended. Your offers are no longer visible. Reason: {{reason}}.'),
  ('b1000000-0000-4000-8000-000000000039', 'partner.suspended', 'PUSH', 'en', 'Partner account suspended', 'Your offers are no longer visible. Reason: {{reason}}.'),
  ('b1000000-0000-4000-8000-000000000040', 'social.followed', 'IN_APP', 'en', 'New follower', '{{actorName}} started following you'),
  ('b1000000-0000-4000-8000-000000000041', 'social.followed', 'PUSH', 'en', 'New YeYamo follower', '{{actorName}} started following you'),
  ('b1000000-0000-4000-8000-000000000042', 'user.created', 'IN_APP', 'en', 'Welcome to YeYamo', 'Welcome! Your YeYamo account is ready.'),
  ('b1000000-0000-4000-8000-000000000043', 'user.created', 'EMAIL', 'en', 'Welcome to YeYamo', 'Welcome to YeYamo. Your account is now active.'),
  ('b1000000-0000-4000-8000-000000000044', 'user.password_changed', 'IN_APP', 'en', 'Password changed', 'Your YeYamo password was changed on {{changedAt}}.'),
  ('b1000000-0000-4000-8000-000000000045', 'user.password_changed', 'EMAIL', 'en', 'Your YeYamo password was changed', 'Your YeYamo password was changed on {{changedAt}}. If this was not you, secure your account immediately.'),
  ('b1000000-0000-4000-8000-000000000046', 'user.role_added', 'IN_APP', 'en', 'New role', 'The {{role}} role has been added to your account.'),
  ('b1000000-0000-4000-8000-000000000047', 'TICKET_CONFIRMED', 'IN_APP', 'fr', 'Billet confirmé', 'Votre billet pour « {{eventTitle}} » est confirmé. Retrouvez-le dans YeYamo, onglet Mes billets.'),
  ('b1000000-0000-4000-8000-000000000048', 'TICKET_CONFIRMED', 'IN_APP', 'en', 'Ticket confirmed', 'Your ticket for "{{eventTitle}}" is confirmed. Find it in YeYamo, under My tickets.'),
  ('b1000000-0000-4000-8000-000000000049', 'TICKET_CONFIRMED', 'EMAIL', 'fr', 'Votre billet pour « {{eventTitle}} » est confirmé', 'Votre billet pour « {{eventTitle}} » est confirmé. Ouvrez YeYamo, onglet Mes billets, pour présenter son QR à lentrée. Le QR ne circule jamais par courriel.'),
  ('b1000000-0000-4000-8000-000000000050', 'TICKET_CONFIRMED', 'EMAIL', 'en', 'Your ticket for "{{eventTitle}}" is confirmed', 'Your ticket for "{{eventTitle}}" is confirmed. Open YeYamo, under My tickets, to present its QR code at the entrance. The QR code is never sent by email.')
ON CONFLICT DO NOTHING;
