-- AP 3.2 - L'interrupteur du resume hebdomadaire.
--
-- POURQUOI UNE COLONNE DE PLUS. Le resume ne partait que si `email_enabled`
-- etait vrai. Refuser le resume obligeait donc a couper TOUS les courriels,
-- c'est-a-dire aussi la confirmation d'une reservation et l'alerte de securite --
-- les deux seuls qu'il faut absolument recevoir. Un interrupteur propre separe
-- les deux choix, et c'est lui que l'ecran Parametres > Notifications pilote.
--
-- LE REMPLISSAGE. `ADD COLUMN` ne remplit rien, sauf avec DEFAULT : depuis
-- PostgreSQL 11, `ADD COLUMN ... NOT NULL DEFAULT` ecrit la valeur par defaut
-- pour les lignes existantes, sans reecrire la table. Aucun rattrapage separe
-- n'est donc necessaire ici -- c'est la seule forme d'ADD COLUMN pour laquelle
-- c'est vrai, et c'est pour cela qu'elle est ecrite ainsi.
--
-- VRAI PAR DEFAUT, et c'est sans consequence : le resume exige aussi
-- `email_enabled` et une adresse, et il exige en plus sept jours sans activite et
-- des notifications non lues. Un compte existant ne recoit donc rien du seul fait
-- de cette colonne.
--
-- Idempotente (IF NOT EXISTS), sans DELETE, sans TRUNCATE, sans index partiel, et
-- elle n'ecrase aucune valeur existante : la colonne n'existait pas.
--
-- Cette migration ne touche NI `notifications` NI `notification_deliveries`.

ALTER TABLE notification_preferences
    ADD COLUMN IF NOT EXISTS weekly_digest_enabled BOOLEAN NOT NULL DEFAULT TRUE;
