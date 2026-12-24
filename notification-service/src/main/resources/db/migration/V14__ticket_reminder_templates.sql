-- T2-C 8.1 — Les modeles du rappel J-2.
--
-- Variables disponibles, toutes posees par ticket-service : {{eventTitle}},
-- {{eventDate}} et {{eventTime}} (deja mises en forme a l'heure de Douala, car
-- un modele ne sait pas ecrire un instant), {{locationName}}, {{category}}.
--
-- In-app et e-mail, comme la phase le demande. Chacun n'est envoye que si la
-- personne l'a laisse actif dans ses preferences.
--
-- Idempotente : ON CONFLICT DO NOTHING sur (event_type, channel, locale).

INSERT INTO notification_templates(id,event_type,channel,locale,subject_template,body_template) VALUES
('80000000-0000-0000-0000-000000000011','TICKET_REMINDER','IN_APP','fr',
 'Rappel : {{eventTitle}}',
 'Rappel : {{eventTitle}} a lieu le {{eventDate}} à {{eventTime}}, {{locationName}}. Votre billet {{category}} est dans YeYamo, onglet Mes billets.'),
('80000000-0000-0000-0000-000000000012','TICKET_REMINDER','EMAIL','fr',
 'Rappel : {{eventTitle}} a lieu dans 2 jours',
 'Rappel : {{eventTitle}} a lieu le {{eventDate}} à {{eventTime}}, {{locationName}}. Votre billet {{category}} est dans YeYamo, onglet Mes billets.')
ON CONFLICT (event_type, channel, locale) DO NOTHING;
