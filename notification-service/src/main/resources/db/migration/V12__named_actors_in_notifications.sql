-- ============================================================================
-- CP 8.3 — des noms, pas des identifiants.
--
-- Constat de Daryl : « 52 vous avez reçu un message », « 1 vous avez un nouvel
-- abonné ». Les modèles substituaient des identifiants bruts — {{senderId}},
-- {{userId}}, {{reportId}} — parce qu'aucun événement ne portait de nom et
-- qu'aucune route ne permettait d'en résoudre un.
--
-- `EventNotificationPolicy` fournit désormais `{{actorName}}`, qui vaut toujours
-- un nom lisible : celui porté par l'événement, celui résolu par
-- `ActorNameResolver`, ou « Quelqu'un » au pire. Jamais un identifiant.
--
-- Formulations : le sujet en tête, comme demandé. Les messages anonymes
-- (« Une personne a aimé votre publication ») nomment maintenant l'auteur.
--
-- Rejouable : chaque UPDATE est borné par son type d'événement, son canal et sa
-- langue. Aucune ligne n'est créée ni supprimée ici — seuls les libellés
-- changent, et les relancer donne le même résultat.
-- ============================================================================

-- ─── Messagerie ─────────────────────────────────────────────────────────────
-- Un message de groupe nomme le groupe ; une conversation à deux n'en a pas
-- besoin, son nom est celui de l'autre personne. `conversationTitle` n'est
-- renseigné que pour un groupe (messaging-service, `messagePayload`), donc le
-- modèle du groupe n'est utilisé que là où il a un sens.
UPDATE notification_templates
   SET subject_template = 'Nouveau message',
       body_template = '{{actorName}} vous a envoyé un message'
 WHERE event_type = 'messaging.message.sent' AND channel = 'IN_APP' AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Nouveau message YeYamo',
       body_template = '{{actorName}} vous a envoyé un message'
 WHERE event_type = 'messaging.message.sent' AND channel = 'PUSH' AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Nouveau message de {{actorName}}',
       body_template = '{{actorName}} vous a envoyé un message sur YeYamo.'
 WHERE event_type = 'messaging.message.sent' AND channel = 'EMAIL' AND locale = 'fr';

-- ─── Abonnement ─────────────────────────────────────────────────────────────
UPDATE notification_templates
   SET subject_template = 'Nouvel abonné',
       body_template = '{{actorName}} a commencé à vous suivre'
 WHERE event_type = 'social.followed' AND channel = 'IN_APP' AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Nouvel abonné YeYamo',
       body_template = '{{actorName}} a commencé à vous suivre'
 WHERE event_type = 'social.followed' AND channel = 'PUSH' AND locale = 'fr';

-- ─── Interactions ───────────────────────────────────────────────────────────
UPDATE notification_templates
   SET subject_template = 'Nouvelle mention J''aime',
       body_template = '{{actorName}} a aimé votre publication'
 WHERE event_type = 'interaction.like.added' AND channel IN ('IN_APP','PUSH') AND locale = 'fr';

-- `interaction.comment.created` n'est notifié QUE lorsqu'il répond à un
-- commentaire (`EventNotificationPolicy.replyRecipient` exige
-- `parentAuthorId`) : le libellé dit donc la réponse, et non le commentaire.
UPDATE notification_templates
   SET subject_template = 'Nouvelle réponse',
       body_template = '{{actorName}} a répondu à votre commentaire'
 WHERE event_type = 'interaction.comment.created' AND channel IN ('IN_APP','PUSH') AND locale = 'fr';

UPDATE notification_templates
   SET subject_template = 'Publication partagée',
       body_template = '{{actorName}} a partagé votre publication'
 WHERE event_type = 'interaction.post.shared' AND channel IN ('IN_APP','PUSH') AND locale = 'fr';

-- ─── Les autres identifiants affichés ───────────────────────────────────────
-- « Bienvenue 52 » : l'identifiant du compte servait de nom de bienvenue.
UPDATE notification_templates
   SET body_template = 'Bienvenue sur YeYamo, votre compte est prêt.'
 WHERE event_type = 'user.created' AND channel = 'IN_APP' AND locale = 'fr';

-- « Le signalement 7f3a… a été approuvé » : un identifiant technique n'apprend
-- rien à la personne qui a signalé.
UPDATE notification_templates
   SET body_template = 'Votre signalement a été examiné et retenu.'
 WHERE event_type = 'moderation.report.approved' AND channel = 'IN_APP' AND locale = 'fr';

UPDATE notification_templates
   SET body_template = 'Votre signalement a été examiné et n''a pas été retenu.'
 WHERE event_type = 'moderation.report.rejected' AND channel = 'IN_APP' AND locale = 'fr';

-- ─── Le modèle du message de groupe ─────────────────────────────────────────
-- Nouveau type d'événement logique, servi par le même `messaging.message.sent`
-- quand la conversation est un groupe. Inséré, jamais écrasé.
INSERT INTO notification_templates(id,event_type,channel,locale,subject_template,body_template) VALUES
('10000000-0000-0000-0000-000000000030','messaging.group.message.sent','IN_APP','fr','Nouveau message de groupe','{{actorName}} a écrit dans {{conversationTitle}}'),
('10000000-0000-0000-0000-000000000031','messaging.group.message.sent','PUSH','fr','Nouveau message de groupe','{{actorName}} a écrit dans {{conversationTitle}}'),
('10000000-0000-0000-0000-000000000032','messaging.group.message.sent','EMAIL','fr','Nouveau message dans {{conversationTitle}}','{{actorName}} a écrit dans {{conversationTitle}} sur YeYamo.')
ON CONFLICT (id) DO NOTHING;
