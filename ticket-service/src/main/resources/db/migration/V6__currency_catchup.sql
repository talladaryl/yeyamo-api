-- P4b : la devise par defaut etait XOF, ce qui est faux pour le Cameroun.
-- Une migration SQL ne peut pas corriger seule : le pays de l'evenement vit dans
-- event-service. Le rattrapage est donc fait au demarrage, une seule fois, et cette
-- table en garde la trace.
CREATE TABLE IF NOT EXISTS ticket_catchups (
    id VARCHAR(60) PRIMARY KEY,
    rows_changed INTEGER NOT NULL,
    rows_examined INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
