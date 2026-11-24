-- P4cd palier 1 : un lieu proposé par un partenaire depuis son événement.
-- Il reste invisible du public tant qu'un administrateur ne l'a pas validé, et il
-- n'est pas revendiqué : le partenaire l'a signalé, il ne le possède pas.

ALTER TABLE places ADD COLUMN IF NOT EXISTS proposed_by_partner_id UUID;
ALTER TABLE places ADD COLUMN IF NOT EXISTS claimed BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE places ADD COLUMN IF NOT EXISTS source VARCHAR(40);

ALTER TABLE places ADD CONSTRAINT ck_places_source
    CHECK (source IN ('PARTNER_EVENT', 'ADMIN', 'SUGGESTION', 'IMPORT'));

CREATE INDEX IF NOT EXISTS idx_places_proposed_by_partner
    ON places (proposed_by_partner_id) WHERE proposed_by_partner_id IS NOT NULL;

-- Le lien entre une proposition et l'événement qui l'a faite. La clé primaire sur
-- event_id rend le consommateur idempotent : un événement rejoué ne crée rien.
CREATE TABLE IF NOT EXISTS place_event_proposals (
    event_id VARCHAR(80) PRIMARY KEY,
    place_id UUID NOT NULL REFERENCES places(id),
    partner_id UUID,
    matched BOOLEAN NOT NULL DEFAULT FALSE,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_place_event_proposals_place
    ON place_event_proposals (place_id);
