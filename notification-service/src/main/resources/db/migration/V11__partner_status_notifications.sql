-- P3 : chaque decision sur un dossier partenaire se dit en francais, motif compris.
-- Les variables disponibles sont les champs de la charge utile de l'evenement
-- (`legalName`, `reason`, `status`, `previousStatus`, `link`).

UPDATE notification_templates
   SET subject_template = 'Dossier valide',
       body_template = 'Votre dossier partenaire est valide. Vous pouvez publier vos offres.'
 WHERE event_type = 'partner.approved' AND channel = 'IN_APP' AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Dossier refuse',
       body_template = 'Votre dossier partenaire a ete refuse : {{reason}}.'
 WHERE event_type = 'partner.rejected' AND channel = 'IN_APP' AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Dossier a completer',
       body_template = 'Un administrateur demande des complements : {{reason}}.'
 WHERE event_type = 'partner.needs_info' AND channel = 'IN_APP' AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Modifications demandees',
       body_template = 'Un administrateur demande des modifications : {{reason}}.'
 WHERE event_type = 'partner.requires_changes' AND channel = 'IN_APP' AND locale = 'fr';

INSERT INTO notification_templates(id, event_type, channel, locale, subject_template, body_template) VALUES
('10000000-0000-0000-0000-000000000101', 'partner.suspended', 'IN_APP', 'fr',
 'Compte partenaire suspendu',
 'Votre compte partenaire est suspendu. Vos offres ne sont plus visibles. Motif : {{reason}}.'),
('10000000-0000-0000-0000-000000000102', 'partner.reinstated', 'IN_APP', 'fr',
 'Compte partenaire reactive',
 'Votre compte partenaire est reactive. Vos offres sont de nouveau visibles. Motif : {{reason}}.'),
('10000000-0000-0000-0000-000000000103', 'partner.suspended', 'PUSH', 'fr',
 'Compte partenaire suspendu',
 'Vos offres ne sont plus visibles. Motif : {{reason}}.'),
('10000000-0000-0000-0000-000000000104', 'partner.reinstated', 'PUSH', 'fr',
 'Compte partenaire reactive',
 'Vos offres sont de nouveau visibles.'),
('10000000-0000-0000-0000-000000000105', 'partner.approved', 'PUSH', 'fr',
 'Dossier valide',
 'Votre dossier partenaire est valide. Vous pouvez publier vos offres.'),
('10000000-0000-0000-0000-000000000106', 'partner.needs_info', 'PUSH', 'fr',
 'Dossier a completer',
 'Un administrateur demande des complements.'),
('10000000-0000-0000-0000-000000000107', 'partner.rejected', 'PUSH', 'fr',
 'Dossier refuse',
 'Votre dossier partenaire a ete refuse.'),
('10000000-0000-0000-0000-000000000108', 'partner.requires_changes', 'PUSH', 'fr',
 'Modifications demandees',
 'Un administrateur demande des modifications.');
