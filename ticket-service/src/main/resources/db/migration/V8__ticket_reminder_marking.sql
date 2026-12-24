-- T2-C 8.2 — La trace d'un rappel J-2, un par billet.
--
-- Le defaut : aucun rappel n'existait. Un billet obtenu des semaines a l'avance
-- restait dans « Mes billets » sans que rien ne vienne rappeler la date, et le
-- titulaire pouvait simplement oublier l'evenement.
--
-- Pourquoi une colonne sur `tickets` et non une table a part : le marquage doit
-- etre pose dans la MEME transaction que la decision d'envoyer, et il doit
-- pouvoir servir de verrou. Un `UPDATE ... WHERE id = ? AND reminder_sent_at IS
-- NULL` ne modifie une ligne QUE pour la premiere instance qui l'execute : deux
-- instances de ticket-service, ou un redemarrage au milieu du traitement,
-- n'envoient donc jamais deux fois le meme rappel. Une table separee aurait
-- demande une contrainte d'unicite et un rattrapage en cas d'echec partiel ;
-- cette colonne suffit et se lit d'un coup d'oeil.
--
-- L'index porte sur (status, event_id), les deux colonnes que la tache lit. Il
-- n'est PAS partiel : un `WHERE reminder_sent_at IS NULL` serait plus etroit,
-- mais H2 -- la base des tests de migration -- ne connait pas les index partiels,
-- et une migration doit s'appliquer a l'identique partout. Le gain etait
-- marginal ; la portabilite ne l'est pas.
--
-- Idempotente : ADD COLUMN IF NOT EXISTS, CREATE INDEX IF NOT EXISTS, aucune
-- donnee touchee. Au 24/12/2026 la production ne compte aucun billet.

ALTER TABLE tickets ADD COLUMN IF NOT EXISTS reminder_sent_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_tickets_reminder_pending
    ON tickets(status, event_id);
