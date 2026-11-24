-- P3 : le motif et la date de la derniere decision de statut, visibles par le partenaire.
ALTER TABLE partners ADD COLUMN status_reason VARCHAR(1000);
ALTER TABLE partners ADD COLUMN status_changed_at TIMESTAMP WITH TIME ZONE;

-- Les dossiers existants prennent leur derniere modification comme date de statut :
-- sans cela, la console n'aurait aucune date a afficher pour eux.
UPDATE partners SET status_changed_at = updated_at WHERE status_changed_at IS NULL;

-- Marqueur du rattrapage : un seul envoi d'etat initial, meme apres redemarrage.
CREATE TABLE partner_status_backfills (
    id VARCHAR(60) PRIMARY KEY,
    partners_published INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
