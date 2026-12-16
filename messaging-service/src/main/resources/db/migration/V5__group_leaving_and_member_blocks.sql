-- C6c phase 3. Quitter un groupe, et bloquer quelqu'un DANS un groupe.
--
-- 1. conversations.archived_at : un groupe que tout le monde a quitté. Il n'est
--    pas supprimé — ses messages restent pour une demande légale ou une
--    restauration — mais plus personne n'y est membre, donc plus personne ne le
--    lit : les lectures passent toutes par une appartenance ACTIVE.
--
-- 2. conversation_blocks : les comptes bloqués DANS cette conversation. Une
--    table par conversation et par personne, indépendante du blocage entre
--    comptes de user-service : bloquer quelqu'un dans un groupe ne dit rien de
--    la relation entre les deux comptes ailleurs dans le produit, et
--    réciproquement.
--
--    `blocked_by` est conservé parce que la levée du blocage est un acte
--    d'administration du groupe : savoir qui a bloqué est ce qui permet d'en
--    répondre.
ALTER TABLE conversations
    ADD COLUMN archived_at TIMESTAMP WITH TIME ZONE;

CREATE TABLE conversation_blocks (
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    user_id VARCHAR(120) NOT NULL,
    blocked_by VARCHAR(120) NOT NULL,
    blocked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (conversation_id, user_id)
);

-- La question posée à chaque ajout de membre : « cette personne est-elle
-- bloquée ici ? ». La clé primaire y répond déjà ; cet index sert la question
-- inverse, « où cette personne est-elle bloquée ? », pour un éventuel
-- nettoyage de compte.
CREATE INDEX idx_conversation_blocks_user ON conversation_blocks(user_id);
