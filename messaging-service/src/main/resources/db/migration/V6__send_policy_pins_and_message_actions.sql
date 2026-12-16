-- C6c phase 4. Qui peut écrire dans un groupe, et ce qu'on peut faire d'un
-- message : l'épingler, le transférer, le supprimer pour soi seul.
--
-- 1. conversations.send_policy : « Tous les membres » par défaut, donc aucune
--    conversation existante ne change de comportement. NOT NULL : « inconnu »
--    n'a pas de sens pour une règle d'écriture, et le service doit pouvoir
--    trancher sans deviner.
--
-- 2. messages.pinned_at / pinned_by : l'épinglage d'un message. L'instant plutôt
--    qu'un booléen, parce que la limite de trois remplace LE PLUS ANCIEN : sans
--    date, il n'y a pas d'ordre. `pinned_by` dit qui a épinglé, ce qui permet
--    d'en répondre dans un groupe.
--
-- 3. messages.forwarded_from_message_id : la mention « Transféré ». Le message
--    d'origine est conservé comme référence, mais rien n'oblige qu'il existe
--    encore : pas de clé étrangère, pour qu'une suppression côté source ne fasse
--    pas échouer la lecture du transfert.
--
-- 4. message_hidden_for : « Supprimer pour moi ». Le message reste intact pour
--    tout le monde ; seule cette table dit à qui il ne doit plus être servi.
--    C'est l'inverse de `messages.deleted_at`, qui, lui, efface le contenu pour
--    tous.
ALTER TABLE conversations
    ADD COLUMN send_policy VARCHAR(20) NOT NULL DEFAULT 'ALL_MEMBERS';

ALTER TABLE messages
    ADD COLUMN pinned_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN pinned_by VARCHAR(120),
    ADD COLUMN forwarded_from_message_id UUID;

-- Partiel : seuls les messages épinglés sont lus par cet index, et ils sont au
-- plus trois par conversation.
CREATE INDEX idx_messages_conversation_pinned
    ON messages (conversation_id, pinned_at DESC)
    WHERE pinned_at IS NOT NULL;

CREATE TABLE message_hidden_for (
    message_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id VARCHAR(120) NOT NULL,
    hidden_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (message_id, user_id)
);

-- La question posée à chaque lecture d'historique : « que dois-je cacher à
-- cette personne ? ».
CREATE INDEX idx_message_hidden_for_user ON message_hidden_for(user_id);
