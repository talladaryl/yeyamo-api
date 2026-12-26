-- 3b.2 - La marque des rattrapages de la projection de decouverte.
--
-- Pourquoi : la migration V5 ajoute `external_id`, mais un ADD COLUMN laisse les
-- lignes existantes a NULL -- c'est son contrat. Et le rattrapage de place-service
-- (`place.publication_resync.v1`) a DEJA tourne : il ne republiera pas, donc
-- aucune synchronisation ne viendra remplir ces colonnes d'elle-meme. Les six
-- documents PLACE deja indexes resteraient sans identifiant d'origine, et le
-- mobile continuerait d'ouvrir GET /api/v1/places/<assetId> en 404.
--
-- Cette table garde la trace du rattrapage deja joue, pour qu'un redemarrage ne
-- le rejoue pas. Elle ne contient aucune donnee de document : un identifiant de
-- passage, un compte, une date.
--
-- Idempotente : CREATE TABLE IF NOT EXISTS, aucune donnee touchee, aucun DELETE,
-- aucun TRUNCATE, aucun index partiel. Les dates sont en TIMESTAMP WITH TIME ZONE.
CREATE TABLE IF NOT EXISTS discovery_backfills (
    id VARCHAR(80) PRIMARY KEY,
    rows_filled INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
