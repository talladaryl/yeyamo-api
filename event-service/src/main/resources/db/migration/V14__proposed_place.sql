-- P4cd palier 1 : l'état d'une proposition de lieu faite depuis un événement.
-- L'événement reste visible quelle que soit cette valeur : seul le lieu attend.
ALTER TABLE events ADD COLUMN IF NOT EXISTS proposed_place_status VARCHAR(20);

ALTER TABLE events ADD CONSTRAINT ck_events_proposed_place_status
    CHECK (proposed_place_status IN ('PENDING', 'MATCHED', 'VALIDATED', 'REJECTED'));

CREATE INDEX IF NOT EXISTS idx_events_proposed_place_status
    ON events (proposed_place_status);
