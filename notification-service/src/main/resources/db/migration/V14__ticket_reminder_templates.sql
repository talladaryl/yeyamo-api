-- T2-C 8.1 — Les modeles du rappel J-2.
--
-- Variables disponibles, toutes posees par ticket-service : {{eventTitle}},
-- {{eventDate}} et {{eventTime}} (deja mises en forme a l'heure de Douala, car
-- un modele ne sait pas ecrire un instant), {{locationName}}, {{category}}.
--
-- In-app et e-mail, comme la phase le demande. Chacun n'est envoye que si la
-- personne l'a laisse actif dans ses preferences.
--
-- Identifiants : plage `d0000000-...`, comme V13 et pour la meme raison. La
-- plage `80000000-...` appartient a V8.
--
-- Idempotente : ON CONFLICT DO NOTHING sur la cle metier reelle de la table,
-- `uk_notification_template UNIQUE(event_type, channel, locale)` (V1:21).

INSERT INTO notification_templates(id,event_type,channel,locale,subject_template,body_template) VALUES
('d0000000-0000-0000-0000-000000000011','TICKET_REMINDER','IN_APP','fr',
 'Rappel : {{eventTitle}}',
 'Rappel : {{eventTitle}} a lieu le {{eventDate}} à {{eventTime}}, {{locationName}}. Votre billet {{category}} est dans YeYamo, onglet Mes billets.'),
('d0000000-0000-0000-0000-000000000012','TICKET_REMINDER','EMAIL','fr',
 'Rappel : {{eventTitle}} a lieu dans 2 jours',
 'Rappel : {{eventTitle}} a lieu le {{eventDate}} à {{eventTime}}, {{locationName}}. Votre billet {{category}} est dans YeYamo, onglet Mes billets.')
ON CONFLICT (event_type, channel, locale) DO NOTHING;
