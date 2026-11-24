-- Les comptes en attente de suppression, ou effaces.
--
-- culture-service a besoin d'un masquage parce que
-- GET /api/v1/culture/challenges/{id}/submissions est public : il rend les
-- soumissions ACCEPTED de *tous* les participants, userId compris
-- (CultureChallengeController, CultureChallengeService.accepted). Une
-- contribution d'un compte en attente de suppression doit en disparaitre.
--
-- `masked` reste TRUE a l'effacement : contrairement a un commentaire, une
-- contribution a un defi n'appartient pas a la conversation des autres, et la
-- soumission est de toute facon passee en WITHDRAWN -- le chemin de retrait que
-- le service connait deja.
CREATE TABLE IF NOT EXISTS culture_deactivated_authors (
    user_id VARCHAR(255) PRIMARY KEY,
    masked BOOLEAN NOT NULL DEFAULT TRUE,
    erased BOOLEAN NOT NULL DEFAULT FALSE,
    last_event_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_culture_deactivated_authors_masked
    ON culture_deactivated_authors(user_id, masked);
