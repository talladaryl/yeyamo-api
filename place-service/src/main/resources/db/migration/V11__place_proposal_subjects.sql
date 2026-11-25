-- P5 palier 1 : une proposition de lieu ne vient plus seulement d'un événement.
--
-- Une offre réservable (activité ou table) signale un lieu exactement comme un
-- événement. La table garde donc une ligne par **sujet** qui a proposé un lieu, et le
-- sujet dit de quoi il s'agit.
--
-- Les lignes existantes sont des événements : `subject_type` vaut 'EVENT' par défaut,
-- et `event_id` devient `subject_id` sans perte. La clé primaire devient le couple,
-- pour qu'un événement et une offre puissent porter le même identifiant sans se
-- marcher dessus.

ALTER TABLE place_event_proposals ADD COLUMN IF NOT EXISTS subject_type VARCHAR(10) NOT NULL DEFAULT 'EVENT';
ALTER TABLE place_event_proposals RENAME COLUMN event_id TO subject_id;

ALTER TABLE place_event_proposals DROP CONSTRAINT place_event_proposals_pkey;
ALTER TABLE place_event_proposals ADD CONSTRAINT pk_place_proposal PRIMARY KEY (subject_type, subject_id);

ALTER TABLE place_event_proposals ADD CONSTRAINT ck_place_proposal_subject
    CHECK (subject_type IN ('EVENT', 'OFFER'));

CREATE INDEX IF NOT EXISTS idx_place_proposals_subject ON place_event_proposals (subject_type, place_id);

-- Un lieu peut désormais venir d'une offre réservable, pas seulement d'un événement.
-- La contrainte d'origine ne connaissait que PARTNER_EVENT : l'insertion d'un lieu
-- proposé depuis une offre aurait échoué.
ALTER TABLE places DROP CONSTRAINT IF EXISTS ck_places_source;
ALTER TABLE places ADD CONSTRAINT ck_places_source
    CHECK (source IN ('PARTNER_EVENT', 'PARTNER_OFFER', 'ADMIN', 'SUGGESTION', 'IMPORT'));
