-- 3b.1 a - La marque des rattrapages de la projection du fil.
--
-- Pourquoi : les migrations V13 (reference_state) et V14 (reference_subtype) ont
-- ajoute leurs colonnes, mais un ADD COLUMN laisse les lignes existantes a NULL,
-- et le consommateur ne remplit une colonne que lorsqu'un NOUVEL evenement
-- arrive. Une publication non modifiee depuis la migration garde donc NULL
-- indefiniment -- c'est le cas de « Concert Daryl », modifiee le 22/12 et jamais
-- depuis, qui affichait « Acceder au groupe » faute de sous-type.
--
-- Cette table garde la trace du rattrapage deja joue, pour qu'un redemarrage ne
-- le rejoue pas. Elle ne contient aucune donnee de publication : un identifiant
-- de passage, un compte, une date.
--
-- Idempotente : CREATE TABLE IF NOT EXISTS, aucune donnee touchee, aucun DELETE,
-- aucun TRUNCATE, aucun index partiel. Les dates sont en TIMESTAMP WITH TIME ZONE,
-- comme toutes les colonnes de date du depot.
CREATE TABLE IF NOT EXISTS feed_projection_backfills (
    id VARCHAR(80) PRIMARY KEY,
    rows_filled INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
