-- AP 3.1 - Six modeles affichent encore un IDENTIFIANT a l'ecran.
--
-- CE QUE CHERCHAIT 3.1. Les codes bruts (BOOKING_CONFIRMED et les autres) sont
-- traites par V16. En relisant l'inventaire complet, le MEME defaut apparait
-- sous une autre forme : six modeles deja en production rendent un identifiant
-- de compte ou un UUID dans le texte lu par la personne.
--
--   user.created IN_APP          « Bienvenue {{userId}}, ... »  -> l'identifiant d'authentification
--   moderation.report.approved   « Le signalement {{reportId}} ... » -> un UUID
--   moderation.report.rejected   « Le signalement {{reportId}} ... » -> un UUID
--   messaging.message.sent x3    « {{senderId}} : ... »         -> l'identifiant de l'expediteur
--
-- Le cas du message prive est le plus net : CP 8.2 a introduit {{actorName}}
-- exactement pour cela, et V12 l'a applique au message de GROUPE -- mais pas au
-- message en tete a tete, reste sur {{senderId}}. La variable {{actorName}}
-- existe deja pour ce type (EventNotificationPolicy.actorFieldsFor, branche
-- « messaging.message.sent » -> senderId) : elle vaut toujours un nom lisible,
-- « Quelqu'un » au pire, jamais un identifiant.
--
-- POURQUOI UN UPDATE. La cle unique porte sur (event_type, channel, locale) :
-- on ne peut donc pas desactiver un modele et en inserer un nouveau pour le meme
-- triplet. Corriger le texte d'un modele deja applique passe forcement par un
-- UPDATE, et V1 comme V2 sont immuables.
--
-- CE QUI REND CET UPDATE SUR. Chaque instruction vise UN identifiant precis ET
-- exige que le texte actuel soit EXACTEMENT celui qui a ete relu. Si quelqu'un a
-- modifie ce modele entre-temps, l'instruction ne touche rien du tout -- elle ne
-- peut pas ecraser un texte qu'elle ne connait pas. C'est l'esprit de la regle
-- « WHERE title = '<code>' » : un UPDATE qui ne peut surprendre personne.
--
-- Sans DELETE, sans TRUNCATE, sans index partiel. Rejouable : une seconde
-- execution ne trouve plus l'ancien texte et ne fait rien.

UPDATE notification_templates
   SET body_template = 'Bienvenue ! Votre compte YeYamo est prêt.'
 WHERE id = '10000000-0000-0000-0000-000000000001'
   AND body_template = 'Bienvenue {{userId}}, votre compte YeYamo est prêt.';

UPDATE notification_templates
   SET body_template = 'Votre signalement a été examiné et retenu. Merci de nous aider à garder YeYamo sain.'
 WHERE id = '10000000-0000-0000-0000-000000000009'
   AND body_template = 'Le signalement {{reportId}} a été approuvé.';

UPDATE notification_templates
   SET body_template = 'Votre signalement a été examiné. Aucune suite n’a été donnée cette fois.'
 WHERE id = '10000000-0000-0000-0000-000000000010'
   AND body_template = 'Le signalement {{reportId}} a été rejeté.';

UPDATE notification_templates
   SET body_template = '{{actorName}} : {{bodyPreview}}'
 WHERE id = '10000000-0000-0000-0000-000000000014'
   AND body_template = '{{senderId}} : {{bodyPreview}}';

UPDATE notification_templates
   SET body_template = '{{actorName}} : {{bodyPreview}}'
 WHERE id = '10000000-0000-0000-0000-000000000015'
   AND body_template = '{{senderId}} : {{bodyPreview}}';

UPDATE notification_templates
   SET body_template = 'Vous avez reçu un nouveau message de {{actorName}} sur YeYamo.'
 WHERE id = '10000000-0000-0000-0000-000000000016'
   AND body_template = 'Vous avez reçu un nouveau message de {{senderId}}.';
