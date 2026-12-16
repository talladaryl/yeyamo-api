-- C6c phase 1. Trois ajouts de colonnes, tous facultatifs pour l'existant.
--
-- 1. pinned_at : l'instant ou l'auteur a epingle cette publication sur son
--    profil. NULL = non epinglee, ce qui est l'etat de toutes les publications
--    existantes. L'instant plutot qu'un booleen : le profil presente les
--    epinglees de la plus recemment epinglee a la plus ancienne, et un booleen
--    ne porterait pas cet ordre. La limite de trois par auteur est une regle
--    d'application, verifiee dans la transaction : une contrainte SQL ne peut
--    pas compter les lignes d'un autre enregistrement.
--
-- 2. comments_enabled : vrai par defaut, donc aucune publication existante ne
--    change de comportement. NOT NULL : « inconnu » n'a pas de sens ici, et le
--    service qui cree les commentaires doit pouvoir lire une valeur sure.
--
-- 3. shared_post_id : la publication qu'une story remet en avant. Colonne
--    dediee plutot que reference_type/reference_id, qui designent un lieu, un
--    evenement ou une oeuvre du catalogue : une publication n'est pas une
--    entite du catalogue, et melanger les deux obligerait chaque lecteur de
--    reference_id a deviner de quel domaine vient l'identifiant.
ALTER TABLE content_posts
    ADD COLUMN pinned_at TIMESTAMPTZ,
    ADD COLUMN comments_enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- Partiel : seules les epinglees sont lues par cet index, et elles sont au plus
-- trois par auteur.
CREATE INDEX idx_content_posts_author_pinned
    ON content_posts (author_id, pinned_at DESC)
    WHERE pinned_at IS NOT NULL;

ALTER TABLE stories
    ADD COLUMN shared_post_id UUID;
