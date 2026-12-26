-- Les invitations d'equipe adressees a quelqu'un qui n'a pas encore de compte (T2-D 5.1).
--
-- CE QUI MANQUAIT
-- `StaffInvitationService.invite` levait STAFF_ACCOUNT_NOT_FOUND quand aucun
-- compte ne portait l'adresse : l'organisateur ne pouvait pas inviter son
-- equipe avant qu'elle s'inscrive, et surtout la reponse DISAIT a qui demande
-- si une adresse a un compte YeYamo ou non. L'invitation est desormais gardee
-- ici, et devient une affectation des que le compte existe.
--
-- POURQUOI UNE EMPREINTE ET NON L'ADRESSE
-- Le cahier demande « e-mail normalise ». La normalisation est bien celle du
-- cahier -- minuscules, espaces retires --, mais c'est son EMPREINTE SHA-256 qui
-- est conservee, pas l'adresse. La comparaison a la creation d'un compte marche
-- a l'identique : on empreinte l'adresse recue et on compare. L'adresse en
-- clair, elle, n'est utile qu'a l'instant de l'envoi du courriel, et ce service
-- l'a deja a ce moment-la. Une copie de cette table ne donne donc aucune liste
-- d'adresses invitees -- c'est le seul ecart au cahier, et il va dans le sens de
-- la consigne « aucune adresse dans les journaux ».
--
-- EXPIRATION
-- `expires_at` vaut la FIN de l'evenement : au-dela, l'invitation ne peut plus
-- devenir une affectation. C'est une comparaison de dates a la lecture, pas une
-- tache planifiee -- la meme mecanique que la fenetre de controle de T2-C.
--
-- Idempotente, sans DELETE ni TRUNCATE. TIMESTAMP WITH TIME ZONE, pas
-- TIMESTAMPTZ : H2 refuse le second. Aucun index partiel : H2 n'en a pas.
CREATE TABLE IF NOT EXISTS pending_staff_invitations (
    id UUID PRIMARY KEY,
    event_id VARCHAR(60) NOT NULL,
    -- SHA-256, en hexadecimal minuscule, de l'adresse normalisee.
    email_hash VARCHAR(64) NOT NULL,
    role VARCHAR(40) NOT NULL,
    status VARCHAR(20) NOT NULL,
    partner_id VARCHAR(60) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at TIMESTAMP WITH TIME ZONE,
    consumed_auth_user_id VARCHAR(120),
    CONSTRAINT uk_pending_staff_invitation UNIQUE (event_id, email_hash)
);

-- La lecture du consommateur : « une invitation en attente pour cette
-- empreinte ». Elle ne connait pas l'evenement, donc l'empreinte seule indexe.
CREATE INDEX IF NOT EXISTS idx_pending_staff_invitation_hash
    ON pending_staff_invitations (email_hash, status);
