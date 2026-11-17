-- La legende d'une publication peut etre corrigee apres coup
-- (PATCH /api/v1/posts/{postId}).
--
-- Une colonne dediee, et non une comparaison entre updated_at et created_at :
-- updated_at bouge aussi pour un changement de visibilite, un archivage ou une
-- suppression, et le mobile ne doit afficher « Modifie » que lorsque le texte
-- lui-meme a change. NULL signifie « jamais corrigee », ce qui est l'etat de
-- toutes les publications existantes.
ALTER TABLE content_posts ADD COLUMN edited_at TIMESTAMPTZ;
