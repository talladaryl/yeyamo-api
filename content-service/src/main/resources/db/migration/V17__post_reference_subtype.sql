-- T2-C 2.4 et 7.2 — Le sous-type d'une reference : sortie ou evenement.
--
-- Le defaut : une sortie et un evenement vivent dans la MEME table cote
-- event-service, et une publication qui les reference porte donc le meme
-- `reference_type = 'EVENT'`. La carte du fil affichait « Voir l'evenement »
-- dans les deux cas, y compris pour une sortie -- dont la vraie destination est
-- son groupe de discussion.
--
-- `reference_subtype` porte `OUTING` ou `EVENT` pour une reference `EVENT`, et
-- reste nul partout ailleurs : les autres types n'en ont pas besoin.
--
-- Pas de reprise de donnees ici : les deux publications existantes referencent
-- des sorties, mais c'est event-service qui sait lesquelles, pas cette base. Le
-- rattrapage de publication de la phase 7.3 reemet `event.published` avec
-- `activityKind`, ce qui renseigne le sous-type a ce moment-la. Une publication
-- sans sous-type garde le libelle d'avant : aucune regression.
--
-- Idempotente : ADD COLUMN IF NOT EXISTS, aucune donnee touchee.

ALTER TABLE content_posts ADD COLUMN IF NOT EXISTS reference_subtype VARCHAR(32);
