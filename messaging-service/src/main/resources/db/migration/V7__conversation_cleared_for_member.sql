-- C6 0.1. « Supprimer la conversation », pour soi seul.
--
-- Un instant par MEMBRE, et non un drapeau : la conversation doit réapparaître
-- dès qu'un nouveau message arrive. La boîte de réception compare donc
-- `conversations.last_message_at` à ce repère — plus récent, la conversation
-- revient ; plus ancien ou absent, elle reste cachée.
--
-- Rien n'est supprimé, et les autres membres ne sont pas touchés : c'est la
-- différence avec « Quitter le groupe », qui met fin à l'appartenance et fait
-- partir un message système.
ALTER TABLE conversation_members
    ADD COLUMN cleared_at TIMESTAMP WITH TIME ZONE;
