-- P4b : un evenement de partenaire se distingue d'une sortie d'explorateur.

-- EXPLORER garde exactement le comportement actuel ; PARTNER est la nouveaute.
ALTER TABLE events ADD COLUMN IF NOT EXISTS organizer_type VARCHAR(20) NOT NULL DEFAULT 'EXPLORER';
ALTER TABLE events ADD CONSTRAINT ck_events_organizer_type
    CHECK (organizer_type IN ('EXPLORER', 'PARTNER'));

-- Les evenements deja rattaches a un partenaire sont des evenements de partenaire.
UPDATE events SET organizer_type = 'PARTNER' WHERE partner_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_events_organizer_type_status
    ON events (organizer_type, status, start_at);

-- La capacite devient facultative : un evenement de partenaire peut vendre sans
-- plafond global, les quantites des types de billets suffisent.
ALTER TABLE events ALTER COLUMN capacity DROP NOT NULL;

-- Galerie de 1 a 5 images. `cover_media_id` reste l'image en position 0, pour que
-- les lectures existantes continuent de fonctionner sans changement.
CREATE TABLE IF NOT EXISTS event_media (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    media_id UUID NOT NULL,
    position INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_event_media_position UNIQUE (event_id, position),
    CONSTRAINT ck_event_media_position CHECK (position >= 0 AND position <= 4)
);
CREATE INDEX IF NOT EXISTS idx_event_media_event ON event_media (event_id, position);
