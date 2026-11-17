-- Les auteurs dont le compte est en attente de suppression.
--
-- Projection locale, alimentee par user.deletion_requested et videe par
-- user.deletion_cancelled. Elle existe parce que le masquage doit se faire
-- *par auteur* et non par publication : un jeton d'acces reste valide jusqu'a
-- trente minutes apres la desactivation (jwt.access-token-expiration), donc une
-- publication peut naitre apres l'evenement. Sans cette table il faudrait
-- marquer chaque publication une a une, et celles creees ensuite passeraient a
-- travers.
--
-- Une seule ligne par auteur : l'identifiant est la cle. Rejouer l'evenement
-- reecrit la meme ligne.
CREATE TABLE IF NOT EXISTS content_deactivated_authors (
    author_id VARCHAR(100) PRIMARY KEY,
    deactivated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
