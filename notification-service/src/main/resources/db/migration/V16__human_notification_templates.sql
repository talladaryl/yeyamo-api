-- AP 3.1 - Plus aucun code brut a l'ecran.
--
-- LE DEFAUT. `JpaTemplateAdapter.render` cherche un modele pour
-- (type, canal, langue), puis (type, canal, fr), puis (default, canal, langue),
-- puis (default, canal, fr). Le modele `default` IN_APP a pour corps
-- {{message}}, et `EventNotificationPolicy.variables` posait
-- `message = notificationType`. Un type sans modele affichait donc son CODE :
-- BOOKING_CONFIRMED, EVENT_REGISTRATION_RECEIVED, et dix-sept autres.
--
-- L'INVENTAIRE. 42 types sont produits, 24 avaient un modele. Les 19 qui n'en
-- avaient pas sont tous ici, en francais et en anglais, sur les canaux dans
-- l'application et notification. Le canal courriel n'en recoit qu'UN,
-- BOOKING_CONFIRMED, parce que la politique de 3.2 n'autorise le courriel
-- immediat que pour le code a usage unique, la securite du compte et la
-- confirmation d'une reservation ou d'un billet.
--
-- LES IDENTIFIANTS, ET LES PERSONNES ANONYMES. Aucun de ces messages ne porte
-- de variable : les charges utiles de ces types ne contiennent que des
-- identifiants (voir NotificationDataWhitelist), et un identifiant a l'ecran
-- est le meme defaut qu'un code brut.
--
-- Aucun ne dit non plus « Quelqu'un » ni « Une personne ». CP 8.2 a introduit
-- {{actorName}} justement pour remplacer ces formules par un nom, et
-- NamedActorTemplatesTest interdit d'en reposer de nouvelles. Or
-- EventNotificationPolicy.actorFieldsFor ne sait resoudre un nom pour AUCUN de
-- ces dix-neuf types : la charge utile ne le porte pas. Les phrases sont donc
-- tournees sans sujet humain -- « Une nouvelle inscription vient d'arriver »
-- plutot que « Quelqu'un vient de s'inscrire ». C'est plus honnete : on ne
-- fait pas semblant de parler de quelqu'un qu'on ne sait pas nommer.
--
-- LES UUID. Nouvel espace de noms a9000000-0000-4000-8000-*, verifie unique
-- contre TOUS les modeles de V1 a V15 (espaces 10000000, 70000000, 80000000 et
-- d0000000). La migration V13 a casse la production avec un UUID en double :
-- ON CONFLICT DO NOTHING ne protege que la cle primaire et la cle unique
-- (event_type, channel, locale), pas une erreur de frappe sur un UUID deja pris.
--
-- Idempotente, sans DELETE, sans TRUNCATE, sans index partiel, et elle
-- n'ecrase AUCUNE valeur existante : ON CONFLICT DO NOTHING laisse intact tout
-- modele deja present.

INSERT INTO notification_templates(id, event_type, channel, locale, subject_template, body_template) VALUES
  ('a9000000-0000-4000-8000-000000000001', 'BOOKING_CONFIRMED', 'IN_APP', 'fr', 'Réservation confirmée', 'C’est confirmé. Votre réservation est bien enregistrée, bon séjour !'),
  ('a9000000-0000-4000-8000-000000000002', 'BOOKING_CONFIRMED', 'IN_APP', 'en', 'Booking confirmed', 'It’s confirmed. Your booking is all set — enjoy!'),
  ('a9000000-0000-4000-8000-000000000003', 'BOOKING_CONFIRMED', 'PUSH', 'fr', 'Réservation confirmée', 'C’est confirmé. Votre réservation est bien enregistrée, bon séjour !'),
  ('a9000000-0000-4000-8000-000000000004', 'BOOKING_CONFIRMED', 'PUSH', 'en', 'Booking confirmed', 'It’s confirmed. Your booking is all set — enjoy!'),
  ('a9000000-0000-4000-8000-000000000005', 'BOOKING_CANCELLED', 'IN_APP', 'fr', 'Réservation annulée', 'Votre réservation a été annulée. Vous pouvez en choisir une autre quand vous voulez.'),
  ('a9000000-0000-4000-8000-000000000006', 'BOOKING_CANCELLED', 'IN_APP', 'en', 'Booking cancelled', 'Your booking has been cancelled. You can pick another one whenever you like.'),
  ('a9000000-0000-4000-8000-000000000007', 'BOOKING_CANCELLED', 'PUSH', 'fr', 'Réservation annulée', 'Votre réservation a été annulée. Vous pouvez en choisir une autre quand vous voulez.'),
  ('a9000000-0000-4000-8000-000000000008', 'BOOKING_CANCELLED', 'PUSH', 'en', 'Booking cancelled', 'Your booking has been cancelled. You can pick another one whenever you like.'),
  ('a9000000-0000-4000-8000-000000000009', 'BOOKING_COMPLETED', 'IN_APP', 'fr', 'Séjour terminé', 'Merci d’avoir réservé avec YeYamo. Racontez-nous comment c’était.'),
  ('a9000000-0000-4000-8000-00000000000a', 'BOOKING_COMPLETED', 'IN_APP', 'en', 'Stay complete', 'Thanks for booking with YeYamo. Tell us how it went.'),
  ('a9000000-0000-4000-8000-00000000000b', 'BOOKING_COMPLETED', 'PUSH', 'fr', 'Séjour terminé', 'Merci d’avoir réservé avec YeYamo. Racontez-nous comment c’était.'),
  ('a9000000-0000-4000-8000-00000000000c', 'BOOKING_COMPLETED', 'PUSH', 'en', 'Stay complete', 'Thanks for booking with YeYamo. Tell us how it went.'),
  ('a9000000-0000-4000-8000-00000000000d', 'EVENT_REGISTRATION_RECEIVED', 'IN_APP', 'fr', 'Nouvelle inscription', 'Une nouvelle inscription vient d’arriver sur votre événement.'),
  ('a9000000-0000-4000-8000-00000000000e', 'EVENT_REGISTRATION_RECEIVED', 'IN_APP', 'en', 'New sign-up', 'A new sign-up has just come in for your event.'),
  ('a9000000-0000-4000-8000-00000000000f', 'EVENT_REGISTRATION_RECEIVED', 'PUSH', 'fr', 'Nouvelle inscription', 'Une nouvelle inscription vient d’arriver sur votre événement.'),
  ('a9000000-0000-4000-8000-000000000010', 'EVENT_REGISTRATION_RECEIVED', 'PUSH', 'en', 'New sign-up', 'A new sign-up has just come in for your event.'),
  ('a9000000-0000-4000-8000-000000000011', 'EVENT_REGISTRATION_CANCELLED', 'IN_APP', 'fr', 'Inscription annulée', 'Une inscription à votre événement a été annulée.'),
  ('a9000000-0000-4000-8000-000000000012', 'EVENT_REGISTRATION_CANCELLED', 'IN_APP', 'en', 'Sign-up cancelled', 'A sign-up for your event has been cancelled.'),
  ('a9000000-0000-4000-8000-000000000013', 'EVENT_REGISTRATION_CANCELLED', 'PUSH', 'fr', 'Inscription annulée', 'Une inscription à votre événement a été annulée.'),
  ('a9000000-0000-4000-8000-000000000014', 'EVENT_REGISTRATION_CANCELLED', 'PUSH', 'en', 'Sign-up cancelled', 'A sign-up for your event has been cancelled.'),
  ('a9000000-0000-4000-8000-000000000015', 'EVENT_INVITATION', 'IN_APP', 'fr', 'Invitation à un événement', 'Une invitation vous attend. Jetez-y un œil.'),
  ('a9000000-0000-4000-8000-000000000016', 'EVENT_INVITATION', 'IN_APP', 'en', 'Event invitation', 'An invitation is waiting for you. Take a look.'),
  ('a9000000-0000-4000-8000-000000000017', 'EVENT_INVITATION', 'PUSH', 'fr', 'Invitation à un événement', 'Une invitation vous attend. Jetez-y un œil.'),
  ('a9000000-0000-4000-8000-000000000018', 'EVENT_INVITATION', 'PUSH', 'en', 'Event invitation', 'An invitation is waiting for you. Take a look.'),
  ('a9000000-0000-4000-8000-000000000019', 'EVENT_CANCELLED', 'IN_APP', 'fr', 'Événement annulé', 'L’organisateur a annulé cet événement. Désolé pour le changement.'),
  ('a9000000-0000-4000-8000-00000000001a', 'EVENT_CANCELLED', 'IN_APP', 'en', 'Event cancelled', 'The organiser has cancelled this event. Sorry for the change.'),
  ('a9000000-0000-4000-8000-00000000001b', 'EVENT_CANCELLED', 'PUSH', 'fr', 'Événement annulé', 'L’organisateur a annulé cet événement. Désolé pour le changement.'),
  ('a9000000-0000-4000-8000-00000000001c', 'EVENT_CANCELLED', 'PUSH', 'en', 'Event cancelled', 'The organiser has cancelled this event. Sorry for the change.'),
  ('a9000000-0000-4000-8000-00000000001d', 'EVENT_COMPLETED', 'IN_APP', 'fr', 'Événement terminé', 'Merci d’y avoir participé. À bientôt pour le prochain.'),
  ('a9000000-0000-4000-8000-00000000001e', 'EVENT_COMPLETED', 'IN_APP', 'en', 'Event finished', 'Thanks for coming along. See you at the next one.'),
  ('a9000000-0000-4000-8000-00000000001f', 'EVENT_COMPLETED', 'PUSH', 'fr', 'Événement terminé', 'Merci d’y avoir participé. À bientôt pour le prochain.'),
  ('a9000000-0000-4000-8000-000000000020', 'EVENT_COMPLETED', 'PUSH', 'en', 'Event finished', 'Thanks for coming along. See you at the next one.'),
  ('a9000000-0000-4000-8000-000000000021', 'CULTURE_CONTRIBUTION_APPROVED', 'IN_APP', 'fr', 'Contribution publiée', 'Votre contribution est en ligne. Merci de faire vivre la culture camerounaise.'),
  ('a9000000-0000-4000-8000-000000000022', 'CULTURE_CONTRIBUTION_APPROVED', 'IN_APP', 'en', 'Contribution published', 'Your contribution is live. Thank you for keeping Cameroonian culture alive.'),
  ('a9000000-0000-4000-8000-000000000023', 'CULTURE_CONTRIBUTION_APPROVED', 'PUSH', 'fr', 'Contribution publiée', 'Votre contribution est en ligne. Merci de faire vivre la culture camerounaise.'),
  ('a9000000-0000-4000-8000-000000000024', 'CULTURE_CONTRIBUTION_APPROVED', 'PUSH', 'en', 'Contribution published', 'Your contribution is live. Thank you for keeping Cameroonian culture alive.'),
  ('a9000000-0000-4000-8000-000000000025', 'CULTURE_CONTRIBUTION_REJECTED', 'IN_APP', 'fr', 'Contribution non retenue', 'Votre contribution n’a pas été retenue cette fois. N’hésitez pas à en proposer une autre.'),
  ('a9000000-0000-4000-8000-000000000026', 'CULTURE_CONTRIBUTION_REJECTED', 'IN_APP', 'en', 'Contribution not kept', 'Your contribution was not kept this time. Feel free to send another one.'),
  ('a9000000-0000-4000-8000-000000000027', 'CULTURE_CONTRIBUTION_REJECTED', 'PUSH', 'fr', 'Contribution non retenue', 'Votre contribution n’a pas été retenue cette fois. N’hésitez pas à en proposer une autre.'),
  ('a9000000-0000-4000-8000-000000000028', 'CULTURE_CONTRIBUTION_REJECTED', 'PUSH', 'en', 'Contribution not kept', 'Your contribution was not kept this time. Feel free to send another one.'),
  ('a9000000-0000-4000-8000-000000000029', 'TRANSLATION_VERIFIED', 'IN_APP', 'fr', 'Traduction validée', 'Votre traduction a été vérifiée et publiée. Merci !'),
  ('a9000000-0000-4000-8000-00000000002a', 'TRANSLATION_VERIFIED', 'IN_APP', 'en', 'Translation verified', 'Your translation has been checked and published. Thank you!'),
  ('a9000000-0000-4000-8000-00000000002b', 'TRANSLATION_VERIFIED', 'PUSH', 'fr', 'Traduction validée', 'Votre traduction a été vérifiée et publiée. Merci !'),
  ('a9000000-0000-4000-8000-00000000002c', 'TRANSLATION_VERIFIED', 'PUSH', 'en', 'Translation verified', 'Your translation has been checked and published. Thank you!'),
  ('a9000000-0000-4000-8000-00000000002d', 'CHALLENGE_STARTED', 'IN_APP', 'fr', 'Défi commencé', 'Votre défi est lancé. Bonne chance !'),
  ('a9000000-0000-4000-8000-00000000002e', 'CHALLENGE_STARTED', 'IN_APP', 'en', 'Challenge started', 'Your challenge is under way. Good luck!'),
  ('a9000000-0000-4000-8000-00000000002f', 'CHALLENGE_STARTED', 'PUSH', 'fr', 'Défi commencé', 'Votre défi est lancé. Bonne chance !'),
  ('a9000000-0000-4000-8000-000000000030', 'CHALLENGE_STARTED', 'PUSH', 'en', 'Challenge started', 'Your challenge is under way. Good luck!'),
  ('a9000000-0000-4000-8000-000000000031', 'CHALLENGE_RESULT', 'IN_APP', 'fr', 'Résultat du défi', 'Votre résultat est disponible. Venez le découvrir.'),
  ('a9000000-0000-4000-8000-000000000032', 'CHALLENGE_RESULT', 'IN_APP', 'en', 'Challenge result', 'Your result is ready. Come and see it.'),
  ('a9000000-0000-4000-8000-000000000033', 'CHALLENGE_RESULT', 'PUSH', 'fr', 'Résultat du défi', 'Votre résultat est disponible. Venez le découvrir.'),
  ('a9000000-0000-4000-8000-000000000034', 'CHALLENGE_RESULT', 'PUSH', 'en', 'Challenge result', 'Your result is ready. Come and see it.'),
  ('a9000000-0000-4000-8000-000000000035', 'ARTWORK_LIKED', 'IN_APP', 'fr', 'Une œuvre a plu', 'Une de vos œuvres vient de recevoir un j’aime.'),
  ('a9000000-0000-4000-8000-000000000036', 'ARTWORK_LIKED', 'IN_APP', 'en', 'Someone liked your work', 'One of your pieces has just been liked.'),
  ('a9000000-0000-4000-8000-000000000037', 'ARTWORK_LIKED', 'PUSH', 'fr', 'Une œuvre a plu', 'Une de vos œuvres vient de recevoir un j’aime.'),
  ('a9000000-0000-4000-8000-000000000038', 'ARTWORK_LIKED', 'PUSH', 'en', 'Someone liked your work', 'One of your pieces has just been liked.'),
  ('a9000000-0000-4000-8000-000000000039', 'ARTWORK_SOLD', 'IN_APP', 'fr', 'Œuvre vendue', 'Félicitations, une de vos œuvres a trouvé preneur.'),
  ('a9000000-0000-4000-8000-00000000003a', 'ARTWORK_SOLD', 'IN_APP', 'en', 'Artwork sold', 'Congratulations — one of your pieces has found a buyer.'),
  ('a9000000-0000-4000-8000-00000000003b', 'ARTWORK_SOLD', 'PUSH', 'fr', 'Œuvre vendue', 'Félicitations, une de vos œuvres a trouvé preneur.'),
  ('a9000000-0000-4000-8000-00000000003c', 'ARTWORK_SOLD', 'PUSH', 'en', 'Artwork sold', 'Congratulations — one of your pieces has found a buyer.'),
  ('a9000000-0000-4000-8000-00000000003d', 'ARTWORK_ORDER_CREATED', 'IN_APP', 'fr', 'Nouvelle commande', 'Vous avez reçu une commande. Préparez-la quand vous voulez.'),
  ('a9000000-0000-4000-8000-00000000003e', 'ARTWORK_ORDER_CREATED', 'IN_APP', 'en', 'New order', 'You have received an order. Get it ready whenever you like.'),
  ('a9000000-0000-4000-8000-00000000003f', 'ARTWORK_ORDER_CREATED', 'PUSH', 'fr', 'Nouvelle commande', 'Vous avez reçu une commande. Préparez-la quand vous voulez.'),
  ('a9000000-0000-4000-8000-000000000040', 'ARTWORK_ORDER_CREATED', 'PUSH', 'en', 'New order', 'You have received an order. Get it ready whenever you like.'),
  ('a9000000-0000-4000-8000-000000000041', 'ARTWORK_ORDER_UPDATED', 'IN_APP', 'fr', 'Commande mise à jour', 'Le suivi de votre commande a changé.'),
  ('a9000000-0000-4000-8000-000000000042', 'ARTWORK_ORDER_UPDATED', 'IN_APP', 'en', 'Order updated', 'Your order has moved on a step.'),
  ('a9000000-0000-4000-8000-000000000043', 'ARTWORK_ORDER_UPDATED', 'PUSH', 'fr', 'Commande mise à jour', 'Le suivi de votre commande a changé.'),
  ('a9000000-0000-4000-8000-000000000044', 'ARTWORK_ORDER_UPDATED', 'PUSH', 'en', 'Order updated', 'Your order has moved on a step.'),
  ('a9000000-0000-4000-8000-000000000045', 'ARTISAN_FOLLOWED', 'IN_APP', 'fr', 'Nouvel abonné', 'Votre travail a un nouvel abonné.'),
  ('a9000000-0000-4000-8000-000000000046', 'ARTISAN_FOLLOWED', 'IN_APP', 'en', 'New follower', 'Your work has a new follower.'),
  ('a9000000-0000-4000-8000-000000000047', 'ARTISAN_FOLLOWED', 'PUSH', 'fr', 'Nouvel abonné', 'Votre travail a un nouvel abonné.'),
  ('a9000000-0000-4000-8000-000000000048', 'ARTISAN_FOLLOWED', 'PUSH', 'en', 'New follower', 'Your work has a new follower.'),
  ('a9000000-0000-4000-8000-000000000049', 'AUTHENTICITY_VERIFIED', 'IN_APP', 'fr', 'Authenticité vérifiée', 'Votre authenticité a été vérifiée. Le badge est visible sur votre profil.'),
  ('a9000000-0000-4000-8000-00000000004a', 'AUTHENTICITY_VERIFIED', 'IN_APP', 'en', 'Authenticity verified', 'Your authenticity has been verified. The badge now shows on your profile.'),
  ('a9000000-0000-4000-8000-00000000004b', 'AUTHENTICITY_VERIFIED', 'PUSH', 'fr', 'Authenticité vérifiée', 'Votre authenticité a été vérifiée. Le badge est visible sur votre profil.'),
  ('a9000000-0000-4000-8000-00000000004c', 'AUTHENTICITY_VERIFIED', 'PUSH', 'en', 'Authenticity verified', 'Your authenticity has been verified. The badge now shows on your profile.'),
  ('a9000000-0000-4000-8000-00000000004d', 'BOOKING_CONFIRMED', 'EMAIL', 'fr', 'Votre réservation YeYamo est confirmée', 'C’est confirmé. Votre réservation est bien enregistrée, bon séjour !'),
  ('a9000000-0000-4000-8000-00000000004e', 'BOOKING_CONFIRMED', 'EMAIL', 'en', 'Your YeYamo booking is confirmed', 'It’s confirmed. Your booking is all set — enjoy!'),
  ('a9000000-0000-4000-8000-00000000004f', 'default', 'IN_APP', 'en', 'YeYamo', '{{message}}'),
  ('a9000000-0000-4000-8000-000000000050', 'default', 'PUSH', 'en', 'YeYamo', '{{message}}'),
  ('a9000000-0000-4000-8000-000000000051', 'default', 'EMAIL', 'en', 'YeYamo notification', '{{message}}')
ON CONFLICT DO NOTHING;
