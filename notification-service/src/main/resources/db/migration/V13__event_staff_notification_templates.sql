-- T2-C 6.1 — Les modeles de la notification « ajoute a l'equipe de controle ».
--
-- Le defaut : un compte ajoute a l'equipe de controle d'un evenement ne recevait
-- NI e-mail NI notification. La cause etait en amont -- `StaffInvitationService`
-- n'emettait aucun evenement, et notification-service ne consommait pas
-- `ticket.events` -- mais sans modele, meme corrigee, la chaine se serait
-- arretee ici : `TemplatePort.render` n'aurait rien eu a rendre.
--
-- Trois canaux, parce que la phase en demande trois : in-app, e-mail et push.
-- Chacun est envoye seulement si la personne l'a laisse actif dans ses
-- preferences ; le service ne force rien.
--
-- Variables disponibles : {{eventTitle}}, {{eventDate}} (deja mise en forme a
-- l'heure de Douala par ticket-service), {{role}}, {{eventId}}.
--
-- Idempotente : ON CONFLICT DO NOTHING sur la cle (event_type, channel, locale).

INSERT INTO notification_templates(id,event_type,channel,locale,subject_template,body_template) VALUES
('80000000-0000-0000-0000-000000000001','EVENT_STAFF_INVITED','IN_APP','fr',
 'Équipe de contrôle',
 'Vous avez été ajouté à l''équipe de contrôle de « {{eventTitle}} » ({{eventDate}}). Vous pourrez scanner les billets pendant l''événement.'),
('80000000-0000-0000-0000-000000000002','EVENT_STAFF_INVITED','EMAIL','fr',
 'Vous contrôlez les billets de « {{eventTitle}} »',
 'Vous avez été ajouté à l''équipe de contrôle de « {{eventTitle}} » ({{eventDate}}). Vous pourrez scanner les billets pendant l''événement, depuis YeYamo, écran « Scanner les billets ».'),
('80000000-0000-0000-0000-000000000003','EVENT_STAFF_INVITED','PUSH','fr',
 'Équipe de contrôle',
 'Vous contrôlez les billets de « {{eventTitle}} » ({{eventDate}}).')
ON CONFLICT (event_type, channel, locale) DO NOTHING;
