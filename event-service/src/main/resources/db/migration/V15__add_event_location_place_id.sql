-- K3 : reference du lieu retenu dans la recherche d'adresse du serveur.
-- Facultative, sans contrainte : une sortie deja creee reste valable sans elle.
ALTER TABLE events ADD COLUMN IF NOT EXISTS location_place_id VARCHAR(512);
