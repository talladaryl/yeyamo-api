-- P5 palier 1 : les offres réservables d'un partenaire, activités et tables.
--
-- booking-service n'avait aucune entité d'offre : `activity_slots.activity_id` est une
-- chaîne libre, et le prix, la capacité et le lieu vivaient sur chaque créneau. Une
-- offre porte donc ici tout ce qui est commun à ses créneaux, et un créneau garde ce
-- qui lui est propre : son horaire et sa capacité.
--
-- `activity_slots.offer_id` est nullable : les créneaux d'expérience et les anciens
-- créneaux d'activité restent valables sans migration de données.

CREATE TABLE IF NOT EXISTS bookable_offers (
    id UUID PRIMARY KEY,
    partner_id UUID NOT NULL,
    owner_user_id VARCHAR(120) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    title VARCHAR(160) NOT NULL,
    description TEXT,
    place_id UUID,
    location_name VARCHAR(255),
    location_address VARCHAR(500),
    location_latitude DOUBLE PRECISION,
    location_longitude DOUBLE PRECISION,
    proposed_place_status VARCHAR(20),
    country_code VARCHAR(2),
    currency VARCHAR(3) NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    deposit_rate INTEGER,
    cancellation_window VARCHAR(20) NOT NULL,
    late_tolerance_minutes INTEGER,
    max_party_size INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_offer_kind CHECK (kind IN ('ACTIVITY', 'TABLE')),
    CONSTRAINT ck_offer_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    CONSTRAINT ck_offer_cancellation CHECK (cancellation_window IN ('MINUTES_30', 'HOURS_2', 'HOURS_24', 'HOURS_48')),
    CONSTRAINT ck_offer_proposed_place CHECK (proposed_place_status IS NULL
        OR proposed_place_status IN ('PENDING', 'MATCHED', 'VALIDATED', 'REJECTED')),
    CONSTRAINT ck_offer_unit_price CHECK (unit_price >= 0),
    -- Un taux nul n'est pas permis : une table sans acompte est une table gratuite.
    CONSTRAINT ck_offer_deposit_rate CHECK (deposit_rate IS NULL OR (deposit_rate >= 10 AND deposit_rate <= 50)),
    CONSTRAINT ck_offer_late_tolerance CHECK (late_tolerance_minutes IS NULL OR late_tolerance_minutes IN (15, 30)),
    CONSTRAINT ck_offer_party_size CHECK (max_party_size >= 1 AND max_party_size <= 20)
);

CREATE INDEX IF NOT EXISTS idx_offers_owner_status ON bookable_offers (owner_user_id, status);
CREATE INDEX IF NOT EXISTS idx_offers_status_kind ON bookable_offers (status, kind);
CREATE INDEX IF NOT EXISTS idx_offers_place ON bookable_offers (place_id);

-- La galerie, ordonnée : la position 0 est la couverture.
CREATE TABLE IF NOT EXISTS bookable_offer_media (
    offer_id UUID NOT NULL REFERENCES bookable_offers(id),
    media_id UUID NOT NULL,
    position INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_offer_media PRIMARY KEY (offer_id, position),
    CONSTRAINT ck_offer_media_position CHECK (position >= 0 AND position <= 4)
);

-- Le rattachement d'un créneau à son offre. `activity_id` continue de porter la même
-- valeur sous forme de texte, ce qui garde `uk_activity_slot(activity_id, starts_at)`
-- utile : deux créneaux d'une même offre ne peuvent pas commencer au même instant.
ALTER TABLE activity_slots ADD COLUMN IF NOT EXISTS offer_id UUID;
CREATE INDEX IF NOT EXISTS idx_slots_offer_time ON activity_slots (offer_id, starts_at);
