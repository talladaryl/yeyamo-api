-- F5 a. La MARQUE des rattrapages de la projection de recommandation.
--
-- Pourquoi : V10 ajoute `external_id` sur `recommendation_candidates`, mais un
-- ADD COLUMN laisse les lignes existantes a NULL -- c'est son contrat. Et aucune
-- synchronisation ne viendra les remplir : catalog-service ne republie pas ses
-- actifs. Les candidats de type LIEU deja projetes resteraient donc sans
-- identifiant de fiche, et leurs propositions non touchables.
--
-- Cette table garde la trace du rattrapage deja joue, pour qu'un redemarrage ne
-- le rejoue pas. Elle ne contient aucune donnee de candidat : un identifiant de
-- passage, un compte, une date. C'est la meme mecanique que
-- `discovery_backfills` (discovery V6), eprouvee en production.
--
-- Idempotente : CREATE TABLE IF NOT EXISTS, aucune donnee touchee, aucun DELETE,
-- aucun TRUNCATE, aucun index partiel. La date est en TIMESTAMP WITH TIME ZONE.
CREATE TABLE IF NOT EXISTS recommendation_backfills (
    id VARCHAR(80) PRIMARY KEY,
    rows_filled INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
