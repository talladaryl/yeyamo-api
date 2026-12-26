-- T2-D 5.1 - Les modeles de l'invitation adressee a quelqu'un SANS compte.
--
-- CE QUI MANQUAIT
-- `StaffInvitationService` refusait l'invitation quand aucun compte ne portait
-- l'adresse (404 STAFF_ACCOUNT_NOT_FOUND). Elle est desormais gardee en attente
-- et un courriel part, pour que la personne sache qu'elle doit creer son compte
-- AVEC CETTE ADRESSE. Sans modele, la chaine s'arreterait ici.
--
-- LE DESTINATAIRE
-- Il n'y a pas de compte : l'identifiant de l'invitation tient lieu de
-- destinataire, et c'est l'adresse portee par l'evenement qui recoit le
-- courriel. La notification dans l'application qui en resulte n'est lisible par
-- personne -- aucun compte ne porte cet identifiant -- et c'est assume : le
-- canal qui compte ici est le courriel.
--
-- Variables : {{eventTitle}}, {{eventDate}} (mise en forme a l'heure de Douala
-- par ticket-service), {{role}}, {{eventId}}, {{expiresAt}}.
--
-- IDENTIFIANTS : plage `d0000000-...-0021` et suivantes. V13 occupe `-0001` a
-- `-0003`, V14 `-0011` et `-0012`. Cette plage n'est utilisee par AUCUNE autre
-- migration -- la verification est faite par
-- `MigrationSeedIdentifiersAreUniqueTest`, ecrit apres l'incident ou V13 avait
-- repris deux identifiants de V8 et empeche le service de demarrer.
--
-- Idempotente : ON CONFLICT DO NOTHING sur la cle METIER reelle de la table,
-- `uk_notification_template UNIQUE(event_type, channel, locale)` (V1:21).

INSERT INTO notification_templates(id,event_type,channel,locale,subject_template,body_template) VALUES
('d0000000-0000-0000-0000-000000000021','EVENT_STAFF_INVITATION_PENDING','EMAIL','fr',
 'Invitation à l''équipe de contrôle',
 'Vous êtes invité à rejoindre l''équipe de contrôle de {{eventTitle}} sur YeYamo. Créez votre compte avec cette adresse pour accéder au scan.'),
('d0000000-0000-0000-0000-000000000022','EVENT_STAFF_INVITATION_PENDING','IN_APP','fr',
 'Invitation à l''équipe de contrôle',
 'Vous êtes invité à rejoindre l''équipe de contrôle de {{eventTitle}} sur YeYamo. Créez votre compte avec cette adresse pour accéder au scan.'),
('d0000000-0000-0000-0000-000000000023','EVENT_STAFF_INVITATION_PENDING','PUSH','fr',
 'Invitation à l''équipe de contrôle',
 'Vous êtes invité à rejoindre l''équipe de contrôle de {{eventTitle}} sur YeYamo.')
ON CONFLICT (event_type, channel, locale) DO NOTHING;
