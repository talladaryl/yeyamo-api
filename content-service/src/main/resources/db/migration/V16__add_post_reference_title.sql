-- C6c L2. Le titre de l'élément associé à une publication, figé au moment où
-- elle est écrite.
--
-- Pourquoi une copie et non une lecture à chaque affichage. Le fil montre
-- aujourd'hui « Accéder au groupe » pour un événement et RIEN pour les autres
-- types : afficher « Voir la recette — Ndolé de ma grand-mère » demanderait
-- sinon un appel à culture-service, place-service ou catalog-service par carte
-- et par défilement. Le titre est donc copié une fois, à la création, depuis la
-- réponse que content-service lit DÉJÀ pour vérifier que la référence existe et
-- qu'elle est publique : aucun appel de plus.
--
-- Figé, et c'est voulu : si l'élément est renommé plus tard, la publication
-- garde le titre qu'elle annonçait. L'écran de détail, lui, est toujours lu en
-- direct, donc il montre le nom courant.
--
-- NULL pour toutes les publications existantes, et pour toute publication sans
-- association. Le mobile retombe alors sur le libellé du type seul.
ALTER TABLE content_posts
    ADD COLUMN reference_title VARCHAR(200);
